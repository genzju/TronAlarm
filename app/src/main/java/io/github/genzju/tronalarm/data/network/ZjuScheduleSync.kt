package io.github.genzju.tronalarm.data.network

import io.github.genzju.tronalarm.data.model.CourseBrief
import io.github.genzju.tronalarm.data.model.CourseScheduleSlot
import io.github.genzju.tronalarm.data.model.ZjuAcademicTermInfo
import io.github.genzju.tronalarm.data.model.ZjuBellSchedule
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.ConcurrentHashMap

/**
 * 动态解析当前生效的浙大学年与学期（结合 /api/my-academic-years is_active 与当前日期）
 */
internal fun ZjuTronAlarmClient.resolveActiveAcademicTerm(
    today: LocalDate = LocalDate.now(ZjuTronAlarmClient.SHANGHAI_ZONE),
    targetClient: OkHttpClient = httpClient
): ZjuAcademicTermInfo {
    val byDate = ZjuAcademicTermInfo.currentForDate(today)
    try {
        val body = executeAuthedGetJsonWithClient(targetClient, "${baseUrl()}/api/my-academic-years?fields=id,name,sort,is_active")
            ?: return byDate
        val root = JsonParser.parseString(body).takeIf { it.isJsonObject }?.asJsonObject ?: return byDate
        val arr = root.get("academic_years")?.takeIf { it.isJsonArray }?.asJsonArray ?: return byDate
        for (el in arr) {
            if (!el.isJsonObject) continue
            val obj = el.asJsonObject
            if (obj.optBool("is_active")) {
                val m = ACADEMIC_YEAR_REGEX.find(obj.optString("name"))
                if (m != null) {
                    val sy = m.groupValues[1].toIntOrNull()
                    val ey = m.groupValues[2].toIntOrNull()
                    if (sy != null && ey != null && ey == sy + 1) {
                        return ZjuAcademicTermInfo(sy, ey, byDate.termNumber)
                    }
                }
            }
        }
    } catch (_: Exception) {
    }
    return byDate
}

internal data class RawTronCourse(
    val brief: CourseBrief,
    val rawAttributesText: String
)

/**
 * 读取本学期课程上课时间并持久化到本地（供「上课期间及前后各5分钟自动轮询」模式使用）：
 * 1. 支持浙大本科生教务网 (zdbk.zju.edu.cn/jwglxt/kbcx/xskbcx_cxXsKb.html，对齐 Celechron)
 * 2. 支持浙大研究生院系统 (yjsy.zju.edu.cn/dataapi/py/pyKcbj/queryXskbByLoginUser，对齐 Celechron)
 * 3. 支持智云课堂当周日程与学在浙大课程属性兜底提取
 */
internal suspend fun ZjuTronAlarmClient.syncCurrentSemesterSchedulesImpl(
    expectedAccountId: String? = null
): Result<List<CourseScheduleSlot>> = withContext(Dispatchers.IO) {
    try {
        val ownerAccountId = expectedAccountId?.takeIf { it.isNotBlank() }
            ?: store.activeAccountIdFlow.value
        if (ownerAccountId.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("请先登录学在浙大账号后再读取本学期课表")
            )
        }

        if (ownerAccountId == store.activeAccountIdFlow.value) {
            saveOutgoingActiveCookiesIfNeeded("")
        }
        val record = store.getStoredAccount(ownerAccountId)
            ?: return@withContext Result.failure(
                IllegalStateException("请先登录学在浙大账号后再读取本学期课表")
            )

        // 全程在目标账号独立隔离句柄内同步课表，切换账号绝不会混入另一账号的秋冬学期或Cookie
        val handle = createIsolatedHandle(record)
        if (!ensureIsolatedAuthenticated(record, handle)) {
            return@withContext Result.failure(
                IllegalStateException("请先登录学在浙大账号后再读取本学期课表")
            )
        }

        // 若当前仅有 courses 会话但缺少 zjuam 全局 SSO 票据 (iPlanetDirectoryPro)，在隔离句柄内静默补齐
        val studentId = record.studentId.trim()
        if (!hasZjuSsoCookieInMap(handle.cookies) && studentId.isNotEmpty() && record.password.isNotEmpty()) {
            handle.cookies.clear()
            if (!ensureIsolatedAuthenticated(record, handle)) {
                return@withContext Result.failure(
                    IllegalStateException("统一身份认证会话补齐失败，请重新登录")
                )
            }
        }

        val today = LocalDate.now(ZjuTronAlarmClient.SHANGHAI_ZONE)
        // 同步课表时顺带静默拉取当前学期浙大校历（放假与调休对调），失败不阻断课表读取
        runCatching { syncAcademicCalendarIfNeededImpl(force = false, today = today) }
        val activeTerm = resolveActiveAcademicTerm(today, handle.client)
        val collectedSlots = mutableListOf<CourseScheduleSlot>()
        val sourceNotes = mutableListOf<String>()

        val isLikelyGraduate = studentId.isNotEmpty() && !studentId.startsWith("3")

        fun fetchOfficialChannels(targetHandle: ZjuTronAlarmClient.AccountSessionHandle) {
            // 通道 1 & 2：优先按本/研身份只请求主通道，仅在为空时回退另一通道，避免双通道超时拖慢同步
            if (isLikelyGraduate) {
                val grsSlots = runCatching { fetchGraduateYjsySchedules(activeTerm, targetHandle.manualClient) }.getOrDefault(emptyList())
                if (grsSlots.isNotEmpty()) {
                    collectedSlots.addAll(grsSlots)
                    sourceNotes.add("研究生院课表")
                } else {
                    val ugrsSlots = runCatching { fetchUndergradZdbkSchedules(activeTerm, targetHandle.manualClient) }.getOrDefault(emptyList())
                    if (ugrsSlots.isNotEmpty()) {
                        collectedSlots.addAll(ugrsSlots)
                        sourceNotes.add("本科教务网课表")
                    }
                }
            } else {
                val ugrsSlots = runCatching { fetchUndergradZdbkSchedules(activeTerm, targetHandle.manualClient) }.getOrDefault(emptyList())
                if (ugrsSlots.isNotEmpty()) {
                    collectedSlots.addAll(ugrsSlots)
                    sourceNotes.add("教务网课表")
                } else {
                    val grsSlots = runCatching { fetchGraduateYjsySchedules(activeTerm, targetHandle.manualClient) }.getOrDefault(emptyList())
                    if (grsSlots.isNotEmpty()) {
                        collectedSlots.addAll(grsSlots)
                        sourceNotes.add("研究生院课表")
                    }
                }
            }
        }

        fetchOfficialChannels(handle)

        // 若教务通道首次空返回（典型原因：courses 会话仍存活，但 zjuam 全局票据 iPlanetDirectoryPro 已在服务端过期），
        // 用全新空白隔离句柄静默补签一次刷新 TGT 后再重试教务通道
        if (collectedSlots.isEmpty() &&
            !record.needsRelogin &&
            studentId.isNotEmpty() &&
            record.password.isNotEmpty()
        ) {
            val freshHandle = createFreshIsolatedHandle(ownerAccountId)
            if (executeCasSsoHandshake(freshHandle, studentId, record.password) == ZjuTronAlarmClient.CasHandshakeOutcome.Success) {
                fetchOfficialChannels(freshHandle)
                // 将新鲜的 iPlanetDirectoryPro / 教务 Cookie 合并回当前句柄与活跃缓存，便于后续智云/课表直接复用
                for ((k, srcBucket) in freshHandle.cookies) {
                    val copyList = synchronized(srcBucket) { srcBucket.toList() }
                    val destBucket = handle.cookies.getOrPut(k) { mutableListOf() }
                    synchronized(destBucket) {
                        for (ck in copyList) {
                            destBucket.removeAll { it.name == ck.name && it.domain == ck.domain && it.path == ck.path }
                            destBucket.add(ck)
                        }
                    }
                }
                mergeCookiesIntoActiveCacheIfMatching(ownerAccountId, freshHandle.cookies)
            }
        }

        // 通道 3：若教务系统未获取到，回退智云课堂当周日程 + 学在浙大属性解析（按需懒加载课程列表）
        if (collectedSlots.isEmpty()) {
            val zhiyunSlots = runCatching { fetchZhiyunWeekSchedules(today, handle.client, handle.cookies) }.getOrDefault(emptyList())
            if (zhiyunSlots.isNotEmpty()) {
                collectedSlots.addAll(zhiyunSlots)
                sourceNotes.add("智云课堂课表")
            }
        }
        if (collectedSlots.isEmpty()) {
            val currentTronCourses = fetchCurrentTermTronCoursesWithClient(handle.client) { false }.getOrDefault(emptyList())
            if (currentTronCourses.isNotEmpty()) {
                val attrSlots = parseSlotsFromTronAttributes(currentTronCourses)
                if (attrSlots.isNotEmpty()) {
                    collectedSlots.addAll(attrSlots)
                    sourceNotes.add("学在浙大课程时间")
                }
            }
        }

        if (collectedSlots.isEmpty()) {
            val hint = if (!hasZjuSsoCookieInMap(handle.cookies)) {
                "当前会话缺少统一身份认证全局票据，请使用「通行证直连登录」或重新通过「网页登录」后再试"
            } else {
                "未查询到 ${activeTerm.termDisplayName} 的排课时间段"
            }
            return@withContext Result.failure(IllegalStateException(hint))
        }

        persistHandleCookies(handle)
        val mergedSlots = mergeAndDeduplicateScheduleSlots(collectedSlots)
        val nowTimeStr = LocalDateTime.now().format(SCHEDULE_META_TIME_FMT)
        val distinctCourses = mergedSlots.map { it.courseName }.distinct().size
        val summary = "${activeTerm.termDisplayName} · 共 $distinctCourses 门课 · 每周 ${mergedSlots.size} 个上课时段\n（来源：${sourceNotes.joinToString("+")}，更新于 $nowTimeStr）"

        store.saveCourseSchedulesForAccount(ownerAccountId, mergedSlots, summary)
        // 顺带在隔离句柄内静默缓存本学期学在浙大 courseId <-> 课程名映射，便于诊断日志稳定还原真实 #courseId 且不串号
        runCatching {
            val tronBriefs = fetchCurrentTermTronCoursesWithClient(handle.client) { false }
                .getOrNull()?.map { it.brief }.orEmpty()
            if (tronBriefs.isNotEmpty()) {
                store.recordKnownCourseNames(tronBriefs.map { it.courseId to it.name })
            }
        }
        Result.success(mergedSlots)
    } catch (e: Exception) {
        Result.failure(IllegalStateException("读取本学期上课时间失败：${e.message ?: "网络异常"}"))
    }
}

/**
 * 对齐 Celechron zdbk.dart + session.dart：
 * 1. 通过 zjuam SSO 获取 zdbk.zju.edu.cn 的 JSESSIONID 与 route
 * 2. 查询本学期两个半学期（1|秋 + 1|冬 或 2|春 + 2|夏）的 xskbcx_cxXsKb.html
 */
internal fun ZjuTronAlarmClient.fetchUndergradZdbkSchedules(
    term: ZjuAcademicTermInfo,
    redirectClient: OkHttpClient
): List<CourseScheduleSlot> {
    val ssoServiceUrl =
        "https://zjuam.zju.edu.cn/cas/login?service=https%3A%2F%2Fzdbk.zju.edu.cn%2Fjwglxt%2Fxtgl%2Flogin_ssologin.html"
            .toHttpUrlOrNull() ?: return emptyList()

    // Step 1: 换取 ST 跳转
    var ticketUrl: HttpUrl? = null
    redirectClient.newCall(
        Request.Builder()
            .url(ssoServiceUrl)
            .header("User-Agent", ZjuTronAlarmClient.USER_AGENT_DESKTOP)
            .get()
            .build()
    ).execute().use { resp ->
        if (resp.code in 300..399) {
            val rawLoc = resp.header("Location")?.trim().orEmpty()
            if (rawLoc.isNotEmpty() && rawLoc.contains("ticket=")) {
                val httpsLoc = if (rawLoc.startsWith("http://")) {
                    rawLoc.replaceFirst("http://", "https://")
                } else rawLoc
                ticketUrl = ssoServiceUrl.resolve(httpsLoc)
            }
        }
    }
    var stepUrl = ticketUrl ?: return emptyList()

    // Step 2: 访问 zdbk ticket 地址落地 JSESSIONID + route
    for (hop in 0 until 4) {
        var nextHop: HttpUrl? = null
        redirectClient.newCall(
            Request.Builder()
                .url(stepUrl)
                .header("User-Agent", ZjuTronAlarmClient.USER_AGENT_DESKTOP)
                .get()
                .build()
        ).execute().use { resp ->
            if (resp.code in 300..399) {
                val loc = resp.header("Location")?.trim().orEmpty()
                if (loc.isNotEmpty()) {
                    val httpsLoc = if (loc.startsWith("http://")) {
                        loc.replaceFirst("http://", "https://")
                    } else loc
                    nextHop = stepUrl.resolve(httpsLoc)
                }
            }
        }
        if (nextHop != null && nextHop!!.host == "zdbk.zju.edu.cn") {
            stepUrl = nextHop!!
        } else {
            break
        }
    }

    // Step 3: POST xskbcx_cxXsKb.html 查询两个短学期课表
    val seasons = if (term.termNumber == 1) listOf("1|秋", "1|冬") else listOf("2|春", "2|夏")
    val slots = mutableListOf<CourseScheduleSlot>()

    for (season in seasons) {
        val form = FormBody.Builder()
            .add("xnm", term.academicYearName)
            .add("xqm", season)
            .build()

        val req = Request.Builder()
            .url("https://zdbk.zju.edu.cn/jwglxt/kbcx/xskbcx_cxXsKb.html")
            .header("User-Agent", ZjuTronAlarmClient.USER_AGENT_DESKTOP)
            .header("Referer", "https://zdbk.zju.edu.cn/jwglxt/xtgl/index_initMenu.html")
            .header("Accept", "application/json, text/javascript, */*; q=0.01")
            .header("X-Requested-With", "XMLHttpRequest")
            .post(form)
            .build()

        redirectClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use
            val bodyText = resp.body?.string().orEmpty().trim()
            if (bodyText.isEmpty() || bodyText == "null" || bodyText.contains("captcha_error") || !bodyText.startsWith("{")) {
                return@use
            }
            val payload = runCatching { JsonParser.parseString(bodyText).asJsonObject }.getOrNull() ?: return@use
            val kbList = payload.get("kbList")?.takeIf { it.isJsonArray }?.asJsonArray ?: return@use

            for (el in kbList) {
                if (!el.isJsonObject) continue
                val item = el.asJsonObject
                if (item.optString("sfyjskc") == "1") continue
                val kcb = item.optString("kcb")
                if (kcb.isBlank()) continue

                val dayOfWeek = item.optString("xqj").toIntOrNull() ?: continue
                val startPeriod = item.optString("djj").toIntOrNull() ?: continue
                val duration = item.optString("skcd").toIntOrNull() ?: continue
                if (dayOfWeek !in 1..7 || duration <= 0) continue

                val endPeriod = (startPeriod + duration - 1).coerceAtMost(15)
                val (startMin, endMin) = ZjuBellSchedule.periodRangeToMinutes(startPeriod, endPeriod) ?: continue

                val (parsedName, parsedTeacher, parsedLoc) = parseZdbkKcbHtml(kcb)
                val xxq = item.optString("xxq").ifBlank { season.substringAfter('|') }

                slots.add(
                    CourseScheduleSlot(
                        courseName = parsedName,
                        dayOfWeek = dayOfWeek,
                        startPeriod = startPeriod,
                        endPeriod = endPeriod,
                        startMinuteOfDay = startMin,
                        endMinuteOfDay = endMin,
                        semesterHalf = xxq,
                        location = parsedLoc,
                        teacher = parsedTeacher
                    )
                )
            }
        }
    }
    return slots
}

internal fun ZjuTronAlarmClient.parseZdbkKcbHtml(kcb: String): Triple<String, String, String> {
    val zwfMatch = ZDBK_ZWF_REGEX.find(kcb)
    if (zwfMatch != null) {
        val rawName = stripHtmlTags(zwfMatch.groupValues[1])
            .replace("(", "（")
            .replace(")", "）")
            .ifBlank { "未知课程" }
        val teacher = stripHtmlTags(zwfMatch.groupValues[3])
        val loc = stripHtmlTags(zwfMatch.groupValues[4])
        return Triple(rawName, teacher, loc)
    }
    val parts = kcb.split(BR_TAG_REGEX)
        .map { stripHtmlTags(it).replace("zwf", "").trim() }
    val name = parts.getOrNull(0).orEmpty().ifBlank { "未知课程" }
    val teacher = parts.getOrNull(2).orEmpty()
    val loc = parts.getOrNull(3).orEmpty()
    return Triple(name, teacher, loc)
}

internal fun ZjuTronAlarmClient.stripHtmlTags(raw: String): String =
    raw.replace(SCHEDULE_HTML_TAG_REGEX, "").replace("&nbsp;", " ").trim()

/**
 * 对齐 Celechron grs_new.dart：
 * 浙大研究生院 CAS 票据换取 X-Access-Token 后查询 queryXskbByLoginUser
 */
internal fun ZjuTronAlarmClient.fetchGraduateYjsySchedules(
    term: ZjuAcademicTermInfo,
    redirectClient: OkHttpClient
): List<CourseScheduleSlot> {
    val serviceStr = "https://yjsy.zju.edu.cn/"
    val encodedService = URLEncoder.encode(serviceStr, StandardCharsets.UTF_8.name())
    val casUrl = "https://zjuam.zju.edu.cn/cas/login?service=$encodedService".toHttpUrlOrNull()
        ?: return emptyList()

    val ticket = redirectClient.newCall(
        Request.Builder()
            .url(casUrl)
            .header("User-Agent", ZjuTronAlarmClient.USER_AGENT_DESKTOP)
            .get()
            .build()
    ).execute().use { resp ->
        if (resp.code !in 300..399) return@use null
        val loc = resp.header("Location") ?: return@use null
        casUrl.resolve(loc)?.queryParameter("ticket")
    } ?: return emptyList()

    val validateUrl = ("https://yjsy.zju.edu.cn/dataapi/sys/cas/client/validateLogin" +
        "?ticket=${URLEncoder.encode(ticket, StandardCharsets.UTF_8.name())}" +
        "&service=$encodedService")

    val token = redirectClient.newCall(
        Request.Builder()
            .url(validateUrl)
            .header("User-Agent", ZjuTronAlarmClient.USER_AGENT_DESKTOP)
            .header("Accept", "application/json")
            .get()
            .build()
    ).execute().use { resp ->
        if (!resp.isSuccessful) return@use null
        val body = resp.body?.string().orEmpty()
        val root = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull() ?: return@use null
        if (!root.optBool("success")) return@use null
        root.get("result")?.takeIf { it.isJsonObject }?.asJsonObject?.optString("token")
    }?.takeIf { it.isNotBlank() } ?: return emptyList()

    val pkxqList = if (term.termNumber == 1) listOf(13, 14) else listOf(11, 12)
    val slots = mutableListOf<CourseScheduleSlot>()

    for (pkxq in pkxqList) {
        val url = "https://yjsy.zju.edu.cn/dataapi/py/pyKcbj/queryXskbByLoginUser?xn=${term.startYear}&pkxq=$pkxq"
        redirectClient.newCall(
            Request.Builder()
                .url(url)
                .header("User-Agent", ZjuTronAlarmClient.USER_AGENT_DESKTOP)
                .header("X-Access-Token", token)
                .header("Accept", "application/json")
                .get()
                .build()
        ).execute().use { resp ->
            if (!resp.isSuccessful) return@use
            val body = resp.body?.string().orEmpty()
            val root = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull() ?: return@use
            if (!root.optBool("success")) return@use
            val kcbMap = root.get("result")?.takeIf { it.isJsonObject }?.asJsonObject
                ?.get("kcbMap")?.takeIf { it.isJsonObject }?.asJsonObject ?: return@use

            for (day in 1..7) {
                val dayObj = kcbMap.get(day.toString())?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                data class GrsAccum(
                    val name: String,
                    val teacher: String,
                    val loc: String,
                    val semHalf: String,
                    val periods: MutableList<Int> = mutableListOf()
                )
                val byClassId = linkedMapOf<String, GrsAccum>()
                for (period in 1..15) {
                    val list = dayObj.get(period.toString())?.takeIf { it.isJsonObject }?.asJsonObject
                        ?.get("pyKcbjSjddVOList")?.takeIf { it.isJsonArray }?.asJsonArray ?: continue
                    for (cEl in list) {
                        if (!cEl.isJsonObject) continue
                        val rawClass = cEl.asJsonObject
                        if (rawClass.optString("xkzt") == "12") continue
                        val bjbh = rawClass.optString("bjbh").ifBlank { rawClass.optString("kcmc") }
                        if (bjbh.isBlank()) continue
                        val classPkxq = rawClass.optString("pkxq").toIntOrNull() ?: pkxq
                        val semHalf = when (classPkxq) {
                            15 -> "春夏"
                            16 -> "秋冬"
                            11 -> "春"
                            12 -> "夏"
                            13 -> "秋"
                            14 -> "冬"
                            else -> if (term.termNumber == 1) "秋冬" else "春夏"
                        }
                        val acc = byClassId.getOrPut(bjbh) {
                            GrsAccum(
                                name = rawClass.optString("kcmc").ifBlank { "研究生课程" },
                                teacher = rawClass.optString("xm"),
                                loc = rawClass.optString("cdmc"),
                                semHalf = semHalf
                            )
                        }
                        if (!acc.periods.contains(period)) acc.periods.add(period)
                    }
                }

                for ((_, acc) in byClassId) {
                    val sortedP = acc.periods.sorted()
                    for ((sp, ep) in groupContiguousPeriods(sortedP)) {
                        val (startMin, endMin) = ZjuBellSchedule.periodRangeToMinutes(sp, ep) ?: continue
                        slots.add(
                            CourseScheduleSlot(
                                courseName = acc.name,
                                dayOfWeek = day,
                                startPeriod = sp,
                                endPeriod = ep,
                                startMinuteOfDay = startMin,
                                endMinuteOfDay = endMin,
                                semesterHalf = acc.semHalf,
                                location = acc.loc,
                                teacher = acc.teacher
                            )
                        )
                    }
                }
            }
        }
    }
    return slots
}

/**
 * 通道 3：智云课堂当周个人直播课表兜底（对齐 PeiPei233/zju-learning-assistant get-my-course-day）
 */
internal fun ZjuTronAlarmClient.fetchZhiyunWeekSchedules(
    today: LocalDate,
    targetClient: OkHttpClient,
    targetCookies: ConcurrentHashMap<String, MutableList<Cookie>>
): List<CourseScheduleSlot> {
    val bearerToken = ensureZhiyunBearerToken(targetClient, targetCookies)
        ?.takeIf { it.isNotBlank() } ?: return emptyList()

    val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val slots = mutableListOf<CourseScheduleSlot>()
    val dtFmt = ZjuTronAlarmClient.ZHIYUN_DT_FMT

    for (offset in 0..6) {
        val dayDate = monday.plusDays(offset.toLong())
        val dayStr = dayDate.format(DateTimeFormatter.ISO_LOCAL_DATE)
        val url = "https://yjapi.cmc.zju.edu.cn/courseapi/v2/course-live/get-my-course-day?day=$dayStr"
        targetClient.newCall(
            Request.Builder()
                .url(url)
                .header("User-Agent", ZjuTronAlarmClient.USER_AGENT_DESKTOP)
                .header("Authorization", "Bearer $bearerToken")
                .header("Accept", "application/json")
                .get()
                .build()
        ).execute().use { resp ->
            if (!resp.isSuccessful) return@use
            val body = resp.body?.string().orEmpty()
            val root = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull() ?: return@use
            val listEl = root.get("list") ?: return@use
            val dayBuckets = mutableListOf<JsonObject>()
            if (listEl.isJsonObject) {
                for ((_, v) in listEl.asJsonObject.entrySet()) {
                    if (v.isJsonObject) dayBuckets.add(v.asJsonObject)
                }
            } else if (listEl.isJsonArray) {
                listEl.asJsonArray.forEach { if (it.isJsonObject) dayBuckets.add(it.asJsonObject) }
            }
            for (bucket in dayBuckets) {
                val coursesArr = bucket.get("course")?.takeIf { it.isJsonArray }?.asJsonArray ?: continue
                for (cEl in coursesArr) {
                    if (!cEl.isJsonObject) continue
                    val cObj = cEl.asJsonObject
                    val title = cObj.optString("title").ifBlank { cObj.optString("course_name") }
                    if (title.isBlank()) continue
                    val startStr = cObj.optString("start_at").ifBlank { cObj.optString("begin_time") }
                    val endStr = cObj.optString("end_at").ifBlank { cObj.optString("end_time") }
                    val startMin = parseClockOrEpochToMinuteOfDay(startStr, dtFmt) ?: continue
                    val endMin = parseClockOrEpochToMinuteOfDay(endStr, dtFmt) ?: continue
                    if (endMin <= startMin) continue
                    slots.add(
                        CourseScheduleSlot(
                            courseName = title,
                            dayOfWeek = dayDate.dayOfWeek.value,
                            startPeriod = 1,
                            endPeriod = 2,
                            startMinuteOfDay = startMin,
                            endMinuteOfDay = endMin,
                            teacher = cObj.optString("realname")
                        )
                    )
                }
            }
        }
    }
    return slots
}

internal fun ZjuTronAlarmClient.parseClockOrEpochToMinuteOfDay(raw: String, fmt: DateTimeFormatter): Int? {
    val s = raw.trim()
    if (s.isEmpty()) return null
    s.toLongOrNull()?.let { epoch ->
        val millis = if (epoch < 10_000_000_000L) epoch * 1000L else epoch
        val ldt = Instant.ofEpochMilli(millis).atZone(ZoneId.of("Asia/Shanghai")).toLocalDateTime()
        return ldt.hour * 60 + ldt.minute
    }
    runCatching {
        val ldt = LocalDateTime.parse(s, fmt)
        return ldt.hour * 60 + ldt.minute
    }
    val hm = CLOCK_HM_REGEX.find(s) ?: return null
    val h = hm.groupValues[1].toIntOrNull() ?: return null
    val m = hm.groupValues[2].toIntOrNull() ?: return null
    return if (h in 0..23 && m in 0..59) h * 60 + m else null
}

internal fun ZjuTronAlarmClient.parseSlotsFromTronAttributes(courses: List<RawTronCourse>): List<CourseScheduleSlot> {
    val slots = mutableListOf<CourseScheduleSlot>()
    for (item in courses) {
        if (item.rawAttributesText.isBlank()) continue
        for (m in TRON_ATTR_PERIOD_REGEX.findAll(item.rawAttributesText)) {
            val dow = when (m.groupValues[1]) {
                "一" -> 1
                "二" -> 2
                "三" -> 3
                "四" -> 4
                "五" -> 5
                "六" -> 6
                "日", "天" -> 7
                else -> continue
            }
            val nums = DIGITS_REGEX.findAll(m.groupValues[2])
                .mapNotNull { it.value.toIntOrNull() }
                .filter { it in 1..15 }
                .toList()
            if (nums.isEmpty()) continue
            val sp = nums.min()
            val ep = nums.max()
            val (startMin, endMin) = ZjuBellSchedule.periodRangeToMinutes(sp, ep) ?: continue
            slots.add(
                CourseScheduleSlot(
                    courseName = item.brief.name,
                    dayOfWeek = dow,
                    startPeriod = sp,
                    endPeriod = ep,
                    startMinuteOfDay = startMin,
                    endMinuteOfDay = endMin,
                    teacher = item.brief.instructors
                )
            )
        }
    }
    return slots
}

internal fun ZjuTronAlarmClient.groupContiguousPeriods(sortedPeriods: List<Int>): List<Pair<Int, Int>> {
    if (sortedPeriods.isEmpty()) return emptyList()
    val ranges = mutableListOf<Pair<Int, Int>>()
    var start = sortedPeriods.first()
    var prev = start
    for (i in 1 until sortedPeriods.size) {
        val cur = sortedPeriods[i]
        if (cur <= prev + 1) {
            prev = cur
        } else {
            ranges.add(start to prev)
            start = cur
            prev = cur
        }
    }
    ranges.add(start to prev)
    return ranges
}

/**
 * 合并同一门课同一天的相同/连续节次（包括将 1|秋 与 1|冬 同时出现的长学期课程合并为 "秋冬"）
 */
internal fun ZjuTronAlarmClient.mergeAndDeduplicateScheduleSlots(rawSlots: List<CourseScheduleSlot>): List<CourseScheduleSlot> {
    if (rawSlots.isEmpty()) return emptyList()

    // Step 1: 合并完全相同 (courseName, dayOfWeek, startMinuteOfDay, endMinuteOfDay) 但分属 秋+冬 或 春+夏 的长学期记录
    data class ExactKey(val name: String, val dow: Int, val startMin: Int, val endMin: Int)
    val combinedByExact = linkedMapOf<ExactKey, CourseScheduleSlot>()
    for (slot in rawSlots) {
        val key = ExactKey(slot.courseName.trim(), slot.dayOfWeek, slot.startMinuteOfDay, slot.endMinuteOfDay)
        val existing = combinedByExact[key]
        if (existing == null) {
            combinedByExact[key] = slot
        } else {
            val mergedSem = mergeSemesterHalves(existing.semesterHalf, slot.semesterHalf)
            combinedByExact[key] = existing.copy(
                semesterHalf = mergedSem,
                location = existing.location.ifBlank { slot.location },
                teacher = existing.teacher.ifBlank { slot.teacher }
            )
        }
    }

    // Step 2: 合并同一门课在同一天、同一半学期的相邻连续节次（如 第3-4节 + 第5节 -> 第3-5节）
    val sorted = combinedByExact.values.sortedWith(
        compareBy({ it.dayOfWeek }, { it.courseName }, { it.semesterHalf }, { it.startPeriod }, { it.startMinuteOfDay })
    )
    val merged = mutableListOf<CourseScheduleSlot>()
    for (slot in sorted) {
        val last = merged.lastOrNull()
        if (last != null &&
            last.dayOfWeek == slot.dayOfWeek &&
            last.courseName == slot.courseName &&
            last.semesterHalf == slot.semesterHalf &&
            slot.startPeriod <= last.endPeriod + 1 &&
            slot.startMinuteOfDay <= last.endMinuteOfDay + 20
        ) {
            val newEndPeriod = maxOf(last.endPeriod, slot.endPeriod)
            val newEndMin = maxOf(last.endMinuteOfDay, slot.endMinuteOfDay)
            merged[merged.lastIndex] = last.copy(
                endPeriod = newEndPeriod,
                endMinuteOfDay = newEndMin
            )
        } else {
            merged.add(slot)
        }
    }

    return merged.sortedWith(compareBy({ it.dayOfWeek }, { it.startMinuteOfDay }, { it.courseName }))
}

internal fun ZjuTronAlarmClient.mergeSemesterHalves(a: String, b: String): String {
    val combined = "$a$b"
    return when {
        combined.contains("秋") && combined.contains("冬") -> "秋冬"
        combined.contains("春") && combined.contains("夏") -> "春夏"
        a.isNotBlank() -> a
        else -> b
    }
}
private val SCHEDULE_META_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")
private val ACADEMIC_YEAR_REGEX = Regex("""(20\d{2})\s*[-~至/]\s*(20\d{2})""")
private val ZDBK_ZWF_REGEX = Regex("""(.*?)<br>(.*?)<br>(.*?)<br>(.*?)zwf""", RegexOption.IGNORE_CASE)
private val BR_TAG_REGEX = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
private val CLOCK_HM_REGEX = Regex("""(\d{1,2}):(\d{2})""")
private val TRON_ATTR_PERIOD_REGEX = Regex("""(?:周|星期)([一二三四五六日天])\s*第?\s*([0-9,，\-~至]+)\s*节""")
private val DIGITS_REGEX = Regex("""\d+""")
private val SCHEDULE_HTML_TAG_REGEX = Regex("<[^>]+>")
