package io.github.genzju.tronalarm.data.network

import io.github.genzju.tronalarm.data.model.CourseBrief
import io.github.genzju.tronalarm.data.model.CourseScheduleSlot
import io.github.genzju.tronalarm.data.model.ExamTask
import io.github.genzju.tronalarm.data.model.NetworkConnectivityReport
import io.github.genzju.tronalarm.data.model.PollingScheduleMode
import io.github.genzju.tronalarm.data.model.RollcallAttendanceProgress
import io.github.genzju.tronalarm.data.model.RollcallTask
import io.github.genzju.tronalarm.data.model.SignResult
import io.github.genzju.tronalarm.data.model.ZhiyunJumpResult
import io.github.genzju.tronalarm.data.model.ZjuAcademicCalendarConfig
import io.github.genzju.tronalarm.data.model.ZjuAcademicTermInfo
import io.github.genzju.tronalarm.data.protocol.CoreProtocols
import io.github.genzju.tronalarm.data.storage.SecurePrefsStore
import io.github.genzju.tronalarm.util.DiagnosticLogBuffer
import io.github.genzju.tronalarm.util.DiagnosticLogExporter
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * 浙江大学「学在浙大」(courses.zju.edu.cn) + 统一身份认证 + 教务课表网络层
 *
 * 深度对齐 zjutools.top 收录开源项目：
 * - 5dbwat4/login-ZJU (src/courses.ts + src/zjuam.ts)：逐跳手动重定向 + HTML meta http-equiv="refresh" 落地机制
 * - 5dbwat4/ZJU-live-better (courses.zju/autosign.js)：api_version=1.1.2 载荷、status_name 判定、UTC timetable_rollcalls
 * - Celechron/Celechron (zdbk.dart + grs_new.dart + session.dart)：浙大本科教务网 (zdbk) 与研究生院 (yjsy) 本学期课表读取协议
 */
class ZjuTronAlarmClient(
    internal val store: SecurePrefsStore
) {
    private val gson = Gson()
    private val loginMutex = Mutex()
    internal val cookieCache = ConcurrentHashMap<String, MutableList<Cookie>>()
    @Volatile
    internal var cookieCacheOwnerAccountId: String = ""
    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile
    private var backgroundScheduleSyncJob: Job? = null
    @Volatile
    var onAccountNeedsRelogin: ((accountId: String, accountLabel: String, reason: String) -> Unit)? = null
    @Volatile
    var onAccountAuthRecovered: ((accountId: String) -> Unit)? = null
    private val examCacheLock = Any()
    private var examCourseCacheOwnerId: String = ""
    private var examCourseCacheTimeMs: Long = 0L
    private var examCourseCache: List<CourseBrief> = emptyList()
    private var lastExamSweepOwnerId: String = ""
    private var lastExamSweepTimeMs: Long = 0L
    private var lastExamTodosOwnerId: String = ""
    private var lastExamTodosTimeMs: Long = 0L
    private var cachedActiveExamsSnapshot: List<ExamTask> = emptyList()
    internal val zhiyunJumpCache = ConcurrentHashMap<String, Pair<Long, ZhiyunJumpResult>>()
    internal val calendarSyncMutex = Mutex()
    @Volatile
    internal var lastCalendarSyncFailSemesterId: String = ""
    @Volatile
    internal var lastCalendarSyncFailAtMs: Long = 0L

    fun isCalendarSyncInCooldown(today: LocalDate = LocalDate.now(SHANGHAI_ZONE)): Boolean =
        isCalendarSyncInCooldownImpl(today)

    data class AccountOnlineCheckResult(
        val accountId: String,
        val isActiveAccount: Boolean,
        val alive: Boolean,
        val networkError: Boolean = false
    )

    data class AllAccountsOnlineCheckReport(
        val activeAccountId: String,
        val activeAlive: Boolean,
        val activeNetworkError: Boolean = false,
        val results: List<AccountOnlineCheckResult> = emptyList(),
        val checkedAtMillis: Long = System.currentTimeMillis()
    )

    private val _onlineCheckEventsFlow = MutableSharedFlow<AllAccountsOnlineCheckReport>(extraBufferCapacity = 2)
    val onlineCheckEventsFlow: SharedFlow<AllAccountsOnlineCheckReport> = _onlineCheckEventsFlow.asSharedFlow()

    @Volatile
    var lastNetworkConnectivityReport: NetworkConnectivityReport? = null
        internal set

    data class StoredCookie(
        val name: String,
        val value: String,
        val domain: String,
        val path: String,
        val expiresAt: Long,
        val secure: Boolean,
        val httpOnly: Boolean,
        val hostOnly: Boolean
    ) {
        fun toOkHttpCookie(): Cookie {
            val builder = Cookie.Builder()
                .name(name)
                .value(value)
                .path(path.ifBlank { "/" })
                .expiresAt(expiresAt)
            if (hostOnly) builder.hostOnlyDomain(domain) else builder.domain(domain)
            if (secure) builder.secure()
            if (httpOnly) builder.httpOnly()
            return builder.build()
        }

        companion object {
            fun fromOkHttp(c: Cookie): StoredCookie = StoredCookie(
                name = c.name,
                value = c.value,
                domain = c.domain,
                path = c.path,
                expiresAt = c.expiresAt,
                secure = c.secure,
                httpOnly = c.httpOnly,
                hostOnly = c.hostOnly
            )
        }
    }

    init {
        restorePersistedCookies()
    }

    private val cookieJar: CookieJar = createCookieJar(cookieCache) { persistCookies() }

    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .writeTimeout(18, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    internal val fastProbeClient: OkHttpClient = httpClient.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .writeTimeout(8, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .build()

    internal val netDiagClient: OkHttpClient by lazy {
        fastProbeClient.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .callTimeout(7, TimeUnit.SECONDS)
            .build()
    }

    internal val netDiagNoRedirectClient: OkHttpClient by lazy {
        netDiagClient.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    internal fun baseUrl(): String =
        store.configFlow.value.baseUrl.trim().trimEnd('/').ifEmpty { DEFAULT_ZJU_BASE }

    private fun rootHostKey(host: String): String {
        return if (host.endsWith("zju.edu.cn")) "zju.edu.cn" else host
    }

    private fun createCookieJar(
        targetMap: ConcurrentHashMap<String, MutableList<Cookie>>,
        onUpdated: (() -> Unit)? = null
    ): CookieJar = object : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            if (cookies.isEmpty()) return
            val hostKey = rootHostKey(url.host)
            val bucket = targetMap.getOrPut(hostKey) { mutableListOf() }
            val now = System.currentTimeMillis()
            var meaningfulChange = false
            synchronized(bucket) {
                for (incoming in cookies) {
                    val existingIdx = bucket.indexOfFirst {
                        it.name == incoming.name &&
                            it.domain == incoming.domain &&
                            it.path == incoming.path
                    }
                    val existing = if (existingIdx >= 0) bucket[existingIdx] else null
                    if (existingIdx >= 0) {
                        bucket.removeAt(existingIdx)
                    }
                    if (incoming.expiresAt > now && incoming.value.isNotEmpty()) {
                        bucket.add(incoming)
                        if (existing == null ||
                            existing.value != incoming.value ||
                            existing.secure != incoming.secure ||
                            existing.httpOnly != incoming.httpOnly ||
                            kotlin.math.abs(incoming.expiresAt - existing.expiresAt) > COOKIE_PERSIST_EXPIRY_DELTA_MS
                        ) {
                            meaningfulChange = true
                        }
                    } else if (existing != null) {
                        meaningfulChange = true
                    }
                }
            }
            if (meaningfulChange) {
                onUpdated?.invoke()
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val hostKey = rootHostKey(url.host)
            val bucket = targetMap[hostKey] ?: return emptyList()
            val now = System.currentTimeMillis()
            val result = mutableListOf<Cookie>()
            synchronized(bucket) {
                var hasExpired = false
                for (cookie in bucket) {
                    if (cookie.expiresAt <= now) {
                        hasExpired = true
                    } else if (cookie.matches(url)) {
                        result.add(cookie)
                    }
                }
                if (hasExpired) {
                    val iter = bucket.iterator()
                    while (iter.hasNext()) {
                        if (iter.next().expiresAt <= now) iter.remove()
                    }
                }
            }
            return result
        }
    }

    private fun serializeCookieMap(map: ConcurrentHashMap<String, MutableList<Cookie>>): String {
        return try {
            val snapshot = mutableMapOf<String, List<StoredCookie>>()
            for ((k, v) in map) {
                synchronized(v) {
                    snapshot[k] = v.map { StoredCookie.fromOkHttp(it) }
                }
            }
            if (snapshot.isEmpty()) "" else gson.toJson(snapshot)
        } catch (_: Exception) {
            ""
        }
    }

    private fun loadCookiesJsonIntoMap(
        raw: String,
        targetMap: ConcurrentHashMap<String, MutableList<Cookie>>
    ) {
        if (raw.isBlank()) return
        try {
            val now = System.currentTimeMillis()
            val type = object : TypeToken<Map<String, List<StoredCookie>>>() {}.type
            val parsed: Map<String, List<StoredCookie>> = gson.fromJson(raw, type) ?: return
            for ((k, list) in parsed) {
                val normalizedKey = rootHostKey(k)
                val restored = list.mapNotNull {
                    runCatching { it.toOkHttpCookie() }.getOrNull()
                }.filter { it.expiresAt > now }
                if (restored.isNotEmpty()) {
                    val bucket = targetMap.getOrPut(normalizedKey) { mutableListOf() }
                    synchronized(bucket) {
                        for (c in restored) {
                            bucket.removeAll {
                                it.name == c.name && it.domain == c.domain && it.path == c.path
                            }
                            bucket.add(c)
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun snapshotCookiesJson(): String = serializeCookieMap(cookieCache)

    internal fun persistCookies() {
        try {
            val json = snapshotCookiesJson()
            if (json.isEmpty()) return
            val ownerId = cookieCacheOwnerAccountId
            val activeId = store.activeAccountIdFlow.value
            if (ownerId.isNotBlank() && ownerId == activeId) {
                store.saveCookiesForAccount(ownerId, json, updateLastUsed = false)
            }
        } catch (_: Exception) {
        }
    }

    private fun loadCookiesJsonIntoCache(raw: String, ownerAccountId: String) {
        cookieCacheOwnerAccountId = ""
        cookieCache.clear()
        loadCookiesJsonIntoMap(raw, cookieCache)
        cookieCacheOwnerAccountId = ownerAccountId
    }

    private fun restorePersistedCookies() {
        loadCookiesJsonIntoCache(store.loadActiveAccountSerializedCookies(), store.activeAccountIdFlow.value)
    }

    fun clearExamCaches() {
        zhiyunJumpCache.clear()
        synchronized(examCacheLock) {
            examCourseCacheOwnerId = ""
            examCourseCacheTimeMs = 0L
            examCourseCache = emptyList()
            lastExamSweepOwnerId = ""
            lastExamSweepTimeMs = 0L
            lastExamTodosOwnerId = ""
            lastExamTodosTimeMs = 0L
            cachedActiveExamsSnapshot = emptyList()
        }
    }

    fun clearCookies() {
        cookieCache.clear()
        cookieCacheOwnerAccountId = ""
        clearExamCaches()
        store.clearLegacySerializedCookies()
    }

    /**
     * 网络切换/恢复时驱逐 OkHttp 闲置连接池中的旧网卡半开 Socket，确保首轮补偿巡检立刻走新链路
     */
    fun evictIdleConnections() {
        runCatching { httpClient.connectionPool.evictAll() }
        runCatching { fastProbeClient.connectionPool.evictAll() }
    }

    /**
     * 读取当前登录用户在学在浙大上的真实学号与姓名（失败时安全返回空串）
     */
    private fun fetchCurrentUserIdentityWithClient(targetClient: OkHttpClient): Pair<String, String> {
        val urls = listOf(
            "${baseUrl()}/api/profile",
            "${baseUrl()}/api/users/me"
        )
        for (url in urls) {
            val body = runCatching { executeAuthedGetJsonWithClient(targetClient, url) }.getOrNull() ?: continue
            val root = runCatching { JsonParser.parseString(body).takeIf { it.isJsonObject }?.asJsonObject }.getOrNull()
                ?: continue
            val sid = root.optString("user_no")
                .ifBlank { root.optString("student_no") }
                .ifBlank { root.optString("username") }
                .trim()
            val name = root.optString("name").trim()
            if (sid.isNotBlank() || name.isNotBlank()) {
                return sid to name
            }
        }
        return "" to ""
    }

    /**
     * 合并校验会话在线状态与真实身份，减少登录/切换时的重复网络往返
     */
    private fun verifyIdentityAndAlive(targetClient: OkHttpClient): Triple<Boolean, String, String> {
        val (sid, name) = fetchCurrentUserIdentityWithClient(targetClient)
        if (sid.isNotBlank() && name.isNotBlank()) {
            return Triple(true, sid, name)
        }
        val alive = verifySessionAliveWithClient(targetClient)
        return Triple(alive, sid, name)
    }

    internal fun saveOutgoingActiveCookiesIfNeeded(nextAccountId: String) {
        val outgoingId = store.activeAccountIdFlow.value
        val outgoingJson = snapshotCookiesJson()
        if (outgoingId.isNotBlank() &&
            outgoingId != nextAccountId &&
            cookieCacheOwnerAccountId == outgoingId &&
            outgoingJson.isNotBlank()
        ) {
            store.saveCookiesForAccount(outgoingId, outgoingJson, updateLastUsed = false)
        }
    }

    /**
     * 快捷切换至已保存账号：在隔离句柄中校验 Cookie 与学号一致性，防止跨账号污染；
     * 若当前处于「上课期间轮询」模式，则在后台异步刷新新账号课表，不阻塞切换速度。
     */
    suspend fun switchToSavedAccount(accountId: String): Result<String> = withContext(Dispatchers.IO) {
        backgroundScheduleSyncJob?.cancel()
        val switchRes = loginMutex.withLock {
            try {
                saveOutgoingActiveCookiesIfNeeded(accountId)
                val target = store.getStoredAccount(accountId)
                    ?: return@withLock Result.failure(IllegalStateException("未找到该已保存账号"))

                if (target.cookiesJson.isNotBlank()) {
                    val handle = createIsolatedHandle(target)
                    val (alive, detectedSid, detectedName) = verifyIdentityAndAlive(handle.client)
                    val identityMismatch = target.studentId.isNotBlank() &&
                        detectedSid.isNotBlank() &&
                        !detectedSid.equals(target.studentId, ignoreCase = true)

                    if (alive && !identityMismatch) {
                        val finalJson = serializeHandleCookies(handle)
                        val summary = store.upsertSavedAccount(
                            accountId = target.accountId,
                            studentId = target.studentId.ifBlank { detectedSid },
                            displayName = detectedName.ifBlank { target.displayName },
                            password = null,
                            cookiesJson = finalJson,
                            setAsActive = true
                        )
                        loadCookiesJsonIntoCache(finalJson, summary.accountId)
                        onAccountAuthRecovered?.invoke(summary.accountId)
                        return@withLock Result.success("已切换至账号 ${summary.primaryLabel}")
                    }

                    if (identityMismatch) {
                        // 自愈旧版 v1.6.0 可能产生的跨账号 Cookie/姓名串号污染
                        store.clearCookiesForAccount(target.accountId, clearDisplayName = true)
                    }
                }

                if (target.studentId.isNotBlank() && target.password.isNotEmpty()) {
                    val (reloginRes, outcome) = performCasLoginDetailed(target.studentId, target.password)
                    if (reloginRes.isFailure) {
                        when (outcome) {
                            is CasHandshakeOutcome.DefinitiveAuthError ->
                                handleBackgroundAuthFailure(target, outcome.reason, isDefinitiveAuthRejection = true)
                            is CasHandshakeOutcome.OtherAuthError ->
                                handleBackgroundAuthFailure(target, outcome.reason, isDefinitiveAuthRejection = false)
                            is CasHandshakeOutcome.NetworkError, CasHandshakeOutcome.Success -> Unit
                        }
                    }
                    return@withLock reloginRes.map {
                        val label = store.getStoredAccount(target.accountId)?.toSummary()?.primaryLabel
                            ?: target.toSummary().primaryLabel
                        "已切换并重新登录 $label"
                    }
                }

                store.clearCookiesForAccount(target.accountId, clearDisplayName = false)
                store.activateStoredAccount(target.accountId)
                loadCookiesJsonIntoCache("", target.accountId)
                Result.failure(
                    IllegalStateException("已切换至 ${target.toSummary().primaryLabel}，但登录会话已过期或异常，请使用「网页登录」刷新")
                )
            } catch (e: Exception) {
                Result.failure(IllegalStateException("切换账号异常：${e.message ?: "未知错误"}"))
            }
        }
        if (switchRes.isSuccess) {
            triggerBackgroundScheduleSyncIfNeeded(accountId)
        }
        switchRes
    }

    fun cancelBackgroundSync() {
        backgroundScheduleSyncJob?.cancel()
        backgroundScheduleSyncJob = null
    }

    private fun triggerBackgroundScheduleSyncIfNeeded(expectedAccountId: String) {
        if (store.configFlow.value.pollingScheduleMode != PollingScheduleMode.CLASS_TIME_WINDOW) return
        if (expectedAccountId.isBlank()) return
        backgroundScheduleSyncJob?.cancel()
        backgroundScheduleSyncJob = backgroundScope.launch {
            if (store.activeAccountIdFlow.value != expectedAccountId) return@launch
            runCatching { syncCurrentSemesterSchedules(expectedAccountId = expectedAccountId) }
        }
    }

    /**
     * 方式一：浙大通行证学号 + 密码直连登录（完整对齐 5dbwat4/login-ZJU src/courses.ts + src/zjuam.ts）
     */
    suspend fun loginWithZjuCas(
        studentId: String,
        password: String
    ): Result<String> = withContext(Dispatchers.IO) {
        backgroundScheduleSyncJob?.cancel()
        val res = loginMutex.withLock {
            performCasLoginInternal(studentId, password)
        }
        if (res.isSuccess) {
            triggerBackgroundScheduleSyncIfNeeded(store.activeAccountIdFlow.value)
        }
        res
    }

    enum class SessionProbeResult {
        ALIVE,
        EXPIRED,
        NETWORK_ERROR
    }

    private sealed interface GetJsonOutcome {
        data class Success(val body: String) : GetJsonOutcome
        data object AuthExpired : GetJsonOutcome
        data class TransientError(val message: String, val httpCode: Int = 0) : GetJsonOutcome
    }

    internal sealed interface CasHandshakeOutcome {
        data object Success : CasHandshakeOutcome
        data class DefinitiveAuthError(val reason: String) : CasHandshakeOutcome
        data class OtherAuthError(val reason: String) : CasHandshakeOutcome
        data class NetworkError(val reason: String) : CasHandshakeOutcome
    }

    private fun handleBackgroundAuthFailure(
        record: SecurePrefsStore.StoredAccountRecord,
        reason: String,
        isDefinitiveAuthRejection: Boolean
    ) {
        val transition = store.recordAccountAuthFailure(
            accountId = record.accountId,
            reason = reason,
            isDefinitiveAuthRejection = isDefinitiveAuthRejection
        ) ?: return
        val maskedId = DiagnosticLogExporter.maskStudentId(record.accountId)
        val tagDesc = if (isDefinitiveAuthRejection) {
            "明确鉴权拒登 ${transition.consecutiveDefinitiveFailures}/${SecurePrefsStore.DEFINITIVE_AUTH_FAILURE_THRESHOLD}"
        } else {
            "会话失败 ${transition.consecutiveFailures}/${SecurePrefsStore.GENERAL_AUTH_FAILURE_THRESHOLD}"
        }
        DiagnosticLogBuffer.log(
            "AUTH",
            "账号 $maskedId $tagDesc（熔断=${transition.needsRelogin}）：${transition.reason}"
        )
        if (transition.newlyTripped) {
            val label = store.getStoredAccount(record.accountId)?.toSummary()?.primaryLabel
                ?: record.toSummary().primaryLabel
            onAccountNeedsRelogin?.invoke(record.accountId, label, transition.reason)
        }
    }

    private suspend fun performCasLoginInternal(
        studentId: String,
        password: String
    ): Result<String> {
        val (res, _) = performCasLoginDetailed(studentId, password)
        return res
    }

    private suspend fun performCasLoginDetailed(
        studentId: String,
        password: String
    ): Pair<Result<String>, CasHandshakeOutcome> {
        try {
            val cleanId = studentId.trim()
            if (cleanId.isEmpty() || password.isEmpty()) {
                val err = CasHandshakeOutcome.OtherAuthError("请先填写浙大学号与统一身份认证密码")
                return Result.failure<String>(IllegalArgumentException(err.reason)) to err
            }

            // 全程在独立隔离句柄内认证，绝不触碰当前已登录账号的 cookieCache 或金库 Cookie
            val handle = createFreshIsolatedHandle(cleanId)
            when (val handshake = executeCasSsoHandshake(handle, cleanId, password)) {
                CasHandshakeOutcome.Success -> Unit
                is CasHandshakeOutcome.DefinitiveAuthError ->
                    return Result.failure<String>(IllegalStateException(handshake.reason)) to handshake
                is CasHandshakeOutcome.OtherAuthError ->
                    return Result.failure<String>(IllegalStateException(handshake.reason)) to handshake
                is CasHandshakeOutcome.NetworkError ->
                    return Result.failure<String>(IllegalStateException("直连登录异常：${handshake.reason}")) to handshake
            }

            // 阶段 4：校验学在浙大 API 会话真实生效及学号一致性后，才原子切换当前活跃账号
            val (alive, detectedSid, detectedName) = verifyIdentityAndAlive(handle.client)
            if (!alive) {
                val err = CasHandshakeOutcome.OtherAuthError("通行证已认证但学在浙大会话建立失败，请尝试右侧「网页登录」")
                return Result.failure<String>(IllegalStateException(err.reason)) to err
            }
            if (detectedSid.isNotBlank() && !detectedSid.equals(cleanId, ignoreCase = true)) {
                val err = CasHandshakeOutcome.OtherAuthError("登录身份校验不一致（期望 $cleanId，实际返回 $detectedSid），请重试")
                return Result.failure<String>(IllegalStateException(err.reason)) to err
            }

            saveOutgoingActiveCookiesIfNeeded(cleanId)
            val savedCookiesJson = serializeHandleCookies(handle)
            val summary = store.upsertSavedAccount(
                accountId = cleanId,
                studentId = cleanId,
                displayName = detectedName,
                password = password,
                cookiesJson = savedCookiesJson,
                setAsActive = true
            )
            loadCookiesJsonIntoCache(savedCookiesJson, summary.accountId)
            onAccountAuthRecovered?.invoke(summary.accountId)
            return Result.success("浙大通行证直连登录成功（${summary.primaryLabel}）") to CasHandshakeOutcome.Success
        } catch (io: IOException) {
            val err = CasHandshakeOutcome.NetworkError(io.message ?: "网络连接失败")
            return Result.failure<String>(IllegalStateException("直连登录异常：${err.reason}")) to err
        } catch (e: Exception) {
            val err = CasHandshakeOutcome.OtherAuthError(e.message ?: "网络连接失败")
            return Result.failure<String>(IllegalStateException("直连登录异常：${err.reason}")) to err
        }
    }

    /**
     * 方式二：从独立全屏 WebLoginActivity 导入 Cookie（全程使用隔离句柄校验，避免污染现有账号）
     */
    suspend fun importWebViewCookies(
        coursesCookieHeader: String,
        identityCookieHeader: String? = null,
        zjuamCookieHeader: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        backgroundScheduleSyncJob?.cancel()
        var importedAccountId: String? = null
        val importRes = loginMutex.withLock {
            try {
                val baseHttpUrl = baseUrl().toHttpUrlOrNull()
                    ?: return@withLock Result.failure(IllegalArgumentException("无效的学在浙大域名"))

                val handle = createFreshIsolatedHandle("web_import")
                var importedCount = ingestRawCookieHeaderIntoMap(handle.cookies, baseHttpUrl, coursesCookieHeader)
                identityCookieHeader?.let { hdr ->
                    "https://identity.zju.edu.cn".toHttpUrlOrNull()?.let { u ->
                        importedCount += ingestRawCookieHeaderIntoMap(handle.cookies, u, hdr)
                    }
                }
                zjuamCookieHeader?.let { hdr ->
                    "https://zjuam.zju.edu.cn".toHttpUrlOrNull()?.let { u ->
                        importedCount += ingestRawCookieHeaderIntoMap(handle.cookies, u, hdr)
                    }
                }

                if (importedCount == 0) {
                    return@withLock Result.failure(IllegalStateException("尚未读取到网页会话 Cookie"))
                }

                val (alive, detectedSid, detectedName) = verifyIdentityAndAlive(handle.client)
                if (!alive) {
                    return@withLock Result.failure(
                        IllegalStateException("尚未完成学在浙大登录，请先在网页中登录进入学在浙大主页")
                    )
                }

                val accountKey = detectedSid.ifBlank { "web_${System.currentTimeMillis() % 100000}" }
                saveOutgoingActiveCookiesIfNeeded(accountKey)
                val newCookiesJson = serializeHandleCookies(handle)
                val summary = store.upsertSavedAccount(
                    accountId = accountKey,
                    studentId = detectedSid,
                    displayName = detectedName,
                    password = null,
                    cookiesJson = newCookiesJson,
                    setAsActive = true
                )
                loadCookiesJsonIntoCache(newCookiesJson, summary.accountId)
                onAccountAuthRecovered?.invoke(summary.accountId)
                importedAccountId = summary.accountId
                Result.success("网页登录成功（${summary.primaryLabel}）")
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
        val targetAccountId = importedAccountId
        if (importRes.isSuccess && !targetAccountId.isNullOrBlank()) {
            triggerBackgroundScheduleSyncIfNeeded(targetAccountId)
        }
        importRes
    }

    private fun ingestRawCookieHeaderIntoMap(
        targetMap: ConcurrentHashMap<String, MutableList<Cookie>>,
        url: HttpUrl,
        rawHeader: String
    ): Int {
        if (rawHeader.isBlank()) return 0
        val hostKey = rootHostKey(url.host)
        val bucket = targetMap.getOrPut(hostKey) { mutableListOf() }
        val farFuture = System.currentTimeMillis() + TimeUnit.DAYS.toMillis(30)
        var count = 0
        synchronized(bucket) {
            for (part in rawHeader.split(";")) {
                val trimmed = part.trim()
                val eq = trimmed.indexOf('=')
                if (eq <= 0) continue
                val name = trimmed.substring(0, eq).trim()
                val value = trimmed.substring(eq + 1).trim()
                if (name.isEmpty() || value.isEmpty()) continue
                val isGlobalZjuSso = name == "iPlanetDirectoryPro" && url.host.endsWith("zju.edu.cn")
                val targetDomain = if (isGlobalZjuSso) "zju.edu.cn" else url.host
                bucket.removeAll { it.name == name && (it.domain == url.host || it.domain == targetDomain) }
                val builder = Cookie.Builder()
                    .name(name)
                    .value(value)
                    .path("/")
                    .expiresAt(farFuture)
                if (isGlobalZjuSso) {
                    builder.domain("zju.edu.cn")
                } else {
                    builder.hostOnlyDomain(url.host)
                }
                if (url.isHttps) builder.secure()
                bucket.add(builder.build())
                count++
            }
        }
        return count
    }

    private fun probeSessionAliveStateWithClient(targetClient: OkHttpClient): SessionProbeResult {
        return try {
            val req = Request.Builder()
                .url("${baseUrl()}/api/todos?no-intercept=true")
                .header("User-Agent", USER_AGENT_DESKTOP)
                .header("Accept", "application/json")
                .header("X-Requested-With", "XMLHttpRequest")
                .get()
                .build()
            targetClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty().trimStart()
                classifySessionProbeHttp(
                    httpCode = resp.code,
                    finalHost = resp.request.url.host,
                    contentType = resp.header("Content-Type").orEmpty(),
                    bodyTrimmed = body
                )
            }
        } catch (_: IOException) {
            SessionProbeResult.NETWORK_ERROR
        } catch (_: Exception) {
            SessionProbeResult.NETWORK_ERROR
        }
    }

    /**
     * 并发检测当前主控/活跃账号以及全部其他已保存账号的在线状态：
     * - 有效账号自动清除历史失败计数与「需重登」告警
     * - 失效账号若存有密码会先静默尝试 CAS 续期；认证失败累计计数（首次变黄，达到 2次明确/5次一般阈值变红并弹常驻通知）
     * - 网络超时/429/5xx 瞬态异常绝不计入认证失败
     */
    suspend fun checkAllSavedAccountsOnlineStatus(): AllAccountsOnlineCheckReport = withContext(Dispatchers.IO) {
        val activeId = store.activeAccountIdFlow.value
        val accounts = store.savedAccountsFlow.value
        if (accounts.isEmpty()) {
            val emptyReport = AllAccountsOnlineCheckReport(
                activeAccountId = activeId,
                activeAlive = false,
                activeNetworkError = false,
                results = emptyList()
            )
            _onlineCheckEventsFlow.tryEmit(emptyReport)
            return@withContext emptyReport
        }

        val results = coroutineScope {
            accounts.map { summary ->
                async(Dispatchers.IO) {
                    val isActive = summary.accountId == activeId && activeId.isNotBlank()
                    if (isActive) {
                        checkActiveAccountOnlineStatus(activeId)
                    } else {
                        checkNonActiveAccountOnlineStatus(summary.accountId)
                    }
                }
            }.awaitAll()
        }

        val activeRes = results.firstOrNull { it.isActiveAccount }
        val report = AllAccountsOnlineCheckReport(
            activeAccountId = activeId,
            activeAlive = activeRes?.alive == true,
            activeNetworkError = activeRes?.networkError == true,
            results = results
        )
        _onlineCheckEventsFlow.tryEmit(report)
        report
    }

    private suspend fun checkActiveAccountOnlineStatus(activeId: String): AccountOnlineCheckResult {
        return when (probeSessionAliveStateWithClient(fastProbeClient)) {
            SessionProbeResult.ALIVE -> {
                if (store.clearAccountNeedsRelogin(activeId)) {
                    onAccountAuthRecovered?.invoke(activeId)
                }
                AccountOnlineCheckResult(accountId = activeId, isActiveAccount = true, alive = true)
            }
            SessionProbeResult.NETWORK_ERROR -> {
                AccountOnlineCheckResult(accountId = activeId, isActiveAccount = true, alive = false, networkError = true)
            }
            SessionProbeResult.EXPIRED -> {
                val rec = store.getStoredAccount(activeId)
                if (rec == null || rec.needsRelogin) {
                    AccountOnlineCheckResult(accountId = activeId, isActiveAccount = true, alive = false)
                } else {
                    val recovered = ensureAuthenticated()
                    AccountOnlineCheckResult(accountId = activeId, isActiveAccount = true, alive = recovered)
                }
            }
        }
    }

    private fun checkNonActiveAccountOnlineStatus(accountId: String): AccountOnlineCheckResult {
        val record = store.getStoredAccount(accountId)
            ?: return AccountOnlineCheckResult(accountId = accountId, isActiveAccount = false, alive = false)
        val handle = createIsolatedHandle(record)
        val probe = if (handle.cookies.isNotEmpty()) {
            probeSessionAliveStateWithClient(handle.client)
        } else {
            SessionProbeResult.EXPIRED
        }
        return when (probe) {
            SessionProbeResult.ALIVE -> {
                if (store.clearAccountNeedsRelogin(record.accountId)) {
                    onAccountAuthRecovered?.invoke(record.accountId)
                }
                AccountOnlineCheckResult(accountId = accountId, isActiveAccount = false, alive = true)
            }
            SessionProbeResult.NETWORK_ERROR -> {
                AccountOnlineCheckResult(accountId = accountId, isActiveAccount = false, alive = false, networkError = true)
            }
            SessionProbeResult.EXPIRED -> {
                val freshRec = store.getStoredAccount(accountId) ?: record
                if (freshRec.needsRelogin) {
                    return AccountOnlineCheckResult(accountId = accountId, isActiveAccount = false, alive = false)
                }
                if (freshRec.studentId.isBlank() || freshRec.password.isEmpty()) {
                    handleBackgroundAuthFailure(
                        freshRec,
                        "网页会话已过期，请重新登录",
                        isDefinitiveAuthRejection = false
                    )
                    return AccountOnlineCheckResult(accountId = accountId, isActiveAccount = false, alive = false)
                }
                handle.cookies.clear()
                when (val outcome = executeCasSsoHandshake(handle, freshRec.studentId, freshRec.password)) {
                    CasHandshakeOutcome.Success -> {
                        val (postOk, postSid, postName) = verifyIdentityAndAlive(handle.client)
                        val identityOk = freshRec.studentId.isBlank() ||
                            postSid.isBlank() ||
                            postSid.equals(freshRec.studentId, ignoreCase = true)
                        if (postOk && identityOk) {
                            persistHandleCookies(handle)
                            store.updateAccountDisplayNameIfBlank(freshRec.accountId, postName)
                            if (store.clearAccountNeedsRelogin(freshRec.accountId)) {
                                onAccountAuthRecovered?.invoke(freshRec.accountId)
                            }
                            AccountOnlineCheckResult(accountId = accountId, isActiveAccount = false, alive = true)
                        } else {
                            handleBackgroundAuthFailure(
                                freshRec,
                                "学在浙大会话建立失败，请重新登录",
                                isDefinitiveAuthRejection = false
                            )
                            AccountOnlineCheckResult(accountId = accountId, isActiveAccount = false, alive = false)
                        }
                    }
                    is CasHandshakeOutcome.DefinitiveAuthError -> {
                        handleBackgroundAuthFailure(freshRec, outcome.reason, isDefinitiveAuthRejection = true)
                        AccountOnlineCheckResult(accountId = accountId, isActiveAccount = false, alive = false)
                    }
                    is CasHandshakeOutcome.OtherAuthError -> {
                        handleBackgroundAuthFailure(freshRec, outcome.reason, isDefinitiveAuthRejection = false)
                        AccountOnlineCheckResult(accountId = accountId, isActiveAccount = false, alive = false)
                    }
                    is CasHandshakeOutcome.NetworkError -> {
                        AccountOnlineCheckResult(accountId = accountId, isActiveAccount = false, alive = false, networkError = true)
                    }
                }
            }
        }
    }

    suspend fun runNetworkConnectivityTest(
        networkTransportLabel: String
    ): NetworkConnectivityReport = runNetworkConnectivityTestImpl(networkTransportLabel)

    private suspend fun ensureAuthenticated(): Boolean {
        val activeId = store.activeAccountIdFlow.value
        if (activeId.isBlank()) return false
        when (probeSessionAliveStateWithClient(fastProbeClient)) {
            SessionProbeResult.ALIVE -> {
                if (store.clearAccountNeedsRelogin(activeId)) {
                    onAccountAuthRecovered?.invoke(activeId)
                }
                return true
            }
            SessionProbeResult.NETWORK_ERROR -> return false
            SessionProbeResult.EXPIRED -> Unit
        }
        return loginMutex.withLock {
            // 双检锁：防止切换账号期间旧账号重登把活跃账号切回去
            if (store.activeAccountIdFlow.value != activeId) return@withLock false
            when (probeSessionAliveStateWithClient(fastProbeClient)) {
                SessionProbeResult.ALIVE -> {
                    if (store.clearAccountNeedsRelogin(activeId)) {
                        onAccountAuthRecovered?.invoke(activeId)
                    }
                    return@withLock true
                }
                SessionProbeResult.NETWORK_ERROR -> return@withLock false
                SessionProbeResult.EXPIRED -> Unit
            }
            val rec = store.getStoredAccount(activeId) ?: return@withLock false
            // 熔断保护：已标记需重登时不再反复尝试 CAS，防止触发图形验证码
            if (rec.needsRelogin) return@withLock false
            if (rec.studentId.isNotBlank() && rec.password.isNotEmpty()) {
                val (res, outcome) = performCasLoginDetailed(rec.studentId, rec.password)
                if (res.isSuccess) {
                    true
                } else {
                    when (outcome) {
                        is CasHandshakeOutcome.DefinitiveAuthError ->
                            handleBackgroundAuthFailure(rec, outcome.reason, isDefinitiveAuthRejection = true)
                        is CasHandshakeOutcome.OtherAuthError ->
                            handleBackgroundAuthFailure(rec, outcome.reason, isDefinitiveAuthRejection = false)
                        is CasHandshakeOutcome.NetworkError, CasHandshakeOutcome.Success -> Unit
                    }
                    false
                }
            } else {
                handleBackgroundAuthFailure(rec, "网页会话已过期，请重新登录", isDefinitiveAuthRejection = false)
                false
            }
        }
    }

    internal fun hasZjuSsoCookieInMap(cookies: ConcurrentHashMap<String, MutableList<Cookie>>): Boolean {
        val zjuamUrl = "https://zjuam.zju.edu.cn/cas/login".toHttpUrlOrNull() ?: return false
        val now = System.currentTimeMillis()
        for ((_, bucket) in cookies) {
            synchronized(bucket) {
                if (bucket.any { it.expiresAt > now && it.matches(zjuamUrl) && it.name == "iPlanetDirectoryPro" && it.value.isNotBlank() }) {
                    return true
                }
            }
        }
        return false
    }

    /**
     * 核心轮询接口：GET /api/radar/rollcalls
     */
    suspend fun fetchActiveRollcalls(): Result<List<RollcallTask>> = withContext(Dispatchers.IO) {
        try {
            val ownerId = store.activeAccountIdFlow.value
            if (ownerId.isBlank()) {
                return@withContext Result.failure(IllegalStateException("请先登录学在浙大账号"))
            }
            val url = "${baseUrl()}/api/radar/rollcalls?api_version=1.1.0"
            val jsonBody = when (val first = executeAuthedGetJsonDetailedWithClient(httpClient, url)) {
                is GetJsonOutcome.Success -> first.body
                is GetJsonOutcome.TransientError ->
                    return@withContext Result.failure(IllegalStateException(first.message))
                GetJsonOutcome.AuthExpired -> {
                    if (!ensureAuthenticated()) {
                        return@withContext Result.failure(
                            IllegalStateException("学在浙大登录状态已过期，请重新登录")
                        )
                    }
                    if (store.activeAccountIdFlow.value != ownerId) {
                        return@withContext Result.success(emptyList())
                    }
                    when (val retry = executeAuthedGetJsonDetailedWithClient(httpClient, url)) {
                        is GetJsonOutcome.Success -> retry.body
                        is GetJsonOutcome.TransientError ->
                            return@withContext Result.failure(IllegalStateException(retry.message))
                        GetJsonOutcome.AuthExpired ->
                            return@withContext Result.failure(
                                IllegalStateException("无法获取学在浙大点名列表（会话无效或请求受限）")
                            )
                    }
                }
            }

            val root = JsonParser.parseString(jsonBody).asJsonObject
            val arr: JsonArray = when {
                root.has("rollcalls") && root.get("rollcalls").isJsonArray ->
                    root.getAsJsonArray("rollcalls")
                else -> JsonArray()
            }

            val parsedList = mutableListOf<RollcallTask>()
            for (elem in arr) {
                if (!elem.isJsonObject) continue
                val obj = elem.asJsonObject
                val rollcallId = obj.optLong("rollcall_id")
                    ?: obj.optLong("id")
                    ?: continue
                val courseId = obj.optLong("course_id") ?: 0L
                val isNumber = obj.optBool("is_number")
                val isRadar = obj.optBool("is_radar")
                val source = obj.optString("source")
                val rawType = obj.optString("type").ifBlank {
                    obj.optString("rollcall_type")
                }

                val status = obj.optString("status").ifBlank { "absent" }
                val statusName = obj.optString("status_name")
                val rollcallStatus = obj.optString("rollcall_status").ifBlank { "in_progress" }
                val isExpired = obj.optBool("is_expired")
                val rollcallTime = obj.optString("rollcall_time").ifBlank {
                    obj.optString("created_at")
                }

                parsedList.add(
                    RollcallTask(
                        rollcallId = rollcallId,
                        courseId = courseId,
                        courseTitle = obj.optString("course_title").ifBlank { "未知课程 (#$courseId)" },
                        title = obj.optString("title").ifBlank { "课堂签到" },
                        teacherName = obj.optString("created_by_name").ifBlank {
                            obj.optString("instructor_name")
                        },
                        status = status,
                        statusName = statusName,
                        rollcallStatus = rollcallStatus,
                        isRadar = isRadar,
                        isNumber = isNumber,
                        isExpired = isExpired,
                        source = source,
                        rollcallTime = rollcallTime,
                        rawType = rawType
                    )
                )
            }

            if (store.activeAccountIdFlow.value != ownerId) {
                return@withContext Result.success(emptyList())
            }
            Result.success(parsedList)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * 双通道探测学在浙大（TronAlarm）进行中的课程考试 / 随堂测试：
     * 1. 每轮 1 次轻量请求 GET /api/todos?no-intercept=true 捕获待办考试/测试
     * 2. 每 60s（或手动巡检）按本学期在读课程并行扫描 GET /api/courses/{courseId}/exam-list，兜底未及时进入 todo 的课堂小测
     */
    suspend fun fetchActiveExams(forceFullSweep: Boolean = false): Result<List<ExamTask>> = withContext(Dispatchers.IO) {
        try {
            val ownerId = store.activeAccountIdFlow.value
            if (ownerId.isBlank()) {
                return@withContext Result.failure(IllegalStateException("请先登录学在浙大账号"))
            }

            if (!forceFullSweep) {
                val throttledSnapshot = synchronized(examCacheLock) {
                    if (lastExamTodosOwnerId == ownerId &&
                        (System.currentTimeMillis() - lastExamTodosTimeMs) < EXAM_TODOS_MIN_INTERVAL_MS
                    ) {
                        cachedActiveExamsSnapshot
                    } else {
                        null
                    }
                }
                if (throttledSnapshot != null) {
                    return@withContext Result.success(throttledSnapshot)
                }
            }

            // Step 1: 轻量拉取待办列表
            val todosUrl = "${baseUrl()}/api/todos?no-intercept=true"
            val todosBody: String? = when (val firstTodos = executeAuthedGetJsonDetailedWithClient(httpClient, todosUrl)) {
                is GetJsonOutcome.Success -> firstTodos.body
                is GetJsonOutcome.TransientError ->
                    return@withContext Result.failure(IllegalStateException(firstTodos.message))
                GetJsonOutcome.AuthExpired -> {
                    if (!ensureAuthenticated()) {
                        return@withContext Result.failure(IllegalStateException("学在浙大登录状态已过期，请重新登录"))
                    }
                    if (store.activeAccountIdFlow.value != ownerId) {
                        return@withContext Result.success(emptyList())
                    }
                    (executeAuthedGetJsonDetailedWithClient(httpClient, todosUrl) as? GetJsonOutcome.Success)?.body
                }
            }

            data class TodoExamHint(
                val examId: Long,
                val courseId: Long,
                val courseName: String,
                val title: String,
                val endTimeIso: String
            )

            val todoHints = mutableListOf<TodoExamHint>()
            if (!todosBody.isNullOrBlank()) {
                val root = runCatching { JsonParser.parseString(todosBody).asJsonObject }.getOrNull()
                val arr = root?.get("todo_list")?.takeIf { it.isJsonArray }?.asJsonArray
                arr?.forEach { elem ->
                    if (!elem.isJsonObject) return@forEach
                    val obj = elem.asJsonObject
                    if (!ExamTask.isExamTodoType(obj.optString("type"))) return@forEach
                    val isStudentStr = obj.optString("is_student")
                    if (isStudentStr.equals("false", ignoreCase = true)) return@forEach
                    if (obj.optBool("is_locked")) return@forEach
                    val examId = obj.optLong("id") ?: return@forEach
                    val courseId = obj.optLong("course_id") ?: 0L
                    todoHints.add(
                        TodoExamHint(
                            examId = examId,
                            courseId = courseId,
                            courseName = obj.optString("course_name"),
                            title = obj.optString("title"),
                            endTimeIso = obj.optString("end_time")
                        )
                    )
                }
            }

            if (store.activeAccountIdFlow.value != ownerId) {
                return@withContext Result.success(emptyList())
            }

            // Step 2: 决定本轮需要扫描 exam-list 的课程集合
            val nowMs = System.currentTimeMillis()
            val shouldSweepAll = synchronized(examCacheLock) {
                forceFullSweep ||
                    lastExamSweepOwnerId != ownerId ||
                    (nowMs - lastExamSweepTimeMs) >= EXAM_FULL_SWEEP_INTERVAL_MS
            }

            val cachedCourses: List<CourseBrief> = if (shouldSweepAll) {
                val validCache = synchronized(examCacheLock) {
                    if (examCourseCacheOwnerId == ownerId &&
                        examCourseCache.isNotEmpty() &&
                        (nowMs - examCourseCacheTimeMs) < EXAM_COURSE_CACHE_TTL_MS
                    ) {
                        examCourseCache
                    } else {
                        null
                    }
                }
                val loaded = validCache ?: run {
                    val res = fetchCurrentTermTronCoursesInternal()
                    if (store.activeAccountIdFlow.value != ownerId) {
                        return@withContext Result.success(emptyList())
                    }
                    val briefs = res.getOrNull()?.map { it.brief }.orEmpty()
                    if (briefs.isNotEmpty()) {
                        store.recordKnownCourseNames(briefs.map { it.courseId to it.name })
                        synchronized(examCacheLock) {
                            examCourseCacheOwnerId = ownerId
                            examCourseCacheTimeMs = System.currentTimeMillis()
                            examCourseCache = briefs
                        }
                    }
                    briefs
                }
                synchronized(examCacheLock) {
                    lastExamSweepOwnerId = ownerId
                    lastExamSweepTimeMs = System.currentTimeMillis()
                }
                loaded
            } else {
                synchronized(examCacheLock) {
                    if (examCourseCacheOwnerId == ownerId) examCourseCache else emptyList()
                }
            }

            val courseTitleMap = mutableMapOf<Long, String>()
            cachedCourses.forEach { courseTitleMap[it.courseId] = it.name }
            todoHints.forEach { h ->
                if (h.courseId > 0L && h.courseName.isNotBlank()) {
                    courseTitleMap.putIfAbsent(h.courseId, h.courseName)
                }
            }

            val targetCourseIds = buildSet {
                todoHints.forEach { if (it.courseId > 0L) add(it.courseId) }
                if (shouldSweepAll) {
                    cachedCourses.forEach { add(it.courseId) }
                }
            }.toList()

            // Step 3: 并行扫描目标课程的 /api/courses/{cid}/exam-list（每批最多 4 并发）
            val examMap = linkedMapOf<Long, ExamTask>()
            for (batch in targetCourseIds.chunked(4)) {
                if (store.activeAccountIdFlow.value != ownerId) {
                    return@withContext Result.success(emptyList())
                }
                val batchResults = coroutineScope {
                    batch.map { cid ->
                        async(Dispatchers.IO) {
                            val listBody = executeAuthedGetJson("${baseUrl()}/api/courses/$cid/exam-list")
                                ?: return@async emptyList<ExamTask>()
                            val root = runCatching { JsonParser.parseString(listBody).asJsonObject }.getOrNull()
                                ?: return@async emptyList<ExamTask>()
                            val examsArr = root.get("exams")?.takeIf { it.isJsonArray }?.asJsonArray
                                ?: return@async emptyList<ExamTask>()
                            val courseName = courseTitleMap[cid].orEmpty().ifBlank { "课程 #$cid" }
                            examsArr.mapNotNull { el ->
                                if (!el.isJsonObject) return@mapNotNull null
                                val obj = el.asJsonObject
                                val examId = obj.optLong("id") ?: return@mapNotNull null
                                val published = if (obj.has("published") && !obj.get("published").isJsonNull) {
                                    obj.optBool("published")
                                } else {
                                    true
                                }
                                val subCount = obj.optLong("submission_count")?.toInt()
                                    ?: obj.get("exam_submissions")?.takeIf { it.isJsonArray }?.asJsonArray?.size()
                                    ?: 0
                                val task = ExamTask(
                                    examId = examId,
                                    courseId = cid,
                                    courseTitle = courseName,
                                    title = obj.optString("title").ifBlank { "课程考试 #$examId" },
                                    startTimeIso = obj.optString("start_time"),
                                    endTimeIso = obj.optString("end_time"),
                                    isPublished = published,
                                    isStarted = obj.optBool("is_started"),
                                    isInProgress = obj.optBool("is_in_progress"),
                                    isClosed = obj.optBool("is_closed"),
                                    submissionCount = subCount
                                )
                                if (task.isActiveNow) task else null
                            }
                        }
                    }.awaitAll()
                }
                batchResults.flatten().forEach { examMap[it.examId] = it }
            }

            // Step 4: 对 todo 中出现但未在 exam-list 命中的考试，兜底查询 /api/exams/{id} 与 /submissions
            for (hint in todoHints) {
                if (store.activeAccountIdFlow.value != ownerId) {
                    return@withContext Result.success(emptyList())
                }
                if (examMap.containsKey(hint.examId)) continue
                val detailBody = executeAuthedGetJson("${baseUrl()}/api/exams/${hint.examId}") ?: continue
                val obj = runCatching { JsonParser.parseString(detailBody).asJsonObject }.getOrNull() ?: continue
                val published = if (obj.has("published") && !obj.get("published").isJsonNull) {
                    obj.optBool("published")
                } else {
                    true
                }
                val subBody = executeAuthedGetJson("${baseUrl()}/api/exams/${hint.examId}/submissions")
                val subCount = if (!subBody.isNullOrBlank()) {
                    runCatching {
                        JsonParser.parseString(subBody).asJsonObject
                            .get("submissions")?.takeIf { it.isJsonArray }?.asJsonArray?.size() ?: 0
                    }.getOrDefault(0)
                } else {
                    obj.optLong("submission_count")?.toInt() ?: 0
                }
                val task = ExamTask(
                    examId = hint.examId,
                    courseId = hint.courseId,
                    courseTitle = hint.courseName.ifBlank { courseTitleMap[hint.courseId].orEmpty() }.ifBlank { "课程 #${hint.courseId}" },
                    title = obj.optString("title").ifBlank { hint.title }.ifBlank { "课程考试 #${hint.examId}" },
                    startTimeIso = obj.optString("start_time"),
                    endTimeIso = obj.optString("end_time").ifBlank { hint.endTimeIso },
                    isPublished = published,
                    isStarted = obj.optBool("is_started"),
                    isInProgress = obj.optBool("is_in_progress"),
                    isClosed = obj.optBool("is_closed"),
                    submissionCount = subCount
                )
                if (task.isActiveNow) {
                    examMap[task.examId] = task
                }
            }

            if (store.activeAccountIdFlow.value != ownerId) {
                return@withContext Result.success(emptyList())
            }
            val sortedExams = examMap.values.sortedWith(
                compareBy<ExamTask> { it.isSubmitted }.thenBy { it.endTimeIso }
            )
            synchronized(examCacheLock) {
                lastExamTodosOwnerId = ownerId
                lastExamTodosTimeMs = System.currentTimeMillis()
                cachedActiveExamsSnapshot = sortedExams
            }
            Result.success(sortedExams)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * 查询指定点名的全班实时签到人数与总人数（通过学生端 /api/rollcall/{id}/student_rollcalls），
     * 供「等待全班已签比例/人数达标后再自动签到」门槛判断使用。
     */
    suspend fun fetchRollcallAttendanceProgress(rollcallId: Long): RollcallAttendanceProgress? =
        withContext(Dispatchers.IO) {
            if (rollcallId <= 0L) return@withContext null
            val ownerId = store.activeAccountIdFlow.value
            if (ownerId.isBlank()) return@withContext null
            val url = "${baseUrl()}/api/rollcall/$rollcallId/student_rollcalls"
            val body = when (val first = executeAuthedGetJsonDetailedWithClient(fastProbeClient, url)) {
                is GetJsonOutcome.Success -> first.body
                is GetJsonOutcome.TransientError -> return@withContext null
                GetJsonOutcome.AuthExpired -> {
                    if (!ensureAuthenticated()) return@withContext null
                    if (store.activeAccountIdFlow.value != ownerId) return@withContext null
                    (executeAuthedGetJsonDetailedWithClient(fastProbeClient, url) as? GetJsonOutcome.Success)?.body
                        ?: return@withContext null
                }
            }
            val selfSid = store.configFlow.value.studentId.trim()
            parseRollcallAttendanceProgressJson(body, selfStudentId = selfSid)
        }

    suspend fun resolveZhiyunClassroomWebUrl(
        courseTitle: String,
        teacherName: String = "",
        bearerTokenOverride: String? = null
    ): ZhiyunJumpResult = resolveZhiyunClassroomWebUrlImpl(courseTitle, teacherName, bearerTokenOverride)

    fun extractZhiyunBearerTokenFromCookieHeader(rawCookieHeader: String?): String? =
        extractZhiyunBearerTokenFromCookieHeaderImpl(rawCookieHeader)

    /**
     * 获取严格过滤后的「本学期在读课程」列表（自动剔除往年未结课历史课程与跨年常驻公开课）
     */
    suspend fun fetchMyCourses(): Result<List<CourseBrief>> = withContext(Dispatchers.IO) {
        val ownerId = store.activeAccountIdFlow.value
        val res = fetchCurrentTermTronCoursesInternal().map { list -> list.map { it.brief } }
        if (res.isSuccess && ownerId.isNotBlank()) {
            if (store.activeAccountIdFlow.value != ownerId) {
                return@withContext Result.success(emptyList())
            }
            val briefs = res.getOrDefault(emptyList())
            store.recordKnownCourseNames(briefs.map { it.courseId to it.name })
            if (briefs.isNotEmpty()) {
                synchronized(examCacheLock) {
                    examCourseCacheOwnerId = ownerId
                    examCourseCacheTimeMs = System.currentTimeMillis()
                    examCourseCache = briefs
                }
            }
        }
        res
    }

    private suspend fun fetchCurrentTermTronCoursesInternal(): Result<List<RawTronCourse>> {
        return fetchCurrentTermTronCoursesWithClient(
            targetClient = httpClient,
            reauthIfExpired = { ensureAuthenticated() }
        )
    }

    internal suspend fun fetchCurrentTermTronCoursesWithClient(
        targetClient: OkHttpClient,
        reauthIfExpired: suspend () -> Boolean
    ): Result<List<RawTronCourse>> {
        try {
            val today = LocalDate.now(SHANGHAI_ZONE)
            val conditions = URLEncoder.encode(
                """{"status":["ongoing","notStarted"],"keyword":"","classify_type":"recently_started","display_studio_list":false}""",
                StandardCharsets.UTF_8.name()
            )
            val fields = "id,name,course_code,instructors,department,academic_year,semester,start_date,end_date,course_attributes"

            fun buildPageUrl(page: Int): String =
                "${baseUrl()}/api/my-courses?conditions=$conditions&fields=$fields&page=$page&page_size=100&showScorePassedStatus=false"

            var firstBody = executeAuthedGetJsonWithClient(targetClient, buildPageUrl(1))
            if (firstBody == null && reauthIfExpired()) {
                firstBody = executeAuthedGetJsonWithClient(targetClient, buildPageUrl(1))
            }
            if (firstBody == null) {
                return Result.failure(IllegalStateException("获取课程列表失败，请先登录学在浙大"))
            }

            val activeTerm = resolveActiveAcademicTerm(today, targetClient)
            val allCourseObjects = mutableListOf<JsonObject>()

            val firstRoot = JsonParser.parseString(firstBody).asJsonObject
            val pages = (firstRoot.optLong("pages") ?: 1L).toInt().coerceIn(1, 5)
            firstRoot.get("courses")?.takeIf { it.isJsonArray }?.asJsonArray?.forEach {
                if (it.isJsonObject) allCourseObjects.add(it.asJsonObject)
            }
            for (p in 2..pages) {
                val pageBody = executeAuthedGetJsonWithClient(targetClient, buildPageUrl(p)) ?: break
                val pageRoot = runCatching { JsonParser.parseString(pageBody).asJsonObject }.getOrNull() ?: break
                pageRoot.get("courses")?.takeIf { it.isJsonArray }?.asJsonArray?.forEach {
                    if (it.isJsonObject) allCourseObjects.add(it.asJsonObject)
                }
            }

            val filtered = mutableListOf<RawTronCourse>()
            for (c in allCourseObjects) {
                val id = c.optLong("id") ?: continue
                val name = c.optString("name").ifBlank { "课程 #$id" }
                val courseCode = c.optString("course_code")

                val ayObj = c.get("academic_year")?.takeIf { it.isJsonObject }?.asJsonObject
                val academicYearName = ayObj?.optString("name").orEmpty()
                val academicYearActive = if (ayObj != null && ayObj.has("is_active") && !ayObj.get("is_active").isJsonNull) {
                    ayObj.optBool("is_active")
                } else null

                val semObj = c.get("semester")?.takeIf { it.isJsonObject }?.asJsonObject
                val semesterName = semObj?.optString("name").orEmpty()

                val startDate = c.optString("start_date")
                val endDate = c.optString("end_date")

                val isCurrent = ZjuAcademicTermInfo.isCourseInCurrentTerm(
                    courseCode = courseCode,
                    academicYearName = academicYearName,
                    academicYearActive = academicYearActive,
                    semesterName = semesterName,
                    startDateIso = startDate,
                    endDateIso = endDate,
                    today = today,
                    activeTerm = activeTerm
                )
                if (!isCurrent) continue

                val instructors = if (c.has("instructors") && c.get("instructors").isJsonArray) {
                    c.getAsJsonArray("instructors").mapNotNull {
                        if (it.isJsonObject) it.asJsonObject.optString("name").ifBlank { null } else null
                    }.joinToString("、")
                } else ""

                val dept = if (c.has("department") && c.get("department").isJsonObject) {
                    c.getAsJsonObject("department").optString("name")
                } else ""

                val attrText = c.get("course_attributes")?.toString().orEmpty()
                val semLabel = ZjuAcademicTermInfo.formatSemesterLabel(
                    academicYearName = academicYearName,
                    semesterName = semesterName,
                    fallbackAcademicYear = activeTerm.academicYearName
                )

                val startDay = startDate.trim().take(10)
                val endDay = endDate.trim().take(10)
                val dateRange = when {
                    startDay.isNotEmpty() && endDay.isNotEmpty() -> "$startDay ~ $endDay"
                    startDay.isNotEmpty() -> "${startDay} 起"
                    endDay.isNotEmpty() -> "至 $endDay"
                    else -> ""
                }

                filtered.add(
                    RawTronCourse(
                        brief = CourseBrief(
                            courseId = id,
                            name = name,
                            instructors = instructors,
                            department = dept,
                            semesterLabel = semLabel,
                            courseCode = courseCode,
                            dateRange = dateRange
                        ),
                        rawAttributesText = attrText
                    )
                )
            }

            return Result.success(filtered)
        } catch (e: Exception) {
            return Result.failure(e)
        }
    }

    suspend fun syncCurrentSemesterSchedules(
        expectedAccountId: String? = null
    ): Result<List<CourseScheduleSlot>> = syncCurrentSemesterSchedulesImpl(expectedAccountId)

    suspend fun syncAcademicCalendarIfNeeded(
        force: Boolean = false,
        today: LocalDate = LocalDate.now(SHANGHAI_ZONE)
    ): Result<ZjuAcademicCalendarConfig> = syncAcademicCalendarIfNeededImpl(force = force, today = today)

    suspend fun prepareCoursesWebViewSession(
        targetUrl: String
    ): ZhiyunWebViewSession = prepareCoursesWebViewSessionImpl(targetUrl)

    /**
     * 对齐 5dbwat4/ZJU-live-better answerRadarRollcall：
     * PUT /api/rollcall/{rid}/answer?api_version=1.1.2
     */
    suspend fun submitRadarOrNormalRollcall(
        rollcallId: Long,
        latitude: Double,
        longitude: Double
    ): SignResult = withContext(Dispatchers.IO) {
        val payload = JsonObject().apply {
            addProperty("deviceId", store.getActiveAccountDeviceId())
            addProperty("latitude", latitude)
            addProperty("longitude", longitude)
            add("speed", null)
            addProperty("accuracy", 68)
            add("altitude", null)
            add("altitudeAccuracy", null)
            add("heading", null)
        }
        val url = "${baseUrl()}/api/rollcall/$rollcallId/answer?api_version=1.1.2"
        executeRollcallPut(url, payload)
    }

    suspend fun submitSelfRegistrationRollcall(
        rollcallId: Long
    ): SignResult = withContext(Dispatchers.IO) {
        val payload = JsonObject().apply {
            addProperty("deviceId", store.getActiveAccountDeviceId())
        }
        val url = "${baseUrl()}/api/rollcall/$rollcallId/answer_self_registration_rollcall"
        executeRollcallPut(url, payload)
    }

    suspend fun submitNumberRollcall(
        rollcallId: Long,
        numberCode: String
    ): SignResult = withContext(Dispatchers.IO) {
        val cleanCode = numberCode.trim()
        if (cleanCode.isEmpty()) {
            return@withContext SignResult(false, "数字签到码不能为空")
        }
        val normalizedCode = CoreProtocols.normalizeNumberCode(cleanCode) ?: cleanCode
        val payload = JsonObject().apply {
            addProperty("deviceId", store.getActiveAccountDeviceId())
            addProperty("numberCode", normalizedCode)
        }
        val url = "${baseUrl()}/api/rollcall/$rollcallId/answer_number_rollcall"
        executeRollcallPut(url, payload)
    }

    suspend fun submitQrRollcall(
        rollcallId: Long,
        qrDataToken: String
    ): SignResult = withContext(Dispatchers.IO) {
        val cleanToken = qrDataToken.trim()
        if (cleanToken.isEmpty()) {
            return@withContext SignResult(false, "二维码签到 data 凭证为空")
        }
        val payload = JsonObject().apply {
            addProperty("deviceId", store.getActiveAccountDeviceId())
            addProperty("data", cleanToken)
        }
        val url = "${baseUrl()}/api/rollcall/$rollcallId/answer_qr_rollcall"
        executeRollcallPut(url, payload)
    }

    // ---- 多账号隔离会话句柄 ----

    internal class AccountSessionHandle(
        val accountId: String,
        val client: OkHttpClient,
        val manualClient: OkHttpClient,
        val cookies: ConcurrentHashMap<String, MutableList<Cookie>>
    )

    internal fun createIsolatedHandle(record: SecurePrefsStore.StoredAccountRecord): AccountSessionHandle =
        createFreshIsolatedHandle(record.accountId, record.cookiesJson)

    internal fun createFreshIsolatedHandle(
        accountId: String,
        initialCookiesJson: String = ""
    ): AccountSessionHandle {
        val jarMap = ConcurrentHashMap<String, MutableList<Cookie>>()
        loadCookiesJsonIntoMap(initialCookiesJson, jarMap)
        val isolatedJar = createCookieJar(jarMap)
        val baseClient = httpClient.newBuilder().cookieJar(isolatedJar).build()
        val manual = baseClient.newBuilder().followRedirects(false).followSslRedirects(false).build()
        return AccountSessionHandle(accountId, baseClient, manual, jarMap)
    }

    private fun serializeHandleCookies(handle: AccountSessionHandle): String =
        serializeCookieMap(handle.cookies)

    internal fun persistHandleCookies(handle: AccountSessionHandle) {
        val json = serializeHandleCookies(handle)
        if (json.isNotBlank()) {
            store.saveCookiesForAccount(handle.accountId, json, updateLastUsed = false)
        }
    }

    private fun verifySessionAliveWithClient(targetClient: OkHttpClient): Boolean =
        probeSessionAliveStateWithClient(targetClient) == SessionProbeResult.ALIVE

    internal fun ensureIsolatedAuthenticated(
        record: SecurePrefsStore.StoredAccountRecord,
        handle: AccountSessionHandle
    ): Boolean {
        if (handle.cookies.isNotEmpty()) {
            val (alive, detectedSid, _) = verifyIdentityAndAlive(handle.client)
            val identityMatches = record.studentId.isBlank() ||
                detectedSid.isBlank() ||
                detectedSid.equals(record.studentId, ignoreCase = true)
            if (alive && identityMatches) {
                if (store.clearAccountNeedsRelogin(record.accountId)) {
                    onAccountAuthRecovered?.invoke(record.accountId)
                }
                return true
            }
        }
        // 熔断保护：已标记需重登时跳过后台自动重登，防止持续重试触发 zjuam 图形验证码
        val freshRec = store.getStoredAccount(record.accountId) ?: record
        if (freshRec.needsRelogin) return false
        if (freshRec.studentId.isBlank() || freshRec.password.isEmpty()) {
            if (probeSessionAliveStateWithClient(handle.client) == SessionProbeResult.EXPIRED) {
                handleBackgroundAuthFailure(freshRec, "网页会话已过期，请重新登录", isDefinitiveAuthRejection = false)
            }
            return false
        }
        handle.cookies.clear()
        return when (val outcome = executeCasSsoHandshake(handle, freshRec.studentId, freshRec.password)) {
            CasHandshakeOutcome.Success -> {
                val (postOk, postSid, postName) = verifyIdentityAndAlive(handle.client)
                val identityOk = freshRec.studentId.isBlank() ||
                    postSid.isBlank() ||
                    postSid.equals(freshRec.studentId, ignoreCase = true)
                if (postOk && identityOk) {
                    persistHandleCookies(handle)
                    store.updateAccountDisplayNameIfBlank(freshRec.accountId, postName)
                    if (store.clearAccountNeedsRelogin(freshRec.accountId)) {
                        onAccountAuthRecovered?.invoke(freshRec.accountId)
                    }
                    true
                } else {
                    handleBackgroundAuthFailure(freshRec, "学在浙大会话建立失败，请重新登录", isDefinitiveAuthRejection = false)
                    false
                }
            }
            is CasHandshakeOutcome.DefinitiveAuthError -> {
                handleBackgroundAuthFailure(freshRec, outcome.reason, isDefinitiveAuthRejection = true)
                false
            }
            is CasHandshakeOutcome.OtherAuthError -> {
                handleBackgroundAuthFailure(freshRec, outcome.reason, isDefinitiveAuthRejection = false)
                false
            }
            is CasHandshakeOutcome.NetworkError -> false
        }
    }

    data class ZhiyunWebViewSession(
        val ownerAccountId: String,
        val jump: ZhiyunJumpResult,
        val bearerToken: String,
        val cookiesForWebView: List<Pair<String, String>>,
        val studentId: String,
        val password: String
    )

    suspend fun prepareZhiyunWebViewSession(
        courseTitle: String,
        teacherName: String = ""
    ): ZhiyunWebViewSession = prepareZhiyunWebViewSessionImpl(courseTitle, teacherName)

    private suspend fun executeRollcallPut(url: String, payload: JsonObject): SignResult {
        val ownerId = store.activeAccountIdFlow.value
        return try {
            var result = doRawPutWithClient(httpClient, url, payload)
            if (result.httpCode == 401 || result.httpCode == 302) {
                if (ensureAuthenticated()) {
                    if (store.activeAccountIdFlow.value != ownerId) {
                        return SignResult(false, "账号已切换，取消旧账号签到提交")
                    }
                    result = doRawPutWithClient(httpClient, url, payload)
                }
            }
            result
        } catch (e: Exception) {
            SignResult(false, "网络请求异常: ${e.message ?: "未知错误"}")
        }
    }

    private fun doRawPutWithClient(
        targetClient: OkHttpClient,
        url: String,
        payload: JsonObject
    ): SignResult {
        val reqBody = gson.toJson(payload).toRequestBody(JSON_MEDIA_TYPE)
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT_DESKTOP)
            .header("Accept", "application/json, text/plain, */*")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Referer", "${baseUrl()}/")
            .put(reqBody)
            .build()

        targetClient.newCall(req).execute().use { resp ->
            val host = resp.request.url.host
            if (host.contains("zjuam.zju.edu.cn") || host.contains("identity.zju.edu.cn")) {
                return SignResult(false, "登录会话已过期", httpCode = 401)
            }
            if (resp.code == 429) {
                return SignResult(false, "请求过于频繁触发学在浙大限流 (HTTP 429)，请稍候重试", httpCode = 429)
            }

            val bodyStr = resp.body?.string().orEmpty()
            val trimmedBody = bodyStr.trimStart()
            val contentType = resp.header("Content-Type").orEmpty()
            if (trimmedBody.startsWith("<") &&
                (contentType.contains("html", ignoreCase = true) ||
                    trimmedBody.contains("zjuam.zju.edu.cn", ignoreCase = true) ||
                    trimmedBody.contains("http-equiv", ignoreCase = true))
            ) {
                return SignResult(false, "登录会话已过期", httpCode = 401)
            }
            val json = try {
                JsonParser.parseString(bodyStr).takeIf { it.isJsonObject }?.asJsonObject
            } catch (_: Exception) {
                null
            }

            val statusName = json?.optString("status_name").orEmpty()
            val status = json?.optString("status").orEmpty()
            val effectiveStatus = statusName.ifBlank { status }

            val errorCode = json?.optString("error_code").orEmpty()
            val errorMsg = json?.optString("message")
                ?.ifBlank { json.optString("error") }
                ?.ifBlank { json.optString("detail") }
                .orEmpty()

            val isSelfRegEndpoint = url.contains("answer_self_registration_rollcall", ignoreCase = true)
            val cleanEmpty2xxOnSelfReg = isSelfRegEndpoint &&
                resp.isSuccessful &&
                effectiveStatus.isBlank() &&
                errorCode.isBlank() &&
                errorMsg.isBlank() &&
                (bodyStr.isBlank() || json?.entrySet()?.isEmpty() == true)

            val confirmed = (resp.isSuccessful && RollcallTask.isConfirmedAttendance(effectiveStatus)) ||
                cleanEmpty2xxOnSelfReg

            if (confirmed) {
                val resolvedStatus = effectiveStatus.ifBlank { "on_call_fine" }
                val label = if (resolvedStatus.equals("late", true)) {
                    "签到成功（记为迟到）"
                } else {
                    "签到成功（已确认出勤）"
                }
                return SignResult(
                    success = true,
                    message = label,
                    confirmedStatus = resolvedStatus,
                    httpCode = resp.code
                )
            }

            val readableErr = when {
                errorCode.contains("radar_out_of_scope", true) ->
                    "超出课堂雷达范围"
                errorMsg.isNotBlank() -> errorMsg
                resp.code == 400 -> "签到校验未通过（数字码错误、超出雷达范围或二维码已刷新）"
                resp.code == 403 -> "无权限或已达最大尝试次数上限（HTTP 403）"
                resp.code == 404 -> "该场签到不存在或已关闭（HTTP 404）"
                else -> "签到未确认 (HTTP ${resp.code}): ${bodyStr.take(100)}"
            }
            return SignResult(
                success = false,
                message = readableErr,
                confirmedStatus = effectiveStatus,
                httpCode = resp.code
            )
        }
    }

    private fun executeAuthedGetJson(url: String): String? =
        executeAuthedGetJsonWithClient(httpClient, url)

    internal fun executeAuthedGetJsonWithClient(targetClient: OkHttpClient, url: String): String? =
        (executeAuthedGetJsonDetailedWithClient(targetClient, url) as? GetJsonOutcome.Success)?.body

    private fun executeAuthedGetJsonDetailedWithClient(
        targetClient: OkHttpClient,
        url: String
    ): GetJsonOutcome {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT_DESKTOP)
                .header("Accept", "application/json, text/plain, */*")
                .header("X-Requested-With", "XMLHttpRequest")
                .header("Referer", "${baseUrl()}/")
                .get()
                .build()

            targetClient.newCall(req).execute().use { resp ->
                if (resp.code == 429) {
                    return GetJsonOutcome.TransientError("请求过于频繁触发学在浙大限流 (HTTP 429)", 429)
                }
                if (resp.code in 500..599) {
                    return GetJsonOutcome.TransientError("学在浙大服务暂时不可用 (HTTP ${resp.code})", resp.code)
                }
                val host = resp.request.url.host
                if (host.contains("zjuam.zju.edu.cn") || host.contains("identity.zju.edu.cn")) {
                    return GetJsonOutcome.AuthExpired
                }
                if (!resp.isSuccessful) {
                    return if (resp.code == 401 || resp.code == 403) {
                        GetJsonOutcome.AuthExpired
                    } else {
                        GetJsonOutcome.TransientError("接口响应异常 (HTTP ${resp.code})", resp.code)
                    }
                }
                val body = resp.body?.string().orEmpty().trim()
                if (!body.startsWith("{") && !body.startsWith("[")) {
                    return GetJsonOutcome.AuthExpired
                }
                GetJsonOutcome.Success(body)
            }
        } catch (io: IOException) {
            GetJsonOutcome.TransientError("网络连接失败：${io.message ?: "请检查网络"}")
        } catch (e: Exception) {
            GetJsonOutcome.TransientError("网络请求异常：${e.message ?: "未知错误"}")
        }
    }

    internal fun JsonObject.optString(key: String): String {
        val el = this.get(key) ?: return ""
        return if (el.isJsonNull || !el.isJsonPrimitive) "" else el.asString
    }

    internal fun JsonObject.optLong(key: String): Long? {
        val el = this.get(key) ?: return null
        return try {
            if (el.isJsonNull) null else el.asLong
        } catch (_: Exception) {
            null
        }
    }

    internal fun JsonObject.optDouble(key: String): Double? {
        val el = this.get(key) ?: return null
        return try {
            if (el.isJsonNull) null else el.asDouble.takeIf { it.isFinite() }
        } catch (_: Exception) {
            null
        }
    }

    internal fun JsonObject.optBool(key: String): Boolean {
        val el = this.get(key) ?: return false
        return try {
            if (el.isJsonNull) false else el.asBoolean
        } catch (_: Exception) {
            false
        }
    }

    companion object {
        const val DEFAULT_ZJU_BASE = "https://courses.zju.edu.cn"
        const val ZJU_CAS_PUBKEY_URL = "https://zjuam.zju.edu.cn/cas/v2/getPubKey"
        const val ZJU_CAS_KAPTCHA_STATUS_URL = "https://zjuam.zju.edu.cn/cas/v2/getKaptchaStatus"
        internal const val ZHIYUN_AUTH_ENTRY_URL =
            "https://tgmedia.cmc.zju.edu.cn/index.php?r=auth/login&auType=cmc&tenant_code=112&forward=https%3A%2F%2Fclassroom.zju.edu.cn%2F"
        private const val EXAM_COURSE_CACHE_TTL_MS = 30 * 60 * 1000L
        private const val EXAM_FULL_SWEEP_INTERVAL_MS = 60 * 1000L
        private const val EXAM_TODOS_MIN_INTERVAL_MS = 20 * 1000L
        private const val COOKIE_PERSIST_EXPIRY_DELTA_MS = 5 * 60 * 1000L
        internal val SHANGHAI_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")
        internal val ZHIYUN_DT_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

        private val ZHIYUN_TOKEN_REGEX = Regex("""_token"(?:;i:\d+)?;s:\d+:"([^"]+)"""")
        private val ZHIYUN_JWT_FALLBACK_REGEX = Regex("""(eyJ[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+)""")

        /**
         * 解析 /api/rollcall/{id}/student_rollcalls 返回的全班签到名册，统计已签人数、总人数，并识别本人是否已出勤。
         * 优先读取 rollcall_status / student_rollcall_status == "on_call_fine"（仅当二者缺省时才回退 status）。
         */
        fun parseRollcallAttendanceProgressJson(
            body: String,
            selfStudentId: String = ""
        ): RollcallAttendanceProgress? {
            val root = runCatching { JsonParser.parseString(body).takeIf { it.isJsonObject }?.asJsonObject }
                .getOrNull() ?: return null
            val cleanSelfSid = selfStudentId.trim()
            val rosterArr = root.get("student_rollcalls")?.takeIf { it.isJsonArray }?.asJsonArray
                ?: root.get("data")?.takeIf { it.isJsonObject }?.asJsonObject
                    ?.get("student_rollcalls")?.takeIf { it.isJsonArray }?.asJsonArray
            if (rosterArr != null) {
                var total = 0
                var signed = 0
                var selfSigned = false
                for (el in rosterArr) {
                    if (!el.isJsonObject) continue
                    val obj = el.asJsonObject
                    total++
                    val rcStatus = optStringField(obj, "rollcall_status")
                        .ifBlank { optStringField(obj, "student_rollcall_status") }
                    val effectiveStatus = if (rcStatus.isNotBlank()) rcStatus else optStringField(obj, "status")
                    if (isConfirmedRosterStatus(effectiveStatus)) {
                        signed++
                        if (!selfSigned && cleanSelfSid.isNotBlank()) {
                            val rowSid = optStringField(obj, "user_no")
                                .ifBlank { optStringField(obj, "student_no") }
                                .ifBlank {
                                    obj.get("student")?.takeIf { it.isJsonObject }?.asJsonObject
                                        ?.let { optStringField(it, "user_no").ifBlank { optStringField(it, "student_no") } }
                                        .orEmpty()
                                }
                                .trim()
                            if (rowSid.equals(cleanSelfSid, ignoreCase = true)) {
                                selfSigned = true
                            }
                        }
                    }
                }
                if (total > 0) {
                    return RollcallAttendanceProgress(
                        signedCount = signed,
                        totalCount = total,
                        selfAlreadySigned = selfSigned
                    )
                }
            }
            val answersArr = root.get("answers")?.takeIf { it.isJsonArray }?.asJsonArray
            if (answersArr != null) {
                val totalHint = optLongField(root, "total_count")?.toInt()
                    ?: optLongField(root, "student_count")?.toInt()
                    ?: 0
                return RollcallAttendanceProgress(signedCount = answersArr.size(), totalCount = totalHint)
            }
            return null
        }

        private fun isConfirmedRosterStatus(raw: String): Boolean =
            RollcallTask.isConfirmedAttendance(raw)

        private fun optStringField(obj: JsonObject, key: String): String {
            val el = obj.get(key) ?: return ""
            return if (el.isJsonNull || !el.isJsonPrimitive) "" else el.asString
        }

        private fun optLongField(obj: JsonObject, key: String): Long? {
            val el = obj.get(key) ?: return null
            return runCatching { if (el.isJsonNull) null else el.asLong }.getOrNull()
        }

        /**
         * 精确区分会话有效、会话真正过期与服务端瞬态异常（429 / 5xx），
         * 防止学在浙大高峰期 502/503 或 429 限流被误判为会话过期而触发反复重登甚至熔断。
         */
        fun classifySessionProbeHttp(
            httpCode: Int,
            finalHost: String,
            contentType: String,
            bodyTrimmed: String
        ): SessionProbeResult {
            if (httpCode == 429 || httpCode in 500..599) {
                return SessionProbeResult.NETWORK_ERROR
            }
            if (finalHost.contains("zjuam.zju.edu.cn", ignoreCase = true) ||
                finalHost.contains("identity.zju.edu.cn", ignoreCase = true)
            ) {
                return SessionProbeResult.EXPIRED
            }
            if (httpCode !in 200..299) {
                return SessionProbeResult.EXPIRED
            }
            val looksJson = (contentType.contains("json", ignoreCase = true) ||
                bodyTrimmed.startsWith("{") ||
                bodyTrimmed.startsWith("[")) &&
                !bodyTrimmed.startsWith("<")
            return if (looksJson) SessionProbeResult.ALIVE else SessionProbeResult.EXPIRED
        }

        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        /**
         * 校验智云 JWT 载荷中的 exp 字段是否已过期（提前 60 秒视为过期，触发主动换票）；非 JWT 或无 exp 字段返回 false。
         */
        fun isZhiyunJwtExpired(
            token: String,
            nowEpochSec: Long = Instant.now().epochSecond
        ): Boolean {
            val parts = token.trim().split('.')
            if (parts.size != 3 || parts[1].isBlank()) return false
            return runCatching {
                val payloadBytes = java.util.Base64.getUrlDecoder().decode(parts[1])
                val payloadJson = String(payloadBytes, StandardCharsets.UTF_8)
                val obj = JsonParser.parseString(payloadJson).takeIf { it.isJsonObject }?.asJsonObject
                    ?: return false
                val expEl = obj.get("exp") ?: return false
                if (expEl.isJsonNull || !expEl.isJsonPrimitive) return false
                val exp = expEl.asLong
                exp > 0L && exp <= nowEpochSec + 60L
            }.getOrDefault(false)
        }

        internal fun extractZhiyunBearerTokenFromRawValueStatic(
            name: String,
            rawValue: String,
            rejectExpiredJwt: Boolean
        ): String? {
            val decoded = runCatching { URLDecoder.decode(rawValue, StandardCharsets.UTF_8.name()) }
                .getOrDefault(rawValue)
            val m = ZHIYUN_TOKEN_REGEX.find(decoded)
                ?: if (name == "_token") ZHIYUN_JWT_FALLBACK_REGEX.find(decoded) else null
            val token = m?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return null
            if (rejectExpiredJwt && isZhiyunJwtExpired(token)) return null
            return token
        }

        /**
         * 生成符合 RFC 6265 / Chromium WebView 严格校验规则的 CookieManager 写入序列：
         * - 绝不向 classroom.zju.edu.cn 写入带 Domain=cmc.zju.edu.cn 的跨域头（Chromium 会直接静默丢弃）；
         * - 确保 _token 以无冲突 host-only 形式同步至 classroom.zju.edu.cn 与 tgmedia.cmc.zju.edu.cn；
         * - 确保 iPlanetDirectoryPro 同步至 zjuam.zju.edu.cn 与 .zju.edu.cn，令首跳静默通过 CAS。
         */
        fun buildWebViewCookiePairs(cookies: Collection<Cookie>): List<Pair<String, String>> {
            val pairs = LinkedHashSet<Pair<String, String>>()
            for (ck in cookies) {
                val cleanDomain = ck.domain.trimStart('.')
                if (cleanDomain.isBlank()) continue
                val cleanPath = ck.path.ifBlank { "/" }
                val targetUrl = "https://$cleanDomain$cleanPath"
                val canonicalHeader = buildString {
                    append(ck.name).append('=').append(ck.value)
                    append("; Path=").append(cleanPath)
                    if (!ck.hostOnly) {
                        append("; Domain=").append(cleanDomain)
                    }
                    if (ck.secure) append("; Secure")
                }
                pairs.add(targetUrl to canonicalHeader)

                if (!ck.hostOnly && cleanDomain.equals("zju.edu.cn", ignoreCase = true)) {
                    pairs.add("https://zjuam.zju.edu.cn/" to canonicalHeader)
                    pairs.add("https://classroom.zju.edu.cn/" to canonicalHeader)
                    pairs.add("https://tgmedia.cmc.zju.edu.cn/" to canonicalHeader)
                } else if (!ck.hostOnly && cleanDomain.equals("cmc.zju.edu.cn", ignoreCase = true)) {
                    pairs.add("https://tgmedia.cmc.zju.edu.cn/" to canonicalHeader)
                }

                if (ck.name == "iPlanetDirectoryPro") {
                    val zjuamHostOnly = "iPlanetDirectoryPro=${ck.value}; Path=/; Secure"
                    val zjuRootDomain = "iPlanetDirectoryPro=${ck.value}; Path=/; Domain=zju.edu.cn; Secure"
                    pairs.add("https://zjuam.zju.edu.cn/" to zjuamHostOnly)
                    pairs.add("https://zju.edu.cn/" to zjuRootDomain)
                }

                val isZhiyunTokenCookie = ck.name == "_token" ||
                    extractZhiyunBearerTokenFromRawValueStatic(ck.name, ck.value, rejectExpiredJwt = false) != null
                if (isZhiyunTokenCookie) {
                    val hostOnlyTokenHeader = "${ck.name}=${ck.value}; Path=/; Secure"
                    pairs.add("https://classroom.zju.edu.cn/" to hostOnlyTokenHeader)
                    pairs.add("https://tgmedia.cmc.zju.edu.cn/" to hostOnlyTokenHeader)
                }
            }
            return pairs.toList()
        }

        internal const val USER_AGENT_DESKTOP =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 Edg/131.0.0.0"
    }
}
