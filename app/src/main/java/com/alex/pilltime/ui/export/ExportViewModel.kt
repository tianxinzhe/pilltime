package com.alex.pilltime.ui.export

import android.text.format.Formatter
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alex.pilltime.R
import com.alex.pilltime.ServiceLocator
import com.alex.pilltime.export.PdfReport
import com.alex.pilltime.export.ReportAssembly
import com.alex.pilltime.export.ReportRepository
import com.alex.pilltime.export.StockReportAssembly
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 导出内容类型：服药记录（按范围）或库存清单（当下快照）。 */
enum class ExportContent { RECORDS, STOCK }

/** 预览卡片所需的展示信息。 */
data class ExportPreviewUi(
    val file: File,
    val pageCount: Int,
    val sizeText: String,
    val rangeText: String,
    val recordCount: Int
)

data class ExportUiState(
    val content: ExportContent = ExportContent.RECORDS,
    val rangeDays: Int = DEFAULT_RANGE_DAYS,
    val generating: Boolean = false,
    val preview: ExportPreviewUi? = null,
    val message: String? = null,
    val messageIsError: Boolean = false
)

private const val DEFAULT_RANGE_DAYS = 30
private val RANGE_OPTIONS = setOf(7, 30, 90)

/**
 * 导出页状态：内容与范围选择 → 生成预览（缓存文件 + 页数 + 大小）→ 分享。
 * 组装与 PDF 写入都在 IO 线程，异常统一转为可见提示，不崩溃。
 */
class ExportViewModel : ViewModel() {

    private val context = ServiceLocator.appContext
    private val repository = ReportRepository(context)

    private val _uiState = MutableStateFlow(ExportUiState())
    val uiState: StateFlow<ExportUiState> = _uiState.asStateFlow()

    /**
     * 由入口（历史页 / 设置页 / 药品页）决定本次导出的内容。
     * 页面内不再切换内容，因此这里仅在入口带来不同内容时重置预览与提示。
     */
    fun load(content: ExportContent) {
        val current = _uiState.value
        if (current.generating || current.content == content) return
        _uiState.update {
            it.copy(
                content = content,
                preview = null,
                message = null,
                messageIsError = false
            )
        }
    }

    fun setRange(days: Int) {
        if (days !in RANGE_OPTIONS) return
        val current = _uiState.value
        if (current.generating || current.rangeDays == days) return
        _uiState.update {
            it.copy(
                rangeDays = days,
                preview = null,
                message = null,
                messageIsError = false
            )
        }
    }

    fun generate() {
        val current = _uiState.value
        if (current.generating) return
        _uiState.update {
            it.copy(
                generating = true,
                preview = null,
                message = null,
                messageIsError = false
            )
        }
        viewModelScope.launch {
            try {
                when (current.content) {
                    ExportContent.RECORDS -> generateRecords(current.rangeDays)
                    ExportContent.STOCK -> generateStock()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        generating = false,
                        message = context.getString(R.string.export_error_generate),
                        messageIsError = true
                    )
                }
            }
        }
    }

    private suspend fun generateRecords(rangeDays: Int) {
        when (val result = repository.assemble(rangeDays)) {
            ReportAssembly.Empty -> _uiState.update {
                it.copy(
                    generating = false,
                    message = context.getString(R.string.export_empty_message),
                    messageIsError = false
                )
            }

            is ReportAssembly.Ready -> {
                val pdf = repository.export(result.data)
                _uiState.update {
                    it.copy(
                        generating = false,
                        preview = pdfPreview(
                            pdf = pdf,
                            rangeText = "${result.data.rangeFrom} ~ ${result.data.rangeTo}",
                            count = result.data.counts.total
                        )
                    )
                }
            }
        }
    }

    private suspend fun generateStock() {
        when (val result = repository.assembleStock()) {
            StockReportAssembly.Empty -> _uiState.update {
                it.copy(
                    generating = false,
                    message = context.getString(R.string.export_stock_empty_message),
                    messageIsError = false
                )
            }

            is StockReportAssembly.Ready -> {
                val pdf = repository.exportStock(result.data)
                _uiState.update {
                    it.copy(
                        generating = false,
                        preview = pdfPreview(
                            // 快照没有范围概念，只显示生成日期
                            pdf = pdf,
                            rangeText = result.data.generatedAt.toString(),
                            count = result.data.rows.size
                        )
                    )
                }
            }
        }
    }

    private fun pdfPreview(
        pdf: PdfReport,
        rangeText: String,
        count: Int
    ): ExportPreviewUi = ExportPreviewUi(
        file = pdf.file,
        pageCount = pdf.pageCount,
        sizeText = Formatter.formatFileSize(context, pdf.file.length()),
        rangeText = rangeText,
        recordCount = count
    )
}