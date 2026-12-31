package io.github.genzju.tronalarm

import android.app.Application
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.os.SystemClock
import io.github.genzju.tronalarm.alarm.PhoneAlarmController
import io.github.genzju.tronalarm.data.network.ZjuTronAlarmClient
import io.github.genzju.tronalarm.data.storage.SecurePrefsStore
import io.github.genzju.tronalarm.service.DailyOnlineCheckScheduler
import io.github.genzju.tronalarm.service.RollcallOrchestrator
import io.github.genzju.tronalarm.ui.MainActivity
import io.github.genzju.tronalarm.ui.ZhiyunPreloadManager
import io.github.genzju.tronalarm.util.GithubUpdateChecker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class ZjuRollcallApp : Application() {

    val processStartElapsedRealtimeMs: Long = SystemClock.elapsedRealtime()
    val processStartEpochMillis: Long = System.currentTimeMillis()
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var prefsStore: SecurePrefsStore
        private set

    lateinit var tronClient: ZjuTronAlarmClient
        private set

    lateinit var alarmController: PhoneAlarmController
        private set

    lateinit var orchestrator: RollcallOrchestrator
        private set

    lateinit var updateChecker: GithubUpdateChecker
        private set

    lateinit var zhiyunPreloadManager: ZhiyunPreloadManager
        private set

    override fun onCreate() {
        super.onCreate()
        prefsStore = SecurePrefsStore(this)
        alarmController = PhoneAlarmController(this)
        tronClient = ZjuTronAlarmClient(prefsStore).apply {
            onAccountNeedsRelogin = { accountId, label, reason ->
                alarmController.postOngoingAuthExpiredNotification(accountId, label, reason)
            }
            onAccountAuthRecovered = { accountId ->
                alarmController.cancelAuthExpiredNotification(accountId)
            }
        }
        updateChecker = GithubUpdateChecker(
            store = prefsStore,
            baseClient = tronClient.httpClient
        )
        zhiyunPreloadManager = ZhiyunPreloadManager(
            appContext = this,
            appScope = applicationScope,
            prefsStore = prefsStore,
            tronClient = tronClient
        )
        orchestrator = RollcallOrchestrator(
            store = prefsStore,
            client = tronClient,
            alarmController = alarmController,
            onPreloadZhiyunForAlarm = { courseTitle, teacherName, retentionMillis, wifiOnly ->
                zhiyunPreloadManager.preloadForAlarm(courseTitle, teacherName, retentionMillis, wifiOnly)
            },
            onCancelUnclaimedZhiyunPreload = { reason ->
                zhiyunPreloadManager.clearUnclaimedPreload(reason)
            }
        )
        DailyOnlineCheckScheduler.scheduleNextDailyAlarm(this)
        registerLauncherShortcuts()
    }

    /**
     * 注册桌面图标长按快捷方式（使用系统原生 ShortcutManager，自动兼容 Release 与 Debug 包名，零新增权限）
     */
    private fun registerLauncherShortcuts() {
        runCatching {
            val sm = getSystemService(ShortcutManager::class.java) ?: return
            val shortcuts = listOf(
                ShortcutInfo.Builder(this, "shortcut_poll_now")
                    .setShortLabel("立即巡检")
                    .setLongLabel("立即巡检当前课堂签到")
                    .setIcon(Icon.createWithResource(this, R.drawable.ic_shortcut_poll))
                    .setIntent(
                        Intent(this, MainActivity::class.java).apply {
                            action = MainActivity.ACTION_SHORTCUT_POLL_NOW
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        }
                    )
                    .build(),
                ShortcutInfo.Builder(this, "shortcut_camera_qr")
                    .setShortLabel("相机扫码")
                    .setLongLabel("打开相机扫描课堂二维码")
                    .setIcon(Icon.createWithResource(this, R.drawable.ic_shortcut_camera))
                    .setIntent(
                        Intent(this, MainActivity::class.java).apply {
                            action = MainActivity.ACTION_SHORTCUT_CAMERA_QR
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        }
                    )
                    .build(),
                ShortcutInfo.Builder(this, "shortcut_qr_relay")
                    .setShortLabel("实时中继")
                    .setLongLabel("打开二维码实时中继")
                    .setIcon(Icon.createWithResource(this, R.drawable.ic_shortcut_relay))
                    .setIntent(
                        Intent(this, MainActivity::class.java).apply {
                            action = MainActivity.ACTION_SHORTCUT_QR_RELAY
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        }
                    )
                    .build()
            )
            sm.dynamicShortcuts = shortcuts
        }
    }
}
