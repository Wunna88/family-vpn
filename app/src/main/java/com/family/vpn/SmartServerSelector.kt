package com.family.vpn

import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.math.ln

data class SmartProbeResult(
    val rankedServers: List<FreeVpnServer>,
    val measuredPings: Map<String, Int>,
    val probedCount: Int,
    val reachableCount: Int
)

/**
 * Probes candidate VPN Gate relays in parallel directly from the device's current network
 * to verify real reachability, measure live latency, and rank by speed + reliability.
 * Prioritizes TCP port 443 relays (most resilient against ISP/firewall blocking) and
 * ensures geographic diversity across Asia & global regions.
 */
object SmartServerSelector {
    private const val TAG = "SmartServerSelector"
    private const val TCP_PROBE_TIMEOUT_MS = 2_000
    private const val MAX_CANDIDATES = 24

    private val NEARBY_ASIA_CODES = setOf("TH", "SG", "VN", "MY", "TW", "HK", "JP", "KR")

    suspend fun rankFastestAndReliable(
        servers: List<FreeVpnServer>,
        recentlyFailedIds: Set<String> = emptySet()
    ): SmartProbeResult = withContext(Dispatchers.IO) {
        if (servers.isEmpty()) {
            return@withContext SmartProbeResult(emptyList(), emptyMap(), 0, 0)
        }

        val freshPool = servers.filterNot { it.id in recentlyFailedIds }
            .ifEmpty { servers }

        val candidates = selectProbeCandidates(freshPool)

        val probed = coroutineScope {
            candidates.map { server ->
                async {
                    val measuredMs = if (server.transportProtocol == "TCP") {
                        measureTcpConnectMs(server.remoteHost, server.remotePort)
                    } else {
                        null
                    }
                    server to measuredMs
                }
            }.awaitAll()
        }

        val measuredPings = LinkedHashMap<String, Int>()
        val reachableTcp = mutableListOf<Pair<FreeVpnServer, Double>>()
        val fallbackUdp = mutableListOf<Pair<FreeVpnServer, Double>>()

        for ((server, measuredMs) in probed) {
            if (measuredMs != null) {
                measuredPings[server.id] = measuredMs
                val updated = server.copy(measuredPingMs = measuredMs)
                reachableTcp.add(updated to computeCompositeScore(updated, measuredMs, verifiedTcp = true))
            } else if (server.transportProtocol == "UDP") {
                val estimatedMs = server.pingMs ?: 120
                fallbackUdp.add(server to computeCompositeScore(server, estimatedMs, verifiedTcp = false))
            }
        }

        val rankedReachable = reachableTcp
            .sortedByDescending { it.second }
            .map { it.first }

        val rankedUdp = fallbackUdp
            .sortedByDescending { it.second }
            .map { it.first }

        val finalRanked = when {
            rankedReachable.isNotEmpty() -> rankedReachable + rankedUdp
            rankedUdp.isNotEmpty() -> rankedUdp
            else -> candidates
        }

        Log.i(
            TAG,
            "Probed ${candidates.size} servers: ${rankedReachable.size} TCP reachable. Top=${finalRanked.firstOrNull()?.let { "${it.countryShort}/${it.hostName}:${it.remotePort} (${it.formattedPing}, ${it.formattedSpeed})" }}"
        )

        SmartProbeResult(
            rankedServers = finalRanked,
            measuredPings = measuredPings,
            probedCount = candidates.size,
            reachableCount = rankedReachable.size
        )
    }

    private fun selectProbeCandidates(pool: List<FreeVpnServer>): List<FreeVpnServer> {
        val sortedByBaseline = pool.sortedWith(
            compareByDescending<FreeVpnServer> { it.transportProtocol == "TCP" && it.remotePort == 443 }
                .thenByDescending { it.transportProtocol == "TCP" }
                .thenByDescending { baselineReliabilityScore(it) }
        )

        val picked = ArrayList<FreeVpnServer>(MAX_CANDIDATES)
        val perCountryCount = HashMap<String, Int>()

        // Pass 1: Include top candidates from every available country (especially nearby Asia relays)
        for (server in sortedByBaseline) {
            if (picked.size >= MAX_CANDIDATES) break
            val maxForCountry = if (server.countryShort in NEARBY_ASIA_CODES) 6 else 3
            val count = perCountryCount[server.countryShort] ?: 0
            if (count < maxForCountry) {
                picked.add(server)
                perCountryCount[server.countryShort] = count + 1
            }
        }

        // Pass 2: Fill remaining slots with best remaining relays
        if (picked.size < MAX_CANDIDATES) {
            val pickedIds = picked.mapTo(HashSet()) { it.id }
            for (server in sortedByBaseline) {
                if (picked.size >= MAX_CANDIDATES) break
                if (pickedIds.add(server.id)) {
                    picked.add(server)
                }
            }
        }

        return picked
    }

    private fun baselineReliabilityScore(server: FreeVpnServer): Double {
        val speedScore = ln(server.speedMbps + 1.0).coerceAtMost(7.0) / 7.0
        val pingPenalty = ((server.pingMs ?: 120).coerceIn(5, 300)).toDouble()
        val pingScore = 1.0 - (pingPenalty / 300.0)
        val scoreNorm = ln(server.score.coerceAtLeast(1L).toDouble()) / 16.0
        val uptimeHours = (server.uptimeMs / 3_600_000.0).coerceAtLeast(0.0)
        val uptimeScore = (ln(uptimeHours + 1.0) / 8.0).coerceAtMost(1.0)
        val port443Bonus = if (server.transportProtocol == "TCP" && server.remotePort == 443) 0.12 else 0.0
        return (speedScore * 0.35) + (pingScore * 0.30) + (scoreNorm * 0.25) + (uptimeScore * 0.10) + port443Bonus
    }

    private fun computeCompositeScore(
        server: FreeVpnServer,
        latencyMs: Int,
        verifiedTcp: Boolean
    ): Double {
        val latencyScore = 150.0 / (latencyMs.coerceAtLeast(1) + 150.0)
        val speedScore = (ln(server.speedMbps + 1.0) / ln(800.0)).coerceIn(0.0, 1.0)
        val scoreNorm = (ln(server.score.coerceAtLeast(1L).toDouble()) / 16.0).coerceIn(0.0, 1.0)
        val uptimeHours = (server.uptimeMs / 3_600_000.0).coerceAtLeast(0.0)
        val uptimeScore = (ln(uptimeHours + 1.0) / 8.0).coerceAtMost(1.0)
        val loadFactor = if (server.sessions > 250) 0.85 else 1.0
        val verifiedBonus = if (verifiedTcp) 0.15 else 0.0
        val port443Bonus = if (server.transportProtocol == "TCP" && server.remotePort == 443) 0.05 else 0.0

        return ((latencyScore * 0.48) +
            (speedScore * 0.28) +
            (scoreNorm * 0.14) +
            (uptimeScore * 0.10)) * loadFactor + verifiedBonus + port443Bonus
    }

    private fun measureTcpConnectMs(host: String, port: Int): Int? {
        val socket = Socket()
        return try {
            val start = SystemClock.elapsedRealtime()
            socket.connect(InetSocketAddress(host, port), TCP_PROBE_TIMEOUT_MS)
            val elapsed = (SystemClock.elapsedRealtime() - start).toInt().coerceAtLeast(1)
            elapsed
        } catch (_: Exception) {
            null
        } finally {
            runCatching { socket.close() }
        }
    }
}
