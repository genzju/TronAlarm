package io.github.genzju.tronalarm.data.network

import io.github.genzju.tronalarm.data.model.ZhiyunClassroomHelper
import io.github.genzju.tronalarm.data.model.ZhiyunCourseCandidate
import io.github.genzju.tronalarm.data.model.ZhiyunJumpResult
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap

/**
 * 匹配并解析课程对应的智云课堂网页端直达链接（参考 zjutools.top 收录的 ZJU-live-better / zju-learning-assistant）：
 * 1. 优先查当日智云课表 get-my-course-day，命中即直达 livingroom?course_id=...&sub_id=...&tenant_code=112
 * 2. 次选查智云我的课程列表 account-profile/course + 课程目录 catalogue，直达最新/进行中课次或 coursedetail
 * 3. 若当前无智云 SSO 票据或未匹配课程，安全兜底跳转 https://classroom.zju.edu.cn/
 */
internal suspend fun ZjuTronAlarmClient.resolveZhiyunClassroomWebUrlImpl(
    courseTitle: String,
    teacherName: String = "",
    bearerTokenOverride: String? = null
): ZhiyunJumpResult = withContext(Dispatchers.IO) {
    val fallback = ZhiyunJumpResult(
        url = ZhiyunClassroomHelper.ZHIYUN_HOME_URL,
        matched = false,
        isLiveRoom = false,
        label = "智云课堂主页"
    )
    if (courseTitle.isBlank()) return@withContext fallback

    try {
        val ownerId = store.activeAccountIdFlow.value
        val today = LocalDate.now(ZjuTronAlarmClient.SHANGHAI_ZONE)
        val dayStr = today.format(DateTimeFormatter.ISO_LOCAL_DATE)
        val cacheKey = "$ownerId|$dayStr|${ZhiyunClassroomHelper.normalizeCourseTitle(courseTitle)}|${teacherName.trim()}"
        val nowMs = System.currentTimeMillis()
        zhiyunJumpCache[cacheKey]?.let { (cachedAtMs, cachedRes) ->
            if (nowMs - cachedAtMs < ZHIYUN_HELPER_JUMP_CACHE_TTL_MS && cachedRes.isLiveRoom) {
                return@withContext cachedRes
            }
        }

        val token = bearerTokenOverride?.trim()?.takeIf { it.isNotEmpty() }
            ?: ensureZhiyunBearerTokenForActiveAccount(ownerId)
            ?: return@withContext fallback
        val nowSec = Instant.now().epochSecond
        val dtFmt = ZjuTronAlarmClient.ZHIYUN_DT_FMT

        // Tier 1: 当日智云直播课表（直接获取 course_id + sub_id 直达直播间）
        val todayCandidates = mutableListOf<ZhiyunCourseCandidate>()
        runCatching {
            fastProbeClient.newCall(
                Request.Builder()
                    .url("https://yjapi.cmc.zju.edu.cn/courseapi/v2/course-live/get-my-course-day?day=$dayStr")
                    .header("User-Agent", ZjuTronAlarmClient.USER_AGENT_DESKTOP)
                    .header("Authorization", "Bearer $token")
                    .header("Accept", "application/json")
                    .get()
                    .build()
            ).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val body = resp.body?.string().orEmpty()
                val root = JsonParser.parseString(body).takeIf { it.isJsonObject }?.asJsonObject ?: return@use
                val listEl = root.get("list")
                    ?: root.get("result")?.takeIf { it.isJsonObject }?.asJsonObject?.get("list")
                    ?: root.get("data")
                    ?: return@use
                val rawItems = mutableListOf<JsonObject>()
                if (listEl.isJsonObject) {
                    for ((_, v) in listEl.asJsonObject.entrySet()) {
                        if (v.isJsonObject) rawItems.add(v.asJsonObject)
                    }
                } else if (listEl.isJsonArray) {
                    listEl.asJsonArray.forEach { if (it.isJsonObject) rawItems.add(it.asJsonObject) }
                }
                fun addCourseObj(cObj: JsonObject) {
                    val cid = cObj.optString("course_id").ifBlank { cObj.optString("courseId") }
                    val sid = cObj.optString("sub_id")
                        .ifBlank { cObj.optString("subId") }
                        .ifBlank { cObj.optString("live_id") }
                        .ifBlank { cObj.optString("id") }
                    val title = cObj.optString("title")
                        .ifBlank { cObj.optString("course_name") }
                        .ifBlank { cObj.optString("name") }
                    if (cid.isBlank() || title.isBlank()) return
                    val startSec = parseZhiyunEpochSeconds(
                        cObj.optString("start_at").ifBlank { cObj.optString("begin_time") },
                        dtFmt
                    )
                    val endSec = parseZhiyunEpochSeconds(
                        cObj.optString("end_at").ifBlank { cObj.optString("end_time") },
                        dtFmt
                    )
                    val statusStr = cObj.optString("status")
                    val live = statusStr == "2" || statusStr == "3" ||
                        statusStr.equals("live", true) || statusStr.equals("living", true)
                    todayCandidates.add(
                        ZhiyunCourseCandidate(
                            courseId = cid,
                            subId = sid,
                            title = title,
                            teacher = cObj.optString("realname")
                                .ifBlank { cObj.optString("teacher") }
                                .ifBlank { cObj.optString("teacher_name") },
                            startAtSec = startSec,
                            endAtSec = endSec,
                            isLiveNow = live
                        )
                    )
                }
                for (bucket in rawItems) {
                    val coursesArr = bucket.get("course")?.takeIf { it.isJsonArray }?.asJsonArray
                    if (coursesArr != null) {
                        for (cEl in coursesArr) {
                            if (cEl.isJsonObject) addCourseObj(cEl.asJsonObject)
                        }
                    } else {
                        addCourseObj(bucket)
                    }
                }
            }
        }

        (ZhiyunClassroomHelper.pickBestCandidate(courseTitle, teacherName, todayCandidates, nowSec)
            ?: ZhiyunClassroomHelper.pickOngoingLiveFallback(teacherName, todayCandidates, nowSec))
            ?.let { best ->
                val resolved = ZhiyunJumpResult(
                    url = ZhiyunClassroomHelper.buildLivingRoomUrl(best.courseId, best.subId),
                    matched = true,
                    isLiveRoom = best.subId.isNotBlank(),
                    label = best.title
                )
                cacheZhiyunJumpResult(cacheKey, resolved)
                return@withContext resolved
            }

        // Tier 2: 智云我的课程列表 + 课次目录（对齐 ZJU-live-better classroom.zju/getVideoURL.js）
        val allCourses = mutableListOf<ZhiyunCourseCandidate>()
        runCatching {
            fastProbeClient.newCall(
                Request.Builder()
                    .url("https://education.cmc.zju.edu.cn/personal/courseapi/vlabpassportapi/v1/account-profile/course?nowpage=1&per-page=100&force_mycourse=1")
                    .header("User-Agent", ZjuTronAlarmClient.USER_AGENT_DESKTOP)
                    .header("Authorization", "Bearer $token")
                    .header("Accept", "application/json")
                    .get()
                    .build()
            ).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val body = resp.body?.string().orEmpty()
                val root = JsonParser.parseString(body).takeIf { it.isJsonObject }?.asJsonObject ?: return@use
                val dataArr = root.get("params")?.takeIf { it.isJsonObject }?.asJsonObject
                    ?.get("result")?.takeIf { it.isJsonObject }?.asJsonObject
                    ?.get("data")?.takeIf { it.isJsonArray }?.asJsonArray
                    ?: root.get("result")?.takeIf { it.isJsonObject }?.asJsonObject
                        ?.get("data")?.takeIf { it.isJsonArray }?.asJsonArray
                    ?: root.get("list")?.takeIf { it.isJsonArray }?.asJsonArray
                    ?: return@use
                for (el in dataArr) {
                    if (!el.isJsonObject) continue
                    val obj = el.asJsonObject
                    val cid = obj.optString("Id").ifBlank { obj.optString("id") }.ifBlank { obj.optString("course_id") }
                    val title = obj.optString("Title").ifBlank { obj.optString("title") }.ifBlank { obj.optString("course_name") }
                    if (cid.isBlank() || title.isBlank()) continue
                    allCourses.add(
                        ZhiyunCourseCandidate(
                            courseId = cid,
                            title = title,
                            teacher = obj.optString("Teacher").ifBlank { obj.optString("teacher") }.ifBlank { obj.optString("realname") }
                        )
                    )
                }
            }
        }

        val matchedCourse = ZhiyunClassroomHelper.pickBestCandidate(courseTitle, teacherName, allCourses, nowSec)
            ?: return@withContext fallback

        var bestSubId = ""
        runCatching {
            fastProbeClient.newCall(
                Request.Builder()
                    .url("https://yjapi.cmc.zju.edu.cn/courseapi/v2/course/catalogue?course_id=${matchedCourse.courseId}")
                    .header("User-Agent", ZjuTronAlarmClient.USER_AGENT_DESKTOP)
                    .header("Authorization", "Bearer $token")
                    .header("Accept", "application/json")
                    .get()
                    .build()
            ).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val body = resp.body?.string().orEmpty()
                val root = JsonParser.parseString(body).takeIf { it.isJsonObject }?.asJsonObject ?: return@use
                val vlist = root.get("result")?.takeIf { it.isJsonObject }?.asJsonObject
                    ?.get("data")?.takeIf { it.isJsonArray }?.asJsonArray
                    ?: root.get("list")?.takeIf { it.isJsonArray }?.asJsonArray
                    ?: return@use
                var bestDelta = Long.MAX_VALUE
                var foundLive = false
                for (el in vlist) {
                    if (!el.isJsonObject) continue
                    val vd = el.asJsonObject
                    val sid = vd.optString("sub_id")
                        .ifBlank { vd.optString("subId") }
                        .ifBlank { vd.optString("live_id") }
                        .ifBlank { vd.optString("id") }
                    if (sid.isBlank()) continue
                    val statusStr = vd.optString("status")
                    val isLive = statusStr == "2" || statusStr == "3" || statusStr.equals("live", true) || statusStr.equals("living", true)
                    val startSec = parseZhiyunEpochSeconds(
                        vd.optString("start_at").ifBlank { vd.optString("begin_time") },
                        dtFmt
                    )
                    if (isLive && !foundLive) {
                        foundLive = true
                        bestSubId = sid
                        bestDelta = 0L
                    } else if (!foundLive && startSec > 0L) {
                        val delta = kotlin.math.abs(nowSec - startSec)
                        if (delta < bestDelta) {
                            bestDelta = delta
                            bestSubId = sid
                        }
                    } else if (!foundLive && bestSubId.isBlank()) {
                        bestSubId = sid
                    }
                }
            }
        }

        val resolvedTier2 = if (bestSubId.isNotBlank()) {
            ZhiyunJumpResult(
                url = ZhiyunClassroomHelper.buildLivingRoomUrl(matchedCourse.courseId, bestSubId),
                matched = true,
                isLiveRoom = true,
                label = matchedCourse.title
            )
        } else {
            ZhiyunJumpResult(
                url = ZhiyunClassroomHelper.buildCourseDetailUrl(matchedCourse.courseId),
                matched = true,
                isLiveRoom = false,
                label = matchedCourse.title
            )
        }
        cacheZhiyunJumpResult(cacheKey, resolvedTier2)
        resolvedTier2
    } catch (_: Exception) {
        fallback
    }
}

internal fun ZjuTronAlarmClient.cacheZhiyunJumpResult(cacheKey: String, result: ZhiyunJumpResult) {
    if (!result.matched) return
    if (zhiyunJumpCache.size > 64) {
        zhiyunJumpCache.clear()
    }
    zhiyunJumpCache[cacheKey] = System.currentTimeMillis() to result
}

internal fun ZjuTronAlarmClient.ensureZhiyunBearerTokenForActiveAccount(ownerId: String): String? {
    ensureZhiyunBearerToken(fastProbeClient, cookieCache)?.let { return it }
    if (ownerId.isBlank()) return null
    val rec = store.getStoredAccount(ownerId) ?: return null
    if (rec.needsRelogin || rec.studentId.isBlank() || rec.password.isEmpty()) return null
    // 使用全新空白隔离句柄直连智云 CAS 入口换取全新 iPlanetDirectoryPro 与 _token，避免过期 TGT 或已存活的 courses 会话跳过认证
    val isolated = createFreshIsolatedHandle(ownerId)
    if (!executeZhiyunCasSsoHandshake(isolated, rec.studentId, rec.password)) {
        return null
    }
    val token = extractZhiyunBearerTokenFromCookies(isolated.cookies)
        ?: ensureZhiyunBearerToken(isolated.client, isolated.cookies)
    if (!token.isNullOrBlank()) {
        mergeCookiesIntoActiveCacheIfMatching(ownerId, isolated.cookies)
    }
    return token
}

internal fun ZjuTronAlarmClient.extractZhiyunBearerTokenFromCookies(
    targetCookies: ConcurrentHashMap<String, MutableList<Cookie>>
): String? {
    val classroomUrl = "https://classroom.zju.edu.cn/".toHttpUrlOrNull() ?: return null
    val now = System.currentTimeMillis()
    var fallbackToken: String? = null
    for ((_, bucket) in targetCookies) {
        synchronized(bucket) {
            for (ck in bucket) {
                if (ck.expiresAt <= now) continue
                val matchesClassroom = ck.matches(classroomUrl)
                val isCmcDomain = ck.domain.endsWith("cmc.zju.edu.cn", ignoreCase = true) ||
                    ck.domain.endsWith("zju.edu.cn", ignoreCase = true)
                if (!matchesClassroom && !isCmcDomain) continue
                val token = extractZhiyunBearerTokenFromRawValue(ck.name, ck.value) ?: continue
                if (matchesClassroom) return token
                if (fallbackToken == null) fallbackToken = token
            }
        }
    }
    return fallbackToken
}

internal fun ZjuTronAlarmClient.extractZhiyunBearerTokenFromRawValue(name: String, rawValue: String): String? =
    ZjuTronAlarmClient.extractZhiyunBearerTokenFromRawValueStatic(name, rawValue, rejectExpiredJwt = true)

internal fun ZjuTronAlarmClient.extractZhiyunBearerTokenFromCookieHeaderImpl(rawCookieHeader: String?): String? {
    val header = rawCookieHeader?.trim().orEmpty()
    if (header.isEmpty()) return null
    for (part in header.split(';')) {
        val idx = part.indexOf('=')
        if (idx <= 0) continue
        val name = part.substring(0, idx).trim()
        val value = part.substring(idx + 1).trim()
        extractZhiyunBearerTokenFromRawValue(name, value)?.let { return it }
    }
    return null
}

internal fun ZjuTronAlarmClient.evictZhiyunTokensFromMap(
    targetCookies: ConcurrentHashMap<String, MutableList<Cookie>>
) {
    for ((_, bucket) in targetCookies) {
        synchronized(bucket) {
            bucket.removeAll { ck ->
                ck.name == "_token" ||
                    ZjuTronAlarmClient.extractZhiyunBearerTokenFromRawValueStatic(ck.name, ck.value, rejectExpiredJwt = false) != null
            }
        }
    }
}

internal fun ZjuTronAlarmClient.probeZhiyunTokenAlive(targetClient: OkHttpClient, token: String): Boolean {
    if (token.isBlank() || ZjuTronAlarmClient.isZhiyunJwtExpired(token)) return false
    val dayStr = LocalDate.now(ZjuTronAlarmClient.SHANGHAI_ZONE).format(DateTimeFormatter.ISO_LOCAL_DATE)
    return try {
        targetClient.newCall(
            Request.Builder()
                .url("https://yjapi.cmc.zju.edu.cn/courseapi/v2/course-live/get-my-course-day?day=$dayStr")
                .header("User-Agent", ZjuTronAlarmClient.USER_AGENT_DESKTOP)
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/json")
                .get()
                .build()
        ).execute().use { resp ->
            if (resp.code == 401 || resp.code == 403) return false
            val finalHost = resp.request.url.host
            if (finalHost.contains("zjuam.zju.edu.cn", ignoreCase = true) ||
                finalHost.contains("identity.zju.edu.cn", ignoreCase = true)
            ) {
                return false
            }
            if (!resp.isSuccessful) return true
            val body = resp.body?.string().orEmpty().trimStart()
            if (body.startsWith("<")) return false
            val root = runCatching { JsonParser.parseString(body).takeIf { it.isJsonObject }?.asJsonObject }.getOrNull()
                ?: return true
            val code = root.optLong("code") ?: root.optLong("status")
            code != 401L && code != 403L
        }
    } catch (_: Exception) {
        // 弱网或临时超时不误杀已有令牌
        true
    }
}

internal fun ZjuTronAlarmClient.followRedirectsAndMetaRefresh(
    manualClient: OkHttpClient,
    startUrl: HttpUrl,
    stopAtHost: String? = null,
    maxHops: Int = 14
): HttpUrl {
    var currentUrl = startUrl
    var hop = 0
    while (hop < maxHops) {
        if (stopAtHost != null && currentUrl.host.equals(stopAtHost, ignoreCase = true)) {
            break
        }
        hop++
        val req = Request.Builder()
            .url(currentUrl)
            .header("User-Agent", ZjuTronAlarmClient.USER_AGENT_DESKTOP)
            .get()
            .build()
        var shouldBreak = false
        manualClient.newCall(req).execute().use { resp ->
            if (resp.code in 300..399) {
                val loc = resp.header("Location")
                val resolved = loc?.let { currentUrl.resolve(it) }
                if (resolved == null) {
                    shouldBreak = true
                } else {
                    currentUrl = resolved
                }
            } else if (resp.code == 200) {
                val html = resp.body?.string().orEmpty()
                val metaUrl = extractMetaRefreshUrl(currentUrl, html)
                if (metaUrl != null) {
                    currentUrl = metaUrl
                } else {
                    shouldBreak = true
                }
            } else {
                shouldBreak = true
            }
        }
        if (shouldBreak) break
    }
    return currentUrl
}

internal fun ZjuTronAlarmClient.executeZhiyunCasSsoHandshake(
    handle: ZjuTronAlarmClient.AccountSessionHandle,
    cleanId: String,
    password: String
): Boolean {
    return try {
        val authEntry = ZjuTronAlarmClient.ZHIYUN_AUTH_ENTRY_URL.toHttpUrlOrNull() ?: return false
        val landedUrl = followRedirectsAndMetaRefresh(
            manualClient = handle.manualClient,
            startUrl = authEntry,
            stopAtHost = "zjuam.zju.edu.cn"
        )
        if (landedUrl.host.equals("zjuam.zju.edu.cn", ignoreCase = true)) {
            val casRes = performZjuamFormAuthWithClient(handle.manualClient, landedUrl, cleanId, password)
            if (casRes.isFailure) return false
            followRedirectsAndMetaRefresh(
                manualClient = handle.manualClient,
                startUrl = casRes.getOrThrow(),
                stopAtHost = null
            )
        }
        extractZhiyunBearerTokenFromCookies(handle.cookies) != null ||
            hasZjuSsoCookieInMap(handle.cookies)
    } catch (_: Exception) {
        false
    }
}

internal fun ZjuTronAlarmClient.mergeCookiesIntoActiveCacheIfMatching(
    ownerId: String,
    sourceMap: ConcurrentHashMap<String, MutableList<Cookie>>
) {
    if (ownerId.isBlank() ||
        cookieCacheOwnerAccountId != ownerId ||
        store.activeAccountIdFlow.value != ownerId
    ) {
        return
    }
    val now = System.currentTimeMillis()
    var changed = false
    for ((key, srcBucket) in sourceMap) {
        val validList = synchronized(srcBucket) {
            srcBucket.filter { it.expiresAt > now && it.domain.endsWith("zju.edu.cn", ignoreCase = true) }
        }
        if (validList.isEmpty()) continue
        val destBucket = cookieCache.getOrPut(key) { mutableListOf() }
        synchronized(destBucket) {
            for (incoming in validList) {
                destBucket.removeAll {
                    it.name == incoming.name &&
                        it.domain == incoming.domain &&
                        it.path == incoming.path
                }
                destBucket.add(incoming)
                changed = true
            }
        }
    }
    if (changed) {
        persistCookies()
    }
}

internal fun ZjuTronAlarmClient.ensureZhiyunBearerToken(
    targetClient: OkHttpClient,
    targetCookies: ConcurrentHashMap<String, MutableList<Cookie>>
): String? {
    extractZhiyunBearerTokenFromCookies(targetCookies)?.let { return it }
    val authEntry = ZjuTronAlarmClient.ZHIYUN_AUTH_ENTRY_URL.toHttpUrlOrNull() ?: return null
    val manualClient = targetClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
    runCatching {
        followRedirectsAndMetaRefresh(
            manualClient = manualClient,
            startUrl = authEntry,
            stopAtHost = null
        )
    }
    return extractZhiyunBearerTokenFromCookies(targetCookies)
}

internal fun ZjuTronAlarmClient.parseZhiyunEpochSeconds(raw: String, fmt: DateTimeFormatter): Long {
    val s = raw.trim()
    if (s.isEmpty()) return 0L
    s.toLongOrNull()?.let { n ->
        return if (n > 10_000_000_000L) n / 1000L else n
    }
    return runCatching {
        LocalDateTime.parse(s, fmt).atZone(ZjuTronAlarmClient.SHANGHAI_ZONE).toEpochSecond()
    }.getOrDefault(0L)
}

/**
 * 为内置智云课堂浏览器与离屏预热器准备当前活跃账号会话：
 * 1. 单次完成智云 SSO / _token 换取（优先复用当前活跃会话，必要时隔离补签且以最新 Cookie 覆盖旧缓存）；
 * 2. 携带当前最新 _token 直接解析目标课程直播间 livingroom?course_id=...&sub_id=...&tenant_code=112；
 * 3. 序列化最新 Cookie 条目注入 WebView CookieManager，并附带当前账号凭证用于极端重定向兜底。
 */
internal suspend fun ZjuTronAlarmClient.prepareZhiyunWebViewSessionImpl(
    courseTitle: String,
    teacherName: String = ""
): ZjuTronAlarmClient.ZhiyunWebViewSession = withContext(Dispatchers.IO) {
    val ownerId = store.activeAccountIdFlow.value
    val rec = if (ownerId.isNotBlank()) store.getStoredAccount(ownerId) else null

    val deduped = linkedMapOf<String, Cookie>()
    fun harvestFromMap(map: ConcurrentHashMap<String, MutableList<Cookie>>) {
        val now = System.currentTimeMillis()
        for ((_, bucket) in map) {
            synchronized(bucket) {
                for (ck in bucket) {
                    if (ck.expiresAt > now && ck.domain.endsWith("zju.edu.cn", ignoreCase = true)) {
                        deduped["${ck.domain.lowercase()}|${ck.path}|${ck.name}"] = ck
                    }
                }
            }
        }
    }

    // 1. 先尝试复用当前会话中的智云 _token，并做 JWT 过期与服务端有效性校验；若已失效则剔除旧令牌再尝试用现有 TGT 换新
    var resolvedToken = ensureZhiyunBearerToken(fastProbeClient, cookieCache)
    if (!resolvedToken.isNullOrBlank() && !probeZhiyunTokenAlive(fastProbeClient, resolvedToken)) {
        evictZhiyunTokensFromMap(cookieCache)
        resolvedToken = ensureZhiyunBearerToken(fastProbeClient, cookieCache)
        if (!resolvedToken.isNullOrBlank() && !probeZhiyunTokenAlive(fastProbeClient, resolvedToken)) {
            evictZhiyunTokensFromMap(cookieCache)
            resolvedToken = null
        }
    }
    harvestFromMap(cookieCache)

    // 2. 若当前会话缺有效智云票据（如 zjuam TGT 已在服务端超时过期）且已保存凭据，
    //    在全新空白隔离句柄内直连智云 CAS 入口完成一次换票，并回写最新 iPlanetDirectoryPro 与 _token
    if (resolvedToken.isNullOrBlank() &&
        rec != null && !rec.needsRelogin && rec.studentId.isNotBlank() && rec.password.isNotEmpty()
    ) {
        val isolated = createFreshIsolatedHandle(ownerId)
        if (executeZhiyunCasSsoHandshake(isolated, rec.studentId, rec.password)) {
            resolvedToken = extractZhiyunBearerTokenFromCookies(isolated.cookies)
                ?: ensureZhiyunBearerToken(isolated.client, isolated.cookies)
            harvestFromMap(isolated.cookies)
            mergeCookiesIntoActiveCacheIfMatching(ownerId, isolated.cookies)
        }
    }

    // 3. 复用刚换取的有效 _token 精准解析当前课程直播间 URL，避免二次握手或回退到选课首页
    val jump = resolveZhiyunClassroomWebUrl(
        courseTitle = courseTitle,
        teacherName = teacherName,
        bearerTokenOverride = resolvedToken
    )

    val webViewPairs = ZjuTronAlarmClient.buildWebViewCookiePairs(deduped.values)
    ZjuTronAlarmClient.ZhiyunWebViewSession(
        ownerAccountId = ownerId,
        jump = jump,
        bearerToken = resolvedToken.orEmpty(),
        cookiesForWebView = webViewPairs,
        studentId = rec?.studentId.orEmpty(),
        password = rec?.password.orEmpty()
    )
}

/**
 * 为内置浏览器直达学在浙大（如课程考试/随堂测试页）准备当前活跃账号会话 Cookie 与凭据，
 * 免去在外部浏览器中重新走统一身份认证登录。
 */
internal suspend fun ZjuTronAlarmClient.prepareCoursesWebViewSessionImpl(
    targetUrl: String
): ZjuTronAlarmClient.ZhiyunWebViewSession = withContext(Dispatchers.IO) {
    val ownerId = store.activeAccountIdFlow.value
    val rec = if (ownerId.isNotBlank()) store.getStoredAccount(ownerId) else null
    val deduped = linkedMapOf<String, Cookie>()
    val now = System.currentTimeMillis()
    for ((_, bucket) in cookieCache) {
        synchronized(bucket) {
            for (ck in bucket) {
                if (ck.expiresAt > now && ck.domain.endsWith("zju.edu.cn", ignoreCase = true)) {
                    deduped["${ck.domain.lowercase()}|${ck.path}|${ck.name}"] = ck
                }
            }
        }
    }
    val webViewPairs = ZjuTronAlarmClient.buildWebViewCookiePairs(deduped.values)
    ZjuTronAlarmClient.ZhiyunWebViewSession(
        ownerAccountId = ownerId,
        jump = ZhiyunJumpResult(
            url = targetUrl,
            matched = true,
            isLiveRoom = false,
            label = "学在浙大"
        ),
        bearerToken = "",
        cookiesForWebView = webViewPairs,
        studentId = rec?.studentId.orEmpty(),
        password = rec?.password.orEmpty()
    )
}

private const val ZHIYUN_HELPER_JUMP_CACHE_TTL_MS = 10 * 60 * 1000L
