package dev.finall.hyperremind.calendar

import dev.finall.hyperremind.model.AppSettings
import dev.finall.hyperremind.model.CalendarReminderSpec
import dev.finall.hyperremind.model.RepeatRule
import dev.finall.hyperremind.util.DurationParser
import org.json.JSONObject

data class RawCalendarEvent(
    val eventId: Long,
    val calendarId: Long,
    val calendarName: String,
    val title: String,
    val description: String,
    val location: String,
    val dtStart: Long,
    val dtEnd: Long?,
    val duration: String?,
    val allDay: Boolean,
    val rrule: String?,
    val nextOccurrenceStart: Long,
    val reminders: List<CalendarReminderSpec>,
    val agendaInfoJson: String?,
)

data class ClassifiedCalendarEvent(
    val dueAt: Long,
    val countdownLeadMinutes: Int,
    val eventSpanMinutes: Int,
    val hadAlarm: Boolean,
    val repeatRule: RepeatRule,
    val signature: String,
)

object CalendarEventClassifier {

    /**
     * Evaluates whether a system calendar event should be bridged into HyperRemind.
     * Returns null if the event does not satisfy the user's configured rules.
     */
    fun classify(
        event: RawCalendarEvent,
        settings: AppSettings,
        nowMs: Long,
    ): ClassifiedCalendarEvent? {
        if (!settings.calendarBridgeEnabled) return null
        if (settings.calendarAllowedIds.isNotEmpty() && event.calendarId !in settings.calendarAllowedIds) {
            return null
        }
        if (event.allDay && !settings.calendarIncludeAllDay) return null
        if (event.reminders.isEmpty()) return null

        // Ignore events that are already stale in the past (> 5 min ago)
        if (event.nextOccurrenceStart < nowMs - 5L * 60_000L) return null

        // Condition 1: start == end, or short span within user-configured threshold
        val spanMs = DurationParser.computeEventSpanMillis(event.dtStart, event.dtEnd, event.duration)
        val maxSpanMs = settings.calendarMaxSpanMinutes.coerceAtLeast(0) * 60_000L
        if (spanMs > maxSpanMs) return null

        val ep = parseXiaomiAgendaInfo(event.agendaInfoJson)

        // Condition 2 (Feature 4): Detect Xiaomi-style countdown
        val maxLead = settings.calendarCountdownMaxLeadMinutes.coerceAtLeast(1)
        val minuteList = event.reminders.map { it.minutes }.distinct().sorted()
        val hasAtStart = minuteList.any { it == 0 }
        val positiveWithinLead = minuteList.filter { it in 1..maxLead }

        val countdownLead: Int
        val dueAt: Long

        when {
            // Case A: Xiaomi Calendar explicit countdown flag ("is_countdown_reminder": true)
            ep.isCountdown && positiveWithinLead.isNotEmpty() -> {
                countdownLead = positiveWithinLead.max()
                dueAt = event.nextOccurrenceStart
            }
            // Case B: Two-tier / multi-tier reminder (e.g., 5min before + at start) -> auto countdown!
            hasAtStart && positiveWithinLead.isNotEmpty() -> {
                countdownLead = positiveWithinLead.max()
                dueAt = event.nextOccurrenceStart
            }
            // Case C: Normal single (or non-countdown) reminder -> fire at earliest reminder point
            else -> {
                countdownLead = 0
                val leadMin = minuteList.firstOrNull { it >= 0 } ?: 0
                dueAt = event.nextOccurrenceStart - leadMin * 60_000L
            }
        }

        val spanMinutes = ((spanMs + 59_999L) / 60_000L).toInt().coerceAtLeast(0)
        val signature = buildString {
            append(event.eventId).append('|')
            append(event.dtStart).append('|')
            append(event.dtEnd ?: -1L).append('|')
            append(event.duration.orEmpty()).append('|')
            append(event.title.trim()).append('|')
            append(minuteList.joinToString(","))
        }

        return ClassifiedCalendarEvent(
            dueAt = dueAt,
            countdownLeadMinutes = countdownLead,
            eventSpanMinutes = spanMinutes,
            hadAlarm = ep.needAlarm,
            repeatRule = mapRrule(event.rrule),
            signature = signature,
        )
    }

    data class XiaomiAgendaInfo(
        val needAlarm: Boolean = false,
        val isCountdown: Boolean = false,
    )

    fun parseXiaomiAgendaInfo(rawJson: String?): XiaomiAgendaInfo {
        if (rawJson.isNullOrBlank()) return XiaomiAgendaInfo()
        return runCatching {
            val obj = JSONObject(rawJson)
            XiaomiAgendaInfo(
                needAlarm = obj.optBoolean("need_alarm", false),
                isCountdown = obj.optBoolean("is_countdown_reminder", false),
            )
        }.getOrDefault(XiaomiAgendaInfo())
    }

    fun mapRrule(rrule: String?): RepeatRule {
        val upper = rrule?.uppercase().orEmpty()
        if (upper.isBlank()) return RepeatRule.NONE
        return when {
            "FREQ=DAILY" in upper -> RepeatRule.DAILY
            "FREQ=WEEKLY" in upper &&
                "MO" in upper && "TU" in upper && "WE" in upper && "TH" in upper && "FR" in upper &&
                "SA" !in upper && "SU" !in upper -> RepeatRule.WEEKDAYS
            "FREQ=WEEKLY" in upper -> RepeatRule.WEEKLY
            "FREQ=MONTHLY" in upper -> RepeatRule.MONTHLY
            else -> RepeatRule.NONE
        }
    }
}
