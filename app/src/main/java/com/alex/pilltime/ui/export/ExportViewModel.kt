package com.alex.pilltime.ui.export

import android.text.format.Formatter
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alex.pilltime.R
import com.alex.pilltime.ServiceLocator
import com.alex.pilltime.export.PdfReport
import com.alex.pilltime.export.PlanReportAssembly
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

/** 导出内容类型：服药记录（按范围）、库存清单与用药计划清单（均为当下快照）。 */
enum class ExportContent { RECORDS, STOCK, PLANS }

/** 预览卡片所需的展示信息。 */
data class ExportPreviewUi(
    val file: File,
    val pageCount: Int,
    val sizeText: String,
    val rangeText: String,
    val recordCount: Int,
    /** 用药人档案名，与 PDF 页眉一致；空串表示不显示。 */
    val profileName: String = "",
    /** 库存清单时逐条展示的药品行，其余类型为空。 */
    val stockRows: List<PreviewStockRowUi> = emptyList(),
    /** 用药计划清单时逐味药展示的计划分组，其余类型为空。 */
    val planGroups: List<PreviewPlanGroupUi> = emptyList(),
    /** 被排除的停用计划数；大于 0 时预览里也补一句说明，与 PDF 一致。 */
    val planHiddenCount: Int = 0,
)

/** 预览里的库存一行：药名、剂量、每天消耗、剩余量与可用天数。 */
data class PreviewStockRowUi(
    val name: String,
    val doseText: String,
    val dailyText: String,
    val remainingText: String,
    val daysText: String,
    val statusText: String,
    val isLow: Boolean
)

/** 预览里的一味药：药名、规格剂量，以及该药的全部启用计划。 */
data class PreviewPlanGroupUi(
    val name: String,
    /** 如「剂量 500 mg」；药品未填规格时为空串。 */
    val doseText: String,
    val plans: List<PreviewPlanLineUi>
)

/** 预览里的一条计划：规则整句与可选的递减说明。 */
data class PreviewPlanLineUi(
    val ruleText: String,
    val taperText: String?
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
    /**
     * 入口进入即生成：页面不再需要用户再按一次「生成预览」。
     * 已有可用预览时（例如返回后再进入、旋转重建）不重复生成。
     */
    fun loadAndGenerate(content: ExportContent) {
        val current = _uiState.value
        if (current.generating) return
        if (current.content != content) {
            _uiState.update {
                it.copy(
                    content = content,
                    preview = null,
                    message = null,
                    messageIsError = false
                )
            }
        } else if (current.preview != null) {
            return
        }
        generate()
    }

    /** 切换范围后立即重新生成，不要求用户再点一次按钮。 */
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
        generate()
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
                    ExportContent.PLANS -> generatePlans()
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
                            count = result.data.counts.total,
                            profileName = result.data.profileName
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
                            count = result.data.rows.size,
                            profileName = result.data.profileName
                        ).copy(
                            stockRows = result.data.rows.map { row ->
                                PreviewStockRowUi(
                                    name = row.name,
                                    doseText = row.doseText,
                                    dailyText = row.dailyText,
                                    remainingText = row.remainingText,
                                    daysText = row.daysText,
                                    statusText = row.statusText,
                                    isLow = row.isLow
                                )
                            }
                        )
                    )
                }
            }
        }
    }

    private suspend fun generatePlans() {
        when (val result = repository.assemblePlans()) {
            PlanReportAssembly.Empty -> _uiState.update {
                it.copy(
                    generating = false,
                    message = context.getString(R.string.export_plans_empty_message),
                    messageIsError = false
                )
            }

            is PlanReportAssembly.Ready -> {
                val pdf = repository.exportPlans(result.data)
                _uiState.update {
                    it.copy(
                        generating = false,
                        preview = pdfPreview(
                            // 快照没有范围概念，只显示生成日期
                            pdf = pdf,
                            rangeText = result.data.generatedAt.toString(),
                            count = result.data.planCount,
                            profileName = result.data.profileName
                        ).copy(
                            planGroups = result.data.groups.map { group ->
                                PreviewPlanGroupUi(
                                    name = group.name,
                                    doseText = group.doseText,
                                    plans = group.plans.map { plan ->
                                        PreviewPlanLineUi(
                                            ruleText = plan.ruleText,
                                            taperText = plan.taperText
                                        )
                                    }
                                )
                            },
                            planHiddenCount = result.data.disabledPlanCount
                        )
                    )
                }
            }
        }
    }

    private fun pdfPreview(
        pdf: PdfReport,
        rangeText: String,
        count: Int,
        profileName: String = ""
    ): ExportPreviewUi = ExportPreviewUi(
        file = pdf.file,
        pageCount = pdf.pageCount,
        sizeText = Formatter.formatFileSize(context, pdf.file.length()),
        rangeText = rangeText,
        recordCount = count,
        profileName = profileName
    )
}