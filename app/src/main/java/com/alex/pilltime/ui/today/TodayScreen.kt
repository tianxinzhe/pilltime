package com.alex.pilltime.ui.today

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.alex.pilltime.R
import com.alex.pilltime.domain.model.DoseStatus
import com.alex.pilltime.ui.common.AppTopBar
import com.alex.pilltime.ui.common.SectionCard
import com.alex.pilltime.ui.common.SectionTitle
import com.alex.pilltime.ui.profile.ActiveProfileChip
import com.alex.pilltime.ui.text.appLocale
import com.alex.pilltime.ui.text.formatDoseText
import com.alex.pilltime.ui.theme.PillTimeTheme
import com.alex.pilltime.ui.theme.doseStatusStyle
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.ZoneOffset
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit

/** 首页文案：日期与时刻按当前 locale 格式化，其余全部来自 strings.xml。 */
class AndroidTodayTextProvider(private val context: Context) : TodayTextProvider {

    // 这些 provider 被 ViewModel 持有，语言切换时不会重建；
    // 所以 locale 与 formatter 必须每次现取，不能构造时缓存
    private val dateFormatter: DateTimeFormatter
        get() = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
            .withLocale(context.appLocale())
    private val weekdayFormatter: DateTimeFormatter
        get() = DateTimeFormatter.ofPattern("EEE", context.appLocale())
    // 全 App 统一 24 小时制，不跟系统 12/24 切换跑
    private val timeFormatter: DateTimeFormatter
        get() = DateTimeFormatter.ofPattern("HH:mm", context.appLocale())

    override fun date(date: LocalDate): String = dateFormatter.format(date)

    override fun weekday(date: LocalDate): String = weekdayFormatter.format(date)

    override fun time(time: LocalDateTime): String = timeFormatter.format(time)

    override fun dose(qtyX10: Int, doseUnit: String): String =
        formatDoseText(context, qtyX10, doseUnit)

    override fun status(status: DoseStatus): String = context.getString(statusResId(status))

    override fun notDueNext(nextDate: LocalDate): String =
        context.getString(R.string.today_not_due, dateFormatter.format(nextDate))

    override fun stockDays(days: Int): String =
        context.getString(R.string.today_stock_days, days)

    override fun stockLessThanOneDay(): String =
        context.getString(R.string.stock_days_less_than_one)

    override fun stockEmpty(): String = context.getString(R.string.today_stock_empty)
}

private fun statusResId(status: DoseStatus): Int = when (status) {
    DoseStatus.DUE -> R.string.today_status_due
    DoseStatus.MISSED -> R.string.today_status_missed
    DoseStatus.TAKEN -> R.string.today_status_taken
    DoseStatus.SKIPPED -> R.string.today_status_skipped
    DoseStatus.UNCERTAIN -> R.string.today_status_uncertain
    DoseStatus.PENDING -> R.string.today_status_pending
}

private fun periodLabelRes(period: TodayPeriod): Int = when (period) {
    TodayPeriod.MORNING -> R.string.today_period_morning
    TodayPeriod.NOON -> R.string.today_period_noon
    TodayPeriod.AFTERNOON -> R.string.today_period_afternoon
    TodayPeriod.EVENING -> R.string.today_period_evening
    TodayPeriod.BEDTIME -> R.string.today_period_bedtime
}

/** 首页入口：与 MainActivity 共用同一个 ViewModel 实例（Activity 作用域）。 */
@Composable
fun TodayRoute(
    onNavigateToMedicines: () -> Unit,
    onNavigateToSchedules: () -> Unit,
    onNavigateToProfiles: () -> Unit,
    onNavigateToSettings: () -> Unit,
    viewModel: TodayViewModel = viewModel()
) {
    val state by viewModel.uiState.collectAsState()
    TodayScreen(
        state = state,
        onTakenAll = { viewModel.markTakenAll() },
        onMarkTaken = viewModel::markTaken,
        onSkip = viewModel::skip,
        onUncertain = viewModel::uncertain,
        onClear = viewModel::clear,
        onPrnTaken = viewModel::markPrnTaken,
        onResume = viewModel::resumeReminders,
        onNavigateToMedicines = onNavigateToMedicines,
        onNavigateToSchedules = onNavigateToSchedules,
        onNavigateToProfiles = onNavigateToProfiles,
        onSelectDate = viewModel::selectDate,
        onPreviousDay = viewModel::previousDay,
        onNextDay = viewModel::nextDay,
        onGoToToday = viewModel::goToToday,
        onNavigateToSettings = onNavigateToSettings
    )
}

/**
 * 今日服药单。布局参照 Stitch 设计稿：顶部摘要卡（日期 + 进度环 + 图例），
 * 下面按时段分组的服药卡片；待服用的条目直接在行内给"已服用"按钮，
 * 点整行仍然弹出完整的操作面板（跳过 / 记不清 / 撤销）。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TodayScreen(
    state: TodayUiState,
    onTakenAll: () -> Unit,
    onMarkTaken: (TodaySlotUi) -> Unit,
    onSkip: (TodaySlotUi) -> Unit,
    onUncertain: (TodaySlotUi) -> Unit,
    onClear: (TodaySlotUi) -> Unit,
    onPrnTaken: (PrnUi) -> Unit,
    onResume: () -> Unit,
    onNavigateToMedicines: () -> Unit,
    onNavigateToSchedules: () -> Unit,
    onNavigateToProfiles: () -> Unit,
    onSelectDate: (LocalDate) -> Unit,
    onPreviousDay: () -> Unit,
    onNextDay: () -> Unit,
    onGoToToday: () -> Unit,
    onNavigateToSettings: () -> Unit
) {
    var notDueExpanded by remember { mutableStateOf(true) }
    var showDatePicker by remember { mutableStateOf(false) }

    if (state.loading) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val legend = state.legend()
    // "全部已服用"只对待服用项生效，没有可确认的项时置灰，避免按了没反应
    val hasDue = state.groups.any { group -> group.slots.any { it.status == DoseStatus.DUE } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 右上角固定一行：前一天/后一天箭头 + 「回到今天」+ 当前用药人。
        // 行高固定，避免按钮出现/消失时把下面的日期条上下顶动。
        item(key = "top_bar") {
            AppTopBar(
                title = stringResource(R.string.tab_today),
                onProfile = onNavigateToProfiles
            )
        }
        // 日期导航：前一天/后一天箭头 + 「回到今天」（胶囊已移到顶栏）
        item(key = "day_nav") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 日期条可以滑，但滑动手势对老人不直观，这里再给一对点一下就前后挪一天的箭头
                IconButton(onClick = onPreviousDay, modifier = Modifier.size(40.dp)) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = stringResource(R.string.cd_prev_day)
                    )
                }
                IconButton(onClick = onNextDay, modifier = Modifier.size(40.dp)) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = stringResource(R.string.cd_next_day)
                    )
                }
                if (!state.isToday) {
                    TextButton(onClick = onGoToToday) {
                        Text(text = stringResource(R.string.today_back_to_today))
                    }
                }
            }
        }
        // 日期条：每格「周几 + 日号」，可以一直左右滑到任意一天；
        // 摘要卡上的日期还能点开日历直接跳过去
        item(key = "day_strip") {
            DateStrip(
                selected = state.selectedDate,
                onSelect = onSelectDate
            )
        }
        item(key = "summary") {
            TodaySummaryCard(
                state = state,
                legend = legend,
                onPickDate = { showDatePicker = true }
            )
        }

        // 权限类问题合并成一条轻量提示行，不再用两块大红底卡片占满屏幕；
        // 点一下进设置页看具体哪项没授权
        if (state.exactAlarmDegraded || state.notificationsDisabled) {
            item(key = "reminder_notice") {
                ReminderNoticeRow(onClick = onNavigateToSettings)
            }
        }
        if (state.paused) {
            item(key = "banner_paused") { PausedBanner(onResume = onResume) }
        }
        if (state.missedSummary > 0) {
            item(key = "banner_missed") {
                AlertBanner(
                    text = stringResource(R.string.today_missed_summary, state.missedSummary),
                    container = MaterialTheme.colorScheme.errorContainer,
                    content = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        }

        if (state.groups.isNotEmpty() && !state.isFuture) {
            item(key = "taken_all") {
                Button(
                    onClick = onTakenAll,
                    enabled = hasDue,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                ) {
                    Text(
                        text = stringResource(R.string.today_taken_all),
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        // 三种空态分开：没药品 → 去加药；有药品但没计划 → 去建计划
        when {
            !state.hasAnyMedicine -> item(key = "empty_medicine") {
                EmptyState(
                    title = R.string.today_empty_title,
                    action = R.string.today_empty_action,
                    onAction = onNavigateToMedicines
                )
            }

            !state.hasAnyPlan -> item(key = "empty_plan") {
                EmptyState(
                    title = R.string.today_empty_plan_title,
                    action = R.string.today_empty_plan_action,
                    onAction = onNavigateToSchedules
                )
            }

            else -> items(state.groups, key = { it.groupKey }) { group ->
                GroupCard(
                    group = group,
                    allowActions = !state.isFuture,
                    onMarkTaken = onMarkTaken,
                    onSkip = onSkip,
                    onUncertain = onUncertain,
                    onClear = onClear
                )
            }
        }

        if (state.prn.isNotEmpty()) {
            item(key = "prn") {
                PrnSection(items = state.prn, onTake = onPrnTaken)
            }
        }

        if (state.notDueToday.isNotEmpty()) {
            item(key = "not_due") {
                NotDueSection(
                    items = state.notDueToday,
                    expanded = notDueExpanded,
                    onToggle = { notDueExpanded = !notDueExpanded }
                )
            }
        }
    }

    if (showDatePicker) {
        DayPickerDialog(
            initialDate = state.selectedDate,
            onConfirm = onSelectDate,
            onDismiss = { showDatePicker = false }
        )
    }
}

/**
 * 日期条可选范围的两端：2000–2100 年，足够覆盖任何真实的用药记录。
 * 用固定端点而不是「今天 ± N」，这样半夜跨天时整条不会整体位移一格。
 */
private val STRIP_FIRST_DAY: LocalDate = LocalDate.of(2000, 1, 1)
private val STRIP_LAST_DAY: LocalDate = LocalDate.of(2100, 1, 1)
private val STRIP_DAY_COUNT: Int =
    ChronoUnit.DAYS.between(STRIP_FIRST_DAY, STRIP_LAST_DAY).toInt() + 1

/**
 * 日期条：每格「周几 + 日号」，选中的填绿、今天描边，布局与 Stitch 设计一致（48dp 宽胶囊）。
 *
 * 整条可以一直左右滑，能翻到任意一天（旧实现只铺「选中日期所在那一周」的 7 格，
 * 选中的日期始终落在同一周内，所以永远翻不出本周）。
 * 由外部改动选中日期（日历弹窗、回到今天）时，自动把那一天滚回可视区。
 * 高度固定，不因选中日期变化而抳动版面。
 */
@Composable
private fun DateStrip(
    selected: LocalDate,
    onSelect: (LocalDate) -> Unit
) {
    val today = LocalDate.now()
    val selectedIndex = ChronoUnit.DAYS
        .between(STRIP_FIRST_DAY, selected)
        .toInt()
        .coerceIn(0, STRIP_DAY_COUNT - 1)
    // 选中那一格落在第三位，左右都留出可以继续翻的余量
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = (selectedIndex - 2).coerceAtLeast(0)
    )

    // 只有选中的那格不在可视区时才滚（点可见的格子时整条不动，避免画面自己抖一下）
    LaunchedEffect(selectedIndex) {
        if (listState.layoutInfo.visibleItemsInfo.none { it.index == selectedIndex }) {
            listState.animateScrollToItem((selectedIndex - 2).coerceAtLeast(0))
        }
    }

    LazyRow(
        state = listState,
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        items(count = STRIP_DAY_COUNT) { index ->
            val date = STRIP_FIRST_DAY.plusDays(index.toLong())
            DayChip(
                date = date,
                selected = date == selected,
                isToday = date == today,
                onClick = { onSelect(date) }
            )
        }
    }
}

/** 日历弹窗：直接跳到任意一天，不用一周一周地滑。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayPickerDialog(
    initialDate: LocalDate,
    onConfirm: (LocalDate) -> Unit,
    onDismiss: () -> Unit
) {
    val pickerState = rememberDatePickerState(
        initialSelectedDateMillis = initialDate.toEpochDay() * 86_400_000L
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    pickerState.selectedDateMillis?.let { millis ->
                        // DatePicker 的毫秒是 UTC 当天零点，按 UTC 还原才不会因时区偏一天
                        onConfirm(Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate())
                    }
                    onDismiss()
                },
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(text = stringResource(R.string.common_ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(text = stringResource(R.string.common_cancel))
            }
        }
    ) {
        DatePicker(state = pickerState)
    }
}

/** 单个日期格：上边周几、下边日号；选中填绿，今天加描边。 */
@Composable
private fun DayChip(
    date: LocalDate,
    selected: Boolean,
    isToday: Boolean,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) scheme.primary else scheme.surfaceContainerLow,
        contentColor = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
        shadowElevation = 1.dp,
        border = if (isToday && !selected) BorderStroke(1.dp, scheme.primary) else null,
        modifier = Modifier
            .width(48.dp)
            .height(64.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = stringResource(weekdayRes(date.dayOfWeek.value)),
                style = MaterialTheme.typography.labelMedium
            )
            Text(
                text = date.dayOfMonth.toString(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

private fun weekdayRes(dayOfWeek: Int): Int = when (dayOfWeek) {
    1 -> R.string.weekday_mon
    2 -> R.string.weekday_tue
    3 -> R.string.weekday_wed
    4 -> R.string.weekday_thu
    5 -> R.string.weekday_fri
    6 -> R.string.weekday_sat
    else -> R.string.weekday_sun
}

/** 摘要卡：日期、当天几次、进度环，以及各状态的计数图例。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TodaySummaryCard(
    state: TodayUiState,
    legend: TodayLegend,
    onPickDate: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    SectionCard(shape = RoundedCornerShape(20.dp), contentPadding = PaddingValues(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                // 日期本身可点：直接开日历跳到任意一天
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onPickDate)
                        .padding(vertical = 4.dp)
                ) {
                    Text(
                        text = state.dateText,
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.Filled.DateRange,
                        contentDescription = stringResource(R.string.cd_pick_date),
                        tint = scheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = listOf(
                        state.weekdayText,
                        stringResource(
                            if (state.isToday) R.string.today_total_count
                            else R.string.today_total_count_selected,
                            state.totalCount
                        )
                    ).filter { it.isNotEmpty() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(16.dp))
            ProgressRing(taken = legend.taken, total = state.totalCount)
        }
        Spacer(Modifier.height(16.dp))
        HorizontalDivider(color = scheme.surfaceContainerHigh)
        Spacer(Modifier.height(12.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LegendItem(color = scheme.primary, text = legendText(R.string.today_status_taken, legend.taken))
            LegendItem(
                color = doseStatusStyle(DoseStatus.DUE).accent,
                text = legendText(R.string.today_status_due, legend.pending)
            )
            LegendItem(color = scheme.outline, text = legendText(R.string.today_status_skipped, legend.skipped))
            // 只有真的出现时才显示，平时保持图例只有三项
            if (legend.missed > 0) {
                LegendItem(color = scheme.error, text = legendText(R.string.today_status_missed, legend.missed))
            }
            if (legend.uncertain > 0) {
                LegendItem(color = scheme.tertiary, text = legendText(R.string.today_status_uncertain, legend.uncertain))
            }
        }
    }
}

@Composable
private fun legendText(labelRes: Int, count: Int): String = stringResource(labelRes) + " " + count

@Composable
private fun LegendItem(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

/** 圆环进度：已服用 / 总数，数字放在环中间，进度变化时有 600ms 的过渡。 */
@Composable
private fun ProgressRing(taken: Int, total: Int) {
    val scheme = MaterialTheme.colorScheme
    val trackColor = scheme.surfaceContainerHighest
    val progressColor = scheme.primary
    val target = if (total <= 0) 0f else taken.toFloat() / total
    val progress by animateFloatAsState(
        targetValue = target,
        animationSpec = tween(durationMillis = 600),
        label = "ringProgress"
    )
    val description = stringResource(R.string.today_progress, taken, total)
    Box(
        modifier = Modifier
            .size(76.dp)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeWidth = 8.dp.toPx()
            val inset = strokeWidth / 2
            val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
            drawArc(
                color = trackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokeWidth)
            )
            drawArc(
                color = progressColor,
                startAngle = -90f,
                sweepAngle = 360f * progress,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
        }
        Text(
            text = "$taken/$total",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = progressColor
        )
    }
}

/** 分组卡：左上时段、右上时刻，下面是这个时刻的所有药。 */
@Composable
private fun GroupCard(
    group: TodayGroupUi,
    allowActions: Boolean,
    onMarkTaken: (TodaySlotUi) -> Unit,
    onSkip: (TodaySlotUi) -> Unit,
    onUncertain: (TodaySlotUi) -> Unit,
    onClear: (TodaySlotUi) -> Unit
) {
    SectionCard {
        Row(
            modifier = Modifier.padding(bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(periodLabelRes(group.period)),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = group.timeText,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainerHigh)
        for ((index, slot) in group.slots.withIndex()) {
            if (index > 0) {
                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainerHigh)
            }
            SlotRow(
                slot = slot,
                allowActions = allowActions,
                onMarkTaken = onMarkTaken,
                onSkip = onSkip,
                onUncertain = onUncertain,
                onClear = onClear
            )
        }
    }
}

/**
 * 一条服药记录：上方是药品与当前状态，可操作时下方直接列出四个状态选项。
 * 选项全部可见，不用再记忆“长按/点开才知道有哪些选择”。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SlotRow(
    slot: TodaySlotUi,
    allowActions: Boolean,
    onMarkTaken: (TodaySlotUi) -> Unit,
    onSkip: (TodaySlotUi) -> Unit,
    onUncertain: (TodaySlotUi) -> Unit,
    onClear: (TodaySlotUi) -> Unit
) {
    Column(modifier = Modifier.padding(vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MedicineThumb(slot = slot)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(text = slot.medicineName, style = MaterialTheme.typography.bodyLarge)
                Text(
                    text = slot.doseText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                slot.stockText?.let { stock ->
                    Text(
                        text = stock,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (slot.lowStock) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            // 右上角始终显示当前状态，一眼就能看到这次服了没有
            StatusChip(slot = slot)
        }
        // 计划已删的记录只剩展示价值，改状态无处可写，就不摆一排点了没反应的按钮
        if (allowActions && slot.actionable) {
            Spacer(Modifier.height(10.dp))
            StatusSelector(
                slot = slot,
                onMarkTaken = onMarkTaken,
                onSkip = onSkip,
                onUncertain = onUncertain,
                onClear = onClear
            )
        }
    }
}

/** 四个可行状态一字排开，当前状态高亮；窄屏或长语言下自动换行。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatusSelector(
    slot: TodaySlotUi,
    onMarkTaken: (TodaySlotUi) -> Unit,
    onSkip: (TodaySlotUi) -> Unit,
    onUncertain: (TodaySlotUi) -> Unit,
    onClear: (TodaySlotUi) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        StatusOption(
            label = stringResource(R.string.notification_action_taken),
            selected = slot.status == DoseStatus.TAKEN,
            selectedContainer = scheme.primary,
            selectedContent = scheme.onPrimary,
            onClick = { onMarkTaken(slot) }
        )
        StatusOption(
            label = stringResource(R.string.notification_action_skip),
            selected = slot.status == DoseStatus.SKIPPED,
            selectedContainer = scheme.outline,
            selectedContent = scheme.surface,
            onClick = { onSkip(slot) }
        )
        StatusOption(
            label = stringResource(R.string.today_action_uncertain),
            selected = slot.status == DoseStatus.UNCERTAIN,
            selectedContainer = scheme.tertiary,
            selectedContent = scheme.onTertiary,
            onClick = { onUncertain(slot) }
        )
        StatusOption(
            label = stringResource(R.string.today_status_not_taken),
            // 没有记录（待服用/未确认）就是“未服药”
            selected = slot.logId == null,
            selectedContainer = scheme.surfaceContainerHighest,
            selectedContent = scheme.onSurfaceVariant,
            onClick = { if (slot.logId != null) onClear(slot) }
        )
    }
}

/** 单个状态选项：选中填色，未选中描边；视觉上做小，触控区仍由 Surface 自动括到 48dp。 */
@Composable
private fun StatusOption(
    label: String,
    selected: Boolean,
    selectedContainer: Color,
    selectedContent: Color,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (selected) selectedContainer else scheme.surfaceContainerLowest,
        contentColor = if (selected) selectedContent else scheme.onSurfaceVariant,
        border = if (selected) null else BorderStroke(1.dp, scheme.outlineVariant),
        modifier = Modifier.heightIn(min = 34.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

/** 有缩略图显示 48dp 圆角图，否则用首字圆形占位。 */
@Composable
private fun MedicineThumb(slot: TodaySlotUi) {
    val path = slot.thumbPath ?: slot.imagePath
    val bitmap = remember(path) { path?.let { BitmapFactory.decodeFile(it) } }
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = stringResource(R.string.cd_medicine_photo, slot.medicineName),
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(12.dp))
        )
    } else {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = slot.medicineName.take(1),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
}

/** 状态 chip：配色见 [doseStatusStyle]，已跳过是描边样式。 */
@Composable
private fun StatusChip(slot: TodaySlotUi) {
    val style = doseStatusStyle(slot.status)
    Surface(
        color = style.container,
        contentColor = style.content,
        shape = RoundedCornerShape(10.dp),
        border = style.border?.let { BorderStroke(1.dp, it) }
    ) {
        Text(
            text = slot.statusText,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun PrnSection(items: List<PrnUi>, onTake: (PrnUi) -> Unit) {
    SectionCard {
        SectionTitle(text = stringResource(R.string.today_prn_section))
        for ((index, item) in items.withIndex()) {
            if (index > 0) {
                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainerHigh)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = item.medicineName, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = item.doseText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    // 每日上限只做提示，按钮始终可点，不拦截确认
                    val max = item.maxPerDay
                    if (max != null && item.takenCount >= max) {
                        Text(
                            text = stringResource(
                                R.string.today_prn_taken_limit,
                                item.takenCount,
                                max
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = { onTake(item) },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(
                        text = stringResource(R.string.today_prn_take_now),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

@Composable
private fun NotDueSection(items: List<NotDueUi>, expanded: Boolean, onToggle: () -> Unit) {
    SectionCard {
        SectionTitle(text = stringResource(R.string.today_not_due_section), onClick = onToggle) {
            Icon(
                imageVector = if (expanded) {
                    Icons.Filled.KeyboardArrowUp
                } else {
                    Icons.Filled.KeyboardArrowDown
                },
                contentDescription = stringResource(R.string.cd_not_due_toggle)
            )
        }
        if (expanded) {
            for (item in items) {
                Column(modifier = Modifier.padding(top = 8.dp)) {
                    Text(text = item.medicineName, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = item.nextDateText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/** 提醒权限提示：一行轻量条目，点一下去设置页看具体缺哪项。 */
@Composable
private fun ReminderNoticeRow(onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = scheme.surfaceContainerLow,
        contentColor = scheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Warning,
                contentDescription = null,
                tint = Color(0xFFD97706),
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.today_notice_check_reminders),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun AlertBanner(
    text: String,
    container: Color = MaterialTheme.colorScheme.errorContainer,
    content: Color = MaterialTheme.colorScheme.onErrorContainer,
    action: (@Composable () -> Unit)? = null
) {
    Surface(
        color = container,
        contentColor = content,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Warning,
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            action?.invoke()
        }
    }
}

@Composable
private fun PausedBanner(onResume: () -> Unit) {
    AlertBanner(
        text = stringResource(R.string.today_alert_paused),
        container = MaterialTheme.colorScheme.secondaryContainer,
        content = MaterialTheme.colorScheme.onSecondaryContainer
    ) {
        TextButton(onClick = onResume) {
            Text(stringResource(R.string.today_action_resume))
        }
    }
}

/** 通用空态：一行标题 + 一个引导按钮，标题与按钮文案由调用方决定。 */
@Composable
private fun EmptyState(title: Int, action: Int, onAction: () -> Unit) {
    SectionCard(contentPadding = PaddingValues(vertical = 32.dp)) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = stringResource(title),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = onAction,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(
                    text = stringResource(action),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

private fun previewSlot(name: String, dose: String, status: DoseStatus, statusText: String) =
    TodaySlotUi(
        scheduleId = 1,
        medicineId = 1,
        medicineName = name,
        doseText = dose,
        status = status,
        statusText = statusText,
        canUndo = false,
        logId = null,
        thumbPath = null,
        stockText = null,
        lowStock = false,
        imagePath = null,
        plannedAt = Instant.EPOCH
    )

/** 预览：四种状态各占一个时段，检查卡片、chip 与行内按钮的布局。 */
@Preview(showBackground = true, heightDp = 1000, locale = "zh-rCN")
@Composable
private fun TodayScreenPreview() {
    PillTimeTheme {
        TodayScreen(
            state = TodayUiState(
                loading = false,
                dateText = "2026年12月8日",
                // 与上面写死的日期对齐，日期条才会把 8 号高亮出来
                selectedDate = LocalDate.of(2026, 12, 8),
                weekdayText = "周二",
                totalCount = 5,
                takenCount = 1,
                groups = listOf(
                    TodayGroupUi(
                        "morning", "08:00", TodayPeriod.MORNING,
                        listOf(previewSlot("二甲双胍缓释片", "0.5g × 1 片", DoseStatus.TAKEN, "已服用"))
                    ),
                    TodayGroupUi(
                        "noon", "12:00", TodayPeriod.NOON,
                        listOf(
                            previewSlot("二甲双胍缓释片", "0.5g × 1 片", DoseStatus.DUE, "待服用"),
                            previewSlot("氨氯地平片", "5mg × 1 片", DoseStatus.DUE, "待服用")
                        )
                    ),
                    TodayGroupUi(
                        "evening", "18:00", TodayPeriod.EVENING,
                        listOf(previewSlot("阿托伐他汀钙片", "20mg × 1 片", DoseStatus.PENDING, "待确认"))
                    ),
                    TodayGroupUi(
                        "bedtime", "21:30", TodayPeriod.BEDTIME,
                        listOf(previewSlot("二甲双胍缓释片", "0.5g × 1 片", DoseStatus.SKIPPED, "已跳过"))
                    )
                ),
                hasAnyMedicine = true,
                hasAnyPlan = true
            ),
            onTakenAll = {},
            onMarkTaken = {},
            onSkip = {},
            onUncertain = {},
            onClear = {},
            onPrnTaken = {},
            onResume = {},
            onNavigateToMedicines = {},
            onNavigateToSchedules = {},
            onNavigateToProfiles = {},
            onSelectDate = {},
            onPreviousDay = {},
            onNextDay = {},
            onGoToToday = {},
            onNavigateToSettings = {}
        )
    }
}

/** 深色模式预览：重点看琥珀色待服用 chip 与描边 chip 在深色底上是否清楚。 */
@Preview(showBackground = true, heightDp = 1000, locale = "zh-rCN")
@Composable
private fun TodayScreenDarkPreview() {
    PillTimeTheme(darkTheme = true) {
        TodayScreen(
            state = TodayUiState(
                loading = false,
                dateText = "2026年12月8日",
                // 与上面写死的日期对齐，日期条才会把 8 号高亮出来
                selectedDate = LocalDate.of(2026, 12, 8),
                weekdayText = "周二",
                totalCount = 3,
                takenCount = 2,
                groups = listOf(
                    TodayGroupUi(
                        "morning", "08:00", TodayPeriod.MORNING,
                        listOf(previewSlot("二甲双胍缓释片", "0.5g × 1 片", DoseStatus.TAKEN, "已服用"))
                    ),
                    TodayGroupUi(
                        "noon", "12:00", TodayPeriod.NOON,
                        listOf(
                            previewSlot("氨氯地平片", "5mg × 1 片", DoseStatus.DUE, "待服用"),
                            previewSlot("阿托伐他汀钙片", "20mg × 1 片", DoseStatus.MISSED, "未确认")
                        )
                    ),
                    TodayGroupUi(
                        "bedtime", "21:30", TodayPeriod.BEDTIME,
                        listOf(previewSlot("二甲双胍缓释片", "0.5g × 1 片", DoseStatus.SKIPPED, "已跳过"))
                    )
                ),
                hasAnyMedicine = true,
                hasAnyPlan = true
            ),
            onTakenAll = {},
            onMarkTaken = {},
            onSkip = {},
            onUncertain = {},
            onClear = {},
            onPrnTaken = {},
            onResume = {},
            onNavigateToMedicines = {},
            onNavigateToSchedules = {},
            onNavigateToProfiles = {},
            onSelectDate = {},
            onPreviousDay = {},
            onNextDay = {},
            onGoToToday = {},
            onNavigateToSettings = {}
        )
    }
}
