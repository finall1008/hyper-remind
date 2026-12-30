package dev.finall.hyperremind.scheduler

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import dev.finall.hyperremind.model.AppSettings
import dev.finall.hyperremind.ui.MainActivity

class ReminderScheduler(private val context: Context) {

    private val alarmManager = context.getSystemService(AlarmManager::class.java)

    fun scheduleNext(plan: WakeupPlan?, settings: AppSettings) {
        val triggerPi = alarmPendingIntent()
        alarmManager.cancel(triggerPi)

        if (plan == null) {
            Log.d(TAG, "No future wakeup needed; alarm cleared.")
            return
        }

        val triggerAt = plan.triggerAtMs
        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()

        if (plan.isCritical && settings.useAlarmClock) {
            val showPi = PendingIntent.getActivity(
                context,
                REQ_SHOW_ALARM,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            runCatching {
                alarmManager.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAt, showPi), triggerPi)
                Log.i(TAG, "Scheduled setAlarmClock at $triggerAt (delta=${triggerAt - System.currentTimeMillis()}ms)")
                return
            }.onFailure { err ->
                Log.w(TAG, "setAlarmClock failed, falling back to setExactAndAllowWhileIdle", err)
            }
        }

        if (canExact) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, triggerPi)
            Log.i(TAG, "Scheduled setExactAndAllowWhileIdle at $triggerAt (critical=${plan.isCritical})")
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, triggerPi)
            Log.w(TAG, "Exact alarm permission missing; fell back to setAndAllowWhileIdle at $triggerAt")
        }
    }

    private fun alarmPendingIntent(): PendingIntent {
        val intent = Intent(context, ReminderAlarmReceiver::class.java).apply {
            action = ReminderAlarmReceiver.ACTION_TICK
        }
        return PendingIntent.getBroadcast(
            context,
            REQ_NEXT_TICK,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        private const val TAG = "ReminderScheduler"
        private const val REQ_NEXT_TICK = 31001
        private const val REQ_SHOW_ALARM = 31002
    }
}
