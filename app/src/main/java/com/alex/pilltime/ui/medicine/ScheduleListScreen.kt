package com.alex.pilltime.ui.medicine

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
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
import com.alex.pilltime.ui.common.SectionTitle
import com.alex.pilltime.ui.profile.ActiveProfileChip
import com.alex.pilltime.ui.profile.LocalActiveProfileName
import com.alex.pilltime.ui.theme.PillTimeTheme
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale

/** 计划 tab 入口。 */
@Composable
fun ScheduleListRoute(
    onEditSchedule: (Long, Long) -> Unit,
    onAddPlan: (Long, LocalDate) -> Unit,
    onNavigateToMedicines: () -> Unit,
    onNavigateToProfiles: () -> Unit,
    onExportPlans: () -> Unit,
    viewModel: ScheduleListViewModel = viewModel()
) {
    val state by viewModel.uiState.collectAsState()
    ScheduleListScreen(
        state = state,
        onToggle = viewModel::setEnabled,
        onEdit = onEditSchedule,
        onDelete = viewModel::delete,
        onDateSelect = viewModel::selectDate,
        onMonthChange = viewModel::setVisibleMonth,
        onAddPlan = onAddPlan,
        onNavigateToMedicines = onNavigateToMedicines,
        onNavigateToProfiles = onNavigateToProfiles,
        onExportPlans = onExportPlans
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleListScreen(
    state: ScheduleListUiState,
    onToggle: (Long, Boolean) -> Unit,
    onEdit: (Long, Long) -> Unit,
    onDelete: (Long) -> Unit,
    onDateSelect: (LocalDate) -> Unit,
    onMonthChange: (YearMonth) -> Unit,
    onAddPlan: (Long, LocalDate) -> Unit,
    onNavigateToMedicines: () -> Unit,
    onNavigateToProfiles: () -> Unit,
    onExportPlans: () -> Unit
) {
    var pendingDelete by remember { mutableStateOf<ScheduleRowUi?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.tab_schedules)) },
                actions = {
                    // 导出用药计划清单：放在标题区，不埋在列表底部
                    TextButton(
                        onClick = onExportPlans,
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(text = stringResource(R.string.export_entry_button))
                    }
                    // 当前用药人，点进去可切换档案
                    ActiveProfileChip(
                        onClick = onNavigateToProfiles,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                }
            )
        }
    ) { innerPadding ->
        if (state.loading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 12.dp,
                    bottom = 24.dp
                ),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item(key = "calendar") {
                    CalendarCard(
                        selectedDate = state.selectedDate,
                        visibleMonth = state.visibleMonth,
                        dueDays = state.dueDays,
                        daySummary = if (state.dayDoseCount > 0) {
                            stringResource(
                                R.string.schedule_day_doses,
                                state.selectedDateText,
                                state.dayDoseCount
                            )
                        } else {
                            stringResource(R.string.schedule_day_none, state.selectedDateText)
                        },
                        onDateSelect = onDateSelect,
                        onMonthChange = onMonthChange
                    )
                }
                item(key = "add_plan") {
                    AddPlanCard(
                        medicines = state.medicines,
                        startDateText = state.selectedDateText,
                        onAddPlan = { medicineId -> onAddPlan(medicineId, state.selectedDate) },
                        onNavigateToMedicines = onNavigateToMedicines
                    )
                }
                item(key = "all_plans_title") {
                    SectionTitle(text = stringResource(R.string.schedule_all_plans_title))
                }
                if (state.groups.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            text = stringResource(R.string.medicine_rules_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp)
                        )
                    }
                } else {
                    items(state.groups, key = { it.medicineId }) { group ->
                        ScheduleGroupCard(
                            group = group,
                            onToggle = onToggle,
                            onEdit = onEdit,
                            onDelete = { pendingDelete = it }
                        )
                    }
                }
            }
        }
    }

    pendingDelete?.let { row ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(text = stringResource(R.string.schedule_delete_title)) },
            text = { Text(text = stringResource(R.string.schedule_delete_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDelete(row.scheduleId)
                        pendingDelete = null
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(text = stringResource(R.string.common_delete))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingDelete = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(text = stringResource(R.string.common_cancel))
                }
            }
        )
    }
}

/**
 * 月历卡：月份头（左右切月）+ 星期头 + 7 列日期网格 + 底部当天汇总。
 * 星期起始日跟随 locale；有用药的日期在数字下方打绿点；今天实心、选中加外圈。
 */
@Composable
private fun CalendarCard(
    selectedDate: LocalDate,
    visibleMonth: YearMonth,
    dueDays: Set<Long>,
    daySummary: String,
    onDateSelect: (LocalDate) -> Unit,
    onMonthChange: (YearMonth) -> Unit
) {
    val locale = LocalConfiguration.current.locales[0]
    val today = remember { LocalDate.now() }

    SectionCard(
        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { onMonthChange(visibleMonth.minusMonths(1)) }) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = stringResource(R.string.cd_schedule_prev_month),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
            Text(
                text = remember(visibleMonth, locale) {
                    visibleMonth.format(monthTitleFormatter(locale))
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { onMonthChange(visibleMonth.plusMonths(1)) }) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = stringResource(R.string.cd_schedule_next_month),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        val weekFields = remember(locale) { WeekFields.of(locale) }
        val weekdayLabels = remember(locale) {
            val first = weekFields.firstDayOfWeek.value
            (0 until 7).map { shift ->
                DayOfWeek.of(((first - 1 + shift) % 7) + 1)
                    .getDisplayName(TextStyle.NARROW, locale)
            }
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            for (label in weekdayLabels) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Spacer(Modifier.height(2.dp))

        val leadingBlanks = remember(visibleMonth, locale) {
            val firstDay = visibleMonth.atDay(1)
            (firstDay.dayOfWeek.value - weekFields.firstDayOfWeek.value + 7) % 7
        }
        val rowCount = (leadingBlanks + visibleMonth.lengthOfMonth() + 6) / 7
        for (row in 0 until rowCount) {
            Row(modifier = Modifier.fillMaxWidth()) {
                for (column in 0 until 7) {
                    val dayIndex = row * 7 + column - leadingBlanks
                    if (dayIndex < 0 || dayIndex >= visibleMonth.lengthOfMonth()) {
                        Spacer(modifier = Modifier.weight(1f))
                    } else {
                        val date = visibleMonth.atDay(dayIndex + 1)
                        DayCell(
                            date = date,
                            isSelected = date == selectedDate,
                            isToday = date == today,
                            hasDose = date.toEpochDay() in dueDays,
                            onClick = { onDateSelect(date) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // 网格下方：主题色圆点 + 当天汇总，和设计稿一致
        CardDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp, start = 8.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = daySummary,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

/** 中文显示"2026年11月"，其余语言用 locale 的月份名。 */
private fun monthTitleFormatter(locale: Locale): DateTimeFormatter =
    DateTimeFormatter.ofPattern(
        if (locale.language == "zh") "y年M月" else "LLLL yyyy",
        locale
    )

/**
 * 单个日期格。语义不变：整格 48dp 可点，内部 40dp 圆形负责视觉。
 * 今天 = 实心 primary；选中 = primary 外圈（今天且选中时叠在实心上）；
 * 有用药的日期在数字下方显示 primary 小圆点，没有的留空位保证行高一致。
 */
@Composable
private fun DayCell(
    date: LocalDate,
    isSelected: Boolean,
    isToday: Boolean,
    hasDose: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    val textColor = when {
        isToday -> MaterialTheme.colorScheme.onPrimary
        isSelected -> primary
        else -> MaterialTheme.colorScheme.onSurface
    }
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 触摸区固定 48dp，内部圆形维持 40dp：老人容易点偏，可点范围不能被视觉尺寸带着变小
        Box(
            modifier = Modifier
                .size(48.dp)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(if (isToday) primary else Color.Transparent)
                    .then(
                        // 选中态：2dp 外圈；今天且选中时用 2dp 间隔的 ring，和设计稿一致
                        if (isSelected && !isToday) {
                            Modifier.border(2.dp, primary, CircleShape)
                        } else {
                            Modifier
                        }
                    )
                    .then(
                        if (isSelected && isToday) {
                            Modifier.drawBehind {
                                val stroke = 2.dp.toPx()
                                val inset = 2.dp.toPx()
                                drawCircle(
                                    color = primary,
                                    radius = size.minDimension / 2f - inset - stroke / 2f,
                                    center = Offset(size.width / 2f, size.height / 2f),
                                    style = Stroke(width = stroke)
                                )
                            }
                        } else {
                            Modifier
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = date.dayOfMonth.toString(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = textColor,
                    fontWeight = if (isToday || isSelected) FontWeight.SemiBold else null
                )
            }
        }
        // 没有用药的日期也保留占位圆点，保证行高一致
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(if (hasDose) primary else Color.Transparent)
        )
    }
}

/** 新增计划卡：选择药品后直接进入计划编辑，开始日期取日历选中日。 */
@Composable
private fun AddPlanCard(
    medicines: List<MedicineOptionUi>,
    startDateText: String,
    onAddPlan: (Long) -> Unit,
    onNavigateToMedicines: () -> Unit
) {
    var selectedMedicineId by rememberSaveable { mutableStateOf<Long?>(null) }
    val selected = medicines.firstOrNull { it.medicineId == selectedMedicineId }

    SectionCard(contentPadding = PaddingValues(16.dp)) {
        if (medicines.isEmpty()) {
            Text(
                text = stringResource(R.string.schedule_add_no_medicines),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = onNavigateToMedicines,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(text = stringResource(R.string.today_empty_action))
            }
        } else {
            Text(
                text = stringResource(R.string.schedule_add_medicine_label),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(8.dp))
            DropdownField(
                selectedText = selected?.name.orEmpty(),
                options = medicines.map { it.medicineId to it.name },
                onSelect = { selectedMedicineId = it }
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.schedule_add_start_on, startDateText),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = { selected?.let { onAddPlan(it.medicineId) } },
                enabled = selected != null,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.medicine_rule_add),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

/** 药品下拉框：白底、outline 描边、10dp 圆角，右侧下拉箭头。 */
@Composable
private fun DropdownField(
    selectedText: String,
    options: List<Pair<Long, String>>,
    onSelect: (Long) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val label = stringResource(R.string.schedule_add_medicine_label)

    Box(modifier = Modifier.fillMaxWidth()) {
        Surface(
            onClick = { expanded = true },
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .semantics { contentDescription = label }
        ) {
            Row(
                modifier = Modifier.padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = selectedText.ifEmpty { label },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (selectedText.isEmpty()) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = Icons.Filled.ArrowDropDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.fillMaxWidth(0.9f)
        ) {
            for ((id, name) in options) {
                DropdownMenuItem(
                    text = { Text(text = name, style = MaterialTheme.typography.bodyMedium) },
                    onClick = {
                        onSelect(id)
                        expanded = false
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
        }
    }
}

/**
 * 一个药品一张卡：药名加粗在左，"每天 N 次"灰色小字在右，下面一行一条计划。
 * 分组头和每行之间用细分割线隔开。
 */
@Composable
private fun ScheduleGroupCard(
    group: ScheduleGroupUi,
    onToggle: (Long, Boolean) -> Unit,
    onEdit: (Long, Long) -> Unit,
    onDelete: (ScheduleRowUi) -> Unit
) {
    SectionCard(contentPadding = PaddingValues(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 8.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = group.medicineName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = pluralStringResource(
                    R.plurals.schedule_times_per_day,
                    group.rows.size,
                    group.rows.size
                ),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        CardDivider()
        group.rows.forEachIndexed { index, row ->
            ScheduleRow(
                row = row,
                onToggle = onToggle,
                onEdit = onEdit,
                onDelete = onDelete
            )
            if (index < group.rows.lastIndex) {
                CardDivider()
            }
        }
    }
}

/** 计划行：左侧规则整句 + 剂量/递减说明，右侧 Switch + 编辑 + 删除（各 48dp）。 */
@Composable
private fun ScheduleRow(
    row: ScheduleRowUi,
    onToggle: (Long, Boolean) -> Unit,
    onEdit: (Long, Long) -> Unit,
    onDelete: (ScheduleRowUi) -> Unit
) {
    val editDescription = stringResource(R.string.medicine_rule_edit)
    val deleteDescription = stringResource(R.string.common_delete)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            // 停用的计划整体变淡，和设计稿的 opacity-60 一致
            .alpha(if (row.enabled) 1f else 0.6f),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = row.ruleText,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = if (row.enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
            row.taperText?.let { taper ->
                Text(
                    text = taper,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = row.enabled,
            onCheckedChange = { onToggle(row.scheduleId, it) }
        )
        IconButton(onClick = { onEdit(row.medicineId, row.scheduleId) }) {
            Icon(
                imageVector = Icons.Filled.Edit,
                contentDescription = editDescription,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        IconButton(onClick = { onDelete(row) }) {
            Icon(
                imageVector = Icons.Filled.Delete,
                contentDescription = deleteDescription,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** 预览：2026 年 12 月，今天 12 月 8 日（选中，3 次用药），三个药品分组。 */
@Preview(showBackground = true, locale = "zh-rCN", heightDp = 1400)
@Composable
private fun ScheduleListScreenPreview() {
    val month = YearMonth.of(2026, 12)
    val today = LocalDate.of(2026, 12, 8)
    val dueDays = (1..31).filter { it % 2 == 0 || it % 3 == 0 }
        .map { LocalDate.of(2026, 12, it).toEpochDay() }
        .toSet()

    val state = ScheduleListUiState(
        loading = false,
        medicines = listOf(
            MedicineOptionUi(1, "氨氯地平片"),
            MedicineOptionUi(2, "二甲双胍缓释片")
        ),
        selectedDate = today,
        selectedDateText = "2026年12月8日",
        dayDoseCount = 3,
        visibleMonth = month,
        dueDays = dueDays,
        groups = listOf(
            ScheduleGroupUi(
                medicineId = 2,
                medicineName = "二甲双胍缓释片",
                doseUnit = "片",
                rows = listOf(
                    ScheduleRowUi(21, 2, "每天 · 早饭后 30 分钟 · 08:30", null, enabled = true),
                    ScheduleRowUi(22, 2, "每天 · 晚饭后 30 分钟 · 18:30", null, enabled = true)
                )
            ),
            ScheduleGroupUi(
                medicineId = 3,
                medicineName = "阿托伐他汀钙片",
                doseUnit = "片",
                rows = listOf(
                    ScheduleRowUi(31, 3, "睡前 30 分钟 · 21:30", null, enabled = false)
                )
            ),
            ScheduleGroupUi(
                medicineId = 1,
                medicineName = "氨氯地平片",
                doseUnit = "片",
                rows = listOf(
                    ScheduleRowUi(11, 1, "隔天 · 早饭后 30 分钟 · 08:30", null, enabled = true)
                )
            )
        )
    )

    CompositionLocalProvider(LocalActiveProfileName provides "默认档案") {
        PillTimeTheme {
            ScheduleListScreen(
                state = state,
                onToggle = { _, _ -> },
                onEdit = { _, _ -> },
                onDelete = {},
                onDateSelect = {},
                onMonthChange = {},
                onAddPlan = { _, _ -> },
                onNavigateToMedicines = {},
                onNavigateToProfiles = {},
                onExportPlans = {}
            )
        }
    }
}
