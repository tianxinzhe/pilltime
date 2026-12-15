package com.alex.pilltime.domain

import com.alex.pilltime.data.entity.Schedule
import com.alex.pilltime.domain.model.AnchorType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

/** 库存与消耗估算。对应测试用例 TC-STOCK-05、07、09、10。 */
class StockCalcTest {

    private val today = LocalDate.of(2026, 11, 12)

    private fun schedule(
        doseQtyX10: Int,
        everyNDays: Int = 1,
        start: LocalDate = today,
        id: Long = 0
    ) = Schedule(
        id = id,
        medicineId = 1,
        anchorType = AnchorType.CLOCK,
        clockHour = 8,
        clockMinute = 0,
        doseQtyX10 = doseQtyX10,
        startDate = start,
        everyNDays = everyNDays
    )

    @Test
    fun `TC-STOCK-05 半片扣5单位并显示0点5片`() {
        val half = schedule(doseQtyX10 = 5)
        assertEquals(5, futureConsumptionX10(listOf(half), today, days = 1))
        assertEquals(150, futureConsumptionX10(listOf(half), today, days = 30))
        assertEquals(20.0, daysLeft(100, listOf(half), today), 1e-9)
        assertEquals("0.5", formatDoseQty(5, Locale.US))
    }

    @Test
    fun `TC-STOCK-07 隔天药15片约可用30天`() {
        val everyOtherDay = schedule(doseQtyX10 = 10, everyNDays = 2)
        assertEquals(150, futureConsumptionX10(listOf(everyOtherDay), today, days = 30))
        assertEquals(30.0, daysLeft(150, listOf(everyOtherDay), today), 1e-9)
    }

    @Test
    fun `TC-STOCK-09 库存与剩余天数求和口径一致`() {
        val daily = schedule(doseQtyX10 = 10)
        val total = futureConsumptionX10(listOf(daily), today, days = 30)
        assertEquals(300, total)

        listOf(0, 100, 200, 300, 450).forEach { stock ->
            val expected = if (stock == 0) 0.0 else stock / (total / 30.0)
            assertEquals("stock=$stock", expected, daysLeft(stock, listOf(daily), today), 1e-9)
        }
        assertTrue(daysLeft(100, emptyList(), today).isInfinite())
    }

    @Test
    fun `TC-STOCK-10 早1片加晚半片30天共45片`() {
        val morning = schedule(doseQtyX10 = 10, id = 1)
        val evening = schedule(doseQtyX10 = 5, id = 2)
        val schedules = listOf(morning, evening)

        assertEquals(450, futureConsumptionX10(schedules, today, days = 30))
        assertEquals(30.0, daysLeft(450, schedules, today), 1e-9)
        assertEquals(15.0, daysLeft(225, schedules, today), 1e-9)
    }

    @Test
    fun `低库存提示的边界`() {
        assertTrue(isLowStock(5.0, thresholdDays = 7))
        assertFalse(isLowStock(Double.POSITIVE_INFINITY, thresholdDays = 7))
        assertFalse(isLowStock(7.0, thresholdDays = 7))
    }

    @Test
    fun `每天三次每次一片时按三次计入日消耗`() {
        val schedules = listOf(
            schedule(doseQtyX10 = 10, id = 1),
            schedule(doseQtyX10 = 10, id = 2),
            schedule(doseQtyX10 = 10, id = 3)
        )

        // 30 天 × 3 次 × 1 片 = 90 片
        assertEquals(900, futureConsumptionX10(schedules, today, days = 30))
        // 库存 30 片 ÷ 每天 3 片 = 10 天
        assertEquals(10.0, daysLeft(300, schedules, today), 1e-9)
        // 库存 1 片 ÷ 每天 3 片 ≈ 0.33 天
        assertEquals(1.0 / 3.0, daysLeft(10, schedules, today), 1e-9)
    }

    @Test
    fun `每天两次每次半片时按半片计入日消耗`() {
        val schedules = listOf(
            schedule(doseQtyX10 = 5, id = 1),
            schedule(doseQtyX10 = 5, id = 2)
        )

        // 每天 1 片，库存 3 片 = 3 天
        assertEquals(3.0, daysLeft(30, schedules, today), 1e-9)
        // 库存半片：0.5 天
        assertEquals(0.5, daysLeft(5, schedules, today), 1e-9)
    }

    @Test
    fun `停用的计划不计入消耗`() {
        val active = schedule(doseQtyX10 = 10, id = 1)
        val disabled = schedule(doseQtyX10 = 10, id = 2).copy(enabled = false)

        assertEquals(300, futureConsumptionX10(listOf(active, disabled), today, days = 30))
        assertEquals(30.0, daysLeft(300, listOf(active, disabled), today), 1e-9)
    }
}