package dev.finall.hyperremind.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class DurationParserTest {

    @Test
    fun parsesStandardRfc2445Durations() {
        assertEquals(0L, DurationParser.parseToMillis("P0S"))
        assertEquals(0L, DurationParser.parseToMillis("PT0S"))
        assertEquals(15L * 60_000L, DurationParser.parseToMillis("PT15M"))
        assertEquals(3600L * 1000L, DurationParser.parseToMillis("P3600S"))
        assertEquals((90L * 60_000L), DurationParser.parseToMillis("PT1H30M"))
        assertEquals(86400_000L, DurationParser.parseToMillis("P1D"))
        assertNull(DurationParser.parseToMillis("invalid"))
        assertNull(DurationParser.parseToMillis(null))
    }

    @Test
    fun computesSpanForNormalRecurringAndPointEvents() {
        val start = 1_700_000_000_000L
        assertEquals(0L, DurationParser.computeEventSpanMillis(start, start, null))
        assertEquals(10L * 60_000L, DurationParser.computeEventSpanMillis(start, start + 600_000L, null))
        // Recurring event: dtEnd == null, duration == PT15M
        assertEquals(15L * 60_000L, DurationParser.computeEventSpanMillis(start, null, "PT15M"))
        // Recurring event with both series dtEnd and per-instance duration -> prefers duration
        assertEquals(3600_000L, DurationParser.computeEventSpanMillis(start, start + 365L * 86400_000L, "P3600S"))
        // Point event: both null
        assertEquals(0L, DurationParser.computeEventSpanMillis(start, null, null))
    }

    @Test
    fun sanitizesJsonBreakingCharactersForHyperOsPromoted() {
        val dirty = "会议\"评审\"\\总结\n第二行"
        val clean = IslandTextSanitizer.sanitizeForPromotedJson(dirty)
        assertFalse(clean.contains('"'))
        assertFalse(clean.contains('\\'))
        assertFalse(clean.contains('\n'))
        assertEquals("会议“评审“ 总结 第二行", clean)
    }

    @Test
    fun formatsCollapsedTitleAndNativeCountdownChip() {
        assertEquals("去楼下拿快递", IslandTextSanitizer.formatCollapsedTitle("去楼下拿快递"))
        assertEquals("下午三点开项目", IslandTextSanitizer.formatCollapsedTitle("下午三点开项目评审会"))
        val chip = IslandTextSanitizer.formatNativeCountdownChip("产品评审会", "", 5L * 60_000L)
        assertEquals("5分 产品评审会", chip)
        val longChip = IslandTextSanitizer.formatNativeCountdownChip("下午产品评审会议总结", "", 5L * 60_000L)
        assertEquals("5分 下午产品评", longChip)
    }
}
