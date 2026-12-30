package dev.finall.hyperremind.ui.screens

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aritxonly.teak.common.modal.MiuixBottomSheet
import com.aritxonly.teak.common.modal.SheetHeight
import com.aritxonly.teak.common.settings.TeakSettingsActionRow
import com.aritxonly.teak.common.settings.TeakSettingsCard
import com.aritxonly.teak.common.settings.TeakSettingsDropdownRow
import com.aritxonly.teak.common.settings.TeakSettingsSwitchRow
import dev.finall.hyperremind.model.AppSettings
import dev.finall.hyperremind.model.ReminderItem
import dev.finall.hyperremind.model.RepeatRule
import dev.finall.hyperremind.ui.RemindAccent
import dev.finall.hyperremind.ui.RemindOverdue
import dev.finall.hyperremind.util.IslandTextSanitizer
import dev.finall.hyperremind.util.RruleHelper
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Close
import top.yukonga.miuix.kmp.icon.extended.Ok
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val COUNTDOWN_PRESETS = listOf(5, 10, 15, 30, 60)
private val QUICK_TIME_LABELS = listOf("5 分钟后", "15 分钟后", "30 分钟后", "1 小时后", "今晚 21:00", "明天 09:00")
private val SHEET_TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

@Composable
fun ReminderEditorSheet(
    visible: Boolean,
    editing: ReminderItem?,
    settings: AppSettings,
    onDismiss: () -> Unit,
    onSave: (ReminderItem) -> Unit,
    onDelete: (Long) -> Unit,
) {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    val colors = MiuixTheme.colorScheme

    val titleState = rememberTextFieldState("")
    val shortTitleState = rememberTextFieldState("")
    val noteState = rememberTextFieldState("")
    var dueAt by remember { mutableLongStateOf(System.currentTimeMillis() + 15L * 60_000L) }
    var quickTimeIdx by remember { mutableIntStateOf(1) }
    var countdownEnabled by remember { mutableStateOf(false) }
    var countdownMinutes by remember { mutableIntStateOf(5) }
    var repeatRule by remember { mutableStateOf(RepeatRule.NONE) }
    var repeatRrule by remember { mutableStateOf("") }

    LaunchedEffect(visible, editing?.id) {
        if (visible) {
            if (editing != null) {
                titleState.setTextAndPlaceCursorAtEnd(editing.title)
                shortTitleState.setTextAndPlaceCursorAtEnd(editing.shortTitle)
                noteState.setTextAndPlaceCursorAtEnd(editing.note)
                dueAt = editing.effectiveDueAt
                countdownEnabled = editing.countdownLeadMinutes > 0
                countdownMinutes = if (editing.countdownLeadMinutes > 0) editing.countdownLeadMinutes else 5
                repeatRule = editing.repeatRule
                repeatRrule = editing.repeatRrule
            } else {
                titleState.setTextAndPlaceCursorAtEnd("")
                shortTitleState.setTextAndPlaceCursorAtEnd("")
                noteState.setTextAndPlaceCursorAtEnd("")
                dueAt = System.currentTimeMillis() + 15L * 60_000L
                quickTimeIdx = 1
                countdownEnabled = settings.defaultCountdownLeadMinutes > 0
                countdownMinutes = settings.defaultCountdownLeadMinutes.takeIf { it > 0 } ?: 5
                repeatRule = RepeatRule.NONE
                repeatRrule = ""
            }
        }
    }

    fun openDateTimePicker() {
        val current = Instant.ofEpochMilli(dueAt).atZone(zone).toLocalDateTime()
        DatePickerDialog(
            context,
            { _, year, month, day ->
                TimePickerDialog(
                    context,
                    { _, hour, minute ->
                        dueAt = LocalDateTime.of(year, month + 1, day, hour, minute)
                            .atZone(zone)
                            .toInstant()
                            .toEpochMilli()
                    },
                    current.hour,
                    current.minute,
                    true,
                ).show()
            },
            current.year,
            current.monthValue - 1,
            current.dayOfMonth,
        ).show()
    }

    fun applyQuickTime(idx: Int) {
        quickTimeIdx = idx
        val now = System.currentTimeMillis()
        dueAt = when (idx) {
            0 -> now + 5L * 60_000L
            1 -> now + 15L * 60_000L
            2 -> now + 30L * 60_000L
            3 -> now + 60L * 60_000L
            4 -> {
                val today21 = LocalDateTime.now(zone).withHour(21).withMinute(0).withSecond(0).withNano(0)
                val target = if (today21.isAfter(LocalDateTime.now(zone))) today21 else today21.plusDays(1)
                target.atZone(zone).toInstant().toEpochMilli()
            }
            else -> {
                LocalDateTime.now(zone).plusDays(1).withHour(9).withMinute(0).withSecond(0).withNano(0)
                    .atZone(zone)
                    .toInstant()
                    .toEpochMilli()
            }
        }
    }

    MiuixBottomSheet(
        show = visible,
        title = if (editing == null) "新建提醒" else "编辑提醒",
        onDismissRequest = onDismiss,
        sheetHeight = SheetHeight.FULL,
        contentFadeHeight = 8.dp,
        startAction = {
            IconButton(onClick = onDismiss) {
                Icon(MiuixIcons.Close, contentDescription = "关闭", tint = colors.onSurface)
            }
        },
        endAction = {
            IconButton(
                onClick = {
                    val base = editing ?: ReminderItem(title = "", dueAt = dueAt)
                    onSave(
                        base.copy(
                            title = titleState.text.toString().trim().ifEmpty { "提醒事项" },
                            shortTitle = shortTitleState.text.toString().trim(),
                            note = noteState.text.toString().trim(),
                            dueAt = dueAt,
                            countdownLeadMinutes = if (countdownEnabled) countdownMinutes else 0,
                            repeatRule = repeatRule,
                            repeatRrule = repeatRrule,
                        ),
                    )
                    onDismiss()
                },
            ) {
                Icon(MiuixIcons.Ok, contentDescription = "保存", tint = RemindAccent)
            }
        },
    ) { innerPadding ->
        val scrollState = rememberScrollState()
        val dueFormatted = Instant.ofEpochMilli(dueAt).atZone(zone).format(SHEET_TIME_FMT)
        val pillPreview = IslandTextSanitizer.formatCollapsedTitle(
            titleState.text.toString().ifBlank { "提醒事项" },
            shortTitleState.text.toString(),
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
        ) {
            TextField(
                state = titleState,
                label = "提醒内容（例如：去楼下拿快递）",
                lineLimits = TextFieldLineLimits.SingleLine,
                modifier = Modifier.fillMaxWidth(),
            )

            TeakSettingsCard(title = "提醒时间") {
                ArrowPreference(
                    title = "日期与时间",
                    endActions = {
                        Text(
                            text = dueFormatted,
                            fontSize = 14.sp,
                            color = colors.onSurfaceVariantActions,
                        )
                    },
                    onClick = ::openDateTimePicker,
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                TeakSettingsDropdownRow(
                    title = "快捷设为",
                    options = QUICK_TIME_LABELS,
                    selected = quickTimeIdx,
                    closedValue = "选择预设",
                    onSelected = ::applyQuickTime,
                )
            }

            TeakSettingsCard(title = "倒计时与重复") {
                TeakSettingsSwitchRow(
                    title = "开启提前倒计时上岛",
                    description = "到提前时间先挂岛实时倒计时，归零后切到期三按钮提醒",
                    checked = countdownEnabled,
                    onCheckedChange = { countdownEnabled = it },
                )
                if (countdownEnabled) {
                    val options = COUNTDOWN_PRESETS.map { "提前 ${it} 分钟" }
                    val selectedIdx = COUNTDOWN_PRESETS.indexOf(countdownMinutes).takeIf { it >= 0 } ?: 0
                    TeakSettingsDropdownRow(
                        title = "提前倒计时时长",
                        options = options,
                        selected = selectedIdx,
                        onSelected = { idx -> countdownMinutes = COUNTDOWN_PRESETS[idx] },
                    )
                }
                val customRepeatLabel = RruleHelper.formatLabel(repeatRule, repeatRrule)
                    .takeIf { repeatRrule.isNotBlank() && it != repeatRule.label }
                val repeatOptions = if (customRepeatLabel != null) {
                    RepeatRule.entries.map { it.label } + customRepeatLabel
                } else {
                    RepeatRule.entries.map { it.label }
                }
                val repeatSelectedIdx = if (customRepeatLabel != null) repeatOptions.lastIndex else repeatRule.ordinal
                TeakSettingsDropdownRow(
                    title = "重复周期",
                    description = if (customRepeatLabel != null) "来自日历自定义规则，重选将改用标准周期" else "",
                    options = repeatOptions,
                    selected = repeatSelectedIdx,
                    onSelected = { idx ->
                        if (idx < RepeatRule.entries.size) {
                            repeatRule = RepeatRule.entries[idx]
                            repeatRrule = ""
                        }
                    },
                )
            }

            Spacer(Modifier.height(12.dp))
            TextField(
                state = shortTitleState,
                label = "超级岛短标题（可选，缩回态：$pillPreview）",
                lineLimits = TextFieldLineLimits.SingleLine,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            TextField(
                state = noteState,
                label = "备注（可选）",
                lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 2),
                modifier = Modifier.fillMaxWidth(),
            )

            if (editing != null) {
                TeakSettingsCard {
                    TeakSettingsActionRow(
                        title = "删除该提醒",
                        color = RemindOverdue,
                        onClick = {
                            onDelete(editing.id)
                            onDismiss()
                        },
                    )
                }
            }

            Spacer(Modifier.height(20.dp))
        }
    }
}
