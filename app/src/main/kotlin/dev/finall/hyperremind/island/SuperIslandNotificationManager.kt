package dev.finall.hyperremind.island

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import dev.finall.hyperremind.R
import dev.finall.hyperremind.model.AppSettings
import dev.finall.hyperremind.model.ReminderItem
import dev.finall.hyperremind.model.ReminderSource
import dev.finall.hyperremind.ui.MainActivity
import dev.finall.hyperremind.util.HyperOsDetector
import dev.finall.hyperremind.util.IslandTextSanitizer
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import org.json.JSONObject

/**
 * Dual-protocol zero-FGS Super Island notification manager:
 * - Due reminders (`DUE_ON_ISLAND`): Android 16/17 Promoted Ongoing (3 pill buttons in expanded card,
 *   sanitized collapsed title, survives process death without any ForegroundService).
 * - Countdown reminders (`COUNTING_DOWN`):
 *   - On HyperOS (AUTO_HYPEROS / FOCUS_PRIORITY): Xiaomi Focus v2 (`miui.focus.param` with
 *     `sameWidthDigitInfo.timerInfo` -> native `HyperChronometer` second-by-second ticking on collapsed
 *     island with left icon + short title and zero app wakeups).
 *   - Fallback (`NATIVE_PROMOTED_ONLY` or non-HyperOS): Android 16/17 Promoted Ongoing with
 *     native Chronometer in expanded card + minute-granularity collapsed chip text.
 */
class SuperIslandNotificationManager(private val context: Context) {

    private val nm: NotificationManager = context.getSystemService(NotificationManager::class.java)
    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    fun ensureChannels() {
        val soundAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val dueFull = NotificationChannel(
            CH_DUE_FULL,
            "提醒到期（声音+振动）",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "提醒到达设定时间后挂载到超级岛并响铃振动"
            setSound(Settings.System.DEFAULT_NOTIFICATION_URI, soundAttrs)
            enableVibration(true)
            vibrationPattern = longArrayOf(0L, 220L, 120L, 220L)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        val dueSound = NotificationChannel(
            CH_DUE_SOUND,
            "提醒到期（仅声音）",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "提醒到达设定时间后挂载到超级岛并响铃"
            setSound(Settings.System.DEFAULT_NOTIFICATION_URI, soundAttrs)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        val dueVibrate = NotificationChannel(
            CH_DUE_VIBRATE,
            "提醒到期（仅振动）",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "提醒到达设定时间后挂载到超级岛并振动"
            setSound(null, null)
            enableVibration(true)
            vibrationPattern = longArrayOf(0L, 220L, 120L, 220L)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        val dueSilent = NotificationChannel(
            CH_DUE_SILENT,
            "提醒到期（静默保活）",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "静音提醒或 10 小时防超岛静默保活"
            setSound(null, null)
            enableVibration(false)
            enableLights(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        val countdown = NotificationChannel(
            CH_COUNTDOWN,
            "提前倒计时",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "日程或提醒开始前在超级岛实时展示倒计时"
            setSound(null, null)
            enableVibration(false)
            enableLights(false)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        nm.createNotificationChannels(listOf(dueFull, dueSound, dueVibrate, dueSilent, countdown))
    }

    fun postDueReminder(
        item: ReminderItem,
        settings: AppSettings,
        alertUser: Boolean,
    ) {
        ensureChannels()
        // Always cancel countdown slot first so Focus v2 and Promoted Ongoing never collide on the same key
        nm.cancel(countdownNotifId(item.id))

        val channelId = if (!alertUser) {
            CH_DUE_SILENT
        } else {
            when {
                settings.soundEnabled && settings.vibrationEnabled -> CH_DUE_FULL
                settings.soundEnabled -> CH_DUE_SOUND
                settings.vibrationEnabled -> CH_DUE_VIBRATE
                else -> CH_DUE_SILENT
            }
        }

        val safeTitle = IslandTextSanitizer.sanitizeForPromotedJson(item.title)
        val chipText = IslandTextSanitizer.formatCollapsedTitle(item.title, item.shortTitle)
        val body = buildDueSummary(item)

        val donePi = actionPendingIntent(ReminderActionReceiver.ACTION_COMPLETE, item.id, isCountdown = false)
        val snooze1Pi = actionPendingIntent(ReminderActionReceiver.ACTION_SNOOZE_1, item.id, isCountdown = false)
        val snooze2Pi = actionPendingIntent(ReminderActionReceiver.ACTION_SNOOZE_2, item.id, isCountdown = false)
        val swipedPi = actionPendingIntent(ReminderActionReceiver.ACTION_SWIPED, item.id, isCountdown = false)

        val builder = Notification.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_island_bell)
            .setContentTitle(safeTitle)
            .setContentText(body)
            .setOngoing(true)
            .setOnlyAlertOnce(!alertUser)
            .setColorized(false)
            .setShowWhen(true)
            .setWhen(item.effectiveDueAt)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setContentIntent(openReminderPendingIntent(item.id))
            .setDeleteIntent(swipedPi)
            .setRequestPromotedOngoing(true)
            .setShortCriticalText(chipText)
            .addAction(Notification.Action.Builder(null, "完成", donePi).build())
            .addAction(
                Notification.Action.Builder(null, "${formatDuration(settings.snooze1Minutes)}后", snooze1Pi).build(),
            )
            .addAction(
                Notification.Action.Builder(null, "${formatDuration(settings.snooze2Minutes)}后", snooze2Pi).build(),
            )

        val notification = builder.build()
        nm.notify(dueNotifId(item.id), notification)
        Log.i(
            TAG,
            "Posted DUE id=${item.id} chip='$chipText' alert=$alertUser promotable=${notification.hasPromotableCharacteristics()}",
        )
    }

    fun postCountdownReminder(
        item: ReminderItem,
        settings: AppSettings,
        nowMs: Long,
    ) {
        ensureChannels()
        nm.cancel(dueNotifId(item.id))

        val useFocus = HyperOsDetector.shouldUseFocusCountdown(context, settings.islandProtocolMode)
        val notification = if (useFocus) {
            buildFocusCountdownNotification(item, nowMs)
        } else {
            buildNativePromotedCountdownNotification(item, nowMs)
        }
        nm.notify(countdownNotifId(item.id), notification)
        Log.i(TAG, "Posted COUNTDOWN id=${item.id} useFocus=$useFocus dueAt=${item.effectiveDueAt}")
    }

    fun cancelReminder(reminderId: Long) {
        nm.cancel(dueNotifId(reminderId))
        nm.cancel(countdownNotifId(reminderId))
    }

    /** Removes notifications for reminders that should no longer be displayed on island. */
    fun pruneStaleNotifications(activeDueIds: Set<Long>, activeCountdownIds: Set<Long>) {
        val validDueNotifIds = activeDueIds.map { dueNotifId(it) }.toSet()
        val validCountdownNotifIds = activeCountdownIds.map { countdownNotifId(it) }.toSet()
        val activeSbns = runCatching { nm.activeNotifications }.getOrNull().orEmpty()
        for (sbn in activeSbns) {
            val id = sbn.id
            if (id in DUE_ID_BASE until DUE_ID_MAX && id !in validDueNotifIds) {
                nm.cancel(id)
            } else if (id in COUNTDOWN_ID_BASE until COUNTDOWN_ID_MAX && id !in validCountdownNotifIds) {
                nm.cancel(id)
            }
        }
    }

    private fun buildFocusCountdownNotification(item: ReminderItem, nowMs: Long): Notification {
        val safeTitle = IslandTextSanitizer.sanitizeForPromotedJson(item.title)
        val leftTitle = IslandTextSanitizer.formatFocusLeftTitle(item.title, item.shortTitle)
        val remainingSec = ((item.effectiveDueAt - nowMs) / 1000L).coerceAtLeast(1L)
        val timeoutMin = ((remainingSec + 59L) / 60L + 2L).coerceIn(2L, 180L)
        val subtitle = buildCountdownSummary(item)

        val donePi = actionPendingIntent(ReminderActionReceiver.ACTION_COMPLETE, item.id, isCountdown = true)
        val cancelCdPi = actionPendingIntent(ReminderActionReceiver.ACTION_CANCEL_COUNTDOWN, item.id, isCountdown = true)
        val swipedPi = actionPendingIntent(ReminderActionReceiver.ACTION_SWIPED, item.id, isCountdown = true)

        val timerInfo = JSONObject()
            .put("timerTotal", remainingSec)
            .put("timerType", -1)
            .put("timerSystemCurrent", nowMs)
            .put("timerWhen", item.effectiveDueAt)

        val leftArea = JSONObject()
            .put("type", 1)
            .put("picInfo", JSONObject().put("type", 1).put("pic", "miui.focus.pic_big_island"))
            .put("textInfo", JSONObject().put("title", leftTitle).put("showHighlightColor", true))

        val digitArea = JSONObject()
            .put("timerInfo", timerInfo)
            .put("showHighlightColor", false)

        val paramIsland = JSONObject()
            .put("highlightColor", "#4788FF")
            .put(
                "bigIslandArea",
                JSONObject()
                    .put("imageTextInfoLeft", leftArea)
                    .put("sameWidthDigitInfo", digitArea),
            )
            .put(
                "smallIslandArea",
                JSONObject().put(
                    "picInfo",
                    JSONObject().put("type", 1).put("pic", "miui.focus.pic_small_island"),
                ),
            )

        val baseInfo = JSONObject()
            .put("type", 2)
            .put("title", safeTitle)
            .put("content", subtitle)

        val actionInfo = JSONObject()
            .put("actionIntentType", 1)
            .put("actionBgColor", "#277AF7")
            .put("actionTitleColor", "#FFFFFF")
            .put("action", "miui.focus.action_done")

        val hintInfo = JSONObject()
            .put("type", 2)
            .put("timerInfo", timerInfo)
            .put("content", "距提醒")
            .put("colorContent", "#277AF7")
            .put("colorContentDark", "#4788FF")
            .put("actionInfo", actionInfo)

        val picInfo = JSONObject()
            .put("type", 1)
            .put("pic", "miui.focus.icon_feature")
            .put("picDark", "miui.focus.icon_feature")

        val paramV2 = JSONObject()
            .put("protocol", 1)
            .put("aodTitle", safeTitle)
            .put("aodPic", "miui.focus.pic_big_island")
            .put("business", "schedule_reminder")
            .put("timeout", timeoutMin)
            .put("updatable", true)
            .put("enableFloat", true)
            .put("param_island", paramIsland)
            .put("baseInfo", baseInfo)
            .put("hintInfo", hintInfo)
            .put("picInfo", picInfo)

        val root = JSONObject().put("param_v2", paramV2)

        val icon = Icon.createWithResource(context, R.drawable.ic_island_countdown)
        val pics = Bundle().apply {
            putParcelable("miui.focus.icon_feature", icon)
            putParcelable("miui.focus.pic_big_island", icon)
            putParcelable("miui.focus.pic_small_island", icon)
        }
        val actionStyle = Bundle().apply {
            putString("colorBg", "#277AF7")
            putString("colorBgDark", "#277AF7")
            putString("colorTitle", "#E6FFFFFF")
        }
        val actions = Bundle().apply {
            putParcelable(
                "miui.focus.action_done",
                Notification.Action.Builder(null, "完成", donePi).addExtras(actionStyle).build(),
            )
        }
        val extras = Bundle().apply {
            putBundle("miui.focus.pics", pics)
            putBundle("miui.focus.actions", actions)
            putString("miui.focus.param", root.toString())
        }

        // IMPORTANT: Do NOT call setRequestPromotedOngoing(true) here!
        // HyperOS FocusNotificationController overwrites miui.focus.param whenever isPromotedOngoing == true.
        return Notification.Builder(context, CH_COUNTDOWN)
            .setSmallIcon(R.drawable.ic_island_countdown)
            .setContentTitle(safeTitle)
            .setContentText(subtitle)
            .setWhen(item.effectiveDueAt)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setContentIntent(openReminderPendingIntent(item.id))
            .setDeleteIntent(swipedPi)
            .addAction(Notification.Action.Builder(null, "提前完成", donePi).build())
            .addAction(Notification.Action.Builder(null, "关倒计时", cancelCdPi).build())
            .addExtras(extras)
            .build()
    }

    private fun buildNativePromotedCountdownNotification(item: ReminderItem, nowMs: Long): Notification {
        val safeTitle = IslandTextSanitizer.sanitizeForPromotedJson(item.title)
        val remainingMs = (item.effectiveDueAt - nowMs).coerceAtLeast(0L)
        val chipText = IslandTextSanitizer.formatNativeCountdownChip(item.title, item.shortTitle, remainingMs)
        val subtitle = buildCountdownSummary(item)

        val donePi = actionPendingIntent(ReminderActionReceiver.ACTION_COMPLETE, item.id, isCountdown = true)
        val cancelCdPi = actionPendingIntent(ReminderActionReceiver.ACTION_CANCEL_COUNTDOWN, item.id, isCountdown = true)
        val swipedPi = actionPendingIntent(ReminderActionReceiver.ACTION_SWIPED, item.id, isCountdown = true)

        return Notification.Builder(context, CH_COUNTDOWN)
            .setSmallIcon(R.drawable.ic_island_countdown)
            .setContentTitle(safeTitle)
            .setContentText(subtitle)
            .setWhen(item.effectiveDueAt)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setColorized(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setContentIntent(openReminderPendingIntent(item.id))
            .setDeleteIntent(swipedPi)
            .setRequestPromotedOngoing(true)
            .setShortCriticalText(chipText)
            .addAction(Notification.Action.Builder(null, "提前完成", donePi).build())
            .addAction(Notification.Action.Builder(null, "关倒计时", cancelCdPi).build())
            .build()
    }

    private fun buildDueSummary(item: ReminderItem): String {
        val parts = mutableListOf<String>()
        val timeText = Instant.ofEpochMilli(item.effectiveDueAt).atZone(ZoneId.systemDefault()).format(timeFormatter)
        if (item.isSnoozed) {
            parts.add("延后至 $timeText")
        } else {
            parts.add("计划 $timeText")
        }
        if (item.source == ReminderSource.CALENDAR) {
            parts.add("日历接管")
        }
        if (item.note.isNotBlank()) {
            parts.add(item.note.replace('\n', ' ').trim().take(28))
        }
        return parts.joinToString(" · ")
    }

    private fun buildCountdownSummary(item: ReminderItem): String {
        val timeText = Instant.ofEpochMilli(item.effectiveDueAt).atZone(ZoneId.systemDefault()).format(timeFormatter)
        val notePart = item.note.replace('\n', ' ').trim().take(24)
        return if (notePart.isNotBlank()) {
            "$timeText 开始 · $notePart"
        } else {
            "将于 $timeText 开始"
        }
    }

    private fun openReminderPendingIntent(reminderId: Long): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_REMINDER_ID, reminderId)
        }
        return PendingIntent.getActivity(
            context,
            (OPEN_REQ_BASE + (reminderId % 10000L)).toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun actionPendingIntent(action: String, reminderId: Long, isCountdown: Boolean): PendingIntent {
        val intent = Intent(context, ReminderActionReceiver::class.java).apply {
            this.action = action
            putExtra(ReminderActionReceiver.EXTRA_REMINDER_ID, reminderId)
            putExtra(ReminderActionReceiver.EXTRA_IS_COUNTDOWN, isCountdown)
        }
        val salt = when (action) {
            ReminderActionReceiver.ACTION_COMPLETE -> 1
            ReminderActionReceiver.ACTION_SNOOZE_1 -> 2
            ReminderActionReceiver.ACTION_SNOOZE_2 -> 3
            ReminderActionReceiver.ACTION_CANCEL_COUNTDOWN -> 4
            else -> 5
        }
        val reqCode = ((reminderId % 5000L).toInt() * 10) + salt + (if (isCountdown) 50000 else 0)
        return PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        private const val TAG = "SuperIslandNotif"

        const val CH_DUE_FULL = "reminder_due_full"
        const val CH_DUE_SOUND = "reminder_due_sound"
        const val CH_DUE_VIBRATE = "reminder_due_vibrate"
        const val CH_DUE_SILENT = "reminder_due_silent"
        const val CH_COUNTDOWN = "reminder_countdown"

        private const val DUE_ID_BASE = 51000
        private const val DUE_ID_MAX = 71000
        private const val COUNTDOWN_ID_BASE = 71000
        private const val COUNTDOWN_ID_MAX = 91000
        private const val OPEN_REQ_BASE = 91000

        fun dueNotifId(reminderId: Long): Int = DUE_ID_BASE + (reminderId.coerceAtLeast(0L) % 20000L).toInt()
        fun countdownNotifId(reminderId: Long): Int = COUNTDOWN_ID_BASE + (reminderId.coerceAtLeast(0L) % 20000L).toInt()

        fun formatDuration(minutes: Int): String = when {
            minutes >= 60 && minutes % 60 == 0 -> "${minutes / 60}小时"
            minutes > 60 -> "${minutes / 60}时${minutes % 60}分"
            else -> "${minutes}分钟"
        }
    }
}
