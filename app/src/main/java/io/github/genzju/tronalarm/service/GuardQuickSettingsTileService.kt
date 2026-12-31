package io.github.genzju.tronalarm.service

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.genzju.tronalarm.ZjuRollcallApp
import io.github.genzju.tronalarm.ui.MainActivity

/**
 * 系统下拉状态栏快捷磁贴（Quick Settings Tile）：
 * - 一键启停「后台签到守护」，无需先打开应用；
 * - 实时展示守护状态与今日轮询次数（API 29+ 副标题）；
 * - 零新增应用权限。
 */
class GuardQuickSettingsTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTileState()
    }

    override fun onClick() {
        super.onClick()
        val app = application as? ZjuRollcallApp ?: return
        val running = app.orchestrator.runtimeStateFlow.value.isServiceRunning
        if (running) {
            RollcallMonitorService.stop(applicationContext)
            syncTileState(runningOverride = false)
            return
        }

        if (!app.prefsStore.hasCredentialsOrCookies()) {
            openMainActivityAndCollapse(openTab = 1)
            return
        }

        val started = RollcallMonitorService.start(applicationContext)
        if (!started) {
            openMainActivityAndCollapse(openTab = 0)
        } else {
            syncTileState(runningOverride = true)
        }
    }

    private fun syncTileState(runningOverride: Boolean? = null) {
        val tile = qsTile ?: return
        val app = application as? ZjuRollcallApp ?: return
        val running = runningOverride ?: app.orchestrator.runtimeStateFlow.value.isServiceRunning
        val todayPolls = app.prefsStore.guardStatsFlow.value.todayBucket().polls

        tile.state = if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "签到守护"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (running) "运行中 · 今日${todayPolls}次" else "已暂停"
        }
        runCatching { tile.updateTile() }
    }

    private fun openMainActivityAndCollapse(openTab: Int) {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_TAB, openTab)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pi = PendingIntent.getActivity(
                    this,
                    QS_OPEN_MAIN_REQUEST_CODE,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        }
    }

    companion object {
        private const val QS_OPEN_MAIN_REQUEST_CODE = 305

        fun requestSync(context: Context) {
            runCatching {
                val appCtx = context.applicationContext
                requestListeningState(
                    appCtx,
                    ComponentName(appCtx, GuardQuickSettingsTileService::class.java)
                )
            }
        }
    }
}
