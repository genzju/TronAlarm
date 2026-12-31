package io.github.genzju.tronalarm.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import io.github.genzju.tronalarm.ZjuRollcallApp
import io.github.genzju.tronalarm.util.DiagnosticLogBuffer
import io.github.genzju.tronalarm.util.HyperOsPermissionHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * 每日 06:25 自动任务调度器（账号在线状态检测 + 浙大校历调休每日同步，同源三路协同，每日至多成功一次）：
 * - 使用 AlarmManager.setAndAllowWhileIdle（无需任何精确闹钟权限）+ 前台守护服务到点兜底 + 进入应用补检三路协同；
 * - 任一子任务因无网、超时或服务端异常失败时，保留未完成状态并沿同一三路调度机制自动重试（校历同步附 1h 失败冷却防空转）。
 */
object DailyOnlineCheckScheduler {

    const val TARGET_HOUR = 6
    const val TARGET_MINUTE = 25
    private const val DAILY_CHECK_REQUEST_CODE = 304
    private val checkMutex = Mutex()
    private val dateFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    fun computeNextDailyCheckTriggerMillis(
        now: ZonedDateTime = ZonedDateTime.now(ZoneId.systemDefault())
    ): Long {
        val targetToday = now.toLocalDate()
            .atTime(TARGET_HOUR, TARGET_MINUTE, 0)
            .atZone(now.zone)
        val next = if (now.isBefore(targetToday)) targetToday else targetToday.plusDays(1)
        return next.toInstant().toEpochMilli()
    }

    fun shouldRunDailyAutoCheck(
        lastCheckedDate: String,
        todayDate: String,
        nowTime: LocalTime,
        requireAfterScheduledTime: Boolean
    ): Boolean {
        if (todayDate.isBlank() || lastCheckedDate == todayDate) return false
        if (requireAfterScheduledTime && nowTime.isBefore(LocalTime.of(TARGET_HOUR, TARGET_MINUTE))) {
            return false
        }
        return true
    }

    fun scheduleNextDailyAlarm(context: Context) {
        runCatching {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val intent = Intent(context, InternalScheduleReceiver::class.java).apply {
                action = InternalScheduleReceiver.ACTION_DAILY_ONLINE_CHECK
            }
            val pi = PendingIntent.getBroadcast(
                context,
                DAILY_CHECK_REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val triggerAtMillis = computeNextDailyCheckTriggerMillis()
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
        }
    }

    fun triggerIfDueAsync(
        app: ZjuRollcallApp,
        context: Context,
        requireAfterScheduledTime: Boolean,
        source: String
    ) {
        val now = ZonedDateTime.now(ZoneId.systemDefault())
        val todayDate = now.toLocalDate()
        val todayKey = todayDate.format(dateFormatter)
        val nowTime = now.toLocalTime()

        val needOnlineCheck = app.prefsStore.savedAccountsFlow.value.isNotEmpty() &&
            shouldRunDailyAutoCheck(
                lastCheckedDate = app.prefsStore.getLastDailyOnlineCheckDate(),
                todayDate = todayKey,
                nowTime = nowTime,
                requireAfterScheduledTime = requireAfterScheduledTime
            )
        val needCalendarSync = shouldRunDailyAutoCheck(
            lastCheckedDate = app.prefsStore.getLastDailyCalendarSyncDate(),
            todayDate = todayKey,
            nowTime = nowTime,
            requireAfterScheduledTime = requireAfterScheduledTime
        ) && !app.tronClient.isCalendarSyncInCooldown(todayDate)

        if (!needOnlineCheck && !needCalendarSync) {
            return
        }

        app.applicationScope.launch {
            runDailyCheckIfNeeded(
                app = app,
                context = context.applicationContext,
                requireAfterScheduledTime = requireAfterScheduledTime,
                source = source
            )
        }
    }

    suspend fun runDailyCheckIfNeeded(
        app: ZjuRollcallApp,
        context: Context,
        requireAfterScheduledTime: Boolean,
        source: String,
        timeoutMs: Long = 20_000L
    ): Boolean = checkMutex.withLock {
        val now = ZonedDateTime.now(ZoneId.systemDefault())
        val todayDate = now.toLocalDate()
        val todayKey = todayDate.format(dateFormatter)
        val nowTime = now.toLocalTime()

        val wantOnlineCheck = app.prefsStore.savedAccountsFlow.value.isNotEmpty() &&
            shouldRunDailyAutoCheck(
                lastCheckedDate = app.prefsStore.getLastDailyOnlineCheckDate(),
                todayDate = todayKey,
                nowTime = nowTime,
                requireAfterScheduledTime = requireAfterScheduledTime
            )
        val wantCalendarSync = shouldRunDailyAutoCheck(
            lastCheckedDate = app.prefsStore.getLastDailyCalendarSyncDate(),
            todayDate = todayKey,
            nowTime = nowTime,
            requireAfterScheduledTime = requireAfterScheduledTime
        ) && !app.tronClient.isCalendarSyncInCooldown(todayDate)

        if (!wantOnlineCheck && !wantCalendarSync) {
            return@withLock false
        }
        if (!HyperOsPermissionHelper.hasActiveNetworkConnection(context)) {
            DiagnosticLogBuffer.log("ONLINE_CHECK", "[$source] 当前无网络连接，暂缓今日(06:25)自动任务")
            return@withLock false
        }

        val claimedOnline = wantOnlineCheck && app.prefsStore.tryClaimDailyOnlineCheckForDate(todayKey)
        val claimedCalendar = wantCalendarSync && app.prefsStore.tryClaimDailyCalendarSyncForDate(todayKey)
        if (!claimedOnline && !claimedCalendar) {
            return@withLock false
        }

        coroutineScope {
            val onlineJob = if (claimedOnline) {
                async(Dispatchers.IO) {
                    DiagnosticLogBuffer.log("ONLINE_CHECK", "[$source] 触发今日($todayKey)自动检测所有已保存账号在线状态")
                    val report = withTimeoutOrNull(timeoutMs) {
                        app.tronClient.checkAllSavedAccountsOnlineStatus()
                    }
                    if (report != null) {
                        val aliveCount = report.results.count { it.alive }
                        DiagnosticLogBuffer.log(
                            "ONLINE_CHECK",
                            "[$source] 今日自动检测完成：有效 $aliveCount / ${report.results.size} 个账号"
                        )
                    } else {
                        DiagnosticLogBuffer.log("ONLINE_CHECK", "[$source] 今日自动检测超时")
                    }
                }
            } else {
                null
            }

            val calendarJob = if (claimedCalendar) {
                async(Dispatchers.IO) {
                    val calRes = withTimeoutOrNull(timeoutMs) {
                        app.tronClient.syncAcademicCalendarIfNeeded(force = true, today = todayDate)
                    }
                    if (calRes == null || calRes.isFailure) {
                        app.prefsStore.releaseDailyCalendarSyncClaimIfMatches(todayKey)
                        DiagnosticLogBuffer.log(
                            "CALENDAR",
                            "[$source] 今日($todayKey)自动校历同步未成功，已保留待重试状态"
                        )
                    }
                }
            } else {
                null
            }

            onlineJob?.await()
            calendarJob?.await()
        }
        true
    }
}
