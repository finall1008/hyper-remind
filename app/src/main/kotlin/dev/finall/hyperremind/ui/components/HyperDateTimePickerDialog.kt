package dev.finall.hyperremind.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aritxonly.teak.common.chrome.TeakContinuousCornerShape
import com.aritxonly.teak.common.modal.MiuixDialog
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.NumberPicker
import top.yukonga.miuix.kmp.basic.NumberPickerDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.ChevronBackward
import top.yukonga.miuix.kmp.icon.extended.ChevronForward
import top.yukonga.miuix.kmp.theme.MiuixTheme

private enum class PickerViewMode { WHEEL, CALENDAR }

private val WEEKDAY_HEADERS = listOf("一", "二", "三", "四", "五", "六", "日")
private val SEGMENT_SHAPE = TeakContinuousCornerShape(14.dp)
private val SEGMENT_THUMB_SHAPE = TeakContinuousCornerShape(11.dp)
private val WHEEL_HIGHLIGHT_SHAPE = TeakContinuousCornerShape(14.dp)
private val PILL_SHAPE = TeakContinuousCornerShape(12.dp)
private val TIME_ROW_SHAPE = TeakContinuousCornerShape(14.dp)
private const val PICKER_VISIBLE_ITEMS = 5
private val PICKER_ITEM_HEIGHT = 42.dp
private const val YEAR_MIN = 2000
private const val YEAR_MAX = 2099

internal data class DateWheelWindow(
    val startDate: LocalDate,
    val dayCount: Int,
) {
    val indexRange: IntRange get() = 0 until dayCount

    fun dateAt(index: Int): LocalDate =
        startDate.plusDays(index.coerceIn(0, dayCount - 1).toLong())

    fun indexOf(date: LocalDate): Int =
        ChronoUnit.DAYS.between(startDate, date).toInt().coerceIn(0, dayCount - 1)
}

internal object DateTimePickerHelper {

    fun buildWheelWindow(today: LocalDate, anchorDate: LocalDate): DateWheelWindow {
        val minStart = today.minusDays(30)
        val anchorStart = anchorDate.minusDays(30)
        val start = if (anchorStart.isBefore(minStart)) anchorStart else minStart

        val minEnd = today.plusDays(365)
        val anchorEnd = anchorDate.plusDays(60)
        val end = if (anchorEnd.isAfter(minEnd)) anchorEnd else minEnd

        val count = ChronoUnit.DAYS.between(start, end).toInt() + 1
        return DateWheelWindow(startDate = start, dayCount = count.coerceAtLeast(1))
    }

    fun weekdayShort(dayOfWeek: DayOfWeek): String = when (dayOfWeek) {
        DayOfWeek.MONDAY -> "周一"
        DayOfWeek.TUESDAY -> "周二"
        DayOfWeek.WEDNESDAY -> "周三"
        DayOfWeek.THURSDAY -> "周四"
        DayOfWeek.FRIDAY -> "周五"
        DayOfWeek.SATURDAY -> "周六"
        DayOfWeek.SUNDAY -> "周日"
    }

    fun formatWheelDateLabel(date: LocalDate, today: LocalDate): String {
        val week = weekdayShort(date.dayOfWeek)
        val diff = ChronoUnit.DAYS.between(today, date)
        return when {
            diff == 0L -> "今天 $week"
            diff == 1L -> "明天 $week"
            diff == 2L -> "后天 $week"
            date.year == today.year -> "${date.monthValue}月${date.dayOfMonth}日 $week"
            else -> "${date.year % 100}年${date.monthValue}月${date.dayOfMonth}日"
        }
    }

    fun formatDialogSummary(date: LocalDate, hour: Int, minute: Int, today: LocalDate): String {
        val week = weekdayShort(date.dayOfWeek)
        val diff = ChronoUnit.DAYS.between(today, date)
        val relative = when (diff) {
            0L -> " · 今天"
            1L -> " · 明天"
            2L -> " · 后天"
            else -> ""
        }
        return "${date.year}年${date.monthValue}月${date.dayOfMonth}日 $week %02d:%02d$relative"
            .format(hour, minute)
    }

    fun formatEditorDisplay(epochMillis: Long, zone: ZoneId, today: LocalDate = LocalDate.now(zone)): String {
        val zdt = Instant.ofEpochMilli(epochMillis).atZone(zone)
        val date = zdt.toLocalDate()
        val time = "%02d:%02d".format(zdt.hour, zdt.minute)
        val diff = ChronoUnit.DAYS.between(today, date)
        return when {
            diff == 0L -> "今天 $time"
            diff == 1L -> "明天 $time"
            diff == 2L -> "后天 $time"
            date.year == today.year -> "${date.monthValue}月${date.dayOfMonth}日 ${weekdayShort(date.dayOfWeek)} $time"
            else -> "${date.year}年${date.monthValue}月${date.dayOfMonth}日 $time"
        }
    }

    /**
     * 生成 42 格（6 周 × 7 天）的月历网格，周一为每周首日；非本月位置为 null。
     */
    fun buildMonthGrid(month: YearMonth): List<LocalDate?> {
        val firstDay = month.atDay(1)
        val leadingEmpty = firstDay.dayOfWeek.value - 1
        val daysInMonth = month.lengthOfMonth()
        return List(42) { idx ->
            val day = idx - leadingEmpty + 1
            if (day in 1..daysInMonth) month.atDay(day) else null
        }
    }
}

@Composable
fun HyperDateTimePickerDialog(
    visible: Boolean,
    initialEpochMillis: Long,
    zone: ZoneId = ZoneId.systemDefault(),
    onDismiss: () -> Unit,
    onConfirm: (Long) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val isDark = colors.background.luminance() < 0.5f
    val haptics = LocalHapticFeedback.current

    val initialZdt = remember(initialEpochMillis, zone) {
        Instant.ofEpochMilli(initialEpochMillis).atZone(zone).toLocalDateTime()
    }
    var today by remember { mutableStateOf(LocalDate.now(zone)) }
    var selectedDate by remember { mutableStateOf(initialZdt.toLocalDate()) }
    var selectedHour by remember { mutableIntStateOf(initialZdt.hour) }
    var selectedMinute by remember { mutableIntStateOf(initialZdt.minute) }
    var mode by remember { mutableStateOf(PickerViewMode.WHEEL) }
    var displayedMonth by remember { mutableStateOf(YearMonth.from(initialZdt.toLocalDate())) }
    var pickingYearMonth by remember { mutableStateOf(false) }

    LaunchedEffect(visible, initialEpochMillis) {
        if (visible) {
            val nowToday = LocalDate.now(zone)
            val init = Instant.ofEpochMilli(initialEpochMillis).atZone(zone).toLocalDateTime()
            today = nowToday
            selectedDate = init.toLocalDate()
            selectedHour = init.hour
            selectedMinute = init.minute
            displayedMonth = YearMonth.from(init.toLocalDate())
            mode = PickerViewMode.WHEEL
            pickingYearMonth = false
        }
    }

    val summaryText = DateTimePickerHelper.formatDialogSummary(
        date = selectedDate,
        hour = selectedHour,
        minute = selectedMinute,
        today = today,
    )

    MiuixDialog(
        show = visible,
        onDismissRequest = onDismiss,
        title = "选择日期与时间",
        summary = summaryText,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            PickerModeSegmentedControl(
                selected = mode,
                isDark = isDark,
                onSelect = { next ->
                    if (next != mode) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        if (next == PickerViewMode.CALENDAR) {
                            displayedMonth = YearMonth.from(selectedDate)
                            pickingYearMonth = false
                        }
                        mode = next
                    }
                },
            )

            Spacer(Modifier.height(14.dp))

            AnimatedContent(
                targetState = mode,
                transitionSpec = {
                    fadeIn(tween(180)) togetherWith fadeOut(tween(140))
                },
                label = "date_time_picker_mode",
            ) { currentMode ->
                when (currentMode) {
                    PickerViewMode.WHEEL -> {
                        DateTimeWheelSection(
                            today = today,
                            selectedDate = selectedDate,
                            hour = selectedHour,
                            minute = selectedMinute,
                            isDark = isDark,
                            onDateChange = { selectedDate = it },
                            onHourChange = { selectedHour = it },
                            onMinuteChange = { selectedMinute = it },
                        )
                    }

                    PickerViewMode.CALENDAR -> {
                        CalendarSection(
                            today = today,
                            selectedDate = selectedDate,
                            displayedMonth = displayedMonth,
                            pickingYearMonth = pickingYearMonth,
                            hour = selectedHour,
                            minute = selectedMinute,
                            isDark = isDark,
                            onMonthChange = { displayedMonth = it },
                            onToggleYearMonthPicker = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                pickingYearMonth = !pickingYearMonth
                            },
                            onSelectDate = { date ->
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                selectedDate = date
                                displayedMonth = YearMonth.from(date)
                            },
                            onJumpToday = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                selectedDate = today
                                displayedMonth = YearMonth.from(today)
                                pickingYearMonth = false
                            },
                            onEditTime = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                pickingYearMonth = false
                                mode = PickerViewMode.WHEEL
                            },
                        )
                    }
                }
            }

            Spacer(Modifier.height(20.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TextButton(
                    text = "取消",
                    onClick = onDismiss,
                    colors = ButtonDefaults.textButtonColors(
                        color = if (isDark) Color.White.copy(alpha = 0.12f) else colors.surfaceVariant,
                        textColor = colors.onSurface,
                    ),
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    text = "确定",
                    onClick = {
                        val epoch = LocalDateTime.of(
                            selectedDate,
                            LocalTime.of(selectedHour, selectedMinute),
                        ).atZone(zone).toInstant().toEpochMilli()
                        onConfirm(epoch)
                    },
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun PickerModeSegmentedControl(
    selected: PickerViewMode,
    isDark: Boolean,
    onSelect: (PickerViewMode) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val trackColor = if (isDark) {
        Color.White.copy(alpha = 0.08f)
    } else {
        colors.surfaceVariant.copy(alpha = 0.9f)
    }
    val thumbColor = if (isDark) {
        Color.White.copy(alpha = 0.18f)
    } else {
        colors.surfaceContainer
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(SEGMENT_SHAPE)
            .background(trackColor)
            .padding(3.dp),
    ) {
        val segmentWidth = maxWidth / 2
        val thumbOffset by animateDpAsState(
            targetValue = if (selected == PickerViewMode.WHEEL) 0.dp else segmentWidth,
            animationSpec = spring(dampingRatio = 0.82f, stiffness = 420f),
            label = "picker_segment_offset",
        )

        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .width(segmentWidth)
                .fillMaxHeight()
                .clip(SEGMENT_THUMB_SHAPE)
                .background(thumbColor),
        )

        Row(modifier = Modifier.fillMaxSize()) {
            SegmentTab(
                label = "滚轮",
                selected = selected == PickerViewMode.WHEEL,
                onClick = { onSelect(PickerViewMode.WHEEL) },
                modifier = Modifier.weight(1f),
            )
            SegmentTab(
                label = "日历",
                selected = selected == PickerViewMode.CALENDAR,
                onClick = { onSelect(PickerViewMode.CALENDAR) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun SegmentTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    Box(
        modifier = modifier
            .fillMaxHeight()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) colors.onSurface else colors.onSurfaceVariantSummary,
        )
    }
}

@Composable
private fun DateTimeWheelSection(
    today: LocalDate,
    selectedDate: LocalDate,
    hour: Int,
    minute: Int,
    isDark: Boolean,
    onDateChange: (LocalDate) -> Unit,
    onHourChange: (Int) -> Unit,
    onMinuteChange: (Int) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    var window by remember(today) {
        mutableStateOf(DateTimePickerHelper.buildWheelWindow(today = today, anchorDate = selectedDate))
    }
    val windowEnd = window.startDate.plusDays((window.dayCount - 1).toLong())
    val resolvedWindow = if (selectedDate.isBefore(window.startDate) || selectedDate.isAfter(windowEnd)) {
        DateTimePickerHelper.buildWheelWindow(today = today, anchorDate = selectedDate).also { window = it }
    } else {
        window
    }
    val dateIndex = resolvedWindow.indexOf(selectedDate)

    val highlightColor = if (isDark) {
        Color.White.copy(alpha = 0.10f)
    } else {
        colors.surfaceVariant.copy(alpha = 0.85f)
    }
    val pickerColors = NumberPickerDefaults.colors(
        selectedTextColor = colors.onSurface,
        unselectedTextColor = colors.onSurfaceVariantSummary,
    )
    val dateTextStyle = MiuixTheme.textStyles.body1.copy(
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = "tnum",
    )
    val timeTextStyle = MiuixTheme.textStyles.title2.copy(
        fontSize = 21.sp,
        fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = "tnum",
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "日期",
                fontSize = 12.sp,
                color = colors.onSurfaceVariantSummary,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1.95f),
            )
            Text(
                text = "时",
                fontSize = 12.sp,
                color = colors.onSurfaceVariantSummary,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = "分",
                fontSize = 12.sp,
                color = colors.onSurfaceVariantSummary,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(PICKER_ITEM_HEIGHT * PICKER_VISIBLE_ITEMS),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(PICKER_ITEM_HEIGHT)
                    .clip(WHEEL_HIGHLIGHT_SHAPE)
                    .background(highlightColor),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NumberPicker(
                    value = dateIndex,
                    onValueChange = { idx -> onDateChange(resolvedWindow.dateAt(idx)) },
                    range = resolvedWindow.indexRange,
                    label = { idx ->
                        DateTimePickerHelper.formatWheelDateLabel(
                            date = resolvedWindow.dateAt(idx),
                            today = today,
                        )
                    },
                    visibleItemCount = PICKER_VISIBLE_ITEMS,
                    wrapAround = false,
                    colors = pickerColors,
                    textStyle = dateTextStyle,
                    itemHeight = PICKER_ITEM_HEIGHT,
                    modifier = Modifier.weight(1.95f),
                )

                NumberPicker(
                    value = hour,
                    onValueChange = onHourChange,
                    range = 0..23,
                    label = { "%02d".format(it) },
                    visibleItemCount = PICKER_VISIBLE_ITEMS,
                    wrapAround = true,
                    colors = pickerColors,
                    textStyle = timeTextStyle,
                    itemHeight = PICKER_ITEM_HEIGHT,
                    modifier = Modifier.weight(1f),
                )

                Text(
                    text = ":",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.width(12.dp),
                )

                NumberPicker(
                    value = minute,
                    onValueChange = onMinuteChange,
                    range = 0..59,
                    label = { "%02d".format(it) },
                    visibleItemCount = PICKER_VISIBLE_ITEMS,
                    wrapAround = true,
                    colors = pickerColors,
                    textStyle = timeTextStyle,
                    itemHeight = PICKER_ITEM_HEIGHT,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun CalendarSection(
    today: LocalDate,
    selectedDate: LocalDate,
    displayedMonth: YearMonth,
    pickingYearMonth: Boolean,
    hour: Int,
    minute: Int,
    isDark: Boolean,
    onMonthChange: (YearMonth) -> Unit,
    onToggleYearMonthPicker: () -> Unit,
    onSelectDate: (LocalDate) -> Unit,
    onJumpToday: () -> Unit,
    onEditTime: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val surfaceTile = if (isDark) {
        Color.White.copy(alpha = 0.09f)
    } else {
        colors.surfaceVariant.copy(alpha = 0.85f)
    }
    val chevronAngle by animateFloatAsState(
        targetValue = if (pickingYearMonth) -90f else 90f,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 420f),
        label = "year_month_chevron_angle",
    )
    val canJumpToday = selectedDate != today || displayedMonth != YearMonth.from(today)

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(surfaceTile)
                    .clickable(enabled = !pickingYearMonth && displayedMonth.year > YEAR_MIN) {
                        onMonthChange(displayedMonth.minusMonths(1))
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = MiuixIcons.ChevronBackward,
                    contentDescription = "上个月",
                    tint = if (!pickingYearMonth) colors.onSurface else colors.disabledOnSurface,
                    modifier = Modifier.size(18.dp),
                )
            }

            Spacer(Modifier.width(8.dp))

            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(34.dp)
                    .clip(PILL_SHAPE)
                    .background(if (pickingYearMonth) colors.primary.copy(alpha = 0.14f) else Color.Transparent)
                    .clickable(onClick = onToggleYearMonthPicker),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = "${displayedMonth.year}年${displayedMonth.monthValue}月",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (pickingYearMonth) colors.primary else colors.onSurface,
                    )
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = MiuixIcons.ChevronForward,
                        contentDescription = if (pickingYearMonth) "返回日历" else "选择年月",
                        tint = if (pickingYearMonth) colors.primary else colors.onSurfaceVariantSummary,
                        modifier = Modifier
                            .size(14.dp)
                            .rotate(chevronAngle),
                    )
                }
            }

            if (canJumpToday) {
                Spacer(Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .height(30.dp)
                        .clip(PILL_SHAPE)
                        .background(colors.primary.copy(alpha = 0.14f))
                        .clickable(onClick = onJumpToday)
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "今天",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.primary,
                    )
                }
            }

            Spacer(Modifier.width(8.dp))

            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(surfaceTile)
                    .clickable(enabled = !pickingYearMonth && displayedMonth.year < YEAR_MAX) {
                        onMonthChange(displayedMonth.plusMonths(1))
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = MiuixIcons.ChevronForward,
                    contentDescription = "下个月",
                    tint = if (!pickingYearMonth) colors.onSurface else colors.disabledOnSurface,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        AnimatedContent(
            targetState = pickingYearMonth,
            transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(120)) },
            label = "calendar_year_month_toggle",
        ) { inYearMonth ->
            if (inYearMonth) {
                YearMonthWheelSection(
                    displayedMonth = displayedMonth,
                    highlightColor = surfaceTile,
                    onMonthChange = onMonthChange,
                )
            } else {
                MonthGridSection(
                    displayedMonth = displayedMonth,
                    today = today,
                    selectedDate = selectedDate,
                    onSelectDate = onSelectDate,
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(TIME_ROW_SHAPE)
                .background(surfaceTile)
                .clickable(onClick = onEditTime)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "提醒时间",
                fontSize = 14.sp,
                color = colors.onSurfaceVariantSummary,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "%02d:%02d".format(hour, minute),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primary,
                    style = MiuixTheme.textStyles.body1.copy(fontFeatureSettings = "tnum"),
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = MiuixIcons.ChevronForward,
                    contentDescription = "调整时间",
                    tint = colors.primary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun MonthGridSection(
    displayedMonth: YearMonth,
    today: LocalDate,
    selectedDate: LocalDate,
    onSelectDate: (LocalDate) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val cells = remember(displayedMonth) { DateTimePickerHelper.buildMonthGrid(displayedMonth) }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth()) {
            WEEKDAY_HEADERS.forEach { dayLabel ->
                Text(
                    text = dayLabel,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.onSurfaceVariantSummary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        for (week in 0 until 6) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                for (col in 0 until 7) {
                    val date = cells[week * 7 + col]
                    val isSelected = date == selectedDate
                    val isToday = date == today
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (date != null) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            isSelected -> colors.primary
                                            isToday -> colors.primary.copy(alpha = 0.14f)
                                            else -> Color.Transparent
                                        },
                                    )
                                    .clickable { onSelectDate(date) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = date.dayOfMonth.toString(),
                                    fontSize = 14.sp,
                                    fontWeight = when {
                                        isSelected || isToday -> FontWeight.SemiBold
                                        else -> FontWeight.Normal
                                    },
                                    color = when {
                                        isSelected -> colors.onPrimary
                                        isToday -> colors.primary
                                        else -> colors.onSurface
                                    },
                                    style = MiuixTheme.textStyles.body2.copy(fontFeatureSettings = "tnum"),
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
private fun YearMonthWheelSection(
    displayedMonth: YearMonth,
    highlightColor: Color,
    onMonthChange: (YearMonth) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val pickerColors = NumberPickerDefaults.colors(
        selectedTextColor = colors.onSurface,
        unselectedTextColor = colors.onSurfaceVariantSummary,
    )
    val style = MiuixTheme.textStyles.title2.copy(
        fontSize = 19.sp,
        fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = "tnum",
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(PICKER_ITEM_HEIGHT * PICKER_VISIBLE_ITEMS),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(PICKER_ITEM_HEIGHT)
                .clip(WHEEL_HIGHLIGHT_SHAPE)
                .background(highlightColor),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NumberPicker(
                value = displayedMonth.year.coerceIn(YEAR_MIN, YEAR_MAX),
                onValueChange = { year -> onMonthChange(YearMonth.of(year, displayedMonth.monthValue)) },
                range = YEAR_MIN..YEAR_MAX,
                label = { "${it}年" },
                visibleItemCount = PICKER_VISIBLE_ITEMS,
                wrapAround = false,
                colors = pickerColors,
                textStyle = style,
                itemHeight = PICKER_ITEM_HEIGHT,
                modifier = Modifier.weight(1.2f),
            )
            NumberPicker(
                value = displayedMonth.monthValue,
                onValueChange = { month -> onMonthChange(YearMonth.of(displayedMonth.year, month)) },
                range = 1..12,
                label = { "${it}月" },
                visibleItemCount = PICKER_VISIBLE_ITEMS,
                wrapAround = true,
                colors = pickerColors,
                textStyle = style,
                itemHeight = PICKER_ITEM_HEIGHT,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
