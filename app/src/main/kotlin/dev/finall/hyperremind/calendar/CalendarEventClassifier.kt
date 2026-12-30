package dev.finall.hyperremind.calendar

import dev.finall.hyperremind.model.AppSettings
import dev.finall.hyperremind.model.CalendarReminderSpec
import dev.finall.hyperremind.model.RepeatRule
import dev.finall.hyperremind.util.DurationParser
import dev.finall.hyperremind.util.RruleHelper
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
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
    val displayStartAt: Long,
    val countdownLeadMinutes: Int,
    val eventSpanMinutes: Int,
    val hadAlarm: Boolean,
    val repeatRule: RepeatRule,
    val repeatRrule: String,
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
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): ClassifiedCalendarEvent? {
        if (!settings.calendarBridgeEnabled) return null
        if (settings.calendarAllowedIds.isNotEmpty() && event.calendarId !in settings.calendarAllowedIds) {
            return null
        }
        if (event.allDay && !settings.calendarIncludeAllDay) return null
        if (event.reminders.isEmpty()) return null

        val normalizedRrule = RruleHelper.normalize(event.rrule)
        val repeatRule = RruleHelper.toRepeatRule(normalizedRrule)
        val effectiveRrule = if (repeatRule != RepeatRule.NONE) normalizedRrule else ""
        val staleCutoff = nowMs - 5L * 60_000L

        val spanMs = DurationParser.computeEventSpanMillis(event.dtStart, event.dtEnd, event.duration)
        if (!event.allDay) {
            // Condition 1: start == end, or short span within user-configured threshold
            val maxSpanMs = settings.calendarMaxSpanMinutes.coerceAtLeast(0) * 60_000L
            if (spanMs > maxSpanMs) return null
        }

        val ep = parseXiaomiAgendaInfo(event.agendaInfoJson)
        val minuteList = event.reminders.map { it.minutes }.distinct().sorted()

        val countdownLead: Int
        val dueAt: Long
        val displayStartAt: Long

        if (event.allDay) {
            // Android CalendarProvider stores all-day DTSTART/BEGIN as UTC midnight for the local calendar date.
            val utcDate = Instant.ofEpochMilli(event.nextOccurrenceStart).atZone(ZoneOffset.UTC).toLocalDate()
            val localDayStartMs = utcDate.atStartOfDay(zoneId).toInstant().toEpochMilli()

            // Negative minutes on all-day events mean offset AFTER local midnight (e.g. -480 => 08:00 same day).
            // -1 is Android's CalendarContract.Reminders.MINUTES_DEFAULT sentinel.
            val validMinutes = minuteList.filter { it != -1 }
            val candidateDueTimes = validMinutes.map { m -> localDayStartMs - m * 60_000L }.sorted()
            val rawDueAt = candidateDueTimes.firstOrNull { it >= staleCutoff }
                ?: candidateDueTimes.firstOrNull()
                ?: (localDayStartMs + 8L * 3600_000L)

            dueAt = if (rawDueAt < staleCutoff) {
                if (repeatRule != RepeatRule.NONE) {
                    RruleHelper.nextOccurrence(rawDueAt, repeatRule, effectiveRrule, staleCutoff, zoneId)
                        ?: return null
                } else {
                    return null
                }
            } else {
                rawDueAt
            }
            countdownLead = 0
            displayStartAt = dueAt
        } else {
            val occurrenceStart = if (event.nextOccurrenceStart < staleCutoff) {
                if (repeatRule != RepeatRule.NONE) {
                    RruleHelper.nextOccurrence(event.nextOccurrenceStart, repeatRule, effectiveRrule, staleCutoff, zoneId)
                        ?: return null
                } else {
                    return null
                }
            } else {
                event.nextOccurrenceStart
            }

            // Condition 2 (Feature 4): Detect Xiaomi-style countdown
            val maxLead = settings.calendarCountdownMaxLeadMinutes.coerceAtLeast(1)
            val hasAtStart = minuteList.any { it == 0 }
            val positiveWithinLead = minuteList.filter { it in 1..maxLead }

            when {
                // Case A: Xiaomi Calendar explicit countdown flag ("is_countdown_reminder": true)
                ep.isCountdown && positiveWithinLead.isNotEmpty() -> {
                    countdownLead = positiveWithinLead.max()
                    dueAt = occurrenceStart
                }
                // Case B: Two-tier / multi-tier reminder (e.g., 5min before + at start) -> auto countdown!
                hasAtStart && positiveWithinLead.isNotEmpty() -> {
                    countdownLead = positiveWithinLead.max()
                    dueAt = occurrenceStart
                }
                // Case C: Normal single (or non-countdown) reminder -> fire at earliest reminder point
                else -> {
                    countdownLead = 0
                    val leadMin = minuteList.firstOrNull { it >= 0 } ?: 0
                    dueAt = occurrenceStart - leadMin * 60_000L
                }
            }
            displayStartAt = occurrenceStart
        }

        val spanMinutes = if (event.allDay) {
            ALL_DAY_SPAN_SENTINEL
        } else {
            ((spanMs + 59_999L) / 60_000L).toInt().coerceAtLeast(0)
        }
        val signature = buildString {
            append(event.eventId).append('|')
            append(event.dtStart).append('|')
            append(event.dtEnd ?: -1L).append('|')
            append(event.duration.orEmpty()).append('|')
            append(if (event.allDay) '1' else '0').append('|')
            append(normalizedRrule).append('|')
            append(event.title.trim()).append('|')
            append(minuteList.joinToString(","))
        }

        return ClassifiedCalendarEvent(
            dueAt = dueAt,
            displayStartAt = displayStartAt,
            countdownLeadMinutes = countdownLead,
            eventSpanMinutes = spanMinutes,
            hadAlarm = ep.needAlarm,
            repeatRule = repeatRule,
            repeatRrule = effectiveRrule,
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

    fun mapRrule(rrule: String?): RepeatRule = RruleHelper.toRepeatRule(rrule)

    const val ALL_DAY_SPAN_SENTINEL: Int = -1
}
