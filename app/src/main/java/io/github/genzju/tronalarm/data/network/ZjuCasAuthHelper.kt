package io.github.genzju.tronalarm.data.network

import io.github.genzju.tronalarm.data.protocol.CoreProtocols
import com.google.gson.JsonParser
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

internal fun ZjuTronAlarmClient.classifyCasFailureMessage(msg: String): ZjuTronAlarmClient.CasHandshakeOutcome {
    val clean = msg.trim().ifBlank { "通行证登录失败" }
    val isDefinitive = clean.contains("密码错误") ||
        clean.contains("用户名或密码") ||
        clean.contains("验证码") ||
        clean.contains("通行证认证失败") ||
        clean.contains("账号已锁定") ||
        clean.contains("账号不存在")
    return if (isDefinitive) {
        ZjuTronAlarmClient.CasHandshakeOutcome.DefinitiveAuthError(clean)
    } else {
        ZjuTronAlarmClient.CasHandshakeOutcome.OtherAuthError(clean)
    }
}

/**
 * 统一的浙大 CAS 三阶段隔离握手（courses -> zjuam -> form auth -> callback landing），
 * 区分网络断连 (NetworkError) 与服务端明确鉴权拒登 (DefinitiveAuthError) 以支撑熔断保护。
 */
internal fun ZjuTronAlarmClient.executeCasSsoHandshake(
    handle: ZjuTronAlarmClient.AccountSessionHandle,
    cleanId: String,
    password: String
): ZjuTronAlarmClient.CasHandshakeOutcome {
    return try {
        var currentUrl: HttpUrl = "${baseUrl()}/user/index".toHttpUrlOrNull()
            ?: return ZjuTronAlarmClient.CasHandshakeOutcome.OtherAuthError("无效的学在浙大地址")

        // 阶段 1：从 courses 逐跳重定向至 zjuam.zju.edu.cn
        var hop = 0
        var alreadyAuthedOnCourses = false
        while (currentUrl.host != "zjuam.zju.edu.cn" && hop < 12) {
            hop++
            val req = Request.Builder()
                .url(currentUrl)
                .header("User-Agent", ZjuTronAlarmClient.USER_AGENT_DESKTOP)
                .get()
                .build()
            handle.manualClient.newCall(req).execute().use { resp ->
                if (resp.code in 300..399) {
                    val loc = resp.header("Location")
                        ?: return ZjuTronAlarmClient.CasHandshakeOutcome.OtherAuthError("统一认证跳转缺少 Location 头 (HTTP ${resp.code})")
                    currentUrl = currentUrl.resolve(loc)
                        ?: return ZjuTronAlarmClient.CasHandshakeOutcome.OtherAuthError("无法解析认证跳转地址: $loc")
                } else if (resp.code == 429 || resp.code in 500..599) {
                    return ZjuTronAlarmClient.CasHandshakeOutcome.NetworkError("服务暂时不可用 (HTTP ${resp.code} @ ${currentUrl.host})")
                } else {
                    val body = resp.body?.string().orEmpty()
                    val metaRefresh = extractMetaRefreshUrl(currentUrl, body)
                    if (metaRefresh != null) {
                        currentUrl = metaRefresh
                    } else if (currentUrl.host == "courses.zju.edu.cn" && resp.isSuccessful) {
                        alreadyAuthedOnCourses = true
                        hop = 99
                    } else {
                        return ZjuTronAlarmClient.CasHandshakeOutcome.OtherAuthError("统一身份认证入口响应异常 (HTTP ${resp.code} @ ${currentUrl.host})")
                    }
                }
            }
        }

        if (!alreadyAuthedOnCourses) {
            if (currentUrl.host != "zjuam.zju.edu.cn") {
                return ZjuTronAlarmClient.CasHandshakeOutcome.OtherAuthError("未能跳转至浙大统一身份认证页面")
            }
            val casResult = performZjuamFormAuthWithClient(handle.manualClient, currentUrl, cleanId, password)
            if (casResult.isFailure) {
                val errMsg = casResult.exceptionOrNull()?.message ?: "通行证登录失败"
                return classifyCasFailureMessage(errMsg)
            }
            currentUrl = casResult.getOrThrow()

            // 阶段 3：逐跳跟随 3xx Location 及 200 HTML meta refresh
            var finalizeHop = 0
            while (finalizeHop < 15) {
                finalizeHop++
                val req = Request.Builder()
                    .url(currentUrl)
                    .header("User-Agent", ZjuTronAlarmClient.USER_AGENT_DESKTOP)
                    .get()
                    .build()
                var shouldBreak = false
                handle.manualClient.newCall(req).execute().use { resp ->
                    if (resp.code in 300..399) {
                        val loc = resp.header("Location")
                        if (loc.isNullOrBlank()) {
                            shouldBreak = true
                        } else {
                            currentUrl = currentUrl.resolve(loc) ?: run {
                                shouldBreak = true
                                currentUrl
                            }
                        }
                    } else {
                        val html = resp.body?.string().orEmpty()
                        val metaUrl = extractMetaRefreshUrl(currentUrl, html)
                        if (resp.code == 200 && metaUrl != null) {
                            currentUrl = metaUrl
                        } else {
                            shouldBreak = true
                        }
                    }
                }
                if (shouldBreak) break
            }
        }
        ZjuTronAlarmClient.CasHandshakeOutcome.Success
    } catch (io: IOException) {
        ZjuTronAlarmClient.CasHandshakeOutcome.NetworkError(io.message ?: "网络连接失败")
    } catch (e: Exception) {
        ZjuTronAlarmClient.CasHandshakeOutcome.OtherAuthError(e.message ?: "认证异常")
    }
}

/**
 * 执行 zjuam.zju.edu.cn CAS 表单认证，成功后在 cookieJar 中写入全局 iPlanetDirectoryPro 并返回回调 URL
 */
internal fun ZjuTronAlarmClient.performZjuamFormAuthWithClient(
    redirectClient: OkHttpClient,
    casLoginUrl: HttpUrl,
    cleanId: String,
    password: String
): Result<HttpUrl> {
    var redirectedTicketUrl: HttpUrl? = null
    val execution = redirectClient.newCall(
        Request.Builder()
            .url(casLoginUrl)
            .header("User-Agent", ZjuTronAlarmClient.USER_AGENT_DESKTOP)
            .get()
            .build()
    ).execute().use { resp ->
        if (resp.code == 429 || resp.code in 500..599) {
            throw IOException("浙大统一身份认证页面暂时不可用 (HTTP ${resp.code})")
        }
        if (resp.code in 300..399) {
            val loc = resp.header("Location")
            if (!loc.isNullOrBlank()) {
                redirectedTicketUrl = casLoginUrl.resolve(loc)
                return@use ALREADY_HAS_TICKET_SENTINEL
            }
        }
        val html = resp.body?.string().orEmpty()
        val execMatch = EXEC_INPUT_REGEX_1.find(html)
            ?: EXEC_INPUT_REGEX_2.find(html)
        execMatch?.groupValues?.get(1)
    } ?: return Result.failure(
        IllegalStateException("未能从浙大通行证页面提取 execution 参数")
    )

    if (execution == ALREADY_HAS_TICKET_SENTINEL && redirectedTicketUrl != null) {
        return Result.success(redirectedTicketUrl!!)
    }

    val needsCaptcha = runCatching {
        redirectClient.newCall(
            Request.Builder()
                .url(ZjuTronAlarmClient.ZJU_CAS_KAPTCHA_STATUS_URL)
                .header("User-Agent", ZjuTronAlarmClient.USER_AGENT_DESKTOP)
                .header("Referer", casLoginUrl.toString())
                .get()
                .build()
        ).execute().use { r ->
            r.body?.string()?.trim()?.equals("true", ignoreCase = true) == true
        }
    }.getOrDefault(false)

    if (needsCaptcha) {
        return Result.failure(
            IllegalStateException("当前登录触发了图形验证码，请点击右侧「网页登录」完成验证")
        )
    }

    val (modulus, exponent) = redirectClient.newCall(
        Request.Builder()
            .url(ZjuTronAlarmClient.ZJU_CAS_PUBKEY_URL)
            .header("User-Agent", ZjuTronAlarmClient.USER_AGENT_DESKTOP)
            .header("Referer", casLoginUrl.toString())
            .get()
            .build()
    ).execute().use { resp ->
        if (resp.code == 429 || resp.code in 500..599) {
            throw IOException("获取浙大通行证公钥服务暂时不可用 (HTTP ${resp.code})")
        }
        val body = resp.body?.string().orEmpty()
        val json = JsonParser.parseString(body).asJsonObject
        val mod = json.get("modulus")?.asString.orEmpty()
        val exp = json.get("exponent")?.asString.orEmpty()
        if (mod.isBlank() || exp.isBlank()) {
            return Result.failure(
                IllegalStateException("获取浙大通行证加密公钥失败 (HTTP ${resp.code})")
            )
        }
        mod to exp
    }

    val encryptedPwd = CoreProtocols.encryptZjuCasPassword(password, modulus, exponent)
    val formBody = FormBody.Builder()
        .add("username", cleanId)
        .add("password", encryptedPwd)
        .add("execution", execution)
        .add("_eventId", "submit")
        .add("authcode", "")
        .build()

    val callbackLocation = redirectClient.newCall(
        Request.Builder()
            .url(casLoginUrl)
            .header("User-Agent", ZjuTronAlarmClient.USER_AGENT_DESKTOP)
            .header("Referer", casLoginUrl.toString())
            .header("Origin", "https://zjuam.zju.edu.cn")
            .post(formBody)
            .build()
    ).execute().use { resp ->
        if (resp.code in 300..399) {
            resp.header("Location")
        } else if (resp.code == 429 || resp.code in 500..599) {
            throw IOException("浙大通行证服务暂时繁忙 (HTTP ${resp.code})")
        } else {
            val html = resp.body?.string().orEmpty()
            val errMsg = extractCasErrorMsg(html)
            val readable = when {
                errMsg.isNotBlank() -> "通行证认证失败：$errMsg"
                html.contains("用户名或密码错误") || html.contains("密码错误") ->
                    "浙大通行证学号或密码错误，请核对后重试"
                html.contains("验证码") ->
                    "需要输入验证码，请点击右侧「网页登录」完成验证"
                else ->
                    "通行证登录未通过 (HTTP ${resp.code})，请核对账号密码或使用「网页登录」"
            }
            return Result.failure(IllegalStateException(readable))
        }
    } ?: return Result.failure(
        IllegalStateException("通行证登录响应缺少回调地址")
    )

    val resolved = casLoginUrl.resolve(callbackLocation)
        ?: return Result.failure(IllegalStateException("无法解析回调地址: $callbackLocation"))
    return Result.success(resolved)
}

/**
 * 解析 HTML 中的 <meta http-equiv="refresh" content="0;URL=..."> 跳转
 */
internal fun ZjuTronAlarmClient.extractMetaRefreshUrl(baseUrl: HttpUrl, html: String): HttpUrl? {
    if (!html.contains("http-equiv", ignoreCase = true) ||
        !html.contains("refresh", ignoreCase = true)
    ) {
        return null
    }
    val match = META_REFRESH_REGEX_1.find(html) ?: META_REFRESH_REGEX_2.find(html)
    val rawTarget = match?.groupValues?.get(1)?.replace("&amp;", "&")?.trim()
        ?: return null
    return baseUrl.resolve(rawTarget)
}

internal fun ZjuTronAlarmClient.extractCasErrorMsg(html: String): String {
    val spanMsg = CAS_SPAN_MSG_REGEX
        .find(html)?.groupValues?.get(1)?.trim().orEmpty()
    if (spanMsg.isNotBlank()) return spanMsg

    val pMsg = CAS_ERR_P_REGEX
        .find(html)?.groupValues?.get(1)
        ?.replace(HTML_TAG_REGEX, "")
        ?.replace("&nbsp;", " ")
        ?.trim()
        .orEmpty()
    return pMsg
}
private const val ALREADY_HAS_TICKET_SENTINEL = "__ALREADY_HAS_TICKET__"
private val EXEC_INPUT_REGEX_1 = Regex("""name=["']execution["']\s+value=["']([^"']+)["']""")
private val EXEC_INPUT_REGEX_2 = Regex("""value=["']([^"']+)["']\s+name=["']execution["']""")
private val META_REFRESH_REGEX_1 = Regex(
    """meta\s+http-equiv=["']refresh["']\s+content=["'][^"']*?URL=([^"'>\s]+)["']""",
    RegexOption.IGNORE_CASE
)
private val META_REFRESH_REGEX_2 = Regex(
    """content=["'][^"']*?URL=([^"'>\s]+)["']\s+http-equiv=["']refresh["']""",
    RegexOption.IGNORE_CASE
)
private val CAS_SPAN_MSG_REGEX = Regex("""<span[^>]*id=["']msg["'][^>]*>([^<]+)</span>""", RegexOption.IGNORE_CASE)
private val CAS_ERR_P_REGEX = Regex("""id=["']errormsg["'][^>]*>([\s\S]*?)</p>""", RegexOption.IGNORE_CASE)
private val HTML_TAG_REGEX = Regex("<[^>]+>")
