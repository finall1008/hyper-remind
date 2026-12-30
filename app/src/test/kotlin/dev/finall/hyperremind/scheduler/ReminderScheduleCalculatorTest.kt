package dev.finall.hyperremind.scheduler

import dev.finall.hyperremind.model.ReminderItem
import dev.finall.hyperremind.model.ReminderState
import dev.finall.hyperremind.model.RepeatRule
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderScheduleCalculatorTest {

    private val now = 1_800_000_000_000L

    @Test
    fun transitionsScheduledToCountdownThenDueWithCriticalAlarm() {
        val dueAt = now + 10L * 60_000L
        val item = ReminderItem(
            id = 1L,
            title = "评审会",
            dueAt = dueAt,
            countdownLeadMinutes = 5,
            state = ReminderState.SCHEDULED,
        )

        // 10 min before due -> stays SCHEDULED, critical wakeup at countdown start (5 min before due)
        val eval1 = ReminderScheduleCalculator.evaluate(listOf(item), now, useFocusCountdown = true, maxConcurrentIslands = 3)
        assertTrue(eval1.activeCountdownIds.isEmpty())
        assertNotNull(eval1.nextWakeup)
        assertEquals(dueAt - 5L * 60_000L, eval1.nextWakeup!!.triggerAtMs)
        assertTrue(eval1.nextWakeup!!.isCritical)

        // At countdown start -> enters COUNTING_DOWN, in Focus mode next wakeup is directly dueAt (zero minute ticks!)
        val tCd = dueAt - 5L * 60_000L
        val eval2 = ReminderScheduleCalculator.evaluate(listOf(item), tCd, useFocusCountdown = true, maxConcurrentIslands = 3)
        assertEquals(setOf(1L), eval2.activeCountdownIds)
        assertEquals(dueAt, eval2.nextWakeup!!.triggerAtMs)
        assertTrue(eval2.nextWakeup!!.isCritical)

        // In native mode -> schedules 1-minute tick before dueAt
        val eval2Native = ReminderScheduleCalculator.evaluate(listOf(item), tCd, useFocusCountdown = false, maxConcurrentIslands = 3)
        assertEquals(dueAt - 4L * 60_000L, eval2Native.nextWakeup!!.triggerAtMs)

        // At dueAt -> enters DUE_ON_ISLAND, schedules 10h keepalive refresh
        val eval3 = ReminderScheduleCalculator.evaluate(listOf(item.copy(state = ReminderState.COUNTING_DOWN)), dueAt, useFocusCountdown = true, maxConcurrentIslands = 3)
        assertEquals(setOf(1L), eval3.newlyDueIds)
        assertEquals(setOf(1L), eval3.activeDueIds)
        assertEquals(dueAt + ReminderScheduleCalculator.KEEPALIVE_INTERVAL_MS, eval3.nextWakeup!!.triggerAtMs)
    }

    @Test
    fun triggersSilentKeepaliveAfterTenHours() {
        val item = ReminderItem(
            id = 2L,
            title = "拿快递",
            dueAt = now - 11L * 3600_000L,
            state = ReminderState.DUE_ON_ISLAND,
            lastNotifiedAt = now - ReminderScheduleCalculator.KEEPALIVE_INTERVAL_MS - 1000L,
        )
        val eval = ReminderScheduleCalculator.evaluate(listOf(item), now, useFocusCountdown = true, maxConcurrentIslands = 3)
        assertTrue(eval.newlyDueIds.isEmpty())
        assertEquals(setOf(2L), eval.silentRefreshDueIds)
    }

    @Test
    fun advancesWeekdaysSkippingWeekend() {
        val zone = ZoneId.of("Asia/Shanghai")
        // 2026-12-25 is Friday
        val friday = LocalDateTime.of(2026, 12, 25, 9, 0).atZone(zone).toInstant().toEpochMilli()
        val next = ReminderScheduleCalculator.nextRepeatDueAt(friday, RepeatRule.WEEKDAYS, friday, zone)
        assertNotNull(next)
        val nextZdt = java.time.Instant.ofEpochMilli(next!!).atZone(zone)
        assertEquals(28, nextZdt.dayOfMonth) // Monday 2026-12-28
    }
}
