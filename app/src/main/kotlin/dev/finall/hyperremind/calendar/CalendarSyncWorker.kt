package dev.finall.hyperremind.calendar

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters
import dev.finall.hyperremind.HyperRemindApp

class CalendarSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : Worker(appContext, params) {

    override fun doWork(): Result {
        val app = HyperRemindApp.from(applicationContext)
        app.calendarBridge.scanAndImportNow()
        app.calendarBridge.ensureWatchersRegistered()
        app.engine.reconcileAndSchedule()
        return Result.success()
    }
}
