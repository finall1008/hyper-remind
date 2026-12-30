package dev.finall.hyperremind.scheduler

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import dev.finall.hyperremind.HyperRemindApp
import java.util.concurrent.Executors

class ReminderAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_TICK) return
        val pending = goAsync()
        val app = HyperRemindApp.from(context)
        EXECUTOR.execute {
            try {
                Log.i(TAG, "Alarm tick received")
                app.engine.reconcileAndSchedule()
            } catch (t: Throwable) {
                Log.e(TAG, "Alarm tick failed", t)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val TAG = "ReminderAlarmReceiver"
        const val ACTION_TICK = "dev.finall.hyperremind.action.ALARM_TICK"
        private val EXECUTOR = Executors.newSingleThreadExecutor()
    }
}
