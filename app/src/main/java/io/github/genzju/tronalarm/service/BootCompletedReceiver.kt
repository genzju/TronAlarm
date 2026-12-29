package io.github.genzju.tronalarm.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.UserManager
import io.github.genzju.tronalarm.ZjuRollcallApp

/**
 * 系统开机与覆盖更新广播接收器（仅接收系统级 BOOT / MY_PACKAGE_REPLACED 广播，不承载任何内部自定义动作）
 */
class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val shouldStart = action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == ACTION_QUICKBOOT_POWERON ||
            action == ACTION_HTC_QUICKBOOT_POWERON
        if (!shouldStart) return

        // Direct Boot 防护：用户首次解锁前 CE 存储与 KeyStore 尚未就绪，跳过待解锁后 BOOT_COMPLETED 自动触发
        val um = context.getSystemService(Context.USER_SERVICE) as? UserManager
        if (um != null && !um.isUserUnlocked) return

        DailyOnlineCheckScheduler.scheduleNextDailyAlarm(context)
        val app = context.applicationContext as? ZjuRollcallApp ?: return
        if (app.prefsStore.monitorEnabledByUser && app.prefsStore.hasCredentialsOrCookies()) {
            val started = RollcallMonitorService.start(context)
            if (!started) {
                app.alarmController.postMonitorInterruptedNotification(
                    title = "开机自动恢复守护受限",
                    body = "系统限制从后台直接启动签到守护服务，请点击打开 TronAlarm 自动恢复守护。"
                )
            }
        }
    }

    companion object {
        private const val ACTION_QUICKBOOT_POWERON = "android.intent.action.QUICKBOOT_POWERON"
        private const val ACTION_HTC_QUICKBOOT_POWERON = "com.htc.intent.action.QUICKBOOT_POWERON"
    }
}
