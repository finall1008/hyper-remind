package dev.finall.hyperremind.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aritxonly.teak.common.chrome.TeakChromeDefaults
import com.aritxonly.teak.common.chrome.TeakLargeTitle
import com.aritxonly.teak.common.chrome.TeakPageScaffold
import com.aritxonly.teak.common.chrome.TeakTopGlassButton
import com.aritxonly.teak.common.chrome.TrackTeakPageScroll
import com.aritxonly.teak.common.chrome.rememberTeakPageScrollState
import com.aritxonly.teak.common.modal.TeakAnchoredGlassMenu
import com.aritxonly.teak.common.settings.TeakSettingsActionRow
import com.aritxonly.teak.common.settings.TeakSettingsCard
import dev.finall.hyperremind.island.SuperIslandNotificationManager
import dev.finall.hyperremind.model.AppSettings
import dev.finall.hyperremind.model.ReminderItem
import dev.finall.hyperremind.model.ReminderSource
import dev.finall.hyperremind.model.ReminderState
import dev.finall.hyperremind.model.RepeatRule
import dev.finall.hyperremind.ui.RemindAccent
import dev.finall.hyperremind.ui.RemindCountdown
import dev.finall.hyperremind.ui.RemindOverdue
import dev.finall.hyperremind.util.PermissionAudit
import dev.finall.hyperremind.util.RruleHelper
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Delete
import top.yukonga.miuix.kmp.icon.extended.More
import top.yukonga.miuix.kmp.icon.extended.Settings
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun HomeScreen(
    reminders: List<ReminderItem>,
    settings: AppSettings,
    audit: PermissionAudit,
    onCreateNew: () -> Unit,
    onEditReminder: (ReminderItem) -> Unit,
    onComplete: (Long) -> Unit,
    onReopen: (Long) -> Unit,
    onSnooze: (Long, Int) -> Unit,
    onCancelCountdown: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onClearCompleted: () -> Unit,
    onScanCalendar: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val pageState = rememberTeakPageScrollState()
    val listState = rememberLazyListState()
    TrackTeakPageScroll(listState, pageState)

    val colors = MiuixTheme.colorScheme
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var showCompleted by remember { mutableStateOf(false) }

    val hasCountdown = remember(reminders) { reminders.any { it.state == ReminderState.COUNTING_DOWN } }
    LaunchedEffect(hasCountdown) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(if (hasCountdown) 1000L else 15_000L)
        }
    }

    val zone = ZoneId.systemDefault()
    val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()

    val onIsland = reminders
        .filter { it.isOnIsland }
        .sortedWith(compareBy<ReminderItem> { it.state != ReminderState.DUE_ON_ISLAND }.thenBy { it.effectiveDueAt })

    val scheduled = reminders.filter { it.state == ReminderState.SCHEDULED }.sortedBy { it.effectiveDueAt }
    val todayItems = scheduled.filter { Instant.ofEpochMilli(it.effectiveDueAt).atZone(zone).toLocalDate() <= today }
    val upcomingItems = scheduled.filter { Instant.ofEpochMilli(it.effectiveDueAt).atZone(zone).toLocalDate() > today }
    val completedItems = reminders
        .filter { it.state == ReminderState.COMPLETED }
        .sortedByDescending { it.completedAt ?: it.updatedAt }

    val subtitle = buildString {
        if (onIsland.isNotEmpty()) append("上岛中 ${onIsland.size} 条 · ")
        append("待完成 ${onIsland.size + scheduled.size} 条")
    }

    TeakPageScaffold(
        title = "岛记",
        onBack = {},
        showBackButton = false,
        pageState = pageState,
        topBarActions = {
            TeakTopGlassButton(onClick = onOpenSettings) {
                Icon(
                    imageVector = MiuixIcons.Settings,
                    contentDescription = "设置",
                    tint = colors.onSurface,
                    modifier = Modifier.size(TeakChromeDefaults.TopBarIconSize),
                )
            }
        },
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = TeakChromeDefaults.ContentHorizontalPadding,
                end = TeakChromeDefaults.ContentHorizontalPadding,
                top = TeakChromeDefaults.ContentTopPadding +
                    WindowInsets.statusBars.asPaddingValues().calculateTopPadding(),
                bottom = 104.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item(key = "header") {
                TeakLargeTitle(
                    title = "岛记",
                    subtitle = subtitle,
                    pageState = pageState,
                )
            }

            if (!audit.allCoreReady || audit.missingCount > 0) {
                item(key = "perm_card") {
                    val missingLabels = buildList {
                        if (!audit.notificationsEnabled) add("通知")
                        if (!audit.promotedNotificationsAllowed) add("实时动态")
                        if (!audit.exactAlarmAllowed) add("精确闹钟")
                        if (!audit.calendarReadWriteGranted) add("日历读写")
                        if (!audit.ignoringBatteryOptimizations) add("省电无限制")
                    }
                    TeakSettingsCard {
                        ArrowPreference(
                            title = if (audit.allCoreReady) "建议补齐省电与日历权限" else "尚有关键权限未开启",
                            summary = "待开启：${missingLabels.joinToString("、")}",
                            onClick = onOpenSettings,
                        )
                    }
                }
            }

            if (onIsland.isNotEmpty()) {
                item(key = "sec_island_card") {
                    TeakSettingsCard(title = "正在超级岛上（${onIsland.size}）") {
                        onIsland.forEachIndexed { index, item ->
                            if (index > 0) HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                            IslandActiveRow(
                                item = item,
                                settings = settings,
                                nowMs = nowMs,
                                onEdit = { onEditReminder(item) },
                                onComplete = { onComplete(item.id) },
                                onSnooze = { min -> onSnooze(item.id, min) },
                                onCancelCountdown = { onCancelCountdown(item.id) },
                                onDelete = { onDelete(item.id) },
                            )
                        }
                    }
                }
            }

            if (todayItems.isNotEmpty()) {
                item(key = "sec_today_card") {
                    TeakSettingsCard(title = "今天（${todayItems.size}）") {
                        todayItems.forEachIndexed { index, item ->
                            if (index > 0) HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                            ScheduledReminderRow(
                                item = item,
                                zone = zone,
                                today = today,
                                onToggleComplete = { onComplete(item.id) },
                                onClick = { onEditReminder(item) },
                            )
                        }
                    }
                }
            }

            if (upcomingItems.isNotEmpty()) {
                item(key = "sec_upcoming_card") {
                    TeakSettingsCard(title = "计划中（${upcomingItems.size}）") {
                        upcomingItems.forEachIndexed { index, item ->
                            if (index > 0) HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                            ScheduledReminderRow(
                                item = item,
                                zone = zone,
                                today = today,
                                onToggleComplete = { onComplete(item.id) },
                                onClick = { onEditReminder(item) },
                            )
                        }
                    }
                }
            }

            if (onIsland.isEmpty() && scheduled.isEmpty()) {
                item(key = "empty_card") {
                    TeakSettingsCard {
                        BasicComponent(
                            title = "还没有待办提醒",
                            summary = "点右下角「+」创建提醒，或对小爱同学说「提醒我…」，短日程会自动接管并挂到超级岛。",
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        TeakSettingsActionRow(
                            title = "新建提醒",
                            color = RemindAccent,
                            onClick = onCreateNew,
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        TeakSettingsActionRow(
                            title = "立即扫描系统日历",
                            onClick = onScanCalendar,
                        )
                    }
                }
            }

            if (completedItems.isNotEmpty()) {
                item(key = "sec_completed_card") {
                    TeakSettingsCard {
                        BasicComponent(
                            title = "已完成（${completedItems.size}）",
                            summary = if (showCompleted) "点击收起" else "点击展开查看或恢复",
                            endActions = {
                                if (showCompleted) {
                                    IconButton(onClick = onClearCompleted) {
                                        Icon(
                                            imageVector = MiuixIcons.Delete,
                                            contentDescription = "清空已完成",
                                            tint = colors.onSurfaceVariantActions,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            },
                            onClick = { showCompleted = !showCompleted },
                        )
                        if (showCompleted) {
                            completedItems.forEach { item ->
                                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                                BasicComponent(
                                    title = item.title,
                                    summary = formatReminderMeta(item, zone, today),
                                    startAction = {
                                        Checkbox(
                                            state = ToggleableState.On,
                                            onClick = { onReopen(item.id) },
                                        )
                                    },
                                    onClick = { onEditReminder(item) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IslandActiveRow(
    item: ReminderItem,
    settings: AppSettings,
    nowMs: Long,
    onEdit: () -> Unit,
    onComplete: () -> Unit,
    onSnooze: (Int) -> Unit,
    onCancelCountdown: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val isDue = item.state == ReminderState.DUE_ON_ISLAND
    val statusBadge = if (isDue) {
        val overdueMin = ((nowMs - item.effectiveDueAt) / 60_000L).coerceAtLeast(0L)
        if (overdueMin > 0L) "已到期 ${overdueMin} 分钟" else "已到提醒时间"
    } else {
        val remainSec = ((item.effectiveDueAt - nowMs) / 1000L).coerceAtLeast(0L)
        val mm = remainSec / 60L
        val ss = remainSec % 60L
        "倒计时 %02d:%02d".format(mm, ss)
    }

    var menuOpen by remember { mutableStateOf(false) }
    var anchorRect by remember { mutableStateOf(Rect.Zero) }

    BasicComponent(
        title = item.title,
        summary = buildString {
            append(statusBadge)
            if (item.repeatRule != RepeatRule.NONE) {
                append(" · ")
                append(RruleHelper.formatLabel(item.repeatRule, item.repeatRrule))
            }
            if (item.source == ReminderSource.CALENDAR) append(" · 日历接管")
            if (item.note.isNotBlank()) append(" · ${item.note.take(24)}")
        },
        startAction = {
            Checkbox(
                state = ToggleableState.Off,
                onClick = onComplete,
            )
        },
        endActions = {
            Text(
                text = if (isDue) "已到期" else "倒计时",
                fontSize = 12.sp,
                color = if (isDue) RemindOverdue else RemindCountdown,
                modifier = Modifier.padding(end = 4.dp),
            )
            Box(modifier = Modifier.onGloballyPositioned { anchorRect = it.boundsInWindow() }) {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(
                        imageVector = MiuixIcons.More,
                        contentDescription = "更多操作",
                        tint = colors.onSurfaceVariantActions,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        },
        onClick = onEdit,
    )

    TeakAnchoredGlassMenu(
        visible = menuOpen,
        onDismiss = { menuOpen = false },
        anchorInWindow = anchorRect,
        minWidth = 176.dp,
    ) {
        GlassPopupItem(
            text = "完成",
            selected = false,
            onClick = {
                menuOpen = false
                onComplete()
            },
        )
        if (isDue) {
            GlassPopupItem(
                text = "延后 ${SuperIslandNotificationManager.formatDuration(settings.snooze1Minutes)}",
                selected = false,
                onClick = {
                    menuOpen = false
                    onSnooze(settings.snooze1Minutes)
                },
            )
            GlassPopupItem(
                text = "延后 ${SuperIslandNotificationManager.formatDuration(settings.snooze2Minutes)}",
                selected = false,
                onClick = {
                    menuOpen = false
                    onSnooze(settings.snooze2Minutes)
                },
            )
        } else {
            GlassPopupItem(
                text = "关闭倒计时",
                selected = false,
                onClick = {
                    menuOpen = false
                    onCancelCountdown()
                },
            )
        }
        GlassPopupItem(
            text = "编辑提醒",
            selected = false,
            onClick = {
                menuOpen = false
                onEdit()
            },
        )
        GlassPopupItem(
            text = "删除",
            selected = false,
            onClick = {
                menuOpen = false
                onDelete()
            },
        )
    }
}

@Composable
private fun ScheduledReminderRow(
    item: ReminderItem,
    zone: ZoneId,
    today: LocalDate,
    onToggleComplete: () -> Unit,
    onClick: () -> Unit,
) {
    BasicComponent(
        title = item.title,
        summary = formatReminderMeta(item, zone, today),
        startAction = {
            Checkbox(
                state = ToggleableState.Off,
                onClick = onToggleComplete,
            )
        },
        endActions = {
            if (item.countdownLeadMinutes > 0 && !item.countdownDismissedForCycle) {
                Text(
                    text = "提前${item.countdownLeadMinutes}分",
                    fontSize = 12.sp,
                    color = RemindAccent,
                )
            }
        },
        onClick = onClick,
    )
}

private val TIME_FMT = DateTimeFormatter.ofPattern("HH:mm")
private val DATE_TIME_FMT = DateTimeFormatter.ofPattern("M月d日 HH:mm")

private fun formatReminderMeta(item: ReminderItem, zone: ZoneId, today: LocalDate): String {
    val zdt = Instant.ofEpochMilli(item.effectiveDueAt).atZone(zone)
    val date = zdt.toLocalDate()
    val timeLabel = when (date) {
        today -> "今天 ${zdt.format(TIME_FMT)}"
        today.plusDays(1) -> "明天 ${zdt.format(TIME_FMT)}"
        else -> zdt.format(DATE_TIME_FMT)
    }
    return buildList {
        add(if (item.isSnoozed) "延后至 $timeLabel" else timeLabel)
        if (item.repeatRule != RepeatRule.NONE) add(RruleHelper.formatLabel(item.repeatRule, item.repeatRrule))
        if (item.source == ReminderSource.CALENDAR) {
            add(if (item.sourceCalendarHadAlarm) "日历接管(原闹钟已静默)" else "日历接管")
        }
        if (item.note.isNotBlank()) add(item.note.replace('\n', ' ').take(20))
    }.joinToString(" · ")
}
