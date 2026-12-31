package dev.finall.hyperremind.ui.components

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DateTimePickerHelperTest {

    @Test
    fun buildWheelWindow_coversDefaultRangeAndExpandsForDistantDate() {
        val today = LocalDate.of(2026, 12, 31)
        val normalWindow = DateTimePickerHelper.buildWheelWindow(today, today.plusDays(1))
        assertEquals(today.minusDays(30), normalWindow.startDate)
        assertEquals(today.plusDays(365), normalWindow.dateAt(normalWindow.dayCount - 1))
        assertEquals(today.plusDays(1), normalWindow.dateAt(normalWindow.indexOf(today.plusDays(1))))

        val distantFuture = LocalDate.of(2029, 6, 15)
        val expandedFuture = DateTimePickerHelper.buildWheelWindow(today, distantFuture)
        assertEquals(distantFuture, expandedFuture.dateAt(expandedFuture.indexOf(distantFuture)))
        assertTrue(expandedFuture.dateAt(expandedFuture.dayCount - 1) >= distantFuture.plusDays(60))

        val distantPast = LocalDate.of(2024, 2, 29)
        val expandedPast = DateTimePickerHelper.buildWheelWindow(today, distantPast)
        assertEquals(distantPast, expandedPast.dateAt(expandedPast.indexOf(distantPast)))
        assertTrue(expandedPast.startDate <= distantPast.minusDays(30))
    }

    @Test
    fun formatWheelDateLabel_handlesRelativeSameYearAndCrossYear() {
        val today = LocalDate.of(2026, 12, 30)
        assertEquals("今天 周三", DateTimePickerHelper.formatWheelDateLabel(today, today))
        assertEquals("明天 周四", DateTimePickerHelper.formatWheelDateLabel(LocalDate.of(2026, 12, 31), today))
        assertEquals("后天 周五", DateTimePickerHelper.formatWheelDateLabel(LocalDate.of(2027, 1, 1), today))
        assertEquals("12月25日 周五", DateTimePickerHelper.formatWheelDateLabel(LocalDate.of(2026, 12, 25), today))
        assertEquals("27年1月5日", DateTimePickerHelper.formatWheelDateLabel(LocalDate.of(2027, 1, 5), today))
    }

    @Test
    fun formatDialogSummary_andEditorDisplay() {
        val zone = ZoneId.of("Asia/Shanghai")
        val today = LocalDate.of(2026, 12, 31)

        assertEquals(
            "2026年12月31日 周四 09:05 · 今天",
            DateTimePickerHelper.formatDialogSummary(today, 9, 5, today),
        )
        assertEquals(
            "2027年1月1日 周五 08:30 · 明天",
            DateTimePickerHelper.formatDialogSummary(LocalDate.of(2027, 1, 1), 8, 30, today),
        )
        assertEquals(
            "2027年2月14日 周日 18:00",
            DateTimePickerHelper.formatDialogSummary(LocalDate.of(2027, 2, 14), 18, 0, today),
        )

        val todayEpoch = LocalDateTime.of(2026, 12, 31, 14, 5).atZone(zone).toInstant().toEpochMilli()
        assertEquals("今天 14:05", DateTimePickerHelper.formatEditorDisplay(todayEpoch, zone, today))

        val sameYearEpoch = LocalDateTime.of(2026, 12, 10, 9, 0).atZone(zone).toInstant().toEpochMilli()
        assertEquals("12月10日 周四 09:00", DateTimePickerHelper.formatEditorDisplay(sameYearEpoch, zone, today))

        val nextYearEpoch = LocalDateTime.of(2027, 3, 2, 21, 15).atZone(zone).toInstant().toEpochMilli()
        assertEquals("2027年3月2日 21:15", DateTimePickerHelper.formatEditorDisplay(nextYearEpoch, zone, today))
    }

    @Test
    fun buildMonthGrid_alignsMondayFirstAndHandlesLeapFebruary() {
        // 2026-12-01 is Tuesday -> index 1
        val dec2026 = DateTimePickerHelper.buildMonthGrid(YearMonth.of(2026, 12))
        assertEquals(42, dec2026.size)
        assertNull(dec2026[0])
        assertEquals(LocalDate.of(2026, 12, 1), dec2026[1])
        assertEquals(LocalDate.of(2026, 12, 31), dec2026[31])
        assertNull(dec2026[32])

        // 2028-02 is leap year, 2028-02-01 is Tuesday -> index 1..29
        val feb2028 = DateTimePickerHelper.buildMonthGrid(YearMonth.of(2028, 2))
        assertNull(feb2028[0])
        assertEquals(LocalDate.of(2028, 2, 1), feb2028[1])
        assertEquals(LocalDate.of(2028, 2, 29), feb2028[29])
        assertNull(feb2028[30])
    }
}
