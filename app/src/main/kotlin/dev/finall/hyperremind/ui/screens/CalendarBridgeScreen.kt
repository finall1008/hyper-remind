package dev.finall.hyperremind.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aritxonly.teak.common.chrome.TeakChromeDefaults
import com.aritxonly.teak.common.chrome.TeakPageScaffold
import com.aritxonly.teak.common.chrome.TeakTopGlassButton
import com.aritxonly.teak.common.chrome.rememberTeakPageScrollState
import com.aritxonly.teak.common.modal.TeakAnchoredGlassMenu
import com.aritxonly.teak.common.settings.TeakSettingsActionRow
import com.aritxonly.teak.common.settings.TeakSettingsCard
import com.aritxonly.teak.common.settings.TeakSettingsDropdownRow
import com.aritxonly.teak.common.settings.TeakSettingsPage
import com.aritxonly.teak.common.settings.TeakSettingsSwitchRow
import com.aritxonly.teak.common.settings.TeakSettingsValueRow
import dev.finall.hyperremind.calendar.CalendarEventClassifier
import dev.finall.hyperremind.model.AppSettings
import dev.finall.hyperremind.model.BridgeStatus
import dev.finall.hyperremind.model.CalendarAccountInfo
import dev.finall.hyperremind.model.CalendarBridgeRecord
import dev.finall.hyperremind.model.RepeatRule
import dev.finall.hyperremind.ui.RemindAccent
import dev.finall.hyperremind.util.RruleHelper
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Refresh
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val SPAN_OPTIONS = listOf(0, 5, 15, 30, 60)
private val COUNTDOWN_MAX_OPTIONS = listOf(15, 30, 60, 120)
private val BRIDGE_TIME_FMT = DateTimeFormatter.ofPattern("M月d日 HH:mm")

@Composable
fun CalendarBridgeScreen(
    records: List<CalendarBridgeRecord>,
    settings: AppSettings,
    calendars: List<CalendarAccountInfo>,
    hasCalendarPermission: Boolean,
    lastScanSummary: String,
    onBack: () -> Unit,
    onUpdateSettings: (AppSettings) -> Unit,
    onRequestCalendarPermission: () -> Unit,
    onScanNow: () -> Unit,
    onRevert: (Long) -> Unit,
    onIgnore: (Long) -> Unit,
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val pageState = rememberTeakPageScrollState()
    val colors = MiuixTheme.colorScheme
    val zone = ZoneId.systemDefault()
    var showCustomSpanDialog by remember { mutableStateOf(false) }

    val spanDisplay = if (settings.calendarMaxSpanMinutes == 0) {
        "仅开始=结束"
    } else {
        "≤ ${settings.calendarMaxSpanMinutes} 分钟"
    }

    CustomMinutesDialog(
        visible = showCustomSpanDialog,
        title = "自定义短日程最大跨度（分钟）",
        initialMinutes = settings.calendarMaxSpanMinutes,
        minMinutes = 0,
        maxMinutes = 240,
        onDismiss = { showCustomSpanDialog = false },
        onConfirm = { v ->
            showCustomSpanDialog = false
            onUpdateSettings(settings.copy(calendarMaxSpanMinutes = v))
            Toast.makeText(context, if (v == 0) "已设为仅开始=结束" else "已设为跨度 ≤ ${v} 分钟", Toast.LENGTH_SHORT).show()
        },
    )

    TeakPageScaffold(
        title = "日历接管",
        onBack = onBack,
        showBackButton = true,
        pageState = pageState,
        topBarActions = {
            TeakTopGlassButton(onClick = onScanNow) {
                Icon(
                    imageVector = MiuixIcons.Refresh,
                    contentDescription = "立即扫描",
                    tint = colors.onSurface,
                    modifier = Modifier.size(TeakChromeDefaults.TopBarIconSize),
                )
            }
        },
    ) {
        TeakSettingsPage(
            title = "日历接管",
            subtitle = "打通小爱语音日程，静默原闹钟/提醒并转为超级岛提醒",
            pageState = pageState,
            contentPadding = PaddingValues(
                start = TeakChromeDefaults.ContentHorizontalPadding,
                end = TeakChromeDefaults.ContentHorizontalPadding,
                top = TeakChromeDefaults.ContentTopPadding,
                bottom = 84.dp,
            ),
        ) {
            item(key = "sec_status") {
                TeakSettingsCard("监听状态") {
                    TeakSettingsValueRow(
                        title = "当前状态",
                        value = when {
                            !hasCalendarPermission -> "未授权日历"
                            !settings.calendarBridgeEnabled -> "已关闭"
                            else -> "零后台双路监听"
                        },
                    )
                    TeakSettingsValueRow(
                        title = "最近扫描",
                        value = lastScanSummary,
                    )
                    if (!hasCalendarPermission) {
                        TeakSettingsActionRow(
                            title = "授予日历读写权限",
                            color = RemindAccent,
                            onClick = onRequestCalendarPermission,
                        )
                    } else {
                        TeakSettingsActionRow(
                            title = "立即扫描系统日历",
                            color = RemindAccent,
                            onClick = onScanNow,
                        )
                    }
                }
            }

            item(key = "sec_rules") {
                TeakSettingsCard("识别与倒计时规则") {
                    TeakSettingsSwitchRow(
                        title = "自动接管日历短日程提醒",
                        description = "关闭原日历所有提醒（含小米闹钟）并在岛记创建提醒",
                        checked = settings.calendarBridgeEnabled,
                        onCheckedChange = { onUpdateSettings(settings.copy(calendarBridgeEnabled = it)) },
                    )
                    val spanLabels = SPAN_OPTIONS.map { if (it == 0) "仅开始时间=结束时间 (0分)" else "间隔 ≤ ${it} 分钟" } + "自定义…"
                    val spanIdx = SPAN_OPTIONS.indexOf(settings.calendarMaxSpanMinutes).let { if (it >= 0) it else spanLabels.lastIndex }
                    TeakSettingsDropdownRow(
                        title = "短日程时长阈值",
                        description = "超级小爱创建的日程默认跨度为 60 分钟，建议保持 ≥ 60 分钟",
                        options = spanLabels,
                        selected = spanIdx,
                        closedValue = spanDisplay,
                        onSelected = { idx ->
                            if (idx == spanLabels.lastIndex) {
                                showCustomSpanDialog = true
                            } else {
                                onUpdateSettings(settings.copy(calendarMaxSpanMinutes = SPAN_OPTIONS[idx]))
                            }
                        },
                    )
                    TeakSettingsSwitchRow(
                        title = "包含全天事件",
                        description = "接管带提醒的全天日程（如对小爱说「每天提醒我喝水」未指定几点时生成的全天提醒）",
                        checked = settings.calendarIncludeAllDay,
                        onCheckedChange = { onUpdateSettings(settings.copy(calendarIncludeAllDay = it)) },
                    )
                    val cdMaxIdx = COUNTDOWN_MAX_OPTIONS.indexOf(settings.calendarCountdownMaxLeadMinutes)
                    TeakSettingsDropdownRow(
                        title = "两档提醒倒计时上限",
                        description = "事件含「提前提醒 + 开始时」且提前量在此范围内时，提前上岛倒计时",
                        options = COUNTDOWN_MAX_OPTIONS.map { "${it} 分钟内" },
                        selected = if (cdMaxIdx >= 0) cdMaxIdx else 2,
                        onSelected = { idx ->
                            onUpdateSettings(settings.copy(calendarCountdownMaxLeadMinutes = COUNTDOWN_MAX_OPTIONS[idx]))
                        },
                    )
                }
            }

            if (calendars.isNotEmpty()) {
                item(key = "sec_accounts") {
                    TeakSettingsCard("监听的日历账户（全不选表示全部可写日历）") {
                        calendars.forEach { cal ->
                            val selected = cal.id in settings.calendarAllowedIds
                            TeakSettingsSwitchRow(
                                title = cal.displayName,
                                description = cal.accountName.ifBlank { cal.accountType },
                                checked = selected,
                                onCheckedChange = { checked ->
                                    val nextSet = settings.calendarAllowedIds.toMutableSet()
                                    if (checked) nextSet.add(cal.id) else nextSet.remove(cal.id)
                                    onUpdateSettings(settings.copy(calendarAllowedIds = nextSet))
                                },
                            )
                        }
                    }
                }
            }

            item(key = "sec_records") {
                TeakSettingsCard("接管记录（${records.size}）") {
                    if (records.isEmpty()) {
                        BasicComponent(
                            title = "暂无接管记录",
                            summary = "对小爱同学说「10分钟后提醒我喝水」，写入日历后 1～3 秒内会自动出现在这里。",
                        )
                    } else {
                        records.forEachIndexed { idx, rec ->
                            if (idx > 0) HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                            BridgeRecordRow(
                                record = rec,
                                zone = zone,
                                onRevert = { onRevert(rec.calendarEventId) },
                                onIgnore = { onIgnore(rec.calendarEventId) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BridgeRecordRow(
    record: CalendarBridgeRecord,
    zone: ZoneId,
    onRevert: () -> Unit,
    onIgnore: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val startStr = Instant.ofEpochMilli(record.eventDtStart).atZone(zone).format(BRIDGE_TIME_FMT)
    val badges = buildList {
        add(startStr)
        add(
            when {
                record.eventSpanMinutes == CalendarEventClassifier.ALL_DAY_SPAN_SENTINEL -> "全天"
                record.eventSpanMinutes == 0 -> "点状事件"
                else -> "跨度${record.eventSpanMinutes}分"
            },
        )
        if (record.repeatRule != RepeatRule.NONE) {
            add(RruleHelper.formatLabel(record.repeatRule, record.repeatRrule))
        }
        if (record.hadAlarm) add("已静默原闹钟")
        if (record.detectedCountdownMinutes > 0) add("倒计时${record.detectedCountdownMinutes}分")
        add(record.calendarName)
    }.joinToString(" · ")

    var menuOpen by remember { mutableStateOf(false) }
    var anchorRect by remember { mutableStateOf(Rect.Zero) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { anchorRect = it.boundsInWindow() },
    ) {
        if (record.status == BridgeStatus.IMPORTED) {
            ArrowPreference(
                title = record.eventTitle,
                summary = badges,
                endActions = {
                    Text(
                        text = record.status.label,
                        fontSize = 13.sp,
                        color = RemindAccent,
                    )
                },
                onClick = { menuOpen = true },
            )
        } else {
            BasicComponent(
                title = record.eventTitle,
                summary = badges,
                endActions = {
                    Text(
                        text = record.status.label,
                        fontSize = 13.sp,
                        color = colors.onSurfaceVariantActions,
                    )
                },
            )
        }
    }

    TeakAnchoredGlassMenu(
        visible = menuOpen,
        onDismiss = { menuOpen = false },
        anchorInWindow = anchorRect,
        minWidth = 184.dp,
    ) {
        GlassPopupItem(
            text = "还原回日历提醒",
            selected = false,
            onClick = {
                menuOpen = false
                onRevert()
            },
        )
        GlassPopupItem(
            text = "标记忽略",
            selected = false,
            onClick = {
                menuOpen = false
                onIgnore()
            },
        )
    }
}
