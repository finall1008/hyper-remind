package dev.finall.hyperremind.model

import kotlinx.serialization.Serializable

enum class ReminderState(val label: String) {
    SCHEDULED("等待中"),
    COUNTING_DOWN("倒计时中"),
    DUE_ON_ISLAND("已到期上岛"),
    COMPLETED("已完成"),
    CANCELLED("已取消"),
}

enum class ReminderSource(val label: String) {
    MANUAL("手动创建"),
    CALENDAR("日历接管"),
}

enum class RepeatRule(val label: String) {
    NONE("不重复"),
    DAILY("每天"),
    WEEKDAYS("工作日"),
    WEEKLY("每周"),
    MONTHLY("每月"),
    YEARLY("每年"),
}

enum class IslandProtocolMode(val label: String, val summary: String) {
    AUTO_HYPEROS(
        "自动（HyperOS 优先焦点倒计时）",
        "识别到 HyperOS 时倒计时走小米焦点协议（左标题+右原生秒表），到期走原生三按钮",
    ),
    FOCUS_PRIORITY(
        "强制焦点倒计时协议",
        "倒计时始终发小米焦点协议 param_v2，需系统允许焦点通知或 HyperModifier 解除白名单",
    ),
    NATIVE_PROMOTED_ONLY(
        "仅原生实时动态",
        "全场景使用 Android 16/17 原生 Promoted Ongoing，免白名单、缩回态按分钟刷新",
    ),
}

enum class SwipeDismissPolicy(val label: String, val summary: String) {
    AUTO_RESTORE("防误滑自动补挂", "在通知栏不小心滑掉时自动重新挂回超级岛，直到点击完成或延后"),
    KEEP_IN_APP_ONLY("仅撤岛保留待办", "滑掉后不再强行补挂，但条目在 App 内仍保持未完成"),
}

enum class BridgeStatus(val label: String) {
    IMPORTED("已接管"),
    REVERTED("已还原回日历"),
    IGNORED("已忽略"),
}

@Serializable
data class CalendarReminderSpec(
    val minutes: Int,
    val method: Int,
)

data class ReminderItem(
    val id: Long = 0L,
    val title: String,
    val shortTitle: String = "",
    val note: String = "",
    val dueAt: Long,
    val snoozeUntil: Long? = null,
    val countdownLeadMinutes: Int = 0,
    val countdownDismissedForCycle: Boolean = false,
    val repeatRule: RepeatRule = RepeatRule.NONE,
    val repeatRrule: String = "",
    val state: ReminderState = ReminderState.SCHEDULED,
    val source: ReminderSource = ReminderSource.MANUAL,
    val sourceCalendarEventId: Long? = null,
    val sourceCalendarHadAlarm: Boolean = false,
    val sourceCalendarName: String = "",
    val lastNotifiedAt: Long = 0L,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = createdAt,
    val completedAt: Long? = null,
) {
    val effectiveDueAt: Long
        get() = snoozeUntil ?: dueAt

    val isSnoozed: Boolean
        get() = snoozeUntil != null

    val countdownStartAt: Long?
        get() = if (countdownLeadMinutes > 0 && !countdownDismissedForCycle) {
            effectiveDueAt - countdownLeadMinutes * 60_000L
        } else {
            null
        }

    val isActive: Boolean
        get() = state == ReminderState.SCHEDULED ||
            state == ReminderState.COUNTING_DOWN ||
            state == ReminderState.DUE_ON_ISLAND

    val isOnIsland: Boolean
        get() = state == ReminderState.COUNTING_DOWN || state == ReminderState.DUE_ON_ISLAND
}

data class CalendarBridgeRecord(
    val calendarEventId: Long,
    val calendarId: Long,
    val calendarName: String,
    val eventTitle: String,
    val eventDtStart: Long,
    val eventSpanMinutes: Int,
    val eventSignature: String,
    val importedReminderId: Long?,
    val originalReminders: List<CalendarReminderSpec>,
    val hadAlarm: Boolean,
    val detectedCountdownMinutes: Int,
    val repeatRule: RepeatRule = RepeatRule.NONE,
    val repeatRrule: String = "",
    val status: BridgeStatus,
    val handledAt: Long,
)

data class CalendarAccountInfo(
    val id: Long,
    val displayName: String,
    val accountName: String,
    val accountType: String,
    val color: Int,
)

data class AppSettings(
    val snooze1Minutes: Int = 5,
    val snooze2Minutes: Int = 30,
    val calendarBridgeEnabled: Boolean = true,
    val calendarMaxSpanMinutes: Int = 60,
    val calendarIncludeAllDay: Boolean = false,
    val calendarAllowedIds: Set<Long> = emptySet(),
    val calendarCountdownMaxLeadMinutes: Int = 60,
    val defaultCountdownLeadMinutes: Int = 0,
    val islandProtocolMode: IslandProtocolMode = IslandProtocolMode.AUTO_HYPEROS,
    val useAlarmClock: Boolean = true,
    val soundEnabled: Boolean = true,
    val vibrationEnabled: Boolean = true,
    val swipeDismissPolicy: SwipeDismissPolicy = SwipeDismissPolicy.AUTO_RESTORE,
    val maxConcurrentIslands: Int = 3,
)
