package dev.finall.hyperremind.scheduler

import android.content.Context
import android.util.Log
import dev.finall.hyperremind.data.ReminderRepository
import dev.finall.hyperremind.data.SettingsStore
import dev.finall.hyperremind.island.SuperIslandNotificationManager
import dev.finall.hyperremind.model.ReminderItem
import dev.finall.hyperremind.model.ReminderSource
import dev.finall.hyperremind.model.ReminderState
import dev.finall.hyperremind.model.RepeatRule
import dev.finall.hyperremind.model.SwipeDismissPolicy
import dev.finall.hyperremind.util.HyperOsDetector

class ReminderEngine(
    private val context: Context,
    private val repository: ReminderRepository,
    private val settingsStore: SettingsStore,
    private val islandManager: SuperIslandNotificationManager,
    private val scheduler: ReminderScheduler,
) {
    private val lock = Any()

    fun reconcileAndSchedule(
        nowMs: Long = System.currentTimeMillis(),
        forceRepostActiveIslands: Boolean = false,
    ) = synchronized(lock) {
        val settings = settingsStore.current
        val useFocusCountdown = HyperOsDetector.shouldUseFocusCountdown(context, settings.islandProtocolMode)
        val active = repository.getActiveReminders()

        val eval = ReminderScheduleCalculator.evaluate(
            activeItems = active,
            nowMs = nowMs,
            useFocusCountdown = useFocusCountdown,
            maxConcurrentIslands = settings.maxConcurrentIslands,
        )

        for (item in eval.updatedItems) {
            repository.updateReminder(item)
        }

        val freshById = repository.getActiveReminders().associateBy { it.id }

        // Prune notifications that are no longer on island
        islandManager.pruneStaleNotifications(eval.activeDueIds, eval.activeCountdownIds)

        // Post / refresh DUE reminders on island
        for (id in eval.activeDueIds) {
            val item = freshById[id] ?: continue
            val isNewlyDue = id in eval.newlyDueIds
            val needsSilentRefresh = id in eval.silentRefreshDueIds || forceRepostActiveIslands
            if (isNewlyDue || needsSilentRefresh) {
                islandManager.postDueReminder(item, settings, alertUser = isNewlyDue)
            }
        }

        // Post / refresh COUNTDOWN reminders on island
        for (id in eval.activeCountdownIds) {
            val item = freshById[id] ?: continue
            val justEntered = eval.updatedItems.any { it.id == id && it.state == ReminderState.COUNTING_DOWN }
            // In native Promoted Ongoing mode we re-post on ticks so minute chip updates;
            // in Focus mode HyperChronometer ticks inside SystemUI with zero re-post needed!
            if (justEntered || forceRepostActiveIslands || !useFocusCountdown) {
                islandManager.postCountdownReminder(item, settings, nowMs)
            }
        }

        scheduler.scheduleNext(eval.nextWakeup, settings)
    }

    fun saveReminder(item: ReminderItem): ReminderItem = synchronized(lock) {
        val normalized = item.copy(
            title = item.title.trim().ifEmpty { "未命名提醒" },
            shortTitle = item.shortTitle.trim(),
            note = item.note.trim(),
            state = ReminderState.SCHEDULED,
            snoozeUntil = null,
            countdownDismissedForCycle = false,
            completedAt = null,
        )
        val saved = if (normalized.id == 0L) {
            repository.insertReminder(normalized)
        } else {
            islandManager.cancelReminder(normalized.id)
            repository.updateReminder(normalized)
        }
        reconcileAndSchedule(forceRepostActiveIslands = true)
        saved
    }

    fun completeReminder(id: Long, nowMs: Long = System.currentTimeMillis()): Unit = synchronized(lock) {
        val item = repository.getById(id) ?: return
        islandManager.cancelReminder(id)
        val nextDue = ReminderScheduleCalculator.nextRepeatDueAt(
            currentDueAt = item.dueAt,
            rule = item.repeatRule,
            nowMs = nowMs,
            repeatRrule = item.repeatRrule,
        )
        if (nextDue != null) {
            repository.updateReminder(
                item.copy(
                    dueAt = nextDue,
                    snoozeUntil = null,
                    countdownDismissedForCycle = false,
                    state = ReminderState.SCHEDULED,
                    lastNotifiedAt = 0L,
                    completedAt = null,
                ),
            )
        } else {
            repository.updateReminder(
                item.copy(
                    state = ReminderState.COMPLETED,
                    snoozeUntil = null,
                    completedAt = nowMs,
                ),
            )
        }
        Log.i(TAG, "Completed reminder id=$id nextRepeat=$nextDue")
        reconcileAndSchedule(nowMs, forceRepostActiveIslands = true)
    }

    fun reopenReminder(id: Long, nowMs: Long = System.currentTimeMillis()): Unit = synchronized(lock) {
        val item = repository.getById(id) ?: return
        val targetDue = if (item.dueAt <= nowMs) nowMs + 10L * 60_000L else item.dueAt
        repository.updateReminder(
            item.copy(
                dueAt = targetDue,
                snoozeUntil = null,
                countdownDismissedForCycle = false,
                state = ReminderState.SCHEDULED,
                lastNotifiedAt = 0L,
                completedAt = null,
            ),
        )
        reconcileAndSchedule(nowMs, forceRepostActiveIslands = true)
    }

    fun snoozeReminder(id: Long, minutes: Int, nowMs: Long = System.currentTimeMillis()): Unit = synchronized(lock) {
        val item = repository.getById(id) ?: return
        islandManager.cancelReminder(id)
        val snoozeTarget = nowMs + minutes.coerceAtLeast(1) * 60_000L
        repository.updateReminder(
            item.copy(
                snoozeUntil = snoozeTarget,
                countdownDismissedForCycle = true, // snooze fires directly at snoozeTarget without redundant countdown
                state = ReminderState.SCHEDULED,
                lastNotifiedAt = 0L,
            ),
        )
        Log.i(TAG, "Snoozed reminder id=$id by ${minutes}m -> $snoozeTarget")
        reconcileAndSchedule(nowMs, forceRepostActiveIslands = true)
    }

    fun cancelCountdownOnly(id: Long, nowMs: Long = System.currentTimeMillis()): Unit = synchronized(lock) {
        val item = repository.getById(id) ?: return
        islandManager.cancelReminder(id)
        repository.updateReminder(
            item.copy(
                countdownDismissedForCycle = true,
                state = if (nowMs >= item.effectiveDueAt) ReminderState.DUE_ON_ISLAND else ReminderState.SCHEDULED,
            ),
        )
        Log.i(TAG, "Dismissed countdown for reminder id=$id; keeping dueAt=${item.effectiveDueAt}")
        reconcileAndSchedule(nowMs, forceRepostActiveIslands = true)
    }

    fun deleteReminder(id: Long) = synchronized(lock) {
        islandManager.cancelReminder(id)
        repository.deleteReminder(id)
        reconcileAndSchedule(forceRepostActiveIslands = true)
    }

    fun handleNotificationSwiped(id: Long, isCountdown: Boolean, nowMs: Long = System.currentTimeMillis()): Unit =
        synchronized(lock) {
            val item = repository.getById(id) ?: return
            if (!item.isOnIsland) return
            val settings = settingsStore.current
            if (settings.swipeDismissPolicy == SwipeDismissPolicy.AUTO_RESTORE) {
                Log.i(TAG, "Re-pinning swiped reminder id=$id (isCountdown=$isCountdown)")
                if (item.state == ReminderState.DUE_ON_ISLAND) {
                    islandManager.postDueReminder(item, settings, alertUser = false)
                } else if (item.state == ReminderState.COUNTING_DOWN) {
                    islandManager.postCountdownReminder(item, settings, nowMs)
                }
            } else {
                Log.i(TAG, "Swiped reminder id=$id kept in app without re-pinning.")
            }
        }

    fun triggerTestDueReminder(): ReminderItem {
        val now = System.currentTimeMillis()
        return saveReminder(
            ReminderItem(
                title = "去楼下拿快递",
                note = "超级岛到期提醒测试（点击完成或延后）",
                dueAt = now - 1000L,
                countdownLeadMinutes = 0,
                repeatRule = RepeatRule.NONE,
                source = ReminderSource.MANUAL,
            ),
        )
    }

    fun triggerTestCountdownReminder(minutes: Int = 3): ReminderItem {
        val now = System.currentTimeMillis()
        return saveReminder(
            ReminderItem(
                title = "产品评审会",
                note = "到点自动转三按钮提醒",
                dueAt = now + minutes * 60_000L,
                countdownLeadMinutes = minutes,
                repeatRule = RepeatRule.NONE,
                source = ReminderSource.MANUAL,
            ),
        )
    }

    companion object {
        private const val TAG = "ReminderEngine"
    }
}
