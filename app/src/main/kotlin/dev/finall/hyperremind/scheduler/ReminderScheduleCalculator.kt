package dev.finall.hyperremind.scheduler

import dev.finall.hyperremind.model.ReminderItem
import dev.finall.hyperremind.model.ReminderState
import dev.finall.hyperremind.model.RepeatRule
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId

data class WakeupPlan(
    val triggerAtMs: Long,
    val isCritical: Boolean,
)

data class TickEvaluation(
    val updatedItems: List<ReminderItem>,
    val newlyDueIds: Set<Long>,
    val silentRefreshDueIds: Set<Long>,
    val activeCountdownIds: Set<Long>,
    val activeDueIds: Set<Long>,
    val nextWakeup: WakeupPlan?,
)

object ReminderScheduleCalculator {

    /** HyperOS MiuiTimeoutCoordinator defaults to 12h (720m); refresh every 10h to stay pinned forever. */
    const val KEEPALIVE_INTERVAL_MS: Long = 10L * 60L * 60L * 1000L
    private const val ONE_MINUTE_MS: Long = 60_000L

    fun nextRepeatDueAt(
        currentDueAt: Long,
        rule: RepeatRule,
        nowMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Long? {
        if (rule == RepeatRule.NONE) return null
        var zdt = Instant.ofEpochMilli(currentDueAt).atZone(zoneId)
        var guard = 0
        do {
            zdt = when (rule) {
                RepeatRule.NONE -> return null
                RepeatRule.DAILY -> zdt.plusDays(1)
                RepeatRule.WEEKDAYS -> {
                    var next = zdt.plusDays(1)
                    while (next.dayOfWeek == DayOfWeek.SATURDAY || next.dayOfWeek == DayOfWeek.SUNDAY) {
                        next = next.plusDays(1)
                    }
                    next
                }
                RepeatRule.WEEKLY -> zdt.plusWeeks(1)
                RepeatRule.MONTHLY -> zdt.plusMonths(1)
            }
            guard++
        } while (zdt.toInstant().toEpochMilli() <= nowMs && guard < 1000)
        return zdt.toInstant().toEpochMilli()
    }

    fun evaluate(
        activeItems: List<ReminderItem>,
        nowMs: Long,
        useFocusCountdown: Boolean,
        maxConcurrentIslands: Int,
    ): TickEvaluation {
        val updated = mutableListOf<ReminderItem>()
        val newlyDueIds = mutableSetOf<Long>()
        val silentRefreshDueIds = mutableSetOf<Long>()

        val processed = activeItems.map { item ->
            val dueAt = item.effectiveDueAt
            val cdStart = item.countdownStartAt

            when {
                nowMs >= dueAt -> {
                    if (item.state != ReminderState.DUE_ON_ISLAND) {
                        val next = item.copy(
                            state = ReminderState.DUE_ON_ISLAND,
                            lastNotifiedAt = nowMs,
                        )
                        updated.add(next)
                        newlyDueIds.add(next.id)
                        next
                    } else if (item.lastNotifiedAt <= 0L || nowMs - item.lastNotifiedAt >= KEEPALIVE_INTERVAL_MS) {
                        val next = item.copy(lastNotifiedAt = nowMs)
                        updated.add(next)
                        silentRefreshDueIds.add(next.id)
                        next
                    } else {
                        item
                    }
                }
                cdStart != null && nowMs >= cdStart -> {
                    if (item.state != ReminderState.COUNTING_DOWN) {
                        val next = item.copy(
                            state = ReminderState.COUNTING_DOWN,
                            lastNotifiedAt = nowMs,
                        )
                        updated.add(next)
                        next
                    } else {
                        item
                    }
                }
                else -> {
                    if (item.state != ReminderState.SCHEDULED) {
                        val next = item.copy(state = ReminderState.SCHEDULED)
                        updated.add(next)
                        next
                    } else {
                        item
                    }
                }
            }
        }

        // Prioritize DUE items first, then earliest countdown items, capped by maxConcurrentIslands
        val dueItems = processed
            .filter { it.state == ReminderState.DUE_ON_ISLAND }
            .sortedBy { it.effectiveDueAt }
        val countdownItems = processed
            .filter { it.state == ReminderState.COUNTING_DOWN }
            .sortedBy { it.effectiveDueAt }

        val islandQueue = (dueItems + countdownItems).take(maxConcurrentIslands.coerceAtLeast(1))
        val activeDueIds = islandQueue.filter { it.state == ReminderState.DUE_ON_ISLAND }.map { it.id }.toSet()
        val activeCountdownIds = islandQueue.filter { it.state == ReminderState.COUNTING_DOWN }.map { it.id }.toSet()

        // Calculate earliest next wakeup
        var earliestTime: Long? = null
        var earliestCritical = false

        fun consider(timeMs: Long, critical: Boolean) {
            val safeTime = timeMs.coerceAtLeast(nowMs + 1000L)
            val cur = earliestTime
            if (cur == null || safeTime < cur) {
                earliestTime = safeTime
                earliestCritical = critical
            } else if (safeTime == cur && critical) {
                earliestCritical = true
            }
        }

        for (item in processed) {
            val dueAt = item.effectiveDueAt
            val cdStart = item.countdownStartAt
            when (item.state) {
                ReminderState.SCHEDULED -> {
                    if (cdStart != null && cdStart > nowMs) {
                        consider(cdStart, critical = true)
                    } else if (dueAt > nowMs) {
                        consider(dueAt, critical = true)
                    }
                }
                ReminderState.COUNTING_DOWN -> {
                    if (dueAt > nowMs) {
                        consider(dueAt, critical = true)
                    }
                    // In native Promoted Ongoing fallback mode, refresh collapsed chip once per minute
                    if (!useFocusCountdown && item.id in activeCountdownIds) {
                        val remaining = dueAt - nowMs
                        if (remaining > ONE_MINUTE_MS) {
                            val nextMinuteBoundary = dueAt - ((remaining - 1L) / ONE_MINUTE_MS) * ONE_MINUTE_MS
                            if (nextMinuteBoundary > nowMs + 1500L && nextMinuteBoundary < dueAt) {
                                consider(nextMinuteBoundary, critical = false)
                            }
                        }
                    }
                }
                ReminderState.DUE_ON_ISLAND -> {
                    if (item.id in activeDueIds) {
                        val base = if (item.lastNotifiedAt > 0L) item.lastNotifiedAt else nowMs
                        consider(base + KEEPALIVE_INTERVAL_MS, critical = false)
                    }
                }
                ReminderState.COMPLETED,
                ReminderState.CANCELLED,
                -> Unit
            }
        }

        val nextWakeup = earliestTime?.let { WakeupPlan(it, earliestCritical) }

        return TickEvaluation(
            updatedItems = updated,
            newlyDueIds = newlyDueIds,
            silentRefreshDueIds = silentRefreshDueIds,
            activeCountdownIds = activeCountdownIds,
            activeDueIds = activeDueIds,
            nextWakeup = nextWakeup,
        )
    }
}
