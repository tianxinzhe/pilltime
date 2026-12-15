package com.alex.pilltime.export

import com.alex.pilltime.data.entity.Medicine
import com.alex.pilltime.domain.specToText
import java.time.LocalDate
import kotlin.math.ceil

/**
 * 库存清单一行：药名、剂量（规格）、剩余量、每天消耗、可用天数、状态。
 * 各字段分开存，PDF 与应用内预览各自排版，避免中文/阿拉伯语下拼串难以换行。
 */
data class StockReportRow(
    val name: String,
    val doseText: String,
    val remainingText: String,
    val dailyText: String,
    val daysText: String,
    val statusText: String,
    /** 表格单元格用的纯值（不含标签），例如 "500 mg"、"97 片"、"3 片"。 */
    val doseValue: String,
    val dailyValue: String,
    val remainingValue: String,
    val isLow: Boolean
) {
    /** PDF 里一行写完的事实概要：剂量 · 每天消耗 · 剩余量 · 可用天数 · 状态。 */
    val summaryText: String
        get() = listOf(doseText, dailyText, remainingText, daysText, statusText)
            .joinToString(" · ")
}

/** 库存清单所需的全部数据，纯 JVM 可构造，便于单元测试。 */
data class StockReportData(
    val generatedAt: LocalDate,
    val rows: List<StockReportRow>,
    /** 用药人档案名；空串表示不画这一行。 */
    val profileName: String = ""
)

/** 组装结果：无药品的信号，或可直接生成 PDF 的数据。 */
sealed class StockReportAssembly {
    data object Empty : StockReportAssembly()
    data class Ready(val data: StockReportData) : StockReportAssembly()
}

/** 库存清单文案来源，Android 实现在 AndroidReportTextProvider 内。 */
interface StockReportTextProvider {
    fun stockDays(days: Int): String
    /** 有库存但按当前用量支撑不足 1 天。 */
    fun stockLessThanOneDay(): String
    fun stockLongTerm(): String
    fun stockStatusOk(): String
    fun stockStatusLow(): String
    fun stockStatusEmpty(): String

    /** 「剩余 24 片」 */
    fun stockRemaining(qty: String): String

    /** 「剂量 0.5 g」 */
    fun stockDose(spec: String): String

    /** 「每天 2 片」 */
    fun stockDaily(qty: String): String

    /** 规格缺失（旧数据）时的占位文案。 */
    fun stockNotSet(): String

    /** 复用剂量文案（formatDoseText），保证与药箱页面显示一致。 */
    fun stockQty(qtyX10: Int, doseUnit: String): String
}

/**
 * 组装库存清单：只陈述库存事实（剂量、剩余量、每天消耗、可用天数、状态），不给出补药建议。
 *
 * 天数与日均消耗都来自同一个 30 天窗口的估算，保证「剩余 ÷ 每天消耗 ≈ 可用天数」自洽：
 * 无消耗时为无穷大，故非有限值与超过 [LONG_TERM] 的值统一按「长期」表达。
 */
fun assembleStockReport(
    medicines: List<Medicine>,
    stockX10ByMedicine: Map<Long, Int>,
    daysByMedicine: Map<Long, Double>,
    dailyX10ByMedicine: Map<Long, Int>,
    lowStockDaysThreshold: Int,
    texts: StockReportTextProvider,
    today: LocalDate = LocalDate.now()
): StockReportAssembly {
    if (medicines.isEmpty()) return StockReportAssembly.Empty

    val rows = medicines
        .sortedBy { it.name }
        .map { medicine ->
            val stockX10 = stockX10ByMedicine[medicine.id] ?: 0
            // 负库存同样按 0 渲染，避免报告里出现「剩余 -1 片」
            val displayQtyX10 = stockX10.coerceAtLeast(0)
            val days = daysByMedicine[medicine.id]?.takeIf { it.isFinite() }
            val dailyX10 = dailyX10ByMedicine[medicine.id] ?: 0

            val isLow = stockX10 <= 0 || (days != null && days <= lowStockDaysThreshold)

            val statusText = when {
                stockX10 <= 0 -> texts.stockStatusEmpty()
                days != null && days <= lowStockDaysThreshold -> texts.stockStatusLow()
                else -> texts.stockStatusOk()
            }
            val daysText = when {
                days == null || days > LONG_TERM -> texts.stockLongTerm()
                // 每天多次服药时库存可能只够半天
                days < 1.0 -> texts.stockLessThanOneDay()
                else -> texts.stockDays(ceil(days).toInt())
            }
            val doseSpec = if (medicine.specValue > 0.0 && medicine.specUnit.isNotBlank()) {
                "${specToText(medicine.specValue)} ${medicine.specUnit}"
            } else {
                texts.stockNotSet()
            }

            StockReportRow(
                name = medicine.name,
                doseText = texts.stockDose(doseSpec),
                remainingText = texts.stockRemaining(
                    texts.stockQty(displayQtyX10, medicine.doseUnit)
                ),
                dailyText = texts.stockDaily(texts.stockQty(dailyX10, medicine.doseUnit)),
                daysText = daysText,
                statusText = statusText,
                doseValue = doseSpec,
                dailyValue = texts.stockQty(dailyX10, medicine.doseUnit),
                remainingValue = texts.stockQty(displayQtyX10, medicine.doseUnit),
                isLow = isLow
            )
        }

    return StockReportAssembly.Ready(
        StockReportData(generatedAt = today, rows = rows)
    )
}

/** 超过这个天数就不再给具体数字，统一说「长期」。 */
private const val LONG_TERM = 3650.0