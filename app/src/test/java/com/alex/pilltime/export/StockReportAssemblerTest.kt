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

    /** 测试用文案：只陈述剂量、每天消耗、剩余量、天数与状态，不含建议。 */
    private val texts = object : StockReportTextProvider {
        override fun stockDays(days: Int): String = "约 $days 天"

        override fun stockLessThanOneDay(): String = "不足 1 天"

        override fun stockLongTerm(): String = "长期"

        override fun stockStatusOk(): String = "充足"

        override fun stockStatusLow(): String = "偏低"

        override fun stockStatusEmpty(): String = "不足"

        override fun stockRemaining(qty: String): String = "剩余 $qty"

        override fun stockDose(spec: String): String = "剂量 $spec"

        override fun stockDaily(qty: String): String = "每天 $qty"

        override fun stockNotSet(): String = "未设置"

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
        daily: Map<Long, Int> = emptyMap(),
        lowStockDaysThreshold: Int = threshold
    ): StockReportAssembly = assembleStockReport(
        medicines = medicines,
        stockX10ByMedicine = stock,
        daysByMedicine = days,
        dailyX10ByMedicine = daily,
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
            days = mapOf(aspirin.id to 18.0),
            daily = mapOf(aspirin.id to 20)
        )

        val row = (result as StockReportAssembly.Ready).data.rows.single()

        // 药名与剂量分开：列表里各占一列，同名不同规格也能区分
        assertEquals("阿司匹林", row.name)
        assertEquals("剂量 100 mg", row.doseText)
        assertEquals("每天 2 片", row.dailyText)
        assertEquals("剩余 24 片", row.remainingText)
        assertEquals("约 18 天", row.daysText)
        assertEquals("充足", row.statusText)
        assertEquals(
            "剂量 100 mg · 每天 2 片 · 剩余 24 片 · 约 18 天 · 充足",
            row.summaryText
        )
        assertFalse(row.isLow)
        assertEquals(today, result.data.generatedAt)
    }

    @Test
    fun `每天多次服药时按日均消耗展示`() {
        val result = assemble(
            medicines = listOf(aspirin),
            stock = mapOf(aspirin.id to 100),
            days = mapOf(aspirin.id to 2.5),
            daily = mapOf(aspirin.id to 40)
        )

        val row = (result as StockReportAssembly.Ready).data.rows.single()

        assertEquals("每天 4 片", row.dailyText)
        assertEquals("剩余 10 片", row.remainingText)
    }

    @Test
    fun `库存不足一天时单独表达`() {
        val result = assemble(
            medicines = listOf(aspirin),
            stock = mapOf(aspirin.id to 10),
            days = mapOf(aspirin.id to 0.5),
            daily = mapOf(aspirin.id to 20)
        )

        val row = (result as StockReportAssembly.Ready).data.rows.single()

        assertEquals("不足 1 天", row.daysText)
        assertEquals("每天 2 片", row.dailyText)
        assertTrue(row.isLow)
    }

    @Test
    fun `库存为零时状态为不足`() {
        val result = assemble(
            medicines = listOf(aspirin),
            stock = mapOf(aspirin.id to 0),
            days = mapOf(aspirin.id to 0.0)
        )

        val row = (result as StockReportAssembly.Ready).data.rows.single()

        assertEquals("剩余 0 片", row.remainingText)
        assertEquals("不足", row.statusText)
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

        assertEquals("剩余 0 片", row.remainingText)
        assertEquals("不足", row.statusText)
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

        assertEquals("约 5 天", row.daysText)
        assertEquals("偏低", row.statusText)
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

        assertEquals("约 5 天", row.daysText)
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

        // 无限大：无消耗；9000 天：超过直观上限；没有天数数据：都按长期
        assertTrue(rows.all { it.daysText == "长期" })
        assertTrue(rows.all { it.statusText == "充足" })
    }

    @Test
    fun `没有计划时每天消耗为零`() {
        val result = assemble(
            medicines = listOf(aspirin),
            stock = mapOf(aspirin.id to 240),
            days = mapOf(aspirin.id to Double.POSITIVE_INFINITY)
        )

        val row = (result as StockReportAssembly.Ready).data.rows.single()

        assertEquals("每天 0 片", row.dailyText)
    }

    @Test
    fun `规格缺失时剂量显示占位文案`() {
        val noSpec = aspirin.copy(specValue = 0.0, specUnit = "")
        val result = assemble(
            medicines = listOf(noSpec),
            stock = mapOf(noSpec.id to 240),
            days = mapOf(noSpec.id to 18.0)
        )

        val row = (result as StockReportAssembly.Ready).data.rows.single()

        assertEquals("剂量 未设置", row.doseText)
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