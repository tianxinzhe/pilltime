package com.alex.pilltime.ui.medicine

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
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
import com.alex.pilltime.ui.theme.PillTimeTheme
import com.alex.pilltime.util.ImageStore

/** 药品列表入口。 */
@Composable
fun MedicineListRoute(
    onAdd: () -> Unit,
    onOpenMedicine: (Long) -> Unit,
    onOpenStock: (Long) -> Unit,
    onAddRule: (Long) -> Unit,
    onExportStock: () -> Unit,
    onNavigateToProfiles: () -> Unit,
    viewModel: MedicineListViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    MedicineListScreen(
        state = state,
        onAdd = onAdd,
        onOpenMedicine = onOpenMedicine,
        onOpenStock = onOpenStock,
        onAddRule = onAddRule,
        onDelete = viewModel::delete,
        onExportStock = onExportStock,
        onQueryChange = viewModel::setQuery,
        onSortChange = viewModel::setSort,
        onNavigateToProfiles = onNavigateToProfiles
    )
}

@Composable
fun MedicineListScreen(
    state: MedicineListUiState,
    onAdd: () -> Unit,
    onOpenMedicine: (Long) -> Unit,
    onOpenStock: (Long) -> Unit,
    onAddRule: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onExportStock: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSortChange: (MedicineListSort) -> Unit,
    onNavigateToProfiles: () -> Unit
) {
    var pendingDelete by remember { mutableStateOf<MedicineRowUi?>(null) }

    Scaffold(
        topBar = {
            MedicineTopAppBar(
                onAdd = onAdd,
                onNavigateToProfiles = onNavigateToProfiles
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 24.dp,
                bottom = 24.dp
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item(key = "page_header") {
                // 搜索时仍显示药品总数，避免出现「共 0 种药品」这种误导
                MedicineListHeader(count = state.totalCount)
            }

            item(key = "controls") {
                MedicineListControls(
                    query = state.query,
                    sort = state.sort,
                    onQueryChange = onQueryChange,
                    onSortChange = onSortChange,
                    onExportStock = onExportStock
                )
            }

            when {
                state.loading -> {
                    item(key = "loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                }

                state.totalCount == 0 -> {
                    item(key = "empty") {
                        EmptyMedicineList(onAdd = onAdd)
                    }
                }

                state.rows.isEmpty() -> {
                    item(key = "no_match") {
                        NoMatchCard(query = state.query.trim())
                    }
                }

                else -> {
                    items(state.rows, key = { it.id }) { row ->
                        MedicineRow(
                            row = row,
                            onClick = { onOpenMedicine(row.id) },
                            onLongClick = { pendingDelete = row },
                            onOpenStock = { onOpenStock(row.id) },
                            onAddRule = { onAddRule(row.id) }
                        )
                    }
                }
            }

        }
    }

    val rowToDelete = pendingDelete
    if (rowToDelete != null) {
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(text = stringResource(R.string.medicine_delete_title)) },
            text = {
                Text(text = stringResource(R.string.medicine_delete_message, rowToDelete.name))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDelete(rowToDelete.id)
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MedicineTopAppBar(
    onAdd: () -> Unit,
    onNavigateToProfiles: () -> Unit
) {
    TopAppBar(
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(R.drawable.ic_tab_medicine),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        actions = {
            // 当前用药人保留在顶栏，点进去可切换档案。
            ActiveProfileChip(
                onClick = onNavigateToProfiles,
                modifier = Modifier.padding(end = 4.dp)
            )
            AddMedicineButton(onClick = onAdd)
        }
    )
}

/** Stitch 设计中的实心绿色圆形“添加”按钮，触控区域为 48dp。 */
@Composable
private fun AddMedicineButton(onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.size(48.dp),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        shadowElevation = 1.dp
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Filled.Add,
                contentDescription = stringResource(R.string.medicine_list_add),
                modifier = Modifier.size(28.dp)
            )
        }
    }
}

@Composable
private fun MedicineListHeader(count: Int) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.medicine_list_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.medicine_list_count, count),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** 搜索、排序与导出：直接作用于下方列表，默认按名称（与原有顺序一致）。 */
@Composable
private fun MedicineListControls(
    query: String,
    sort: MedicineListSort,
    onQueryChange: (String) -> Unit,
    onSortChange: (MedicineListSort) -> Unit,
    onExportStock: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text(text = stringResource(R.string.medicine_list_search_hint)) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(
                            imageVector = Icons.Filled.Clear,
                            contentDescription = stringResource(R.string.medicine_list_search_clear),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SortDropdown(
                sort = sort,
                onSortChange = onSortChange,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                onClick = onExportStock,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(
                    text = stringResource(R.string.medicine_list_export_stock),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** 搜索无结果：明确告知名词，而不是当成「一盒药也没有」。 */
@Composable
private fun NoMatchCard(query: String) {
    SectionCard(contentPadding = PaddingValues(vertical = 24.dp)) {
        Text(
            text = stringResource(R.string.medicine_list_no_match, query),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun EmptyMedicineList(onAdd: () -> Unit) {
    SectionCard(contentPadding = PaddingValues(vertical = 32.dp)) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_tab_medicine),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(32.dp)
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.medicine_list_empty_title),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = onAdd,
                modifier = Modifier.heightIn(min = 56.dp)
            ) {
                Text(text = stringResource(R.string.medicine_list_add))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MedicineRow(
    row: MedicineRowUi,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onOpenStock: () -> Unit,
    onAddRule: () -> Unit
) {
    val status = stockStatus(row)
    SectionCard(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                shape = RoundedCornerShape(16.dp)
            ),
        contentPadding = PaddingValues(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.Top
            ) {
                MedicineThumb(row = row)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        text = row.name,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = row.paramsText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.width(12.dp))
            StockButton(onClick = onOpenStock)
        }

        row.stockText?.let {
            Spacer(Modifier.height(12.dp))
            StockChip(status = status, row = row)
        }

        Spacer(Modifier.height(12.dp))
        CardDivider()
        Spacer(Modifier.height(8.dp))
        MedicineRuleDetails(row = row, onAddRule = onAddRule)
    }
}

/** 有缩略图显示 48dp 圆角图，否则用首字圆形占位。 */
@Composable
private fun MedicineThumb(row: MedicineRowUi) {
    val bitmap = remember(row.thumbPath) { ImageStore.loadThumbnail(row.thumbPath) }
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = stringResource(R.string.cd_medicine_photo, row.name),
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
                text = row.name.take(1),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
}

@Composable
private fun StockButton(onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.primary
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_tab_medicine),
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = stringResource(R.string.medicine_list_stock_button),
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

private enum class StockStatus {
    NORMAL,
    LOW,
    EMPTY
}

/**
 * ViewModel 用同一句“库存不足”表示零库存；其余 lowStock 行是库存偏低。
 * 这里只根据已有 UiState 区分颜色，不改变库存或计划逻辑。
 */
@Composable
private fun stockStatus(row: MedicineRowUi): StockStatus {
    if (!row.lowStock) return StockStatus.NORMAL
    val emptyText = stringResource(R.string.medicine_stock_low)
    return if (row.stockText == emptyText) StockStatus.EMPTY else StockStatus.LOW
}

@Composable
private fun StockChip(status: StockStatus, row: MedicineRowUi) {
    val scheme = MaterialTheme.colorScheme
    val container: Color
    val content: Color
    when (status) {
        StockStatus.NORMAL -> {
            container = scheme.primary.copy(alpha = 0.14f)
            content = scheme.primary
        }

        StockStatus.LOW -> if (isSystemInDarkTheme()) {
            container = Color(0xFF4A2E00)
            content = Color(0xFFFFB77D)
        } else {
            container = Color(0xFFFFF1C2)
            content = Color(0xFF8A4B00)
        }

        StockStatus.EMPTY -> {
            container = scheme.errorContainer
            content = scheme.onErrorContainer
        }
    }

    val text = when (status) {
        StockStatus.NORMAL -> row.stockText.orEmpty()
        StockStatus.LOW -> stringResource(R.string.medicine_stock_low_warning)
        StockStatus.EMPTY -> stringResource(R.string.medicine_stock_empty)
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = container,
        contentColor = content
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = if (status == StockStatus.NORMAL) {
                    Icons.Filled.CheckCircle
                } else {
                    Icons.Filled.Warning
                },
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

/**
 * 用药计划：全部启用的计划逐条列出（图标只在首行，其余行缩进对齐），
 * 每条下面可跟一行递减说明；没有计划时给一句灰字提示，并可直接点击进入制定计划页。
 * 有计划时整块同样可点，直达按药编辑页修改计划，首行右侧给「修改计划」入口。
 */
@Composable
private fun MedicineRuleDetails(row: MedicineRowUi, onAddRule: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    if (row.rules.isEmpty()) {
        // 没有计划时整行可点：直接进制定计划页，不必先开药品编辑再绕过去
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onAddRule)
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_tab_medicine),
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.medicine_no_rule),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = stringResource(R.string.medicine_no_rule_action),
                style = MaterialTheme.typography.labelLarge,
                color = scheme.primary
            )
        }
        return
    }

    // 有计划时整块可点：直达按药编辑页改计划；首行右侧给「修改计划」入口
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onAddRule)
            .padding(vertical = 4.dp)
    ) {
        for ((index, rule) in row.rules.withIndex()) {
            if (index == 0) {
                Row(verticalAlignment = Alignment.Top) {
                    RuleRow(
                        showIcon = true,
                        text = rule.ruleText,
                        color = scheme.onSurface,
                        tint = scheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.medicine_rules_edit_action),
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.primary
                    )
                }
            } else {
                RuleRow(
                    showIcon = false,
                    text = rule.ruleText,
                    color = scheme.onSurface,
                    tint = scheme.primary,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
            rule.taperText?.let { taper ->
                Text(
                    text = taper,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 28.dp, top = 2.dp)
                )
            }
        }
    }
}

/** 单条规则：首行带药丸图标，后续行用等宽空白对齐到文字起点。 */
@Composable
private fun RuleRow(
    showIcon: Boolean,
    text: String,
    color: Color,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Row(modifier = modifier, verticalAlignment = Alignment.Top) {
        if (showIcon) {
            Icon(
                painter = painterResource(R.drawable.ic_tab_medicine),
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(8.dp))
        } else {
            Spacer(Modifier.width(28.dp))
        }
        Text(text = text, style = MaterialTheme.typography.bodyMedium, color = color)
    }
}

/** 排序下拉框：按钮显示当前排序，点开在两个选项之间切换。 */
@Composable
private fun SortDropdown(
    sort: MedicineListSort,
    onSortChange: (MedicineListSort) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        OutlinedButton(
            onClick = { expanded = true },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
        ) {
            Text(
                text = stringResource(
                    R.string.medicine_list_sort_label,
                    stringResource(sort.labelRes())
                ),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Icon(
                imageVector = Icons.Filled.ArrowDropDown,
                contentDescription = null
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for (option in MedicineListSort.entries) {
                DropdownMenuItem(
                    text = { Text(text = stringResource(option.labelRes())) },
                    onClick = {
                        onSortChange(option)
                        expanded = false
                    }
                )
            }
        }
    }
}

private fun MedicineListSort.labelRes(): Int = when (this) {
    MedicineListSort.NAME -> R.string.medicine_list_sort_name
    MedicineListSort.URGENCY -> R.string.medicine_list_sort_urgency
}

@Preview(showBackground = true, locale = "zh-rCN")
@Composable
private fun MedicineListScreenPreview() {
    val rows = listOf(
        MedicineRowUi(
            id = 1,
            name = "二甲双胍缓释片",
            thumbPath = null,
            paramsText = "片剂 · 0.5 g × 30 片 / 盒",
            rules = listOf(
                MedicineRuleUi("每天 · 早饭后 30 分钟 · 08:30", null),
                MedicineRuleUi("每天 · 晚饭后 30 分钟 · 18:30", null)
            ),
            stockText = "剩余 42 片 · 约剩 21 天",
            lowStock = false
        ),
        MedicineRowUi(
            id = 2,
            name = "氨氯地平片",
            thumbPath = null,
            paramsText = "片剂 · 5 mg × 14 片 / 盒",
            rules = listOf(MedicineRuleUi("每天 · 早饭后 30 分钟 · 08:30", null)),
            stockText = "剩余 5 片 · 约剩 2 天",
            lowStock = true
        ),
        MedicineRowUi(
            id = 3,
            name = "阿托伐他汀钙片",
            thumbPath = null,
            paramsText = "片剂 · 20 mg × 7 片 / 盒",
            rules = listOf(
                MedicineRuleUi(
                    "睡前 30 分钟 · 21:30",
                    "递减：当前 1 片 · 2 个阶段"
                )
            ),
            stockText = "库存不足，请及时补药",
            lowStock = true
        ),
        MedicineRowUi(
            id = 4,
            name = "复合维生素片",
            thumbPath = null,
            paramsText = "片剂 · 60 片 / 瓶",
            rules = emptyList(),
            stockText = null,
            lowStock = false
        )
    )

    CompositionLocalProvider(LocalActiveProfileName provides "默认档案") {
        PillTimeTheme {
            MedicineListScreen(
                state = MedicineListUiState(loading = false, rows = rows, totalCount = rows.size),
                onAdd = {},
                onOpenMedicine = {},
                onOpenStock = {},
                onAddRule = {},
                onDelete = {},
                onExportStock = {},
                onQueryChange = {},
                onSortChange = {},
                onNavigateToProfiles = {}
            )
        }
    }
}
