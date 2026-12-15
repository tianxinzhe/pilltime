package com.alex.pilltime.ui.history

import android.content.Context
import android.content.res.Configuration
import android.text.format.DateFormat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.alex.pilltime.R
import com.alex.pilltime.ui.common.CardDivider
import com.alex.pilltime.ui.common.SectionCard
import com.alex.pilltime.ui.profile.ActiveProfileChip
import com.alex.pilltime.ui.profile.LocalActiveProfileName
import com.alex.pilltime.ui.text.formatDoseText
import com.alex.pilltime.ui.theme.DoseStatusStyle
import com.alex.pilltime.ui.theme.PillTimeTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** 历史页文案：日期与时刻按当前 locale 格式化，其余全部来自 strings.xml。 */
class AndroidHistoryTextProvider(private val context: Context) : HistoryTextProvider {

    private val locale = context.resources.configuration.locales[0]
    private val dateFormatter: DateTimeFormatter =
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
    private val timeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern(
        if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a",
        locale
    )

    override fun date(date: LocalDate): String = dateFormatter.format(date)

    override fun time(plannedAt: Instant): String =
        timeFormatter.format(plannedAt.atZone(ZoneId.systemDefault()).toLocalTime())

    override fun dose(qtyX10: Int, doseUnit: String): String =
        formatDoseText(context, qtyX10, doseUnit)

    override fun status(status: HistoryStatus): String = context.getString(statusResId(status))

    override fun late(minutes: Int): String =
        context.getString(R.string.history_late_minutes, minutes)

    private fun statusResId(status: HistoryStatus): Int = when (status) {
        HistoryStatus.ON_TIME -> R.string.history_status_on_time
        HistoryStatus.LATE -> R.string.today_status_late
        HistoryStatus.UNCONFIRMED -> R.string.today_status_missed
        HistoryStatus.UNCERTAIN -> R.string.today_status_uncertain
        HistoryStatus.SKIPPED -> R.string.today_status_skipped
    }
}

@Composable
fun HistoryRoute(
    onExport: () -> Unit,
    onNavigateToProfiles: () -> Unit,
    viewModel: HistoryViewModel = viewModel()
) {
    val state by viewModel.uiState.collectAsState()
    HistoryScreen(
        state = state,
        onRangeChange = viewModel::setRange,
        onBackfillTaken = viewModel::backfillTaken,
        onBackfillUncertain = viewModel::backfillUncertain,
        onExport = onExport,
        onNavigateToProfiles = onNavigateToProfiles
    )
}

/**
 * 历史统计页，布局参照 Stitch 设计稿：
 * 顶栏（图标 + 标题 + 当前用药人 + 导出）→ 时间范围分段选择器 → 统计汇总（3×2 彩色数字格子）
 * → 按日分组的记录卡（日期 + “应服 N · 已服 M”，下面每条记录：时刻、药名与剂量、状态 chip）。
 */
@Composable
fun HistoryScreen(
    state: HistoryUiState,
    onRangeChange: (Int) -> Unit,
    onBackfillTaken: (HistoryRowUi) -> Unit,
    onBackfillUncertain: (HistoryRowUi) -> Unit,
    onExport: () -> Unit,
    onNavigateToProfiles: () -> Unit
) {
    var pendingBackfill by remember { mutableStateOf<HistoryRowUi?>(null) }

    if (state.loading) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(key = "title") {
            HistoryTitleRow(onExport = onExport, onNavigateToProfiles = onNavigateToProfiles)
        }
        item(key = "range") {
            RangeSelector(selected = state.rangeDays, onSelect = onRangeChange)
        }

        if (state.isEmpty) {
            item(key = "empty") { EmptyState() }
        } else {
            item(key = "summary") { SummaryCard(counts = state.counts) }
            items(state.days, key = { it.date.toEpochDay() }) { day ->
                DayCard(day = day, onRowClick = { pendingBackfill = it })
            }
        }
    }

    pendingBackfill?.let { row ->
        BackfillDialog(
            row = row,
            onDismiss = { pendingBackfill = null },
            onTaken = {
                onBackfillTaken(row)
                pendingBackfill = null
            },
            onUncertain = {
                onBackfillUncertain(row)
                pendingBackfill = null
            }
        )
    }
}

/** 顶栏行：主题色图标 + 页面标题，右侧当前用药人胶囊与导出按钮。 */
@Composable
private fun HistoryTitleRow(onExport: () -> Unit, onNavigateToProfiles: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_tab_history),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(28.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.history_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        // 当前用药人放在导出按钮左侧，点进去可切换档案
        ActiveProfileChip(
            onClick = onNavigateToProfiles,
            modifier = Modifier.padding(end = 4.dp)
        )
        TextButton(
            onClick = onExport,
            contentPadding = PaddingValues(horizontal = 8.dp),
            modifier = Modifier.heightIn(min = 48.dp)
        ) {
            Text(text = stringResource(R.string.export_entry_button))
        }
    }
}

private val RANGE_OPTIONS = listOf(7, 30, 90)

/**
 * 时间范围分段选择器：浅色底座内嵌 4dp，三段等宽、最小高度 48dp；
 * 选中段实心主题色并带阴影，未选中段透明。
 */
@Composable
private fun RangeSelector(selected: Int, onSelect: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = scheme.surfaceContainerLow,
        shadowElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            for (days in RANGE_OPTIONS) {
                val isSelected = days == selected
                val segmentShape = RoundedCornerShape(8.dp)
                Surface(
                    shape = segmentShape,
                    color = if (isSelected) scheme.primary else Color.Transparent,
                    contentColor = if (isSelected) scheme.onPrimary else scheme.onSurface,
                    shadowElevation = if (isSelected) 1.dp else 0.dp,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(segmentShape)
                        .selectable(
                            selected = isSelected,
                            role = Role.Tab,
                            onClick = { onSelect(days) }
                        )
                ) {
                    Box(
                        modifier = Modifier.padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(rangeLabelRes(days)),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

private fun rangeLabelRes(days: Int): Int = when (days) {
    7 -> R.string.history_range_7
    30 -> R.string.history_range_30
    else -> R.string.history_range_90
}

/** 统计汇总卡：标题 + 3×2 的数字格子，六项之间用细线分隔，数字颜色跟随状态语义。 */
@Composable
private fun SummaryCard(counts: HistoryCounts) {
    SectionCard(contentPadding = PaddingValues(16.dp)) {
        Text(
            text = stringResource(R.string.history_summary_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(16.dp))
        StatGrid(counts = counts)
    }
}

@Composable
private fun StatGrid(counts: HistoryCounts) {
    val line = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, line, shape)
            .clip(shape)
    ) {
        StatGridRow {
            StatTile(
                value = counts.onTime,
                label = stringResource(R.string.history_summary_on_time),
                color = historyStatusStyle(HistoryStatus.ON_TIME).accent
            )
            VerticalDivider(color = line)
            StatTile(
                value = counts.late,
                label = stringResource(R.string.history_summary_late),
                color = historyStatusStyle(HistoryStatus.LATE).accent
            )
            VerticalDivider(color = line)
            StatTile(
                value = counts.unconfirmed,
                label = stringResource(R.string.history_summary_unconfirmed),
                color = historyStatusStyle(HistoryStatus.UNCONFIRMED).accent
            )
        }
        HorizontalDivider(color = line)
        StatGridRow {
            StatTile(
                value = counts.uncertain,
                label = stringResource(R.string.history_summary_uncertain),
                color = historyStatusStyle(HistoryStatus.UNCERTAIN).accent
            )
            VerticalDivider(color = line)
            StatTile(
                value = counts.skipped,
                label = stringResource(R.string.history_summary_skipped),
                color = historyStatusStyle(HistoryStatus.SKIPPED).accent
            )
            VerticalDivider(color = line)
            StatTile(
                value = counts.total,
                label = stringResource(R.string.history_summary_total),
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

/** 一行三格；用最小固有高度让竖向分割线撑满整行。 */
@Composable
private fun StatGridRow(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        content = content
    )
}

/** 一个统计格：大号彩色数字 + 灰色小标签，TalkBack 把两者合并成一个焦点。 */
@Composable
private fun RowScope.StatTile(value: Int, label: String, color: Color) {
    Column(
        modifier = Modifier
            .weight(1f)
            .padding(horizontal = 4.dp, vertical = 16.dp)
            .semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = value.toString(),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = color
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

/**
 * 一天的记录卡：头部左侧日期、右侧“应服 N · 已服 M”，下面是当天的每条记录。
 * 已服含延迟服用，与首页图例口径一致。
 */
@Composable
private fun DayCard(day: HistoryDayUi, onRowClick: (HistoryRowUi) -> Unit) {
    val taken = day.rows.count {
        it.status == HistoryStatus.ON_TIME || it.status == HistoryStatus.LATE
    }
    SectionCard(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = day.dateText,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = stringResource(R.string.history_day_summary, day.rows.size, taken),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        CardDivider()
        for ((index, row) in day.rows.withIndex()) {
            if (index > 0) CardDivider()
            HistoryRow(row = row, onClick = { onRowClick(row) })
        }
    }
}

/**
 * 一条记录：左侧时刻，中间药名 + 剂量，右侧状态 chip。
 * 延迟在 chip 下方注明晚了几分钟；未确认在 chip 下方给“补记”按钮，整行同样可点。
 */
@Composable
private fun HistoryRow(row: HistoryRowUi, onClick: () -> Unit) {
    val canBackfill = row.status == HistoryStatus.UNCONFIRMED
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .then(
                if (canBackfill) {
                    Modifier.clickable(
                        onClickLabel = stringResource(R.string.history_backfill_hint),
                        onClick = onClick
                    )
                } else {
                    Modifier
                }
            )
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = row.timeText,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.widthIn(min = 56.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = row.medicineName,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = row.doseText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            StatusChip(status = row.status, text = row.statusText)
            if (canBackfill) {
                TextButton(
                    onClick = onClick,
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(
                        text = stringResource(R.string.history_backfill_title),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
            row.delayText?.let { delay ->
                Text(
                    text = delay,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** 状态 chip：配色见 [historyStatusStyle]，已跳过是描边样式。 */
@Composable
private fun StatusChip(status: HistoryStatus, text: String) {
    val style = historyStatusStyle(status)
    Surface(
        color = style.container,
        contentColor = style.content,
        shape = RoundedCornerShape(12.dp),
        border = style.border?.let { BorderStroke(1.dp, it) }
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

/**
 * 历史状态配色：按时绿、延迟琥珀、未确认红、记不清青、跳过灰描边。
 * 绿、红、青走主题色，[DoseStatusStyle.accent] 用作汇总数字的颜色；
 * 琥珀是主题里没有的，单独定义并区分深浅色。
 */
@Composable
private fun historyStatusStyle(status: HistoryStatus): DoseStatusStyle {
    val scheme = MaterialTheme.colorScheme
    return when (status) {
        HistoryStatus.ON_TIME ->
            DoseStatusStyle(scheme.primary.copy(alpha = 0.14f), scheme.primary)

        HistoryStatus.LATE -> if (isSystemInDarkTheme()) {
            DoseStatusStyle(Color(0xFF4A2E00), Color(0xFFFFB77D))
        } else {
            DoseStatusStyle(Color(0xFFFFF1C2), Color(0xFF8A4B00))
        }

        HistoryStatus.UNCONFIRMED ->
            DoseStatusStyle(scheme.errorContainer, scheme.onErrorContainer, accent = scheme.error)

        HistoryStatus.UNCERTAIN ->
            DoseStatusStyle(scheme.tertiaryContainer, scheme.onTertiaryContainer, accent = scheme.tertiary)

        HistoryStatus.SKIPPED ->
            DoseStatusStyle(Color.Transparent, scheme.onSurfaceVariant, border = scheme.outlineVariant)
    }
}

@Composable
private fun EmptyState() {
    Text(
        text = stringResource(R.string.history_empty),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 32.dp)
    )
}

/** 补记对话框：吃过了写 certain=false，记不清写 UNCERTAIN，之后不再判为漏服。 */
@Composable
private fun BackfillDialog(
    row: HistoryRowUi,
    onDismiss: () -> Unit,
    onTaken: () -> Unit,
    onUncertain: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.history_backfill_title)) },
        text = {
            Text(
                text = stringResource(
                    R.string.history_backfill_message,
                    row.medicineName,
                    row.timeText
                )
            )
        },
        confirmButton = {
            TextButton(
                onClick = onTaken,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(text = stringResource(R.string.history_backfill_taken))
            }
        },
        dismissButton = {
            Row {
                TextButton(
                    onClick = onUncertain,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(text = stringResource(R.string.today_action_uncertain))
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(text = stringResource(R.string.common_cancel))
                }
            }
        }
    )
}

private fun previewRow(
    scheduleId: Long,
    timeText: String,
    medicineName: String,
    doseText: String,
    status: HistoryStatus,
    statusText: String,
    delayText: String? = null
) = HistoryRowUi(
    scheduleId = scheduleId,
    plannedAt = Instant.EPOCH,
    timeText = timeText,
    medicineName = medicineName,
    doseText = doseText,
    status = status,
    statusText = statusText,
    delayText = delayText,
    certain = true
)

/** 预览用的假数据：七天范围，两天记录覆盖全部五种状态，汇总数字与设计稿一致。 */
private fun previewState(): HistoryUiState = HistoryUiState(
    loading = false,
    rangeDays = 7,
    counts = HistoryCounts(onTime = 18, late = 3, unconfirmed = 2, uncertain = 1, skipped = 1, total = 25),
    days = listOf(
        HistoryDayUi(
            date = LocalDate.of(2026, 12, 7),
            dateText = "2026年12月7日",
            rows = listOf(
                previewRow(1, "08:30", "二甲双胍缓释片", "1 片", HistoryStatus.ON_TIME, "按时"),
                previewRow(2, "12:30", "氨氯地平片", "1 片", HistoryStatus.LATE, "延迟服用", "晚 12 分钟"),
                previewRow(3, "21:30", "阿托伐他汀钙片", "1 片", HistoryStatus.UNCONFIRMED, "未确认")
            )
        ),
        HistoryDayUi(
            date = LocalDate.of(2026, 12, 6),
            dateText = "2026年12月6日",
            rows = listOf(
                previewRow(1, "08:30", "二甲双胍缓释片", "1 片", HistoryStatus.ON_TIME, "按时"),
                previewRow(2, "12:30", "氨氯地平片", "1 片", HistoryStatus.SKIPPED, "已跳过"),
                previewRow(1, "18:30", "二甲双胍缓释片", "1 片", HistoryStatus.UNCERTAIN, "记不清")
            )
        )
    )
)

@Composable
private fun HistoryPreviewContent(darkTheme: Boolean) {
    PillTimeTheme(darkTheme = darkTheme) {
        // 预览不走 ServiceLocator，直接提供当前用药人名
        CompositionLocalProvider(LocalActiveProfileName provides "王奶奶") {
            HistoryScreen(
                state = previewState(),
                onRangeChange = {},
                onBackfillTaken = {},
                onBackfillUncertain = {},
                onExport = {},
                onNavigateToProfiles = {}
            )
        }
    }
}

/** 预览：分段选择器、统计格子与两种记录卡（含补记按钮、延迟分钟数、描边 chip）。 */
@Preview(showBackground = true, locale = "zh-rCN", heightDp = 1400)
@Composable
private fun HistoryScreenPreview() {
    HistoryPreviewContent(darkTheme = false)
}

/** 深色模式预览：重点看琥珀色“延迟”chip 与数字在深色底上是否清楚。 */
@Preview(
    showBackground = true,
    locale = "zh-rCN",
    heightDp = 1400,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun HistoryScreenDarkPreview() {
    HistoryPreviewContent(darkTheme = true)
}
