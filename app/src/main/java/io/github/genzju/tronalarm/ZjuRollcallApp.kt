package io.github.genzju.tronalarm

import android.app.Application
import android.os.SystemClock
import io.github.genzju.tronalarm.alarm.PhoneAlarmController
import io.github.genzju.tronalarm.data.network.ZjuTronAlarmClient
import io.github.genzju.tronalarm.data.storage.SecurePrefsStore
import io.github.genzju.tronalarm.service.DailyOnlineCheckScheduler
import io.github.genzju.tronalarm.service.RollcallOrchestrator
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
    }
}
