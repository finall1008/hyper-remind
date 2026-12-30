package dev.finall.hyperremind.scheduler

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import dev.finall.hyperremind.HyperRemindApp
import java.util.concurrent.Executors

class BootAndTimeReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        Log.i(TAG, "System event received: $action")
        val pending = goAsync()
        val app = HyperRemindApp.from(context)
        EXECUTOR.execute {
            try {
                app.engine.reconcileAndSchedule(forceRepostActiveIslands = true)
                app.calendarBridge.ensureWatchersRegistered()
                app.calendarBridge.scanAndImportNow()
            } catch (t: Throwable) {
                Log.e(TAG, "Recovery failed for $action", t)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val TAG = "BootAndTimeReceiver"
        private val EXECUTOR = Executors.newSingleThreadExecutor()
    }
}
