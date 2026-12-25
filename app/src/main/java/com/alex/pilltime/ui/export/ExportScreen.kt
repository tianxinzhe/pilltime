package com.alex.pilltime.ui.export

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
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
                    PreviewCard(
                        preview = preview,
                        content = state.content,
                        onOpen = { openPdfOrToast(context, preview.file) }
                    )
                }
                item(key = "actions") {
                    // 分享面板本身可存文件/Drive/打印，故只留分享(主)+打开(次)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(
                            onClick = {
                                if (ExportConsent.isAcknowledged(context)) {
                                    sharePdf(context, preview.file)
                                } else {
                                    showPrivacyDialog = true
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Text(text = stringResource(R.string.export_share))
                        }
                        OutlinedButton(
                            onClick = { openPdfOrToast(context, preview.file) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Text(text = stringResource(R.string.export_action_open))
                        }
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
                        // 一次性确认：记住后后续分享不再弹
                        ExportConsent.acknowledge(context)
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

/** 预览：真实首页缩略图为主体 + 一行摘要 + 小字（用药人/范围），所见即所得。 */
@Composable
private fun PreviewCard(preview: ExportPreviewUi, content: ExportContent, onOpen: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        PdfPageThumbnail(file = preview.file, onClick = onOpen)

        val countLabel = stringResource(
            when (content) {
                ExportContent.STOCK -> R.string.export_preview_medicines
                ExportContent.PLANS -> R.string.export_preview_plans
                ExportContent.RECORDS -> R.string.export_preview_records
            }
        )
        Text(
            text = "$countLabel ${preview.recordCount} · " +
                stringResource(R.string.export_preview_pages) + " ${preview.pageCount}",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        val caption = buildList {
            if (preview.profileName.isNotBlank()) {
                add(stringResource(R.string.export_pdf_profile, preview.profileName))
            }
            add(preview.rangeText)
        }.joinToString(" · ")
        Text(
            text = caption,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** 用 PdfRenderer 把 PDF 首页渲染成位图展示；点击打开完整 PDF。渲染失败给兜底文案。 */
@Composable
private fun PdfPageThumbnail(file: File, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val bitmap by produceState<Bitmap?>(initialValue = null, file) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        if (renderer.pageCount == 0) return@use null
                        renderer.openPage(0).use { page ->
                            val width = 1080
                            val height =
                                (width.toFloat() * page.height / page.width).toInt().coerceAtLeast(1)
                            val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                            // PDF 页面可能透明，先铺白底，避免缩略图发黑
                            bmp.eraseColor(Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            bmp
                        }
                    }
                }
            }.getOrNull()
        }
    }

    val bmp = bitmap
    if (bmp != null) {
        Card(
            modifier = modifier
                .fillMaxWidth()
                .clickable(onClick = onClick),
            shape = RoundedCornerShape(12.dp)
        ) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = stringResource(R.string.export_action_open),
                contentScale = ContentScale.FillWidth,
                modifier = Modifier.fillMaxWidth()
            )
        }
    } else {
        // 渲染失败/无页：兜底为一行可点提示，仍可打开 PDF
        Card(
            modifier = modifier
                .fillMaxWidth()
                .clickable(onClick = onClick),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text(
                text = stringResource(R.string.export_action_open),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

private fun openPdfOrToast(context: Context, file: File) {
    if (!openPdf(context, file)) {
        Toast.makeText(
            context,
            context.getString(R.string.export_open_failed),
            Toast.LENGTH_SHORT
        ).show()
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
