package dev.finall.hyperremind.util

/**
 * Sanitizes and formats titles for HyperOS 4 Super Island.
 *
 * CRITICAL SYSTEM BUG WORKAROUND:
 * HyperOS 4 `PromotedNotificationParamUtils.getLiveUpdateJsonString()` interpolates
 * `shortCriticalText` / `EXTRA_TITLE` directly into a raw JSON string literal without
 * escaping `"`, `\`, or newlines. Any unescaped quote/backslash/newline breaks JSON
 * parsing in SystemUI and silently prevents Super Island display.
 */
object IslandTextSanitizer {

    private val WHITESPACE_RUN = Regex("\\s+")

    /** Strips/replaces characters that break HyperOS 4 raw JSON interpolation. */
    fun sanitizeForPromotedJson(raw: String): String {
        val cleaned = raw
            .replace('\r', ' ')
            .replace('\n', ' ')
            .replace('\t', ' ')
            .replace('"', '“')
            .replace('\\', ' ')
            .replace(WHITESPACE_RUN, " ")
            .trim()
        return cleaned.ifEmpty { "提醒事项" }
    }

    /**
     * Produces a crisp collapsed pill title that fits cleanly in HyperOS 4 Super Island
     * (Xiaomi 18 Pro verified: ~6-7 CJK chars render at 1.0x scale without fade-out).
     */
    fun formatCollapsedTitle(title: String, explicitShortTitle: String = "", maxWidthUnits: Int = 14): String {
        val source = sanitizeForPromotedJson(explicitShortTitle.ifBlank { title })
        return truncateByDisplayWidth(source, maxWidthUnits)
    }

    /**
     * Formats native Promoted Ongoing countdown chip text (used when Focus protocol is off).
     * Example: "5分 评审会" or "<1分 评审会".
     */
    fun formatNativeCountdownChip(title: String, explicitShortTitle: String, remainingMillis: Long): String {
        val minutes = ((remainingMillis + 59_999L) / 60_000L).coerceAtLeast(0L)
        val prefix = when {
            minutes <= 0L -> "即将"
            minutes == 1L && remainingMillis < 60_000L -> "<1分"
            minutes >= 60L -> "${minutes / 60}时${minutes % 60}分"
            else -> "${minutes}分"
        }
        val cleanTitle = sanitizeForPromotedJson(explicitShortTitle.ifBlank { title })
        val remainingUnits = (14 - displayWidth(prefix) - 1).coerceAtLeast(4)
        val shortTitle = truncateByDisplayWidth(cleanTitle, remainingUnits)
        return "$prefix $shortTitle"
    }

    /**
     * Formats Focus protocol left-slot title (sits next to the bell icon on the left of camera hole;
     * right side is reserved for native `HyperChronometer` mm:ss countdown).
     */
    fun formatFocusLeftTitle(title: String, explicitShortTitle: String = ""): String {
        val source = sanitizeForPromotedJson(explicitShortTitle.ifBlank { title })
        return truncateByDisplayWidth(source, 8)
    }

    fun truncateByDisplayWidth(text: String, maxUnits: Int): String {
        var used = 0
        val out = StringBuilder()
        for (ch in text) {
            val w = charWidth(ch)
            if (used + w > maxUnits) break
            out.append(ch)
            used += w
        }
        return out.toString().trim().ifEmpty { text.take(4) }
    }

    private fun displayWidth(text: String): Int = text.sumOf { charWidth(it) }

    private fun charWidth(ch: Char): Int = if (ch.code <= 0x7F) 1 else 2
}
