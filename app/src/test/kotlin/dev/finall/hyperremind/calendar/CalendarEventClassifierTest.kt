package dev.finall.hyperremind.calendar

import dev.finall.hyperremind.model.AppSettings
import dev.finall.hyperremind.model.CalendarReminderSpec
import dev.finall.hyperremind.model.RepeatRule
import dev.finall.hyperremind.util.RruleHelper
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CalendarEventClassifierTest {

    private val now = 1_800_000_000_000L

    private fun baseEvent(
        dtStart: Long = now + 20L * 60_000L,
        dtEnd: Long? = dtStart,
        duration: String? = null,
        allDay: Boolean = false,
        rrule: String? = null,
        reminders: List<CalendarReminderSpec> = listOf(CalendarReminderSpec(0, 1)),
        agendaInfoJson: String? = null,
    ) = RawCalendarEvent(
        eventId = 42L,
        calendarId = 1L,
        calendarName = "本地日历",
        title = "吃药",
        description = "",
        location = "",
        dtStart = dtStart,
        dtEnd = dtEnd,
        duration = duration,
        allDay = allDay,
        rrule = rrule,
        nextOccurrenceStart = dtStart,
        reminders = reminders,
        agendaInfoJson = agendaInfoJson,
    )

    @Test
    fun interceptsPointEventWithXiaomiAlarmFlag() {
        val ev = baseEvent(
            agendaInfoJson = """{"need_alarm":true,"is_countdown_reminder":false}""",
        )
        val res = CalendarEventClassifier.classify(ev, AppSettings(calendarMaxSpanMinutes = 0), now)
        assertNotNull(res)
        assertTrue(res!!.hadAlarm)
        assertEquals(0, res.countdownLeadMinutes)
        assertEquals(ev.dtStart, res.dueAt)
    }

    @Test
    fun rejectsLongMeetingAboveMaxSpan() {
        val start = now + 30L * 60_000L
        val ev = baseEvent(dtStart = start, dtEnd = start + 60L * 60_000L)
        val res = CalendarEventClassifier.classify(ev, AppSettings(calendarMaxSpanMinutes = 15), now)
        assertNull(res)
    }

    @Test
    fun detectsTwoTierRemindersAsCountdownLikeXiaomiCalendar() {
        val start = now + 30L * 60_000L
        val ev = baseEvent(
            dtStart = start,
            dtEnd = start + 10L * 60_000L,
            reminders = listOf(
                CalendarReminderSpec(minutes = 5, method = 1),
                CalendarReminderSpec(minutes = 0, method = 1),
            ),
        )
        val res = CalendarEventClassifier.classify(ev, AppSettings(calendarMaxSpanMinutes = 15), now)
        assertNotNull(res)
        assertEquals(5, res!!.countdownLeadMinutes)
        assertEquals(start, res.dueAt)
    }

    @Test
    fun detectsExplicitXiaomiCountdownProperty() {
        val start = now + 30L * 60_000L
        val ev = baseEvent(
            dtStart = start,
            dtEnd = start,
            reminders = listOf(CalendarReminderSpec(minutes = 15, method = 1)),
            agendaInfoJson = """{"need_alarm":false,"is_countdown_reminder":true}""",
        )
        val res = CalendarEventClassifier.classify(ev, AppSettings(), now)
        assertNotNull(res)
        assertEquals(15, res!!.countdownLeadMinutes)
        assertEquals(start, res.dueAt)
    }

    @Test
    fun handlesRecurringEventWithNullDtEndAndRfc2445Duration() {
        val start = now + 20L * 60_000L
        val ev = baseEvent(
            dtStart = start,
            dtEnd = null,
            duration = "PT0S",
            rrule = "FREQ=DAILY",
            reminders = listOf(CalendarReminderSpec(0, 1)),
        )
        val res = CalendarEventClassifier.classify(ev, AppSettings(calendarMaxSpanMinutes = 0), now)
        assertNotNull(res)
        assertEquals(RepeatRule.DAILY, res!!.repeatRule)
    }

    @Test
    fun rejectsEventWithoutReminders() {
        val ev = baseEvent(reminders = emptyList())
        assertNull(CalendarEventClassifier.classify(ev, AppSettings(), now))
    }

    @Test
    fun mapsXiaomiWorkdaysRruleDespiteWkstSu() {
        val start = now + 20L * 60_000L
        val ev = baseEvent(
            dtStart = start,
            dtEnd = start + 3600_000L,
            duration = null,
            rrule = "FREQ=WEEKLY;WKST=SU;BYDAY=MO,TU,WE,TH,FR",
        )
        val res = CalendarEventClassifier.classify(ev, AppSettings(), now)
        assertNotNull(res)
        assertEquals(RepeatRule.WEEKDAYS, res!!.repeatRule)
        assertEquals("工作日", RruleHelper.formatLabel(res.repeatRule, res.repeatRrule))
    }

    @Test
    fun mapsYearlyAndMultiDayWeeklyRrules() {
        val start = now + 20L * 60_000L
        val yearly = baseEvent(
            dtStart = start,
            dtEnd = null,
            duration = "P3600S",
            rrule = "FREQ=YEARLY;WKST=SU",
        )
        val yearlyRes = CalendarEventClassifier.classify(yearly, AppSettings(), now)
        assertNotNull(yearlyRes)
        assertEquals(RepeatRule.YEARLY, yearlyRes!!.repeatRule)
        assertEquals("每年", RruleHelper.formatLabel(yearlyRes.repeatRule, yearlyRes.repeatRrule))

        val mwf = baseEvent(
            dtStart = start,
            dtEnd = null,
            duration = "P3600S",
            rrule = "FREQ=WEEKLY;WKST=SU;BYDAY=MO,WE,FR",
        )
        val mwfRes = CalendarEventClassifier.classify(mwf, AppSettings(), now)
        assertNotNull(mwfRes)
        assertEquals(RepeatRule.WEEKLY, mwfRes!!.repeatRule)
        assertEquals("FREQ=WEEKLY;WKST=SU;BYDAY=MO,WE,FR", mwfRes.repeatRrule)
        assertEquals("每周一、三、五", RruleHelper.formatLabel(mwfRes.repeatRule, mwfRes.repeatRrule))
    }

    @Test
    fun acceptsXiaoAiDefaultOneHourEventAndRejectsTwoHourMeeting() {
        val start = now + 20L * 60_000L
        val oneHour = baseEvent(dtStart = start, dtEnd = start + 3600_000L)
        assertNotNull(CalendarEventClassifier.classify(oneHour, AppSettings(), now))

        val twoHours = baseEvent(dtStart = start, dtEnd = start + 2L * 3600_000L)
        assertNull(CalendarEventClassifier.classify(twoHours, AppSettings(), now))
    }

    @Test
    fun bridgesAllDayDailyEventWithNegativeReminderOffset() {
        val shanghai = ZoneId.of("Asia/Shanghai")
        val utcMidnight = LocalDate.of(2026, 12, 31).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val nowEvening = LocalDateTime.of(2026, 12, 30, 22, 15).atZone(shanghai).toInstant().toEpochMilli()
        val ev = baseEvent(
            dtStart = utcMidnight,
            dtEnd = null,
            duration = "P1D",
            allDay = true,
            rrule = "FREQ=DAILY;WKST=SU",
            reminders = listOf(CalendarReminderSpec(minutes = -480, method = 1)),
        )
        // Disabled by default
        assertNull(CalendarEventClassifier.classify(ev, AppSettings(calendarIncludeAllDay = false), nowEvening, shanghai))

        // Enabled -> bypasses max span and fires at 2026-12-31 08:00 Asia/Shanghai
        val res = CalendarEventClassifier.classify(ev, AppSettings(calendarIncludeAllDay = true), nowEvening, shanghai)
        assertNotNull(res)
        val expected = LocalDateTime.of(2026, 12, 31, 8, 0).atZone(shanghai).toInstant().toEpochMilli()
        assertEquals(expected, res!!.dueAt)
        assertEquals(RepeatRule.DAILY, res.repeatRule)
        assertEquals(CalendarEventClassifier.ALL_DAY_SPAN_SENTINEL, res.eventSpanMinutes)

        // If today's 08:00 already passed (e.g. 2026-12-31 10:00), advances to next day 08:00
        val nextMorningNow = LocalDateTime.of(2026, 12, 31, 10, 0).atZone(shanghai).toInstant().toEpochMilli()
        val advanced = CalendarEventClassifier.classify(ev, AppSettings(calendarIncludeAllDay = true), nextMorningNow, shanghai)
        assertNotNull(advanced)
        val expectedNextDay = LocalDateTime.of(2027, 1, 1, 8, 0).atZone(shanghai).toInstant().toEpochMilli()
        assertEquals(expectedNextDay, advanced!!.dueAt)
    }

    @Test
    fun signatureReflectsRruleChanges() {
        val start = now + 20L * 60_000L
        val nonRepeat = CalendarEventClassifier.classify(baseEvent(dtStart = start, rrule = null), AppSettings(), now)!!
        val daily = CalendarEventClassifier.classify(
            baseEvent(dtStart = start, rrule = "FREQ=DAILY;WKST=SU"),
            AppSettings(),
            now,
        )!!
        assertNotEquals(nonRepeat.signature, daily.signature)
    }
}
