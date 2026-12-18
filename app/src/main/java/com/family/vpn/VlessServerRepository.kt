package com.family.vpn

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import libv2ray.Libv2ray
import java.io.File
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets

data class StealthProbeResult(
    val verifiedServers: List<VlessServer>,
    val measuredDelays: Map<String, Int>,
    val tcpReachableCount: Int,
    val verifiedCount: Int,
)

/**
 * Manages DPI-resistant Stealth servers (VLESS + REALITY / Trojan):
 * - User's saved private `vless://` / `trojan://` links or subscription links (always prioritized)
 * - Auto-updated free VLESS + REALITY feeds over Myanmar-accessible jsDelivr / GitHub CDN mirrors
 * - Bundled offline `assets/vless_seed.txt` fallback for first launch
 * - Real end-to-end Xray-core DPI verification via `Libv2ray.measureOutboundDelay`
 */
class VlessServerRepository(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("family_vpn_stealth_prefs", Context.MODE_PRIVATE)
    private val cacheFile = File(appContext.filesDir, CACHE_FILE_NAME)

    private val _freeServers = MutableStateFlow<List<VlessServer>>(emptyList())
    val freeServers: StateFlow<List<VlessServer>> = _freeServers.asStateFlow()

    private val _customServers = MutableStateFlow<List<VlessServer>>(emptyList())
    val customServers: StateFlow<List<VlessServer>> = _customServers.asStateFlow()

    private val _updatedAtMillis = MutableStateFlow<Long?>(null)
    val updatedAtMillis: StateFlow<Long?> = _updatedAtMillis.asStateFlow()

    private var lastFetchCameFromSeed: Boolean = false

    fun loadInitialServers(): List<VlessServer> {
        loadSavedCustomServers()

        val cached = if (cacheFile.exists()) {
            runCatching {
                val text = cacheFile.readText(StandardCharsets.UTF_8)
                VlessConfigParser.parseBulkText(text, isCustom = false, realityOnly = true, maxCount = MAX_FREE_SERVERS)
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        if (cached.isNotEmpty()) {
            val ts = prefs.getLong(KEY_CACHE_TIMESTAMP, 0L).takeIf { it > 0L }
            lastFetchCameFromSeed = false
            _freeServers.value = prioritizeRealityServers(cached)
            _updatedAtMillis.value = ts
            return _freeServers.value
        }

        val seeded = runCatching {
            appContext.assets.open(SEED_ASSET_NAME).bufferedReader(StandardCharsets.UTF_8).use {
                VlessConfigParser.parseBulkText(it.readText(), isCustom = false, realityOnly = true, maxCount = MAX_FREE_SERVERS)
            }
        }.getOrDefault(emptyList())

        if (seeded.isNotEmpty()) {
            lastFetchCameFromSeed = true
            _freeServers.value = prioritizeRealityServers(seeded)
            _updatedAtMillis.value = null
        }
        return _freeServers.value
    }

    fun isCacheStale(updatedAt: Long?): Boolean {
        return lastFetchCameFromSeed || updatedAt == null || updatedAt <= 0L ||
            (System.currentTimeMillis() - updatedAt) > CACHE_TTL_MILLIS
    }

    fun getAllStealthCandidates(): List<VlessServer> {
        val custom = _customServers.value
        val free = _freeServers.value.ifEmpty { loadInitialServers() }
        return custom + free
    }

    suspend fun fetchLiveFreeServers(): List<VlessServer> = withContext(Dispatchers.IO) {
        val aggregated = LinkedHashMap<String, VlessServer>()
        var lastError: Exception? = null

        for (feedUrl in FREE_VLESS_FEEDS) {
            try {
                val body = downloadText(feedUrl)
                val parsed = VlessConfigParser.parseBulkText(
                    rawText = body,
                    isCustom = false,
                    realityOnly = true,
                    maxCount = MAX_FREE_SERVERS
                )
                for (node in parsed) {
                    aggregated.putIfAbsent(node.id, node)
                }
                if (aggregated.size >= 120) break
            } catch (e: Exception) {
                lastError = e
                Log.w(TAG, "Stealth feed failed ($feedUrl): ${e.message}")
            }
        }

        if (aggregated.isEmpty()) {
            throw lastError ?: IllegalStateException("Could not reach any Stealth server mirror.")
        }

        val merged = mergeMeasuredDelays(prioritizeRealityServers(aggregated.values.toList()))
        val now = System.currentTimeMillis()

        runCatching {
            cacheFile.writeText(merged.joinToString("\n") { it.rawUri }, StandardCharsets.UTF_8)
        }
        prefs.edit { putLong(KEY_CACHE_TIMESTAMP, now) }

        lastFetchCameFromSeed = false
        _freeServers.value = merged
        _updatedAtMillis.value = now
        merged
    }

    /**
     * Imports either raw `vless://` / `trojan://` link(s), Base64 subscription text,
     * OR an `https://` subscription URL. Returns the newly added servers.
     */
    suspend fun importCustomInput(input: String): List<VlessServer> = withContext(Dispatchers.IO) {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) {
            throw IllegalArgumentException("Paste a vless://, trojan://, or https:// subscription link.")
        }

        val payload = if (trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("http://", ignoreCase = true)
        ) {
            downloadText(trimmed)
        } else {
            trimmed
        }

        val parsed = VlessConfigParser.parseBulkText(
            rawText = payload,
            isCustom = true,
            realityOnly = false,
            maxCount = 100
        )
        if (parsed.isEmpty()) {
            throw IllegalArgumentException("No valid vless:// or trojan:// links found.")
        }

        val combined = LinkedHashMap<String, VlessServer>()
        for (node in parsed) combined[node.id] = node
        for (existing in _customServers.value) combined.putIfAbsent(existing.id, existing)

        val updated = combined.values.toList()
        saveCustomServers(updated)
        parsed
    }

    fun removeCustomServer(serverId: String) {
        val updated = _customServers.value.filterNot { it.id == serverId }
        saveCustomServers(updated)
    }

    fun applyMeasuredDelays(measured: Map<String, Int>) {
        if (measured.isEmpty()) return
        _customServers.update { list ->
            list.map { s -> measured[s.id]?.let { s.copy(measuredDelayMs = it) } ?: s }
        }
        _freeServers.update { list ->
            list.map { s -> measured[s.id]?.let { s.copy(measuredDelayMs = it) } ?: s }
        }
    }

    /**
     * Two-stage DPI-proof selector:
     * 1. Fast parallel TCP connect pre-filter (eliminates dead IPs in <1.5s)
     * 2. Real end-to-end Xray-core `measureOutboundDelay` to `gstatic.com/generate_204`
     *    (proves the VLESS+REALITY TLS 1.3 tunnel actually bypasses Myanmar DPI!)
     */
    suspend fun probeAndRankReachable(
        servers: List<VlessServer>,
        recentlyFailedIds: Set<String> = emptySet(),
        desiredVerifiedCount: Int = 5,
    ): StealthProbeResult = withContext(Dispatchers.IO) {
        if (servers.isEmpty()) {
            return@withContext StealthProbeResult(emptyList(), emptyMap(), 0, 0)
        }

        runCatching { Libv2ray.initCoreEnv(appContext.filesDir.absolutePath, "") }

        val freshPool = servers.filterNot { it.id in recentlyFailedIds }.ifEmpty { servers }
        val customPool = freshPool.filter { it.isCustom }
        val freePool = freshPool.filterNot { it.isCustom }

        // Always test user's private links first, then up to 36 diverse free REALITY candidates
        val tcpCandidates = (customPool + selectDiverseFreeCandidates(freePool, MAX_TCP_CANDIDATES))
            .distinctBy { it.id }

        // Stage 1: Fast TCP reachability filter
        val tcpResults = coroutineScope {
            tcpCandidates.map { server ->
                async {
                    val tcpMs = measureTcpConnectMs(server.host, server.port)
                    server to tcpMs
                }
            }.awaitAll()
        }

        val tcpReachable = tcpResults
            .filter { it.second != null }
            .sortedWith(
                compareByDescending<Pair<VlessServer, Int?>> { it.first.isCustom }
                    .thenBy { it.second ?: Int.MAX_VALUE }
            )
            .map { it.first }

        if (tcpReachable.isEmpty()) {
            Log.w(TAG, "TCP pre-filter found 0 reachable stealth nodes out of ${tcpCandidates.size}")
            return@withContext StealthProbeResult(emptyList(), emptyMap(), 0, 0)
        }

        // Stage 2: Real Xray-core end-to-end HTTP 204 test through VLESS + REALITY
        val xrayCandidates = tcpReachable.take(MAX_XRAY_PROBES)
        val probeSemaphore = Semaphore(XRAY_CONCURRENCY)
        val measuredDelays = LinkedHashMap<String, Int>()
        val verified = mutableListOf<Pair<VlessServer, Int>>()

        coroutineScope {
            val jobs = xrayCandidates.map { server ->
                async {
                    probeSemaphore.withPermit {
                        val delayMs = measureXrayRealDelay(server)
                        server to delayMs
                    }
                }
            }
            for (job in jobs) {
                val (server, delayMs) = job.await()
                if (delayMs != null && delayMs > 0) {
                    measuredDelays[server.id] = delayMs
                    verified.add(server.copy(measuredDelayMs = delayMs) to delayMs)
                    if (verified.size >= desiredVerifiedCount && verified.none { it.first.isCustom } && customPool.isEmpty()) {
                        // Cancel remaining slow probes once we already have fast verified relays
                        jobs.forEach { it.cancel() }
                        break
                    }
                }
            }
        }

        val rankedVerified = verified
            .sortedWith(
                compareByDescending<Pair<VlessServer, Int>> { it.first.isCustom }
                    .thenBy { it.second }
            )
            .map { it.first }

        Log.i(
            TAG,
            "Stealth probe: ${tcpReachable.size}/${tcpCandidates.size} TCP reachable, ${rankedVerified.size} passed real Xray HTTPS-204 test. Best=${rankedVerified.firstOrNull()?.let { "${it.displayName} (${it.formattedPing})" }}"
        )

        StealthProbeResult(
            verifiedServers = rankedVerified,
            measuredDelays = measuredDelays,
            tcpReachableCount = tcpReachable.size,
            verifiedCount = rankedVerified.size,
        )
    }

    private suspend fun measureXrayRealDelay(server: VlessServer): Int? {
        val probeJson = VlessConfigParser.buildProbeJson(server)
        return withTimeoutOrNull(XRAY_PROBE_TIMEOUT_MS) {
            runCatching {
                val delay = Libv2ray.measureOutboundDelay(probeJson, PROBE_URL)
                delay.toInt().takeIf { it in 1..15_000 }
            }.getOrNull()
        }
    }

    private fun measureTcpConnectMs(host: String, port: Int): Int? {
        val socket = Socket()
        return try {
            val start = SystemClock.elapsedRealtime()
            socket.connect(InetSocketAddress(host, port), TCP_PROBE_TIMEOUT_MS)
            (SystemClock.elapsedRealtime() - start).toInt().coerceAtLeast(1)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun selectDiverseFreeCandidates(pool: List<VlessServer>, limit: Int): List<VlessServer> {
        val sorted = prioritizeRealityServers(pool)
        val picked = ArrayList<VlessServer>(limit)
        val perCountry = HashMap<String, Int>()
        val perSubnet = HashSet<String>()

        for (server in sorted) {
            if (picked.size >= limit) break
            val subnet = server.host.substringBeforeLast('.', server.host)
            val countryCount = perCountry[server.countryHint] ?: 0
            if (countryCount < 5 && perSubnet.add("$subnet:${server.port}")) {
                picked.add(server)
                perCountry[server.countryHint] = countryCount + 1
            }
        }
        if (picked.size < limit) {
            val pickedIds = picked.mapTo(HashSet()) { it.id }
            for (server in sorted) {
                if (picked.size >= limit) break
                if (pickedIds.add(server.id)) picked.add(server)
            }
        }
        return picked
    }

    private fun prioritizeRealityServers(servers: List<VlessServer>): List<VlessServer> {
        return servers.sortedWith(
            compareByDescending<VlessServer> { it.isCustom }
                .thenByDescending { it.isReality }
                .thenByDescending { it.port == 443 }
                .thenByDescending { it.flow.contains("vision", ignoreCase = true) }
                .thenByDescending { it.countryHint in NEARBY_ASIA_COUNTRIES }
                .thenBy { it.measuredDelayMs ?: Int.MAX_VALUE }
        )
    }

    private fun loadSavedCustomServers() {
        val saved = prefs.getString(KEY_CUSTOM_URIS, "").orEmpty()
        if (saved.isBlank()) {
            _customServers.value = emptyList()
            return
        }
        _customServers.value = VlessConfigParser.parseBulkText(
            rawText = saved,
            isCustom = true,
            realityOnly = false,
            maxCount = 100
        )
    }

    private fun saveCustomServers(servers: List<VlessServer>) {
        prefs.edit {
            putString(KEY_CUSTOM_URIS, servers.joinToString("\n") { it.rawUri })
        }
        _customServers.value = servers
    }

    private fun mergeMeasuredDelays(fresh: List<VlessServer>): List<VlessServer> {
        val existing = _freeServers.value
            .mapNotNull { s -> s.measuredDelayMs?.let { s.id to it } }
            .toMap()
        if (existing.isEmpty()) return fresh
        return fresh.map { s -> existing[s.id]?.let { s.copy(measuredDelayMs = it) } ?: s }
    }

    private fun downloadText(urlString: String): String {
        val connection = (java.net.URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", "FamilyVPN/1.4")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }
            return connection.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val TAG = "VlessServerRepo"
        private const val SEED_ASSET_NAME = "vless_seed.txt"
        private const val CACHE_FILE_NAME = "vless_servers_cache.txt"
        private const val KEY_CACHE_TIMESTAMP = "vless_cache_timestamp"
        private const val KEY_CUSTOM_URIS = "vless_custom_uris"
        private const val CACHE_TTL_MILLIS = 15 * 60 * 1000L
        private const val MAX_FREE_SERVERS = 250
        private const val MAX_TCP_CANDIDATES = 40
        private const val MAX_XRAY_PROBES = 18
        private const val XRAY_CONCURRENCY = 6
        private const val TCP_PROBE_TIMEOUT_MS = 1_500
        private const val XRAY_PROBE_TIMEOUT_MS = 5_500L
        private const val PROBE_URL = "https://www.gstatic.com/generate_204"

        private val NEARBY_ASIA_COUNTRIES = setOf(
            "Singapore", "Japan", "Hong Kong", "Taiwan", "South Korea", "Thailand", "Malaysia", "Vietnam", "India"
        )

        // Multiple Myanmar-accessible CDN & GitHub mirrors for auto-updated VLESS + REALITY servers
        private val FREE_VLESS_FEEDS = listOf(
            "https://cdn.jsdelivr.net/gh/SoliSpirit/v2ray-configs@main/Protocols/vless.txt",
            "https://cdn.jsdelivr.net/gh/barry-far/V2ray-config@main/Splitted-By-Protocol/vless.txt",
            "https://raw.githubusercontent.com/SoliSpirit/v2ray-configs/main/Protocols/vless.txt",
            "https://raw.githubusercontent.com/barry-far/V2ray-config/main/Splitted-By-Protocol/vless.txt",
        )
    }
}
