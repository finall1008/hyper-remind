package dev.finall.hyperremind.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.aritxonly.teak.common.chrome.TeakChromeDefaults
import com.aritxonly.teak.common.chrome.TeakPageScaffold
import com.aritxonly.teak.common.chrome.rememberTeakPageScrollState
import com.aritxonly.teak.common.settings.TeakSettingsActionRow
import com.aritxonly.teak.common.settings.TeakSettingsCard
import com.aritxonly.teak.common.settings.TeakSettingsDropdownRow
import com.aritxonly.teak.common.settings.TeakSettingsPage
import com.aritxonly.teak.common.settings.TeakSettingsSwitchRow
import com.aritxonly.teak.common.settings.TeakSettingsValueRow
import dev.finall.hyperremind.island.SuperIslandNotificationManager
import dev.finall.hyperremind.model.AppSettings
import dev.finall.hyperremind.model.IslandProtocolMode
import dev.finall.hyperremind.model.SwipeDismissPolicy
import dev.finall.hyperremind.ui.RemindAccent
import dev.finall.hyperremind.util.HyperOsDetector
import dev.finall.hyperremind.util.PermissionAudit
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.window.WindowDialog

private val SNOOZE1_PRESETS = listOf(3, 5, 10, 15, 20, 30)
private val SNOOZE2_PRESETS = listOf(15, 30, 45, 60, 120)
private val DEFAULT_CD_OPTIONS = listOf(0, 5, 10, 15, 30, 60)

private enum class CustomMinutesTarget { SNOOZE_1, SNOOZE_2 }

@Composable
fun SettingsScreen(
    settings: AppSettings,
    audit: PermissionAudit,
    bridgeRecordCount: Int,
    onBack: () -> Unit,
    onOpenCalendarBridge: () -> Unit,
    onUpdateSettings: (AppSettings) -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenPromotedSettings: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onRequestCalendarPermission: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onOpenAutoStartSettings: () -> Unit,
    onTestDueIsland: () -> Unit,
    onTestCountdownIsland: () -> Unit,
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val pageState = rememberTeakPageScrollState()
    var customDialogTarget by remember { mutableStateOf<CustomMinutesTarget?>(null) }

    val activeProtocolLabel = if (HyperOsDetector.shouldUseFocusCountdown(context, settings.islandProtocolMode)) {
        "焦点协议(倒计时) + 原生三按钮(到期)"
    } else {
        "全场景原生实时动态"
    }

    CustomMinutesDialog(
        visible = customDialogTarget != null,
        title = if (customDialogTarget == CustomMinutesTarget.SNOOZE_1) "自定义一档延后（分钟）" else "自定义二档延后（分钟）",
        initialMinutes = if (customDialogTarget == CustomMinutesTarget.SNOOZE_1) settings.snooze1Minutes else settings.snooze2Minutes,
        minMinutes = 1,
        maxMinutes = 1440,
        onDismiss = { customDialogTarget = null },
        onConfirm = { minutes ->
            val target = customDialogTarget
            customDialogTarget = null
            val next = if (target == CustomMinutesTarget.SNOOZE_1) {
                settings.copy(snooze1Minutes = minutes)
            } else {
                settings.copy(snooze2Minutes = minutes)
            }
            onUpdateSettings(next)
            Toast.makeText(context, "已设置为 ${SuperIslandNotificationManager.formatDuration(minutes)}", Toast.LENGTH_SHORT).show()
        },
    )

    TeakPageScaffold(
        title = "设置",
        onBack = onBack,
        showBackButton = true,
        pageState = pageState,
    ) {
        TeakSettingsPage(
            title = "设置",
            subtitle = "${HyperOsDetector.hyperOsVersionLabel()} · $activeProtocolLabel",
            pageState = pageState,
            contentPadding = PaddingValues(
                start = TeakChromeDefaults.ContentHorizontalPadding,
                end = TeakChromeDefaults.ContentHorizontalPadding,
                top = TeakChromeDefaults.ContentTopPadding,
                bottom = 84.dp,
            ),
        ) {
            item(key = "sec_permissions") {
                TeakSettingsCard("权限与 HyperOS 时效保障") {
                    TeakSettingsActionRow(
                        title = "通知权限",
                        trailing = if (audit.notificationsEnabled) "已开启" else "去开启",
                        color = if (audit.notificationsEnabled) null else RemindAccent,
                        onClick = onOpenNotificationSettings,
                    )
                    TeakSettingsActionRow(
                        title = "实时动态（超级岛）",
                        trailing = if (audit.promotedNotificationsAllowed) "已允许" else "去开启",
                        color = if (audit.promotedNotificationsAllowed) null else RemindAccent,
                        onClick = onOpenPromotedSettings,
                    )
                    TeakSettingsActionRow(
                        title = "精确闹钟权限",
                        trailing = if (audit.exactAlarmAllowed) "已允许" else "去开启",
                        color = if (audit.exactAlarmAllowed) null else RemindAccent,
                        onClick = onOpenExactAlarmSettings,
                    )
                    TeakSettingsActionRow(
                        title = "日历读写权限",
                        trailing = if (audit.calendarReadWriteGranted) "已授权" else "去授权",
                        color = if (audit.calendarReadWriteGranted) null else RemindAccent,
                        onClick = onRequestCalendarPermission,
                    )
                    TeakSettingsActionRow(
                        title = "省电策略（无限制）",
                        trailing = if (audit.ignoringBatteryOptimizations) "已设置" else "推荐开启",
                        color = if (audit.ignoringBatteryOptimizations) null else RemindAccent,
                        onClick = onOpenBatterySettings,
                    )
                    if (audit.isHyperOs) {
                        TeakSettingsActionRow(
                            title = "小米自启动管理",
                            trailing = "前往设置",
                            onClick = onOpenAutoStartSettings,
                        )
                    }
                }
            }

            item(key = "sec_calendar_bridge") {
                TeakSettingsCard("语音助手日历接管") {
                    TeakSettingsSwitchRow(
                        title = "自动接管日历短日程提醒",
                        description = "识别小爱等创建的短日程，自动静默原闹钟/提醒并转为超级岛提醒",
                        checked = settings.calendarBridgeEnabled,
                        onCheckedChange = { onUpdateSettings(settings.copy(calendarBridgeEnabled = it)) },
                    )
                    TeakSettingsActionRow(
                        title = "日历接管规则与记录",
                        trailing = if (bridgeRecordCount > 0) "已记录 $bridgeRecordCount 条" else "配置规则",
                        onClick = onOpenCalendarBridge,
                    )
                }
            }

            item(key = "sec_island") {
                TeakSettingsCard("超级岛与通知操作") {
                    TeakSettingsDropdownRow(
                        title = "倒计时超级岛协议",
                        description = settings.islandProtocolMode.summary,
                        options = IslandProtocolMode.entries.map { it.label },
                        selected = settings.islandProtocolMode.ordinal,
                        onSelected = { idx ->
                            onUpdateSettings(settings.copy(islandProtocolMode = IslandProtocolMode.entries[idx]))
                        },
                    )
                    val s1Options = SNOOZE1_PRESETS.map { SuperIslandNotificationManager.formatDuration(it) } + "自定义…"
                    val s1Idx = SNOOZE1_PRESETS.indexOf(settings.snooze1Minutes).let { if (it >= 0) it else s1Options.lastIndex }
                    TeakSettingsDropdownRow(
                        title = "一档延后时长",
                        options = s1Options,
                        selected = s1Idx,
                        closedValue = SuperIslandNotificationManager.formatDuration(settings.snooze1Minutes),
                        onSelected = { idx ->
                            if (idx == s1Options.lastIndex) {
                                customDialogTarget = CustomMinutesTarget.SNOOZE_1
                            } else {
                                onUpdateSettings(settings.copy(snooze1Minutes = SNOOZE1_PRESETS[idx]))
                            }
                        },
                    )
                    val s2Options = SNOOZE2_PRESETS.map { SuperIslandNotificationManager.formatDuration(it) } + "自定义…"
                    val s2Idx = SNOOZE2_PRESETS.indexOf(settings.snooze2Minutes).let { if (it >= 0) it else s2Options.lastIndex }
                    TeakSettingsDropdownRow(
                        title = "二档延后时长",
                        options = s2Options,
                        selected = s2Idx,
                        closedValue = SuperIslandNotificationManager.formatDuration(settings.snooze2Minutes),
                        onSelected = { idx ->
                            if (idx == s2Options.lastIndex) {
                                customDialogTarget = CustomMinutesTarget.SNOOZE_2
                            } else {
                                onUpdateSettings(settings.copy(snooze2Minutes = SNOOZE2_PRESETS[idx]))
                            }
                        },
                    )
                    TeakSettingsSwitchRow(
                        title = "高优先级精确闹钟（setAlarmClock）",
                        description = "穿透 Doze 休眠保证到点误差 <1 秒（待响期间状态栏显示小闹钟图标）",
                        checked = settings.useAlarmClock,
                        onCheckedChange = { onUpdateSettings(settings.copy(useAlarmClock = it)) },
                    )
                    TeakSettingsSwitchRow(
                        title = "到期响铃",
                        checked = settings.soundEnabled,
                        onCheckedChange = { onUpdateSettings(settings.copy(soundEnabled = it)) },
                    )
                    TeakSettingsSwitchRow(
                        title = "到期振动",
                        checked = settings.vibrationEnabled,
                        onCheckedChange = { onUpdateSettings(settings.copy(vibrationEnabled = it)) },
                    )
                    TeakSettingsDropdownRow(
                        title = "通知栏被意外滑掉时",
                        description = settings.swipeDismissPolicy.summary,
                        options = SwipeDismissPolicy.entries.map { it.label },
                        selected = settings.swipeDismissPolicy.ordinal,
                        onSelected = { idx ->
                            onUpdateSettings(settings.copy(swipeDismissPolicy = SwipeDismissPolicy.entries[idx]))
                        },
                    )
                    TeakSettingsDropdownRow(
                        title = "最大同时挂岛条数",
                        options = listOf("1 条", "2 条", "3 条", "4 条", "5 条"),
                        selected = (settings.maxConcurrentIslands - 1).coerceIn(0, 4),
                        onSelected = { idx ->
                            onUpdateSettings(settings.copy(maxConcurrentIslands = idx + 1))
                        },
                    )
                    val defCdIdx = DEFAULT_CD_OPTIONS.indexOf(settings.defaultCountdownLeadMinutes)
                    TeakSettingsDropdownRow(
                        title = "手动新建默认提前倒计时",
                        options = DEFAULT_CD_OPTIONS.map { if (it == 0) "默认关闭" else "提前 ${it} 分钟" },
                        selected = if (defCdIdx >= 0) defCdIdx else 0,
                        onSelected = { idx ->
                            onUpdateSettings(settings.copy(defaultCountdownLeadMinutes = DEFAULT_CD_OPTIONS[idx]))
                        },
                    )
                }
            }

            item(key = "sec_test") {
                TeakSettingsCard("超级岛实测工具") {
                    TeakSettingsActionRow(
                        title = "立即发送到期提醒上岛（三按钮）",
                        color = RemindAccent,
                        onClick = onTestDueIsland,
                    )
                    TeakSettingsActionRow(
                        title = "立即发送 3 分钟倒计时上岛",
                        color = RemindAccent,
                        onClick = onTestCountdownIsland,
                    )
                    TeakSettingsValueRow(
                        title = "当前运行形态",
                        value = "零前台服务",
                    )
                }
            }
        }
    }
}

@Composable
internal fun CustomMinutesDialog(
    visible: Boolean,
    title: String,
    initialMinutes: Int,
    minMinutes: Int,
    maxMinutes: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    val inputState = rememberTextFieldState(initialMinutes.toString())
    LaunchedEffect(visible, initialMinutes) {
        if (visible) {
            inputState.setTextAndPlaceCursorAtEnd(initialMinutes.toString())
        }
    }
    WindowDialog(
        show = visible,
        title = title,
        onDismissRequest = onDismiss,
    ) {
        TextField(
            state = inputState,
            label = "输入分钟数（$minMinutes～$maxMinutes）",
            lineLimits = TextFieldLineLimits.SingleLine,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TextButton(
                text = "取消",
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                text = "确定",
                onClick = {
                    val v = inputState.text.toString().filter(Char::isDigit).toIntOrNull()
                    if (v != null) {
                        onConfirm(v.coerceIn(minMinutes, maxMinutes))
                    } else {
                        onDismiss()
                    }
                },
                colors = ButtonDefaults.textButtonColorsPrimary(),
                modifier = Modifier.weight(1f),
            )
        }
    }
}
