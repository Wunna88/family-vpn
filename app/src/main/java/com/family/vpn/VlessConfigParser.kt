package com.family.vpn

import android.net.Uri
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale

data class VlessServer(
    val id: String,
    val protocol: String,
    val name: String,
    val flagEmoji: String,
    val countryHint: String,
    val host: String,
    val port: Int,
    val credential: String,
    val security: String,
    val sni: String,
    val publicKey: String,
    val shortId: String,
    val spiderX: String,
    val fingerprint: String,
    val flow: String,
    val network: String,
    val path: String,
    val headerHost: String,
    val serviceName: String,
    val alpn: List<String>,
    val allowInsecure: Boolean,
    val encryption: String,
    val rawUri: String,
    val isCustom: Boolean = false,
    val measuredDelayMs: Int? = null,
) {
    val isReality: Boolean
        get() = security.equals("reality", ignoreCase = true) && publicKey.isNotBlank()

    val securityBadge: String
        get() = when {
            isReality -> "REALITY"
            security.equals("tls", ignoreCase = true) -> "TLS"
            else -> protocol.uppercase(Locale.US)
        }

    val displayName: String
        get() = "$flagEmoji $name"

    val formattedPing: String
        get() = measuredDelayMs?.let { "$it ms" } ?: "—"
}

object VlessConfigParser {

    private val FLAG_REGEX = Regex("[\\uD83C][\\uDDE6-\\uDDFF][\\uD83C][\\uDDE6-\\uDDFF]")

    private val COUNTRY_KEYWORDS: List<Triple<String, String, String>> = listOf(
        Triple("singapore", "🇸🇬", "Singapore"),
        Triple("sg", "🇸🇬", "Singapore"),
        Triple("japan", "🇯🇵", "Japan"),
        Triple("tokyo", "🇯🇵", "Japan"),
        Triple("osaka", "🇯🇵", "Japan"),
        Triple("hong kong", "🇭🇰", "Hong Kong"),
        Triple("hongkong", "🇭🇰", "Hong Kong"),
        Triple("taiwan", "🇹🇼", "Taiwan"),
        Triple("korea", "🇰🇷", "South Korea"),
        Triple("seoul", "🇰🇷", "South Korea"),
        Triple("thailand", "🇹🇭", "Thailand"),
        Triple("bangkok", "🇹🇭", "Thailand"),
        Triple("malaysia", "🇲🇾", "Malaysia"),
        Triple("vietnam", "🇻🇳", "Vietnam"),
        Triple("india", "🇮🇳", "India"),
        Triple("germany", "🇩🇪", "Germany"),
        Triple("frankfurt", "🇩🇪", "Germany"),
        Triple("netherlands", "🇳🇱", "Netherlands"),
        Triple("amsterdam", "🇳🇱", "Netherlands"),
        Triple("united states", "🇺🇸", "United States"),
        Triple("usa", "🇺🇸", "United States"),
        Triple("united kingdom", "🇬🇧", "United Kingdom"),
        Triple("london", "🇬🇧", "United Kingdom"),
        Triple("france", "🇫🇷", "France"),
        Triple("paris", "🇫🇷", "France"),
        Triple("finland", "🇫🇮", "Finland"),
        Triple("helsinki", "🇫🇮", "Finland"),
        Triple("sweden", "🇸🇪", "Sweden"),
        Triple("switzerland", "🇨🇭", "Switzerland"),
        Triple("canada", "🇨🇦", "Canada"),
        Triple("australia", "🇦🇺", "Australia"),
        Triple("turkey", "🇹🇷", "Turkey"),
        Triple("poland", "🇵🇱", "Poland"),
        Triple("austria", "🇦🇹", "Austria"),
        Triple("russia", "🇷🇺", "Russia"),
    )

    private val FLAG_TO_COUNTRY: Map<String, String> = mapOf(
        "🇸🇬" to "Singapore",
        "🇯🇵" to "Japan",
        "🇭🇰" to "Hong Kong",
        "🇹🇼" to "Taiwan",
        "🇰🇷" to "South Korea",
        "🇹🇭" to "Thailand",
        "🇲🇾" to "Malaysia",
        "🇻🇳" to "Vietnam",
        "🇮🇳" to "India",
        "🇩🇪" to "Germany",
        "🇳🇱" to "Netherlands",
        "🇺🇸" to "United States",
        "🇬🇧" to "United Kingdom",
        "🇫🇷" to "France",
        "🇫🇮" to "Finland",
        "🇸🇪" to "Sweden",
        "🇨🇭" to "Switzerland",
        "🇨🇦" to "Canada",
        "🇦🇺" to "Australia",
        "🇹🇷" to "Turkey",
        "🇵🇱" to "Poland",
        "🇦🇹" to "Austria",
        "🇪🇸" to "Spain",
        "🇮🇹" to "Italy",
        "🇳🇴" to "Norway",
        "🇮🇪" to "Ireland",
        "🇷🇺" to "Russia",
        "🇱🇻" to "Latvia",
        "🇱🇹" to "Lithuania",
        "🇪🇪" to "Estonia",
        "🇨🇿" to "Czechia",
        "🇷🇴" to "Romania",
        "🇧🇬" to "Bulgaria",
        "🇺🇦" to "Ukraine",
        "🇦🇪" to "UAE",
    )

    fun parseBulkText(
        rawText: String,
        isCustom: Boolean = false,
        realityOnly: Boolean = false,
        maxCount: Int = 300,
    ): List<VlessServer> {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return emptyList()

        val decodedText = if (!trimmed.contains("://")) {
            decodePossibleBase64(trimmed) ?: trimmed
        } else {
            trimmed
        }

        val seenIds = HashSet<String>()
        val results = ArrayList<VlessServer>()

        for (rawLine in decodedText.lineSequence()) {
            val line = rawLine.trim()
            if (!line.startsWith("vless://", ignoreCase = true) &&
                !line.startsWith("trojan://", ignoreCase = true)
            ) {
                continue
            }
            val parsed = parseUri(line, isCustom = isCustom) ?: continue
            if (realityOnly && !parsed.isReality) continue
            if (seenIds.add(parsed.id)) {
                results.add(parsed)
                if (results.size >= maxCount) break
            }
        }
        return results
    }

    fun parseUri(rawUri: String, isCustom: Boolean = false): VlessServer? {
        val trimmed = rawUri.trim()
        val schemeLower = when {
            trimmed.startsWith("vless://", ignoreCase = true) -> "vless"
            trimmed.startsWith("trojan://", ignoreCase = true) -> "trojan"
            else -> return null
        }

        val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return null
        val host = uri.host?.trim().orEmpty()
        val port = uri.port.takeIf { it in 1..65535 } ?: 443
        val credential = uri.userInfo?.trim()?.let { decodeUrlComponent(it) }.orEmpty()
        if (host.isEmpty() || credential.isEmpty()) return null

        val rawFragment = uri.encodedFragment?.let { decodeUrlComponent(it) }.orEmpty().trim()

        fun param(key: String): String =
            runCatching { uri.getQueryParameter(key) }.getOrNull()?.trim().orEmpty()

        val security = param("security").ifBlank {
            if (schemeLower == "trojan") "tls" else "none"
        }.lowercase(Locale.US)

        val pbk = param("pbk")
        val sid = param("sid")
        val spx = param("spx").ifBlank { "/" }
        val sni = param("sni").ifBlank { param("peer") }.ifBlank { host }
        val fp = param("fp").ifBlank { "chrome" }
        val flow = param("flow")
        val networkRaw = param("type").ifBlank { "tcp" }.lowercase(Locale.US)
        val network = when (networkRaw) {
            "raw" -> "tcp"
            "splithttp" -> "xhttp"
            else -> networkRaw
        }
        // Only allow transports cleanly supported by Xray-core out of the box
        if (network !in setOf("tcp", "ws", "grpc", "xhttp", "httpupgrade")) {
            return null
        }

        // Reject broken REALITY links missing public key or SNI
        if (security == "reality" && (pbk.isBlank() || sni.isBlank())) {
            return null
        }

        val encryption = param("encryption").ifBlank { "none" }
        // Keep standard VLESS encryption or ML-KEM-768 supported by Xray v26
        val path = param("path").ifBlank { "/" }
        val headerHost = param("host")
        val serviceName = param("serviceName").ifBlank { param("path").trimStart('/') }
        val alpn = param("alpn")
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val allowInsecure = param("allowInsecure") == "1" ||
            param("allowInsecure").equals("true", ignoreCase = true) ||
            param("insecure") == "1"

        val (flag, country) = extractFlagAndCountry(rawFragment, host)
        val cleanName = buildCleanName(rawFragment, country, host, isCustom)
        val id = "$schemeLower-$host-$port-${credential.take(8)}"

        return VlessServer(
            id = id,
            protocol = schemeLower,
            name = cleanName,
            flagEmoji = flag,
            countryHint = country,
            host = host,
            port = port,
            credential = credential,
            security = security,
            sni = sni,
            publicKey = pbk,
            shortId = sid,
            spiderX = spx,
            fingerprint = fp,
            flow = flow,
            network = network,
            path = path,
            headerHost = headerHost,
            serviceName = serviceName,
            alpn = alpn,
            allowInsecure = allowInsecure,
            encryption = encryption,
            rawUri = trimmed,
            isCustom = isCustom,
        )
    }

    /**
     * Minimal Xray JSON used strictly by Libv2ray.measureOutboundDelay() to verify real
     * end-to-end DPI bypass and measure HTTP 204 round-trip latency without creating a TUN.
     */
    fun buildProbeJson(server: VlessServer): String {
        val root = JSONObject()
        root.put("log", JSONObject().put("loglevel", "none"))
        root.put(
            "outbounds",
            JSONArray()
                .put(buildProxyOutbound(server))
                .put(JSONObject().put("tag", "direct").put("protocol", "freedom"))
        )
        return root.toString()
    }

    /**
     * Full Android TUN Xray-core JSON config for FamilyXrayVpnService.startLoop(json, tunFd).
     * Routes all internet traffic and DNS queries encrypted through the VLESS/Trojan outbound.
     */
    fun buildTunnelJson(server: VlessServer): String {
        val root = JSONObject()

        root.put(
            "log",
            JSONObject().put("loglevel", "warning")
        )

        // Built-in Android TUN inbound (reads fd passed via xray.tun.fd)
        val tunInbound = JSONObject()
            .put("tag", "tun-in")
            .put("protocol", "tun")
            .put(
                "settings",
                JSONObject()
                    .put("name", "xray0")
                    .put("mtu", 1500)
                    .put("userLevel", 8)
            )
            .put(
                "sniffing",
                JSONObject()
                    .put("enabled", true)
                    .put("destOverride", JSONArray().put("http").put("tls").put("quic"))
                    .put("routeOnly", false)
            )
        root.put("inbounds", JSONArray().put(tunInbound))

        // Encrypted DNS routed through proxy (bypasses Myanmar ISP DNS hijacking)
        val dnsObj = JSONObject()
            .put("queryStrategy", "UseIPv4")
            .put(
                "servers",
                JSONArray()
                    .put("https://1.1.1.1/dns-query")
                    .put("https://8.8.8.8/dns-query")
                    .put("1.1.1.1")
                    .put("8.8.8.8")
            )
        root.put("dns", dnsObj)

        // Outbounds: primary proxy first, plus direct/block/dns-out
        val outbounds = JSONArray()
            .put(buildProxyOutbound(server))
            .put(
                JSONObject()
                    .put("tag", "direct")
                    .put("protocol", "freedom")
                    .put("settings", JSONObject().put("domainStrategy", "UseIPv4"))
            )
            .put(
                JSONObject()
                    .put("tag", "block")
                    .put("protocol", "blackhole")
            )
            .put(
                JSONObject()
                    .put("tag", "dns-out")
                    .put("protocol", "dns")
            )
        root.put("outbounds", outbounds)

        // Routing: capture TUN DNS port 53 -> dns-out, keep local LAN IPs direct, send everything else via proxy
        val rules = JSONArray()
            .put(
                JSONObject()
                    .put("type", "field")
                    .put("inboundTag", JSONArray().put("tun-in"))
                    .put("port", 53)
                    .put("outboundTag", "dns-out")
            )
            .put(
                JSONObject()
                    .put("type", "field")
                    .put(
                        "ip",
                        JSONArray()
                            .put("10.0.0.0/8")
                            .put("127.0.0.0/8")
                            .put("169.254.0.0/16")
                            .put("172.16.0.0/12")
                            .put("192.168.0.0/16")
                            .put("224.0.0.0/4")
                            .put("255.255.255.255/32")
                    )
                    .put("outboundTag", "direct")
            )
            .put(
                JSONObject()
                    .put("type", "field")
                    .put("network", "tcp,udp")
                    .put("outboundTag", "proxy")
            )

        root.put(
            "routing",
            JSONObject()
                .put("domainStrategy", "AsIs")
                .put("rules", rules)
        )

        return root.toString()
    }

    private fun buildProxyOutbound(server: VlessServer): JSONObject {
        val outbound = JSONObject()
            .put("tag", "proxy")
            .put("protocol", server.protocol)

        if (server.protocol == "vless") {
            val userObj = JSONObject()
                .put("id", server.credential)
                .put("encryption", server.encryption.ifBlank { "none" })
            if (server.flow.isNotBlank() && server.network == "tcp") {
                userObj.put("flow", server.flow)
            }
            val vnextItem = JSONObject()
                .put("address", server.host)
                .put("port", server.port)
                .put("users", JSONArray().put(userObj))
            outbound.put("settings", JSONObject().put("vnext", JSONArray().put(vnextItem)))
        } else {
            val serverItem = JSONObject()
                .put("address", server.host)
                .put("port", server.port)
                .put("password", server.credential)
            outbound.put("settings", JSONObject().put("servers", JSONArray().put(serverItem)))
        }

        val streamSettings = JSONObject()
            .put("network", server.network)
            .put("security", server.security)

        when (server.security) {
            "reality" -> {
                val reality = JSONObject()
                    .put("show", false)
                    .put("fingerprint", server.fingerprint.ifBlank { "chrome" })
                    .put("serverName", server.sni)
                    .put("publicKey", server.publicKey)
                    .put("shortId", server.shortId)
                    .put("spiderX", server.spiderX.ifBlank { "/" })
                streamSettings.put("realitySettings", reality)
            }
            "tls" -> {
                val tls = JSONObject()
                    .put("serverName", server.sni)
                    .put("fingerprint", server.fingerprint.ifBlank { "chrome" })
                    .put("allowInsecure", server.allowInsecure)
                if (server.alpn.isNotEmpty()) {
                    val alpnArr = JSONArray()
                    server.alpn.forEach { alpnArr.put(it) }
                    tls.put("alpn", alpnArr)
                }
                streamSettings.put("tlsSettings", tls)
            }
        }

        when (server.network) {
            "ws" -> {
                val ws = JSONObject().put("path", server.path.ifBlank { "/" })
                if (server.headerHost.isNotBlank()) {
                    ws.put("headers", JSONObject().put("Host", server.headerHost))
                }
                streamSettings.put("wsSettings", ws)
            }
            "grpc" -> {
                val grpc = JSONObject()
                    .put("serviceName", server.serviceName)
                    .put("multiMode", false)
                streamSettings.put("grpcSettings", grpc)
            }
            "xhttp" -> {
                val xhttp = JSONObject().put("path", server.path.ifBlank { "/" })
                if (server.headerHost.isNotBlank()) {
                    xhttp.put("host", server.headerHost)
                }
                streamSettings.put("xhttpSettings", xhttp)
            }
            "httpupgrade" -> {
                val hu = JSONObject().put("path", server.path.ifBlank { "/" })
                if (server.headerHost.isNotBlank()) {
                    hu.put("host", server.headerHost)
                }
                streamSettings.put("httpupgradeSettings", hu)
            }
        }

        outbound.put("streamSettings", streamSettings)
        return outbound
    }

    private fun extractFlagAndCountry(remark: String, host: String): Pair<String, String> {
        val flagMatch = FLAG_REGEX.find(remark)?.value
        if (flagMatch != null) {
            val country = FLAG_TO_COUNTRY[flagMatch] ?: "Stealth Relay"
            return flagMatch to country
        }
        val combined = "$remark $host".lowercase(Locale.US)
        for ((kw, flag, country) in COUNTRY_KEYWORDS) {
            if (combined.contains(kw)) {
                return flag to country
            }
        }
        return "🌐" to "Stealth Relay"
    }

    private fun buildCleanName(
        rawFragment: String,
        country: String,
        host: String,
        isCustom: Boolean,
    ): String {
        val stripped = rawFragment
            .replace(FLAG_REGEX, "")
            .replace(Regex("@[A-Za-z0-9_]+"), "")
            .replace(Regex("[|\\[\\]()•]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return when {
            isCustom && stripped.isNotEmpty() -> stripped.take(32)
            country != "Stealth Relay" -> "$country (${host.take(18)})"
            stripped.length in 3..28 && stripped.all { it.code in 32..126 } -> stripped
            else -> "Stealth (${host.take(18)})"
        }
    }

    private fun decodeUrlComponent(value: String): String {
        return runCatching {
            URLDecoder.decode(value.replace("+", "%2B"), StandardCharsets.UTF_8.name())
        }.getOrDefault(value)
    }

    private fun decodePossibleBase64(input: String): String? {
        val cleaned = input.replace("\\s".toRegex(), "")
        if (cleaned.length < 16) return null
        return runCatching {
            val bytes = Base64.decode(cleaned, Base64.DEFAULT or Base64.URL_SAFE)
            val text = String(bytes, StandardCharsets.UTF_8)
            if (text.contains("://")) text else null
        }.getOrNull()
    }
}
