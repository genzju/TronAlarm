package io.github.genzju.tronalarm.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.genzju.tronalarm.ZjuRollcallApp

class AlarmActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == ACTION_DISMISS_ALARM) {
            val app = context.applicationContext as? ZjuRollcallApp
            app?.alarmController?.dismissAlarm()
        }
    }

    companion object {
        const val ACTION_DISMISS_ALARM = "io.github.genzju.tronalarm.ACTION_DISMISS_ALARM"
    }
}
