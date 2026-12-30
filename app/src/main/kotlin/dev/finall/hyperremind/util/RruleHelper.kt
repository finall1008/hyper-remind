package dev.finall.hyperremind.util

import dev.finall.hyperremind.model.RepeatRule
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/**
 * Lightweight RFC 2445 RRULE parser, classifier, formatter, and next-occurrence calculator.
 * Properly parses key=value pairs so tokens like `WKST=SU` never interfere with `BYDAY`.
 */
object RruleHelper {

    private val WEEKDAYS_SET = setOf(
        DayOfWeek.MONDAY,
        DayOfWeek.TUESDAY,
        DayOfWeek.WEDNESDAY,
        DayOfWeek.THURSDAY,
        DayOfWeek.FRIDAY,
    )

    private val DAY_CODE_MAP = mapOf(
        "MO" to DayOfWeek.MONDAY,
        "TU" to DayOfWeek.TUESDAY,
        "WE" to DayOfWeek.WEDNESDAY,
        "TH" to DayOfWeek.THURSDAY,
        "FR" to DayOfWeek.FRIDAY,
        "SA" to DayOfWeek.SATURDAY,
        "SU" to DayOfWeek.SUNDAY,
    )

    private val DAY_ORDER = listOf(
        DayOfWeek.MONDAY,
        DayOfWeek.TUESDAY,
        DayOfWeek.WEDNESDAY,
        DayOfWeek.THURSDAY,
        DayOfWeek.FRIDAY,
        DayOfWeek.SATURDAY,
        DayOfWeek.SUNDAY,
    )

    private val DAY_SHORT_ZH = mapOf(
        DayOfWeek.MONDAY to "一",
        DayOfWeek.TUESDAY to "二",
        DayOfWeek.WEDNESDAY to "三",
        DayOfWeek.THURSDAY to "四",
        DayOfWeek.FRIDAY to "五",
        DayOfWeek.SATURDAY to "六",
        DayOfWeek.SUNDAY to "日",
    )

    private val UNTIL_UTC_FMT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")
    private val UNTIL_LOCAL_FMT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
    private val UNTIL_DATE_FMT = DateTimeFormatter.BASIC_ISO_DATE

    fun normalize(rrule: String?): String =
        rrule?.trim()?.removePrefix("RRULE:")?.trim()?.uppercase().orEmpty()

    fun parseParts(rrule: String?): Map<String, String> {
        val norm = normalize(rrule)
        if (norm.isEmpty()) return emptyMap()
        val out = linkedMapOf<String, String>()
        for (segment in norm.split(';')) {
            val idx = segment.indexOf('=')
            if (idx <= 0 || idx == segment.lastIndex) continue
            val k = segment.substring(0, idx).trim()
            val v = segment.substring(idx + 1).trim()
            if (k.isNotEmpty() && v.isNotEmpty()) {
                out[k] = v
            }
        }
        return out
    }

    fun parseByDays(byDayValue: String?): Set<DayOfWeek> {
        if (byDayValue.isNullOrBlank()) return emptySet()
        val out = linkedSetOf<DayOfWeek>()
        for (token in byDayValue.split(',')) {
            val clean = token.trim().uppercase()
            if (clean.length < 2) continue
            val suffix = clean.takeLast(2)
            DAY_CODE_MAP[suffix]?.let { out.add(it) }
        }
        return out
    }

    fun toRepeatRule(rrule: String?): RepeatRule {
        val parts = parseParts(rrule)
        val freq = parts["FREQ"] ?: return RepeatRule.NONE
        val interval = parts["INTERVAL"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        return when (freq) {
            "DAILY" -> RepeatRule.DAILY
            "WEEKLY" -> {
                val byDays = parseByDays(parts["BYDAY"])
                when {
                    interval == 1 && byDays == WEEKDAYS_SET -> RepeatRule.WEEKDAYS
                    interval == 1 && byDays.size == 7 -> RepeatRule.DAILY
                    else -> RepeatRule.WEEKLY
                }
            }
            "MONTHLY" -> RepeatRule.MONTHLY
            "YEARLY" -> RepeatRule.YEARLY
            else -> RepeatRule.NONE
        }
    }

    fun formatLabel(rule: RepeatRule, rrule: String?): String {
        val parts = parseParts(rrule)
        val freq = parts["FREQ"]
        if (freq == null) return rule.label

        val interval = parts["INTERVAL"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        return when (freq) {
            "DAILY" -> if (interval == 1) "每天" else "每${interval}天"
            "WEEKLY" -> {
                val byDays = parseByDays(parts["BYDAY"])
                when {
                    interval == 1 && byDays == WEEKDAYS_SET -> "工作日"
                    interval == 1 && byDays.size == 7 -> "每天"
                    byDays.size > 1 -> {
                        val daysText = DAY_ORDER.filter { it in byDays }.joinToString("、") { DAY_SHORT_ZH[it].orEmpty() }
                        if (interval == 1) "每周$daysText" else "每${interval}周$daysText"
                    }
                    else -> if (interval == 1) "每周" else "每${interval}周"
                }
            }
            "MONTHLY" -> if (interval == 1) "每月" else "每${interval}个月"
            "YEARLY" -> if (interval == 1) "每年" else "每${interval}年"
            else -> rule.label
        }
    }

    fun parseUntilMillis(untilValue: String?, zoneId: ZoneId): Long? {
        val raw = untilValue?.trim()?.uppercase().orEmpty()
        if (raw.isEmpty()) return null
        return runCatching {
            when {
                raw.endsWith("Z") && raw.contains('T') ->
                    LocalDateTime.parse(raw, UNTIL_UTC_FMT).toInstant(ZoneOffset.UTC).toEpochMilli()
                raw.contains('T') ->
                    LocalDateTime.parse(raw, UNTIL_LOCAL_FMT).atZone(zoneId).toInstant().toEpochMilli()
                else ->
                    LocalDate.parse(raw, UNTIL_DATE_FMT).plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli() - 1L
            }
        }.getOrNull()
    }

    fun nextOccurrence(
        currentDueAt: Long,
        rule: RepeatRule,
        rrule: String?,
        nowMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Long? {
        val parts = parseParts(rrule)
        val freq = parts["FREQ"]
        if (freq == null) {
            return nextFromSimpleRule(currentDueAt, rule, nowMs, zoneId)
        }

        val interval = parts["INTERVAL"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val untilMs = parseUntilMillis(parts["UNTIL"], zoneId)
        val base = Instant.ofEpochMilli(currentDueAt).atZone(zoneId)

        val candidateMs = when (freq) {
            "DAILY" -> {
                var step = 1L
                var next = base.plusDays(interval.toLong())
                while (next.toInstant().toEpochMilli() <= nowMs && step < 4000L) {
                    step++
                    next = base.plusDays(step * interval.toLong())
                }
                next.toInstant().toEpochMilli()
            }
            "WEEKLY" -> {
                val byDays = parseByDays(parts["BYDAY"])
                if (byDays.isEmpty()) {
                    var step = 1L
                    var next = base.plusWeeks(interval.toLong())
                    while (next.toInstant().toEpochMilli() <= nowMs && step < 2000L) {
                        step++
                        next = base.plusWeeks(step * interval.toLong())
                    }
                    next.toInstant().toEpochMilli()
                } else {
                    val wkst = DAY_CODE_MAP[parts["WKST"]] ?: DayOfWeek.MONDAY
                    val originWeekStart = base.toLocalDate().with(TemporalAdjusters.previousOrSame(wkst))
                    var candidate = base.plusDays(1)
                    var guard = 0
                    while (guard < 4000) {
                        val cWeekStart = candidate.toLocalDate().with(TemporalAdjusters.previousOrSame(wkst))
                        val weeksDiff = ChronoUnit.WEEKS.between(originWeekStart, cWeekStart)
                        if (weeksDiff >= 0 &&
                            weeksDiff % interval == 0L &&
                            candidate.dayOfWeek in byDays &&
                            candidate.toInstant().toEpochMilli() > nowMs
                        ) {
                            break
                        }
                        candidate = candidate.plusDays(1)
                        guard++
                    }
                    if (guard >= 4000) return null
                    candidate.toInstant().toEpochMilli()
                }
            }
            "MONTHLY" -> {
                var step = 1L
                var next = base.plusMonths(interval.toLong())
                while (next.toInstant().toEpochMilli() <= nowMs && step < 1200L) {
                    step++
                    next = base.plusMonths(step * interval.toLong())
                }
                next.toInstant().toEpochMilli()
            }
            "YEARLY" -> {
                var step = 1L
                var next = base.plusYears(interval.toLong())
                while (next.toInstant().toEpochMilli() <= nowMs && step < 200L) {
                    step++
                    next = base.plusYears(step * interval.toLong())
                }
                next.toInstant().toEpochMilli()
            }
            else -> return nextFromSimpleRule(currentDueAt, rule, nowMs, zoneId)
        }

        if (untilMs != null && candidateMs > untilMs) return null
        return candidateMs
    }

    private fun nextFromSimpleRule(
        currentDueAt: Long,
        rule: RepeatRule,
        nowMs: Long,
        zoneId: ZoneId,
    ): Long? {
        if (rule == RepeatRule.NONE) return null
        val base = Instant.ofEpochMilli(currentDueAt).atZone(zoneId)
        var step = 1L
        var zdt = base
        var guard = 0
        do {
            zdt = when (rule) {
                RepeatRule.NONE -> return null
                RepeatRule.DAILY -> base.plusDays(step)
                RepeatRule.WEEKDAYS -> {
                    var next = zdt.plusDays(1)
                    while (next.dayOfWeek == DayOfWeek.SATURDAY || next.dayOfWeek == DayOfWeek.SUNDAY) {
                        next = next.plusDays(1)
                    }
                    next
                }
                RepeatRule.WEEKLY -> base.plusWeeks(step)
                RepeatRule.MONTHLY -> base.plusMonths(step)
                RepeatRule.YEARLY -> base.plusYears(step)
            }
            step++
            guard++
        } while (zdt.toInstant().toEpochMilli() <= nowMs && guard < 1000)
        return zdt.toInstant().toEpochMilli()
    }
}
