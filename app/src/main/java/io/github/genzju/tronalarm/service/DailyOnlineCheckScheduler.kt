package io.github.genzju.tronalarm.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import io.github.genzju.tronalarm.ZjuRollcallApp
import io.github.genzju.tronalarm.util.DiagnosticLogBuffer
import io.github.genzju.tronalarm.util.HyperOsPermissionHelper
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * 每日 06:25 自动在线状态检测 + 当日未检测时下次进入应用补检调度器（每日至多自动检测一次）
 * - 使用 AlarmManager.setAndAllowWhileIdle（无需任何精确闹钟权限）+ 前台守护服务精确到点兜底 + 进入应用补检三路协同
 * - 通过 SecurePrefsStore.tryClaimDailyOnlineCheckForDate 原子锁保证同一自然日至多执行一次自动检测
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
        val todayKey = now.toLocalDate().format(dateFormatter)
        val lastChecked = app.prefsStore.getLastDailyOnlineCheckDate()
        if (!shouldRunDailyAutoCheck(lastChecked, todayKey, now.toLocalTime(), requireAfterScheduledTime)) {
            return
        }
        if (app.prefsStore.savedAccountsFlow.value.isEmpty()) return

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
        val todayKey = now.toLocalDate().format(dateFormatter)
        val lastChecked = app.prefsStore.getLastDailyOnlineCheckDate()
        if (!shouldRunDailyAutoCheck(lastChecked, todayKey, now.toLocalTime(), requireAfterScheduledTime)) {
            return@withLock false
        }
        if (app.prefsStore.savedAccountsFlow.value.isEmpty()) {
            return@withLock false
        }
        if (!HyperOsPermissionHelper.hasActiveNetworkConnection(context)) {
            DiagnosticLogBuffer.log("ONLINE_CHECK", "[$source] 当前无网络连接，暂缓今日自动在线检测")
            return@withLock false
        }
        if (!app.prefsStore.tryClaimDailyOnlineCheckForDate(todayKey)) {
            return@withLock false
        }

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
        true
    }
}
