package io.github.genzju.tronalarm.data.protocol

import java.math.BigInteger
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 纯 JVM 核心协议与算法工具集：
 * 1. 浙大统一身份认证 (zjuam.zju.edu.cn) security.js + login.js 1:1 精确等价 RSA 加密
 * 2. 学在浙大（TronAlarm）二维码签到多格式 URL / JSON / Token 解析器
 * 3. 学在浙大数字点名 4 位口令标准化 (padStart(4, '0'))
 * 4. 地球球面 Haversine 距离计算与实时中继 URL 安全校验
 */
object CoreProtocols {

    private const val EARTH_RADIUS_METERS = 6372999.26
    private val FOUR_DIGIT_CODE_REGEX = Regex("""^\d{4}$""")
    private val QR_JSON_DATA_REGEX = Regex(""""(?:data|token|code)"\s*:\s*"([^"]+)"""")
    private val QR_JSON_ID_REGEX = Regex(""""(?:rollcall_id|rollcallId|id)"\s*:\s*"?(\d+)"?""")
    private val QR_PATH_ID_REGEX = Regex("""/rollcalls?/(\d+)""", RegexOption.IGNORE_CASE)
    private val CLIPBOARD_HTTP_URL_REGEX = Regex("""https?://[^\s"'<>「」『』【】（）()，,。；！!？]+""", RegexOption.IGNORE_CASE)

    /**
     * 浙大通行证 (zjuam.zju.edu.cn/cas/js/login/login.js + security.js) 1:1 等价实现
     */
    fun encryptZjuCasPassword(password: String, modulusHex: String, exponentHex: String): String {
        require(modulusHex.isNotBlank() && exponentHex.isNotBlank()) {
            "ZJU CAS 公钥参数 modulus / exponent 不能为空"
        }
        val cleanModulus = modulusHex.trim()
        val cleanExponent = exponentHex.trim()
        val modulus = BigInteger(cleanModulus, 16)
        val exponent = BigInteger(cleanExponent, 16)

        val modBitLen = modulus.bitLength()
        val numModDigits = ((modBitLen + 15) / 16).coerceAtLeast(2)
        val biHighIndexM = numModDigits - 1
        val chunkSize = (2 * biHighIndexM).coerceAtLeast(2)

        val reversed = password.reversed()
        val charCodes = IntArray(
            ((reversed.length + chunkSize - 1) / chunkSize).coerceAtLeast(1) * chunkSize
        )
        for (i in reversed.indices) {
            charCodes[i] = reversed[i].code and 0xFF
        }

        val blocksHex = mutableListOf<String>()
        var offset = 0
        while (offset < charCodes.size) {
            val littleEndianBytes = ByteArray(chunkSize)
            for (b in 0 until chunkSize) {
                littleEndianBytes[b] = charCodes[offset + b].toByte()
            }
            val bigEndianBytes = littleEndianBytes.reversedArray()
            val blockInt = BigInteger(1, bigEndianBytes)
            val cryptInt = blockInt.modPow(exponent, modulus)

            blocksHex.add(biToHex16BitAligned(cryptInt))
            offset += chunkSize
        }

        return blocksHex.joinToString(" ")
    }

    private fun biToHex16BitAligned(x: BigInteger): String {
        if (x == BigInteger.ZERO) return "0000"
        val rawHex = x.toString(16).lowercase()
        val rem = rawHex.length % 4
        return if (rem == 0) rawHex else rawHex.padStart(rawHex.length + (4 - rem), '0')
    }

    /**
     * 参考 5dbwat4/ZJU-live-better：将数字码统一补零至 4 位（防止 0372 被 JSON 整型截断为 372）
     */
    fun normalizeNumberCode(raw: String?): String? {
        if (raw.isNullOrBlank() || raw.equals("null", ignoreCase = true)) return null
        val padded = raw.trim().padStart(4, '0')
        return if (FOUR_DIGIT_CODE_REGEX.matches(padded)) padded else null
    }

    fun haversineDistanceMeters(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double,
        radius: Double = EARTH_RADIUS_METERS
    ): Double {
        val deg = Math.PI / 180.0
        val phi1 = lat1 * deg
        val phi2 = lat2 * deg
        val dPhi = (lat2 - lat1) * deg
        val dLambda = (lon2 - lon1) * deg

        val sinDPhi2 = sin(dPhi / 2.0)
        val sinDLambda2 = sin(dLambda / 2.0)
        val h = (sinDPhi2 * sinDPhi2 + cos(phi1) * cos(phi2) * sinDLambda2 * sinDLambda2)
            .coerceIn(0.0, 1.0)
        return 2.0 * radius * asin(sqrt(h))
    }

    /**
     * 解析后的二维码签到载荷
     */
    data class ParsedQrPayload(
        val dataToken: String,
        val rollcallId: Long? = null,
        val rawInput: String
    )

    /**
     * 学在浙大（TronAlarm）二维码签到字符串智能解析器
     */
    fun parseTronAlarmQr(raw: String): ParsedQrPayload {
        val trimmed = raw.trim()
        require(trimmed.isNotEmpty()) { "二维码内容为空" }

        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            val dataMatch = QR_JSON_DATA_REGEX.find(trimmed)
            val idMatch = QR_JSON_ID_REGEX.find(trimmed)
            if (dataMatch != null) {
                return ParsedQrPayload(
                    dataToken = dataMatch.groupValues[1],
                    rollcallId = idMatch?.groupValues?.get(1)?.toLongOrNull(),
                    rawInput = trimmed
                )
            }
        }

        val looksLikeUrl = trimmed.contains("://") ||
            trimmed.contains("?data=") ||
            trimmed.contains("&data=") ||
            trimmed.contains("rollcall")

        if (looksLikeUrl) {
            val pathIdMatch = QR_PATH_ID_REGEX.find(trimmed)
            var extractedId: Long? = pathIdMatch?.groupValues?.get(1)?.toLongOrNull()

            val querySegments = mutableListOf<String>()
            val qIdx = trimmed.indexOf('?')
            if (qIdx >= 0 && qIdx + 1 < trimmed.length) {
                val afterQ = trimmed.substring(qIdx + 1)
                val hIdx = afterQ.indexOf('#')
                if (hIdx >= 0) {
                    querySegments.add(afterQ.substring(0, hIdx))
                    val afterH = afterQ.substring(hIdx + 1)
                    val innerQ = afterH.indexOf('?')
                    if (innerQ >= 0 && innerQ + 1 < afterH.length) {
                        querySegments.add(afterH.substring(innerQ + 1))
                    }
                } else {
                    querySegments.add(afterQ)
                }
            }

            val params = mutableMapOf<String, String>()
            for (seg in querySegments) {
                for (pair in seg.split('&')) {
                    if (pair.isBlank()) continue
                    val eq = pair.indexOf('=')
                    if (eq > 0) {
                        val k = urlDecodeSafe(pair.substring(0, eq)).trim()
                        val v = urlDecodeSafe(pair.substring(eq + 1)).trim()
                        if (k.isNotEmpty() && v.isNotEmpty()) {
                            params[k] = v
                        }
                    }
                }
            }

            if (extractedId == null) {
                val idStr = params["rollcall_id"]
                    ?: params["rollcallId"]
                    ?: params["rollcall"]
                    ?: params["id"]
                extractedId = idStr?.toLongOrNull()
            }

            val token = params["data"]
                ?: params["token"]
                ?: params["code"]
                ?: params["qr"]
                ?: params["sign"]

            if (!token.isNullOrBlank()) {
                return ParsedQrPayload(
                    dataToken = token,
                    rollcallId = extractedId,
                    rawInput = trimmed
                )
            }
        }

        return ParsedQrPayload(
            dataToken = trimmed,
            rollcallId = null,
            rawInput = trimmed
        )
    }

    enum class RelayQrKind {
        SELF_RELAY_URL,
        TRONALARM_QR,
        EXTERNAL_QR
    }

    const val TRUSTED_RELAY_HOST = "qr.star-home.top"
    const val DEFAULT_RELAY_URL = "https://qr.star-home.top/"

    /**
     * 规范化用户自定义的二维码实时中继地址（仅允许 HTTPS 协议并禁止指向浙大官方域/本地回环）：
     * - 空字符串表示恢复默认地址（返回 ""）；
     * - 允许省略 scheme（自动补全 https://），自动小写化协议与域名并去除 query/fragment；
     * - 非法地址、非 HTTPS 协议、本地回环或指向 zju.edu.cn 时返回 null。
     */
    fun normalizeCustomRelayUrl(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return ""
        if (trimmed.any { it.isWhitespace() }) return null

        val withoutScheme = when {
            trimmed.startsWith("https://", ignoreCase = true) -> trimmed.substring("https://".length)
            trimmed.contains("://") -> return null
            else -> trimmed
        }

        val cutIdx = withoutScheme.indexOfAny(charArrayOf('?', '#'))
        val cleanWithoutQuery = if (cutIdx >= 0) withoutScheme.substring(0, cutIdx) else withoutScheme
        val slashIdx = cleanWithoutQuery.indexOf('/')
        val authority = if (slashIdx >= 0) cleanWithoutQuery.substring(0, slashIdx) else cleanWithoutQuery
        val rawPath = if (slashIdx >= 0) cleanWithoutQuery.substring(slashIdx) else ""
        if (authority.isEmpty() || authority.contains('@')) return null

        val colonIdx = authority.indexOf(':')
        val host: String
        val portSuffix: String
        if (colonIdx >= 0) {
            if (authority.indexOf(':', colonIdx + 1) >= 0) return null
            host = authority.substring(0, colonIdx).lowercase()
            val portStr = authority.substring(colonIdx + 1)
            val port = portStr.toIntOrNull() ?: return null
            if (port !in 1..65535) return null
            portSuffix = if (port == 443) "" else ":$port"
        } else {
            host = authority.lowercase()
            portSuffix = ""
        }

        if (host.isEmpty() || !host.contains('.') || host.startsWith('.') || host.endsWith('.') || host.contains("..")) {
            return null
        }
        if (!host.all { it in 'a'..'z' || it in '0'..'9' || it == '.' || it == '-' }) {
            return null
        }
        if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local")) {
            return null
        }
        if (host.startsWith("127.") || host == "0.0.0.0") {
            return null
        }
        if (host == "zju.edu.cn" || host.endsWith(".zju.edu.cn")) {
            return null
        }

        val normalizedPath = if (rawPath.isEmpty()) "/" else rawPath
        return "https://$host$portSuffix$normalizedPath"
    }

    /**
     * 从中继 URL 提取小写主域名，无法解析时回退默认中继主域名。
     */
    fun extractRelayHost(url: String?): String {
        val host = extractUrlHostLower(url.orEmpty())
        return host.ifBlank { TRUSTED_RELAY_HOST }
    }

    /**
     * 校验链接是否属于受信任的实时中继主域名（严格匹配 host == trustedHost，
     * 防止攻击者通过 https://zju.edu.cn/watch/xxx 或伪造子域名构造钓鱼链接）。
     */
    fun isTrustedRelayUrl(url: String?, trustedHost: String = TRUSTED_RELAY_HOST): Boolean {
        if (url.isNullOrBlank()) return false
        val trimmed = url.trim()
        if (!trimmed.startsWith("http://", ignoreCase = true) &&
            !trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return false
        }
        val host = extractUrlHostLower(trimmed)
        return isTrustedRelayHost(host, trustedHost)
    }

    /**
     * 校验主机名是否严格等于受信任的实时中继主域名（用于 WebView 摄像头权限等来源白名单校验）。
     */
    fun isTrustedRelayHost(host: String?, trustedHost: String = TRUSTED_RELAY_HOST): Boolean {
        val expected = trustedHost.trim().lowercase().ifBlank { TRUSTED_RELAY_HOST }
        return host?.trim()?.lowercase() == expected
    }

    /**
     * 对实时中继网页中截取到的二维码内容进行归类：
     * - SELF_RELAY_URL：中继站自身的房间分享码（自动忽略，避免误提交签到）
     * - TRONALARM_QR：学在浙大动态二维码（URL 含 rollcall/courses.zju/data 参数、JSON 或纯 Token）
     * - EXTERNAL_QR：钉钉 / 微信 / 其他平台二维码（在小窗中展示并支持复制或跳转）
     */
    fun classifyRelayQrPayload(
        raw: String,
        currentPageHost: String? = null,
        trustedHost: String = TRUSTED_RELAY_HOST
    ): RelayQrKind {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return RelayQrKind.EXTERNAL_QR
        val lower = trimmed.lowercase()

        val expectedHost = trustedHost.trim().lowercase().ifBlank { TRUSTED_RELAY_HOST }
        val qrHost = extractUrlHostLower(trimmed)
        if (qrHost == expectedHost || qrHost.endsWith(".$expectedHost")) {
            return RelayQrKind.SELF_RELAY_URL
        }
        val cleanPageHost = currentPageHost?.trim()?.lowercase().orEmpty()
        if (cleanPageHost.isNotEmpty() &&
            !cleanPageHost.contains("courses.zju.edu.cn")
        ) {
            if (qrHost.isNotEmpty() && qrHost == cleanPageHost) {
                return RelayQrKind.SELF_RELAY_URL
            }
        }
        if (trimmed.startsWith("{") && trimmed.endsWith("}") &&
            (QR_JSON_DATA_REGEX.containsMatchIn(trimmed) || QR_JSON_ID_REGEX.containsMatchIn(trimmed))
        ) {
            return RelayQrKind.TRONALARM_QR
        }
        if (lower.contains("courses.zju.edu.cn") ||
            lower.contains("rollcall") ||
            lower.contains("?data=") ||
            lower.contains("&data=") ||
            lower.contains("rollcall_id=")
        ) {
            return RelayQrKind.TRONALARM_QR
        }
        if (lower.startsWith("http://") || lower.startsWith("https://") || lower.contains("://")) {
            return RelayQrKind.EXTERNAL_QR
        }
        // 纯无协议动态口令串（不含空白、长度合理）按学在浙大令牌尝试解析
        return if (!trimmed.any { it.isWhitespace() } && trimmed.length in 8..512) {
            RelayQrKind.TRONALARM_QR
        } else {
            RelayQrKind.EXTERNAL_QR
        }
    }

    /**
     * 从任意剪切板分享文本（如微信/QQ 群消息）中提取首个合法的 HTTP/HTTPS 链接。
     */
    fun extractHttpUrlFromText(rawText: String?): String? {
        if (rawText.isNullOrBlank()) return null
        val match = CLIPBOARD_HTTP_URL_REGEX.find(rawText) ?: return null
        val cleaned = match.value.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}', '\'', '"', '>', '。', '，', '；', '！', '？', '）', '】', '」')
        val host = extractUrlHostLower(cleaned)
        if (host.isEmpty() || (!host.contains('.') && host != "localhost" && !host.all { it.isDigit() || it == '.' })) {
            return null
        }
        return cleaned
    }

    /**
     * 严格识别剪切板中待快速进入的「实时中继观看房间链接」：
     * - 仅放行主域名严格等于当前配置中继主域名的链接，杜绝任意第三方/伪造域名被误识别；
     * - 必须包含非根路径/查询参数/哈希（如 /watch/xxxx），排除默认裸首页与当前已打开的相同房间链接。
     */
    fun extractRelayWatchUrlFromClipboard(
        rawClipboardText: String?,
        currentUrl: String = "",
        trustedHost: String = TRUSTED_RELAY_HOST
    ): String? {
        if (rawClipboardText.isNullOrBlank()) return null
        for (match in CLIPBOARD_HTTP_URL_REGEX.findAll(rawClipboardText)) {
            val cleaned = match.value.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}', '\'', '"', '>', '。', '，', '；', '！', '？', '）', '】', '」')
            if (!isTrustedRelayUrl(cleaned, trustedHost)) continue
            if (!hasNonRootPathQueryOrHash(cleaned)) continue
            if (normalizeUrlForCompare(cleaned) == normalizeUrlForCompare(currentUrl)) continue
            return cleaned
        }
        return null
    }

    private fun extractUrlHostLower(url: String): String {
        val schemeIdx = url.indexOf("://")
        if (schemeIdx < 0) return ""
        val afterScheme = url.substring(schemeIdx + 3)
        val endIdx = afterScheme.indexOfAny(charArrayOf('/', '?', '#', ':'))
        val host = if (endIdx >= 0) afterScheme.substring(0, endIdx) else afterScheme
        return host.trim().lowercase()
    }

    private fun hasNonRootPathQueryOrHash(url: String): Boolean {
        val schemeIdx = url.indexOf("://")
        if (schemeIdx < 0) return false
        val afterScheme = url.substring(schemeIdx + 3)
        val slashIdx = afterScheme.indexOfAny(charArrayOf('/', '?', '#'))
        if (slashIdx < 0) return false
        val tail = afterScheme.substring(slashIdx).trim()
        return tail.isNotEmpty() && tail != "/"
    }

    private fun normalizeUrlForCompare(url: String): String {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return ""
        return if (trimmed.endsWith("/") && !trimmed.contains('?') && !trimmed.contains('#')) {
            trimmed.trimEnd('/')
        } else {
            trimmed
        }
    }

    private fun urlDecodeSafe(value: String): String {
        return try {
            val protectedPlus = value.replace("+", "%2B")
            URLDecoder.decode(protectedPlus, StandardCharsets.UTF_8.name())
        } catch (_: Exception) {
            value
        }
    }
}
