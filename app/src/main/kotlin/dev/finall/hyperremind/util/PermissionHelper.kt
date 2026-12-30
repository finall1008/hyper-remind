package dev.finall.hyperremind.util

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

data class PermissionAudit(
    val notificationsEnabled: Boolean,
    val promotedNotificationsAllowed: Boolean,
    val exactAlarmAllowed: Boolean,
    val calendarReadWriteGranted: Boolean,
    val ignoringBatteryOptimizations: Boolean,
    val isHyperOs: Boolean,
) {
    val allCoreReady: Boolean
        get() = notificationsEnabled && promotedNotificationsAllowed && exactAlarmAllowed

    val missingCount: Int
        get() = listOf(
            notificationsEnabled,
            promotedNotificationsAllowed,
            exactAlarmAllowed,
            calendarReadWriteGranted,
            ignoringBatteryOptimizations,
        ).count { !it }
}

object PermissionHelper {

    fun audit(context: Context): PermissionAudit {
        val nm = context.getSystemService(NotificationManager::class.java)
        val am = context.getSystemService(AlarmManager::class.java)
        val pm = context.getSystemService(PowerManager::class.java)

        val notifEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED)

        val promoted = if (Build.VERSION.SDK_INT >= 36) {
            runCatching { nm.canPostPromotedNotifications() }.getOrDefault(false)
        } else {
            true
        }

        val exactAlarm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            am.canScheduleExactAlarms()
        } else {
            true
        }

        val calGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED

        val ignoreBattery = pm.isIgnoringBatteryOptimizations(context.packageName)

        return PermissionAudit(
            notificationsEnabled = notifEnabled,
            promotedNotificationsAllowed = promoted,
            exactAlarmAllowed = exactAlarm,
            calendarReadWriteGranted = calGranted,
            ignoringBatteryOptimizations = ignoreBattery,
            isHyperOs = HyperOsDetector.isHyperOs(context),
        )
    }

    fun notificationSettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun promotedSettingsIntent(context: Context): Intent =
        if (Build.VERSION.SDK_INT >= 36) {
            Intent("android.settings.MANAGE_APP_POST_PROMOTED_NOTIFICATIONS").apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            notificationSettingsIntent(context)
        }

    fun exactAlarmSettingsIntent(context: Context): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            appDetailsIntent(context)
        }

    fun batteryOptimizationIntent(context: Context): Intent =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun miuiAutoStartIntent(context: Context): Intent {
        val candidates = listOf(
            Intent().setComponent(
                ComponentName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartManagementActivity",
                ),
            ),
            Intent("miui.intent.action.OP_AUTO_START").addCategory(Intent.CATEGORY_DEFAULT),
        )
        for (candidate in candidates) {
            if (candidate.resolveActivity(context.packageManager) != null) {
                candidate.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                return candidate
            }
        }
        return appDetailsIntent(context)
    }

    fun appDetailsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
}
