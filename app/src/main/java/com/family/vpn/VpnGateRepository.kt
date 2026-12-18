package com.family.vpn

import android.content.Context
import android.util.Base64
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Locale

data class FreeVpnServer(
    val id: String,
    val hostName: String,
    val ip: String,
    val score: Long,
    val pingMs: Int?,
    val speedBps: Long,
    val countryLong: String,
    val countryShort: String,
    val sessions: Int,
    val uptimeMs: Long,
    val operator: String,
    val ovpnConfig: String,
    val transportProtocol: String,
    val remoteHost: String = ip,
    val remotePort: Int = 443,
    val measuredPingMs: Int? = null
) {
    val flagEmoji: String
        get() = countryCodeToFlag(countryShort)

    val effectivePingMs: Int?
        get() = measuredPingMs ?: pingMs

    val speedMbps: Double
        get() = speedBps / 1_000_000.0

    val formattedSpeed: String
        get() = when {
            speedMbps >= 100 -> String.format(Locale.US, "%.0f Mbps", speedMbps)
            speedMbps >= 1 -> String.format(Locale.US, "%.1f Mbps", speedMbps)
            speedBps > 0 -> String.format(Locale.US, "%.0f Kbps", speedBps / 1_000.0)
            else -> "N/A"
        }

    val formattedPing: String
        get() = effectivePingMs?.let { "$it ms" } ?: "—"

    val displayName: String
        get() = "$flagEmoji $countryLong ($hostName)"
}

data class FreeServerFetchResult(
    val servers: List<FreeVpnServer>,
    val updatedAtMillis: Long,
    val fromCache: Boolean,
    val fromSeed: Boolean = false
)

class VpnGateRepository(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("family_vpn_prefs", Context.MODE_PRIVATE)
    private val cacheFile = File(appContext.filesDir, CACHE_FILE_NAME)

    private val _servers = MutableStateFlow<List<FreeVpnServer>>(emptyList())
    val servers: StateFlow<List<FreeVpnServer>> = _servers.asStateFlow()

    private val _updatedAtMillis = MutableStateFlow<Long?>(null)
    val updatedAtMillis: StateFlow<Long?> = _updatedAtMillis.asStateFlow()

    private var lastFetchCameFromSeed: Boolean = false

    fun loadCachedOrSeedServers(): FreeServerFetchResult? {
        // 1. Try local cached live list first
        if (cacheFile.exists()) {
            val csv = runCatching { cacheFile.readText(StandardCharsets.UTF_8) }.getOrNull()
            if (!csv.isNullOrBlank()) {
                val parsed = parseVpnGateCsv(csv)
                if (parsed.isNotEmpty()) {
                    val updatedAt = prefs.getLong(KEY_CACHE_TIMESTAMP, cacheFile.lastModified())
                    lastFetchCameFromSeed = false
                    _servers.value = mergeExistingMeasuredPings(parsed)
                    _updatedAtMillis.value = updatedAt
                    return FreeServerFetchResult(
                        servers = _servers.value,
                        updatedAtMillis = updatedAt,
                        fromCache = true,
                        fromSeed = false
                    )
                }
            }
        }

        // 2. Fallback to bundled offline bootstrap seed (crucial when vpngate.net is blocked before VPN connects)
        val seedCsv = runCatching {
            appContext.assets.open(SEED_ASSET_NAME)
                .bufferedReader(StandardCharsets.UTF_8)
                .use { it.readText() }
        }.getOrNull() ?: return null

        val seedServers = parseVpnGateCsv(seedCsv)
        if (seedServers.isEmpty()) return null

        lastFetchCameFromSeed = true
        _servers.value = mergeExistingMeasuredPings(seedServers)
        _updatedAtMillis.value = null
        return FreeServerFetchResult(
            servers = _servers.value,
            updatedAtMillis = 0L,
            fromCache = true,
            fromSeed = true
        )
    }

    fun isCacheStale(updatedAtMillis: Long?): Boolean {
        if (lastFetchCameFromSeed || updatedAtMillis == null || updatedAtMillis <= 0L) return true
        return (System.currentTimeMillis() - updatedAtMillis) > CACHE_TTL_MILLIS
    }

    fun applyMeasuredPings(measuredPings: Map<String, Int>) {
        if (measuredPings.isEmpty()) return
        _servers.update { current ->
            current.map { server ->
                val measured = measuredPings[server.id]
                if (measured != null) server.copy(measuredPingMs = measured) else server
            }
        }
    }

    suspend fun getAvailableServers(): List<FreeVpnServer> {
        val current = _servers.value
        if (current.isNotEmpty()) return current
        val loaded = withContext(Dispatchers.IO) { loadCachedOrSeedServers() }
        if (loaded != null && loaded.servers.isNotEmpty()) return loaded.servers
        return runCatching { fetchLiveServers().servers }.getOrDefault(emptyList())
    }

    suspend fun fetchLiveServers(): FreeServerFetchResult = withContext(Dispatchers.IO) {
        val connection = (URL(VPNGATE_API_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "FamilyVPN/1.0 (Android)")
            setRequestProperty("Accept", "text/csv, text/plain, */*")
        }

        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Server list request failed (HTTP $code)")
            }

            val csv = connection.inputStream.bufferedReader(StandardCharsets.UTF_8).use {
                it.readText()
            }
            val parsed = parseVpnGateCsv(csv)
            if (parsed.isEmpty()) {
                throw IllegalStateException("No free OpenVPN servers were returned.")
            }

            val now = System.currentTimeMillis()
            runCatching {
                cacheFile.writeText(csv, StandardCharsets.UTF_8)
                prefs.edit { putLong(KEY_CACHE_TIMESTAMP, now) }
            }

            val merged = mergeExistingMeasuredPings(parsed)
            lastFetchCameFromSeed = false
            _servers.value = merged
            _updatedAtMillis.value = now

            FreeServerFetchResult(
                servers = merged,
                updatedAtMillis = now,
                fromCache = false,
                fromSeed = false
            )
        } finally {
            connection.disconnect()
        }
    }

    private fun mergeExistingMeasuredPings(fresh: List<FreeVpnServer>): List<FreeVpnServer> {
        val existingMeasured = _servers.value
            .mapNotNull { server -> server.measuredPingMs?.let { server.id to it } }
            .toMap()
        if (existingMeasured.isEmpty()) return fresh
        return fresh.map { server ->
            val measured = existingMeasured[server.id]
            if (measured != null) server.copy(measuredPingMs = measured) else server
        }
    }

    companion object {
        private const val VPNGATE_API_URL = "https://www.vpngate.net/api/iphone/"
        private const val SEED_ASSET_NAME = "vpngate_seed.csv"
        private const val CACHE_FILE_NAME = "vpngate_servers_cache.csv"
        private const val KEY_CACHE_TIMESTAMP = "vpngate_cache_timestamp"
        private const val CACHE_TTL_MILLIS = 15 * 60 * 1000L

        internal fun parseVpnGateCsv(csv: String): List<FreeVpnServer> {
            val seenIps = HashSet<String>()
            val result = mutableListOf<FreeVpnServer>()

            for (rawLine in csv.lineSequence()) {
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith("*") || line.startsWith("#")) continue

                val columns = splitCsvLine(line)
                if (columns.size < 15) continue

                val hostName = columns[0].trim()
                val ip = columns[1].trim()
                if (hostName.isEmpty() || ip.isEmpty() || !seenIps.add(ip)) continue

                val score = columns[2].trim().toLongOrNull() ?: 0L
                val pingMs = columns[3].trim().toIntOrNull()?.takeIf { it > 0 }
                val speedBps = columns[4].trim().toLongOrNull() ?: 0L
                val countryLong = columns[5].trim().ifEmpty { "Unknown" }
                val countryShort = columns[6].trim().uppercase(Locale.US)
                val sessions = columns[7].trim().toIntOrNull() ?: 0
                val uptimeMs = columns[8].trim().toLongOrNull() ?: 0L
                val operator = columns[12].trim()
                val base64Config = columns[14].trim()
                if (base64Config.isEmpty()) continue

                val decodedConfig = decodeOvpnConfig(base64Config) ?: continue
                if (!decodedConfig.contains("remote ") || !decodedConfig.contains("<ca>")) {
                    continue
                }

                val transport = extractTransportProtocol(decodedConfig)
                val (remoteHost, remotePort) = extractRemoteEndpoint(decodedConfig, ip)

                result.add(
                    FreeVpnServer(
                        id = "$hostName-$ip",
                        hostName = hostName,
                        ip = ip,
                        score = score,
                        pingMs = pingMs,
                        speedBps = speedBps,
                        countryLong = countryLong,
                        countryShort = countryShort,
                        sessions = sessions,
                        uptimeMs = uptimeMs,
                        operator = operator,
                        ovpnConfig = decodedConfig,
                        transportProtocol = transport,
                        remoteHost = remoteHost,
                        remotePort = remotePort
                    )
                )
            }

            return result.sortedWith(
                compareByDescending<FreeVpnServer> { it.score }
                    .thenBy { it.pingMs ?: Int.MAX_VALUE }
                    .thenByDescending { it.speedBps }
            )
        }

        private fun decodeOvpnConfig(base64Text: String): String? {
            return runCatching {
                val bytes = Base64.decode(base64Text, Base64.DEFAULT)
                String(bytes, StandardCharsets.UTF_8)
                    .replace("\r\n", "\n")
                    .replace("\r", "\n")
                    .trim()
            }.getOrNull()?.takeIf { it.isNotBlank() }
        }

        private fun extractTransportProtocol(ovpnConfig: String): String {
            for (line in ovpnConfig.lineSequence()) {
                val trimmed = line.trim()
                if (trimmed.startsWith("proto ", ignoreCase = true)) {
                    val value = trimmed.substringAfter(' ').trim().uppercase(Locale.US)
                    return when {
                        value.startsWith("UDP") -> "UDP"
                        value.startsWith("TCP") -> "TCP"
                        else -> value
                    }
                }
            }
            return "TCP"
        }

        private fun extractRemoteEndpoint(ovpnConfig: String, fallbackIp: String): Pair<String, Int> {
            for (line in ovpnConfig.lineSequence()) {
                val trimmed = line.trim()
                if (trimmed.startsWith("remote ", ignoreCase = true)) {
                    val parts = trimmed.split(Regex("\\s+"))
                    if (parts.size >= 3) {
                        val host = parts[1].ifBlank { fallbackIp }
                        val port = parts[2].toIntOrNull() ?: 443
                        return host to port
                    }
                }
            }
            return fallbackIp to 443
        }

        private fun splitCsvLine(line: String): List<String> {
            val fields = ArrayList<String>(15)
            val current = StringBuilder()
            var inQuotes = false
            var i = 0
            while (i < line.length) {
                val ch = line[i]
                when {
                    ch == '"' -> {
                        if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                            current.append('"')
                            i++
                        } else {
                            inQuotes = !inQuotes
                        }
                    }
                    ch == ',' && !inQuotes -> {
                        fields.add(current.toString())
                        current.setLength(0)
                    }
                    else -> current.append(ch)
                }
                i++
            }
            fields.add(current.toString())
            return fields
        }
    }
}

fun countryCodeToFlag(countryCode: String): String {
    val code = countryCode.trim().uppercase(Locale.US)
    if (code.length != 2 || code.any { it !in 'A'..'Z' }) return "🌐"
    val first = Character.codePointAt(code, 0) - 'A'.code + 0x1F1E6
    val second = Character.codePointAt(code, 1) - 'A'.code + 0x1F1E6
    return String(Character.toChars(first)) + String(Character.toChars(second))
}
