package dev.finall.hyperremind.calendar

import dev.finall.hyperremind.model.AppSettings
import dev.finall.hyperremind.model.CalendarReminderSpec
import dev.finall.hyperremind.model.RepeatRule
import org.junit.Assert.assertEquals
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
}
