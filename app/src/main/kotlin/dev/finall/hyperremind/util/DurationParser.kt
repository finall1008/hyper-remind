package dev.finall.hyperremind.util

import java.util.regex.Pattern

/**
 * Parses RFC 2445 / ISO-8601 duration strings used by Android CalendarContract.Events.DURATION
 * for recurring events where DTEND is null (e.g. "P0S", "PT0S", "PT15M", "P3600S", "PT1H30M", "P1D").
 */
object DurationParser {
    private val RFC2445_PATTERN = Pattern.compile(
        "^[+-]?P(?:(\\d+)W)?(?:(\\d+)D)?(?:T?(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+)S)?)?$",
        Pattern.CASE_INSENSITIVE,
    )

    fun parseToMillis(duration: String?): Long? {
        val trimmed = duration?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val matcher = RFC2445_PATTERN.matcher(trimmed)
        if (!matcher.matches()) return null
        val weeks = matcher.group(1)?.toLongOrNull() ?: 0L
        val days = matcher.group(2)?.toLongOrNull() ?: 0L
        val hours = matcher.group(3)?.toLongOrNull() ?: 0L
        val minutes = matcher.group(4)?.toLongOrNull() ?: 0L
        val seconds = matcher.group(5)?.toLongOrNull() ?: 0L
        val totalSeconds = weeks * 7 * 86400L + days * 86400L + hours * 3600L + minutes * 60L + seconds
        return totalSeconds * 1000L
    }

    /**
     * Computes event span in milliseconds from CalendarContract fields:
     * - If RFC 2445 duration is present and parseable (standard for recurring events): parsed duration
     * - Else if dtEnd is present and > 0: dtEnd - dtStart
     * - Else (point-in-time event with no end): 0L
     */
    fun computeEventSpanMillis(dtStart: Long, dtEnd: Long?, duration: String?): Long {
        val parsed = parseToMillis(duration)
        if (parsed != null) return parsed.coerceAtLeast(0L)
        if (dtEnd != null && dtEnd > 0L) {
            return (dtEnd - dtStart).coerceAtLeast(0L)
        }
        return 0L
    }
}
