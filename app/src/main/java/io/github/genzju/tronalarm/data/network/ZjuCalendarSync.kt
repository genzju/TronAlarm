package io.github.genzju.tronalarm.data.network

import io.github.genzju.tronalarm.data.model.ZjuAcademicCalendarConfig
import io.github.genzju.tronalarm.data.model.ZjuAcademicTermInfo
import io.github.genzju.tronalarm.util.DiagnosticLogBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.CookieJar
import okhttp3.Request
import java.time.LocalDate
import java.util.concurrent.TimeUnit

private const val CALENDAR_CACHE_TTL_MS = 24L * 60L * 60L * 1000L
private const val CALENDAR_FAIL_RETRY_COOLDOWN_MS = 60L * 60L * 1000L

internal fun ZjuTronAlarmClient.isCalendarSyncInCooldownImpl(
    today: LocalDate = LocalDate.now(ZjuTronAlarmClient.SHANGHAI_ZONE)
): Boolean {
    val semesterId = ZjuAcademicTermInfo.currentForDate(today).semesterId
    return lastCalendarSyncFailSemesterId == semesterId &&
        (System.currentTimeMillis() - lastCalendarSyncFailAtMs) < CALENDAR_FAIL_RETRY_COOLDOWN_MS
}

/**
 * 同步当前学期的浙大校历与节假日调休配置（参考 Celechron `calendar.celechron.top/{semesterId}.json`）：
 * - 全进程通过 calendarSyncMutex 串行互斥，避免前台打开、定时任务与课表同步并发重复请求；
 * - 复用共享 OkHttp 连接池并强制 CookieJar.NO_COOKIES，绝不向外部校历站携带任何浙大凭据或 Cookie；
 * - 远程拉取成功时自动落盘并标记当日已完成同步；离线或暂未发布时无缝沿用同学期本地缓存。
 */
internal suspend fun ZjuTronAlarmClient.syncAcademicCalendarIfNeededImpl(
    force: Boolean = false,
    today: LocalDate = LocalDate.now(ZjuTronAlarmClient.SHANGHAI_ZONE)
): Result<ZjuAcademicCalendarConfig> = withContext(Dispatchers.IO) {
    calendarSyncMutex.withLock {
        val term = ZjuAcademicTermInfo.currentForDate(today)
        val semesterId = term.semesterId
        val todayKey = today.toString()
        val existing = store.academicCalendarFlow.value
        val nowMs = System.currentTimeMillis()

        if (!force &&
            existing != null &&
            existing.semesterId == semesterId &&
            existing.isValid() &&
            (store.getLastDailyCalendarSyncDate() == todayKey ||
                (nowMs - existing.fetchedAtMillis) < CALENDAR_CACHE_TTL_MS)
        ) {
            return@withLock Result.success(existing)
        }

        if (!force &&
            lastCalendarSyncFailSemesterId == semesterId &&
            (nowMs - lastCalendarSyncFailAtMs) < CALENDAR_FAIL_RETRY_COOLDOWN_MS
        ) {
            return@withLock Result.failure(IllegalStateException("校历同步冷却中"))
        }

        val url = ZjuAcademicCalendarConfig.buildCalendarUrl(semesterId)
        val calClient = httpClient.newBuilder()
            .cookieJar(CookieJar.NO_COOKIES)
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .followRedirects(false)
            .build()

        try {
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("User-Agent", ZjuTronAlarmClient.USER_AGENT_DESKTOP)
                .get()
                .build()
            calClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    lastCalendarSyncFailSemesterId = semesterId
                    lastCalendarSyncFailAtMs = System.currentTimeMillis()
                    val msg = "校历配置暂不可用 (HTTP ${resp.code})"
                    DiagnosticLogBuffer.log("CALENDAR", "$semesterId $msg")
                    return@withLock Result.failure(IllegalStateException(msg))
                }
                val body = resp.body?.string().orEmpty()
                val parsed = ZjuAcademicCalendarConfig.parseCelechronJson(
                    semesterId = semesterId,
                    rawJson = body,
                    fetchedAtMillis = System.currentTimeMillis()
                )
                if (parsed == null) {
                    lastCalendarSyncFailSemesterId = semesterId
                    lastCalendarSyncFailAtMs = System.currentTimeMillis()
                    DiagnosticLogBuffer.log("CALENDAR", "$semesterId 校历 JSON 解析失败")
                    return@withLock Result.failure(IllegalStateException("校历配置格式无效"))
                }
                lastCalendarSyncFailSemesterId = ""
                lastCalendarSyncFailAtMs = 0L
                store.saveAcademicCalendar(parsed)
                store.markDailyCalendarSyncForDate(todayKey)
                DiagnosticLogBuffer.log(
                    "CALENDAR",
                    "已同步 $semesterId 校历（假期=${parsed.holidays.size}天, 调休对调=${parsed.exchanges.size}组）"
                )
                Result.success(parsed)
            }
        } catch (e: Exception) {
            lastCalendarSyncFailSemesterId = semesterId
            lastCalendarSyncFailAtMs = System.currentTimeMillis()
            DiagnosticLogBuffer.log(
                "CALENDAR",
                "$semesterId 校历同步异常：${e.message?.take(48) ?: e.javaClass.simpleName}"
            )
            Result.failure(e)
        }
    }
}
