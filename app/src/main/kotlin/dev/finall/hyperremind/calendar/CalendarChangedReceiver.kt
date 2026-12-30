package dev.finall.hyperremind.calendar

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import dev.finall.hyperremind.HyperRemindApp
import java.util.concurrent.Executors

/**
 * Fast-path receiver for CalendarProvider PROVIDER_CHANGED broadcasts (<500ms latency),
 * complementing JobScheduler TriggerContentUri without any foreground service.
 */
class CalendarChangedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        Log.i(TAG, "PROVIDER_CHANGED received: ${intent.data}")
        val seq = LAST_SEQ.incrementAndGet()
        val pending = goAsync()
        val app = HyperRemindApp.from(context)
        EXECUTOR.execute {
            try {
                // Coalesce multi-step CalendarProvider writes (Event + ExtendedProperties + multi-tier Reminders)
                Thread.sleep(DEBOUNCE_MS)
                if (LAST_SEQ.get() != seq) {
                    return@execute
                }
                app.calendarBridge.scanAndImportNow()
            } catch (t: Throwable) {
                Log.e(TAG, "Fast-path calendar scan failed", t)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val TAG = "CalendarChangedReceiver"
        private const val DEBOUNCE_MS = 850L
        private val LAST_SEQ = java.util.concurrent.atomic.AtomicLong(0L)
        private val EXECUTOR = Executors.newSingleThreadExecutor()
    }
}
