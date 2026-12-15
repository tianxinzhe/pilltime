package com.alex.pilltime.ui.export

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.alex.pilltime.R
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 路由参数 → 导出内容；无法识别时回落服药记录，避免脏路由导致空白页。 */
private fun exportContentOf(value: String): ExportContent =
    ExportContent.entries.firstOrNull { it.name.equals(value, ignoreCase = true) }
        ?: ExportContent.RECORDS

@Composable
fun ExportRoute(
    content: String,
    onBack: () -> Unit,
    viewModel: ExportViewModel = viewModel()
) {
    val state by viewModel.uiState.collectAsState()
    // 内容由入口决定，进入即自动生成预览
    LaunchedEffect(content) { viewModel.loadAndGenerate(exportContentOf(content)) }
    ExportScreen(
        state = state,
        onBack = onBack,
        onRangeChange = viewModel::setRange,
        onGenerate = viewModel::generate
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportScreen(
    state: ExportUiState,
    onBack: () -> Unit,
    onRangeChange: (Int) -> Unit,
    onGenerate: () -> Unit
) {
    val context = LocalContext.current
    var showPrivacyDialog by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // 待保存的文件：CreateDocument 需要先拿到用户选的目标位置，再回写
    var pendingSave by remember { mutableStateOf<File?>(null) }

    val saveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        val file = pendingSave
        pendingSave = null
        if (uri == null || file == null) return@rememberLauncherForActivityResult
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        file.inputStream().use { input -> input.copyTo(out) }
                    } ?: error("no output stream")
                }.isSuccess
            }
            Toast.makeText(
                context,
                context.getString(
                    if (saved) R.string.export_save_success else R.string.export_save_failed
                ),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(
                            when (state.content) {
                                ExportContent.STOCK -> R.string.export_content_stock
                                ExportContent.PLANS -> R.string.export_pdf_title_plans
                                ExportContent.RECORDS -> R.string.export_title
                            }
                        )
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.common_back)
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 库存与计划清单都是当下快照，没有时间范围概念
            if (state.content == ExportContent.RECORDS) {
                item(key = "range_label") {
                    Text(
                        text = stringResource(R.string.export_range_label),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                item(key = "range") {
                    RangeChips(
                        selected = state.rangeDays,
                        enabled = !state.generating,
                        onSelect = onRangeChange
                    )
                }
            }
            // 正常情况下进入页面就会自动生成，按钮只在失败后作为「重试」出现
            if (state.preview == null && !state.generating && state.message != null) {
                item(key = "generate") {
                    Button(
                        onClick = onGenerate,
                        enabled = !state.generating,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Text(text = stringResource(R.string.export_generate))
                    }
                }
            }
            if (state.generating) {
                item(key = "progress") {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
            state.message?.let { message ->
                item(key = "message") {
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (state.messageIsError) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
            state.preview?.let { preview ->
                item(key = "preview") {
                    PreviewCard(preview = preview, content = state.content)
                }
                item(key = "actions") {
                    // 缓存里的报告会被下次导出清掉，想留着就保存到本地
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(
                            onClick = {
                                if (!openPdf(context, preview.file)) {
                                    Toast.makeText(
                                        context,
                                        context.getString(R.string.export_open_failed),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Text(text = stringResource(R.string.export_action_open))
                        }
                        OutlinedButton(
                            onClick = {
                                pendingSave = preview.file
                                saveLauncher.launch(preview.file.name)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Text(text = stringResource(R.string.export_action_save))
                        }
                    }
                }
                item(key = "share") {
                    OutlinedButton(
                        onClick = { showPrivacyDialog = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Text(text = stringResource(R.string.export_share))
                    }
                }
            }
        }
    }

    val preview = state.preview
    if (showPrivacyDialog && preview != null) {
        AlertDialog(
            onDismissRequest = { showPrivacyDialog = false },
            title = { Text(text = stringResource(R.string.export_share_dialog_title)) },
            text = { Text(text = stringResource(R.string.export_share_dialog_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPrivacyDialog = false
                        sharePdf(context, preview.file)
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(text = stringResource(R.string.export_share_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showPrivacyDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(text = stringResource(R.string.common_cancel))
                }
            }
        )
    }
}

@Composable
private fun RangeChips(selected: Int, enabled: Boolean, onSelect: (Int) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        for (days in listOf(7, 30, 90)) {
            FilterChip(
                selected = selected == days,
                enabled = enabled,
                onClick = { onSelect(days) },
                label = {
                    Text(
                        text = stringResource(rangeLabelRes(days)),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
            )
        }
    }
}

private fun rangeLabelRes(days: Int): Int = when (days) {
    7 -> R.string.export_range_7
    30 -> R.string.export_range_30
    else -> R.string.export_range_90
}

@Composable
private fun PreviewCard(preview: ExportPreviewUi, content: ExportContent) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = stringResource(R.string.export_preview_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            // 用药人：与 PDF 页眉一致，避免预览和实际文件对不上
            if (preview.profileName.isNotBlank()) {
                Text(
                    text = stringResource(R.string.export_pdf_profile, preview.profileName),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            // 库存清单与计划清单先逐条列出明细
            if (content == ExportContent.STOCK && preview.stockRows.isNotEmpty()) {
                StockPreviewList(rows = preview.stockRows)
                HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
            }
            if (content == ExportContent.PLANS && preview.planGroups.isNotEmpty()) {
                PlanPreviewList(groups = preview.planGroups)
                // 与 PDF 保持一致：确实有停用计划时才提一句
                if (preview.planHiddenCount > 0) {
                    Text(
                        text = stringResource(R.string.export_pdf_plans_hidden_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
            }
            Spacer(modifier = Modifier.height(4.dp))
            PreviewRow(
                label = stringResource(R.string.export_preview_range),
                value = preview.rangeText
            )
            PreviewRow(
                label = stringResource(R.string.export_preview_pages),
                value = preview.pageCount.toString()
            )
            PreviewRow(
                label = stringResource(
                    when (content) {
                        ExportContent.STOCK -> R.string.export_preview_medicines
                        ExportContent.PLANS -> R.string.export_preview_plans
                        ExportContent.RECORDS -> R.string.export_preview_records
                    }
                ),
                value = preview.recordCount.toString()
            )
            PreviewRow(
                label = stringResource(R.string.export_preview_size),
                value = preview.sizeText
            )
            HorizontalDivider(modifier = Modifier.padding(top = 4.dp))
        }
    }
}

/** 计划清单预览：一味药一组，组头显示药名与剂量，组内逐条列出规则。 */
@Composable
private fun PlanPreviewList(groups: List<PreviewPlanGroupUi>) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        groups.forEachIndexed { groupIndex, group ->
            if (groupIndex > 0) HorizontalDivider()
            Text(
                text = group.name,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            if (group.doseText.isNotEmpty()) {
                Text(
                    text = group.doseText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            group.plans.forEach { plan ->
                Text(
                    text = plan.ruleText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                plan.taperText?.let { taper ->
                    Text(
                        text = taper,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
            }
        }
    }
}

/** 库存清单预览：每条一行高亮药名 + 状态，下面两行列出剂量、每天消耗、剩余量与可用天数。 */
@Composable
private fun StockPreviewList(rows: List<PreviewStockRowUi>) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        rows.forEachIndexed { index, row ->
            if (index > 0) HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = row.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                StockStatusChip(text = row.statusText, low = row.isLow)
            }
            Text(
                text = row.doseText + " · " + row.dailyText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = row.remainingText + " · " + row.daysText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** 库存状态小标签：偏低/不足用琥珀色，充足用主题绿色。 */
@Composable
private fun StockStatusChip(text: String, low: Boolean) {
    val dark = isSystemInDarkTheme()
    val container = when {
        !low -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
        dark -> Color(0xFF4A2E00)
        else -> Color(0xFFFFF1C2)
    }
    val content = when {
        !low -> MaterialTheme.colorScheme.primary
        dark -> Color(0xFFFFB77D)
        else -> Color(0xFF8A4B00)
    }
    Surface(shape = RoundedCornerShape(8.dp), color = container, contentColor = content) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun PreviewRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(text = value, style = MaterialTheme.typography.bodyMedium)
    }
}

/** 用系统 PDF 查看器打开缓存里的报告；没有可用应用时返回 false，由调用方提示。 */
private fun openPdf(context: Context, file: File): Boolean = runCatching {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val view = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "application/pdf")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(view)
}.isSuccess

/** 通过 FileProvider 输出 content:// URI，交给系统分享面板。 */
private fun sharePdf(context: Context, file: File) {
    runCatching {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(send, context.getString(R.string.export_share_chooser))
        )
    }
}