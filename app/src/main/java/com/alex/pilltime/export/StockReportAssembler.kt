package com.alex.pilltime.export

import com.alex.pilltime.data.entity.Medicine
import java.time.LocalDate
import kotlin.math.ceil

/** 库存清单一行：药名 + 已本地化的概要。 */
data class StockReportRow(
    val name: String,
    val summaryText: String,
    val isLow: Boolean
)

/** 库存清单所需的全部数据，纯 JVM 可构造，便于单元测试。 */
data class StockReportData(
    val generatedAt: LocalDate,
    val rows: List<StockReportRow>
)

/** 组装结果：无药品的信号，或可直接生成 PDF 的数据。 */
sealed class StockReportAssembly {
    data object Empty : StockReportAssembly()
    data class Ready(val data: StockReportData) : StockReportAssembly()
}

/** 库存清单文案来源，Android 实现在 AndroidReportTextProvider 内。 */
interface StockReportTextProvider {
    fun stockLine(remaining: String, days: String, status: String): String
    fun stockDays(days: Int): String
    fun stockLongTerm(): String
    fun stockStatusOk(): String
    fun stockStatusLow(): String
    fun stockStatusEmpty(): String
    fun stockRemaining(qty: String): String

    /** 复用剂量文案（formatDoseText），保证与药箱页面显示一致。 */
    fun stockQty(qtyX10: Int, doseUnit: String): String
}

/**
 * 组装库存清单：只陈述库存事实（剩余量、可支撑天数、状态），不给出补药建议。
 *
 * 天数来自 StockRepository.remainingDays 的估算：无消耗时为无穷大，故非有限值与
 * 超过 [LONG_TERM] 的值统一按「长期」表达，避免在报告里出现离谱的数字。
 */
fun assembleStockReport(
    medicines: List<Medicine>,
    stockX10ByMedicine: Map<Long, Int>,
    daysByMedicine: Map<Long, Double>,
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

            val isLow = stockX10 <= 0 || (days != null && days <= lowStockDaysThreshold)

            val statusText = when {
                stockX10 <= 0 -> texts.stockStatusEmpty()
                days != null && days <= lowStockDaysThreshold -> texts.stockStatusLow()
                else -> texts.stockStatusOk()
            }
            val daysText = if (days == null || days > LONG_TERM) {
                texts.stockLongTerm()
            } else {
                texts.stockDays(ceil(days).toInt())
            }
            val remainingText =
                texts.stockRemaining(texts.stockQty(displayQtyX10, medicine.doseUnit))

            StockReportRow(
                name = medicine.name,
                summaryText = texts.stockLine(remainingText, daysText, statusText),
                isLow = isLow
            )
        }

    return StockReportAssembly.Ready(
        StockReportData(generatedAt = today, rows = rows)
    )
}

/** 超过这个天数就不再给具体数字，统一说「长期」。 */
private const val LONG_TERM = 3650.0