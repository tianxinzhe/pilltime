package com.alex.pilltime.export

import com.alex.pilltime.data.entity.Medicine
import com.alex.pilltime.domain.model.MedicineForm
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 库存清单组装口径（纯 JVM，不依赖 android.*）。 */
class StockReportAssemblerTest {

    private val today: LocalDate = LocalDate.of(2026, 12, 7)
    private val threshold = 7

    private fun medicine(id: Long, name: String) = Medicine(
        id = id,
        name = name,
        form = MedicineForm.TABLET,
        specValue = 100.0,
        specUnit = "mg",
        doseUnit = "片",
        splittable = false,
        packSize = 30
    )

    private val aspirin = medicine(1, "阿司匹林")
    private val brufen = medicine(2, "布洛芬")
    private val metformin = medicine(3, "二甲双胍")

    /** 测试用文案：只陈述剩余量、天数与状态，不含建议。 */
    private val texts = object : StockReportTextProvider {
        override fun stockLine(remaining: String, days: String, status: String): String =
            "$remaining · $days · $status"

        override fun stockDays(days: Int): String = "约 $days 天"

        override fun stockLongTerm(): String = "长期"

        override fun stockStatusOk(): String = "充足"

        override fun stockStatusLow(): String = "偏低"

        override fun stockStatusEmpty(): String = "不足"

        override fun stockRemaining(qty: String): String = "剩余 $qty"

        override fun stockQty(qtyX10: Int, doseUnit: String): String =
            "${qtyText(qtyX10)} $doseUnit"
    }

    private fun qtyText(qtyX10: Int): String = when {
        qtyX10 % 10 == 0 -> (qtyX10 / 10).toString()
        else -> "${qtyX10 / 10}.${qtyX10 % 10}"
    }

    private fun assemble(
        medicines: List<Medicine>,
        stock: Map<Long, Int>,
        days: Map<Long, Double>,
        lowStockDaysThreshold: Int = threshold
    ): StockReportAssembly = assembleStockReport(
        medicines = medicines,
        stockX10ByMedicine = stock,
        daysByMedicine = days,
        lowStockDaysThreshold = lowStockDaysThreshold,
        texts = texts,
        today = today
    )

    @Test
    fun `无药品时返回空信号`() {
        val result = assemble(medicines = emptyList(), stock = emptyMap(), days = emptyMap())

        assertTrue(result is StockReportAssembly.Empty)
    }

    @Test
    fun `有库存且天数充足时状态为充足`() {
        val result = assemble(
            medicines = listOf(aspirin),
            stock = mapOf(aspirin.id to 240),
            days = mapOf(aspirin.id to 18.0)
        )

        val row = (result as StockReportAssembly.Ready).data.rows.single()

        assertEquals("阿司匹林", row.name)
        assertEquals("剩余 24 片 · 约 18 天 · 充足", row.summaryText)
        assertFalse(row.isLow)
        assertEquals(today, result.data.generatedAt)
    }

    @Test
    fun `库存为零时状态为不足`() {
        val result = assemble(
            medicines = listOf(aspirin),
            stock = mapOf(aspirin.id to 0),
            days = mapOf(aspirin.id to 0.0)
        )

        val row = (result as StockReportAssembly.Ready).data.rows.single()

        assertEquals("剩余 0 片 · 约 0 天 · 不足", row.summaryText)
        assertTrue(row.isLow)
    }

    @Test
    fun `负库存按零渲染且状态为不足`() {
        val result = assemble(
            medicines = listOf(aspirin),
            stock = mapOf(aspirin.id to -10),
            days = mapOf(aspirin.id to 0.0)
        )

        val row = (result as StockReportAssembly.Ready).data.rows.single()

        assertEquals("剩余 0 片 · 约 0 天 · 不足", row.summaryText)
        assertTrue(row.isLow)
    }

    @Test
    fun `天数不超过阈值时状态为偏低`() {
        val result = assemble(
            medicines = listOf(aspirin),
            stock = mapOf(aspirin.id to 40),
            days = mapOf(aspirin.id to 5.0)
        )

        val row = (result as StockReportAssembly.Ready).data.rows.single()

        assertEquals("剩余 4 片 · 约 5 天 · 偏低", row.summaryText)
        assertTrue(row.isLow)
    }

    @Test
    fun `天数向上取整`() {
        val result = assemble(
            medicines = listOf(aspirin),
            stock = mapOf(aspirin.id to 40),
            days = mapOf(aspirin.id to 4.2)
        )

        val row = (result as StockReportAssembly.Ready).data.rows.single()

        assertTrue(row.summaryText, row.summaryText.contains("约 5 天"))
    }

    @Test
    fun `无计划或天数极大时按长期表达`() {
        val result = assemble(
            medicines = listOf(aspirin, brufen, metformin),
            stock = mapOf(aspirin.id to 240, brufen.id to 240, metformin.id to 240),
            days = mapOf(
                aspirin.id to Double.POSITIVE_INFINITY,
                brufen.id to 9000.0
            )
        )

        val rows = (result as StockReportAssembly.Ready).data.rows
        val byName = rows.associateBy { it.name }

        // 无限大：无消耗，按长期
        assertEquals("剩余 24 片 · 长期 · 充足", byName.getValue("阿司匹林").summaryText)
        // 9000 天：超过直观上限，同样按长期
        assertEquals("剩余 24 片 · 长期 · 充足", byName.getValue("布洛芬").summaryText)
        // 完全没有天数数据：按长期
        assertEquals("剩余 24 片 · 长期 · 充足", byName.getValue("二甲双胍").summaryText)
    }

    @Test
    fun `行按药名升序排列`() {
        val c = medicine(11, "C")
        val a = medicine(12, "A")
        val b = medicine(13, "B")

        val result = assemble(
            medicines = listOf(c, a, b),
            stock = mapOf(c.id to 10, a.id to 10, b.id to 10),
            days = mapOf(c.id to 1.0, a.id to 1.0, b.id to 1.0)
        )

        val names = (result as StockReportAssembly.Ready).data.rows.map { it.name }

        assertEquals(listOf("A", "B", "C"), names)
    }
}