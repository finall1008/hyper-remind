package dev.finall.hyperremind.island

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import dev.finall.hyperremind.HyperRemindApp
import java.util.concurrent.Executors

class ReminderActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(EXTRA_REMINDER_ID, -1L)
        if (id <= 0L) return
        val action = intent.action ?: return
        val isCountdown = intent.getBooleanExtra(EXTRA_IS_COUNTDOWN, false)

        val pending = goAsync()
        val app = HyperRemindApp.from(context)
        EXECUTOR.execute {
            try {
                val settings = app.settingsStore.current
                Log.i(TAG, "Notification action=$action id=$id isCountdown=$isCountdown")
                when (action) {
                    ACTION_COMPLETE -> app.engine.completeReminder(id)
                    ACTION_SNOOZE_1 -> app.engine.snoozeReminder(id, settings.snooze1Minutes)
                    ACTION_SNOOZE_2 -> app.engine.snoozeReminder(id, settings.snooze2Minutes)
                    ACTION_CANCEL_COUNTDOWN -> app.engine.cancelCountdownOnly(id)
                    ACTION_SWIPED -> app.engine.handleNotificationSwiped(id, isCountdown)
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Action handling failed", t)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val TAG = "ReminderActionReceiver"
        const val EXTRA_REMINDER_ID = "extra_reminder_id"
        const val EXTRA_IS_COUNTDOWN = "extra_is_countdown"

        const val ACTION_COMPLETE = "dev.finall.hyperremind.action.COMPLETE"
        const val ACTION_SNOOZE_1 = "dev.finall.hyperremind.action.SNOOZE_1"
        const val ACTION_SNOOZE_2 = "dev.finall.hyperremind.action.SNOOZE_2"
        const val ACTION_CANCEL_COUNTDOWN = "dev.finall.hyperremind.action.CANCEL_COUNTDOWN"
        const val ACTION_SWIPED = "dev.finall.hyperremind.action.SWIPED"

        private val EXECUTOR = Executors.newSingleThreadExecutor()
    }
}
