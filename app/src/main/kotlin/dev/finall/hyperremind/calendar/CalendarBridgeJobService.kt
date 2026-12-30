package dev.finall.hyperremind.calendar

import android.app.job.JobParameters
import android.app.job.JobService
import android.util.Log
import dev.finall.hyperremind.HyperRemindApp
import java.util.concurrent.Executors

/**
 * Zero-foreground-service calendar change watcher managed by Android JobScheduler
 * (`TriggerContentUri` on Events & Reminders). Runs briefly on change, re-arms itself, and exits.
 */
class CalendarBridgeJobService : JobService() {

    override fun onStartJob(params: JobParameters): Boolean {
        Log.i(TAG, "TriggerContentUri fired! uris=${params.triggeredContentUris?.joinToString()}")
        val app = HyperRemindApp.from(this)
        EXECUTOR.execute {
            try {
                app.calendarBridge.scanAndImportNow()
            } catch (t: Throwable) {
                Log.e(TAG, "Calendar scan job failed", t)
            } finally {
                // Finish first so re-arming with the same jobId does not trigger onStopJob on ourselves
                jobFinished(params, false)
                app.calendarBridge.ensureWatchersRegistered(forceReschedule = true)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true

    companion object {
        private const val TAG = "CalendarBridgeJobSvc"
        private val EXECUTOR = Executors.newSingleThreadExecutor()
    }
}
