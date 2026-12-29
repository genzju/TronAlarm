package io.github.genzju.tronalarm.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.UserManager
import io.github.genzju.tronalarm.ZjuRollcallApp
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 非导出内部调度广播接收器（android:exported="false"）：
 * 仅处理本应用通过 AlarmManager 发送的内部定时检测（每日 06:25）与守护服务恢复广播，
 * 与导出型 BootCompletedReceiver 严格物理隔离，彻底关闭外部应用广播触发面。
 */
class InternalScheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val um = context.getSystemService(Context.USER_SERVICE) as? UserManager
        if (um != null && !um.isUserUnlocked) return

        when (action) {
            ACTION_DAILY_ONLINE_CHECK -> {
                DailyOnlineCheckScheduler.scheduleNextDailyAlarm(context)
                val app = context.applicationContext as? ZjuRollcallApp ?: return
                val pendingResult = goAsync()
                app.applicationScope.launch {
                    try {
                        withTimeoutOrNull(8_500L) {
                            DailyOnlineCheckScheduler.runDailyCheckIfNeeded(
                                app = app,
                                context = context.applicationContext,
                                requireAfterScheduledTime = false,
                                source = "ALARM_0625",
                                timeoutMs = 8_000L
                            )
                        }
                    } finally {
                        pendingResult.finish()
                    }
                }
            }

            ACTION_REVIVE_MONITOR -> {
                DailyOnlineCheckScheduler.scheduleNextDailyAlarm(context)
                val app = context.applicationContext as? ZjuRollcallApp ?: return
                if (app.prefsStore.monitorEnabledByUser && app.prefsStore.hasCredentialsOrCookies()) {
                    val started = RollcallMonitorService.start(context)
                    if (!started) {
                        app.alarmController.postMonitorInterruptedNotification(
                            title = "后台自动恢复守护受限",
                            body = "系统限制从后台直接启动签到守护服务，请点击打开 TronAlarm 自动恢复守护。"
                        )
                    }
                }
            }

            ACTION_WAKE_CHECK_MONITOR -> {
                val app = context.applicationContext as? ZjuRollcallApp ?: return
                if (app.prefsStore.monitorEnabledByUser && app.prefsStore.hasCredentialsOrCookies()) {
                    val woke = RollcallMonitorService.triggerWakeCheck(context)
                    if (!woke) {
                        app.alarmController.postMonitorInterruptedNotification(
                            title = "后台定时唤醒守护受限",
                            body = "系统限制从后台重新拉起签到守护服务，请点击打开 TronAlarm 恢复守护。"
                        )
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_REVIVE_MONITOR = "io.github.genzju.tronalarm.ACTION_REVIVE_MONITOR"
        const val ACTION_WAKE_CHECK_MONITOR = "io.github.genzju.tronalarm.ACTION_WAKE_CHECK_MONITOR"
        const val ACTION_DAILY_ONLINE_CHECK = "io.github.genzju.tronalarm.ACTION_DAILY_ONLINE_CHECK"
    }
}
