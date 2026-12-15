package com.alex.pilltime.domain

import com.alex.pilltime.data.entity.DoseLog
import com.alex.pilltime.data.entity.Schedule
import com.alex.pilltime.domain.model.AnchorType
import com.alex.pilltime.domain.model.DoseStatus
import com.alex.pilltime.domain.model.MealType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * slot 与记录的匹配：饭点时刻改动后不得出现「孤儿记录 + 重复待服」。
 */
class DoseLogMatchingTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val date = LocalDate.of(2026, 11, 12)

    /** 每天固定时刻服药的计划。 */
    private fun schedule(hour: Int, minute: Int = 0) = Schedule(
        id = 1,
        medicineId = 1,
        anchorType = AnchorType.CLOCK,
        clockHour = hour,
        clockMinute = minute,
        doseQtyX10 = 10,
        startDate = date
    )

    /** 相对早饭锚点的计划，用于模拟「改了早饭时间」。 */
    private fun mealSchedule() = Schedule(
        id = 1,
        medicineId = 1,
        anchorType = AnchorType.MEAL,
        mealType = MealType.BREAKFAST,
        offsetMin = 0,
        doseQtyX10 = 10,
        startDate = date
    )

    private fun at(hour: Int, minute: Int = 0): Instant =
        LocalDateTime.of(date, LocalTime.of(hour, minute)).atZone(zone).toInstant()

    private fun log(
        hour: Int,
        minute: Int = 0,
        status: DoseStatus = DoseStatus.TAKEN,
        id: Long = 1
    ) = DoseLog(
        id = id,
        scheduleId = 1,
        medicineId = 1,
        plannedAt = at(hour, minute),
        actedAt = at(hour, minute),
        status = status
    )

    @Test
    fun `饭点从7点30改到8点后 旧记录仍能匹配到新slot`() {
        val slot = schedule(8).toSlot(date, MealTimes.DEFAULT, zone = zone)!!
        val old = log(7, 30)

        val matched = DoseLogMatcher(listOf(old), zone).find(slot)

        assertEquals(old.id, matched?.id)
    }

    @Test
    fun `同一天有多条记录时 精确时刻优先`() {
        val slot = schedule(8).toSlot(date, MealTimes.DEFAULT, zone = zone)!!
        val old = log(7, 30, DoseStatus.TAKEN, id = 1)
        val exact = log(8, 0, DoseStatus.TAKEN, id = 2)

        val matched = DoseLogMatcher(listOf(old, exact), zone).find(slot)

        assertEquals(2L, matched?.id)
    }

    @Test
    fun `不同日期的记录不会被错误匹配`() {
        val slot = schedule(8).toSlot(date, MealTimes.DEFAULT, zone = zone)!!
        val yesterday = DoseLog(
            id = 1,
            scheduleId = 1,
            medicineId = 1,
            plannedAt = LocalDateTime.of(date.minusDays(1), LocalTime.of(8, 0))
                .atZone(zone).toInstant(),
            status = DoseStatus.TAKEN
        )

        assertNull(DoseLogMatcher(listOf(yesterday), zone).find(slot))
    }

    @Test
    fun `已作废的记录不参与匹配`() {
        val slot = schedule(8).toSlot(date, MealTimes.DEFAULT, zone = zone)!!
        val voided = log(7, 30).copy(voidedAt = at(8, 30))

        assertNull(DoseLogMatcher(listOf(voided), zone).find(slot))
    }

    @Test
    fun `改早饭时间后 已服过的剂量不再出现在待服列表`() {
        val oldMeals = MealTimes(breakfast = LocalTime.of(7, 30))
        val newMeals = MealTimes(breakfast = LocalTime.of(8, 0))

        // 7:30 时已确认服用
        val oldSlot = mealSchedule().toSlot(date, oldMeals, zone = zone)!!
        val taken = log(7, 30)

        // 之后把早饭改到 8:00，slot 时刻随之变化
        val newSlot = mealSchedule().toSlot(date, newMeals, zone = zone)!!
        assertTrue(newSlot.plannedAt != oldSlot.plannedAt)

        val pending = pendingGroups(
            slots = listOf(newSlot),
            logs = listOf(taken),
            now = at(9, 0),
            mergeWindowMinutes = 10,
            zone = zone
        )

        assertTrue("饭点改动后不应再次提醒已服的剂量", pending.isEmpty())
    }

    @Test
    fun `未服药时改饭点仍然会提醒`() {
        val newSlot = mealSchedule()
            .toSlot(date, MealTimes(breakfast = LocalTime.of(8, 0)), zone = zone)!!

        val pending = pendingGroups(
            slots = listOf(newSlot),
            logs = emptyList(),
            now = at(8, 0),
            mergeWindowMinutes = 10,
            zone = zone
        )

        assertEquals(1, pending.size)
        assertEquals(1L, pending.single().slots.single().scheduleId)
    }
}