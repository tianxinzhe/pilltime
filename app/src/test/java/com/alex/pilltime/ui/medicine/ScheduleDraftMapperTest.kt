package com.alex.pilltime.ui.medicine

import com.alex.pilltime.domain.isDueOn
import com.alex.pilltime.domain.model.AnchorType
import com.alex.pilltime.domain.model.MealType
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 计划表单 → 计划实体的纯函数映射（不依赖 android.*）。 */
class ScheduleDraftMapperTest {

    private val startDate: LocalDate = LocalDate.of(2026, 11, 12)

    private fun form(
        doseText: String = "1",
        anchorType: AnchorType = AnchorType.CLOCK,
        mealType: MealType = MealType.BREAKFAST,
        offsetMinText: String = "0",
        recurrence: RecurrenceKind = RecurrenceKind.DAILY,
        everyNDaysText: String = "2",
        weekdays: Set<Int> = emptySet(),
        monthlyDayText: String = "1",
        endDate: LocalDate? = null,
        earlyText: String = "30",
        lateText: String = "60",
        isPrn: Boolean = false,
        prnMaxPerDayText: String = ""
    ) = ScheduleForm(
        anchorType = anchorType,
        mealPlans = rowsOf(mealType to offsetMinText),
        timePlans = listOf(TimePlanDraft(clockHour = 8, clockMinute = 0)),
        recurrence = recurrence,
        everyNDaysText = everyNDaysText,
        weekdays = weekdays,
        monthlyDayText = monthlyDayText,
        startDate = startDate,
        endDate = endDate,
        doseText = doseText,
        earlyText = earlyText,
        lateText = lateText,
        isPrn = isPrn,
        prnMaxPerDayText = prnMaxPerDayText
    )

    /** 只有 pairs 里列出的餐次被勾选，其余关闭。 */
    private fun rowsOf(vararg pairs: Pair<MealType, String>): List<MealPlanDraft> =
        defaultMealRows().map { row ->
            val match = pairs.firstOrNull { it.first == row.meal }
            if (match == null) row.copy(enabled = false) else row.copy(enabled = true, offsetMinText = match.second)
        }

    @Test
    fun `剂量文本转 x10 整数 保留一位小数`() {
        assertEquals(5, parseDoseX10("0.5"))
        assertEquals(10, parseDoseX10("1"))
        assertEquals(15, parseDoseX10("1.5"))
        assertEquals(25, parseDoseX10("2.5"))
        assertEquals(20, parseDoseX10(" 2 "))
        assertEquals(5, parseDoseX10("0,5"))
    }

    @Test
    fun `剂量文本非法时返回 null`() {
        assertNull(parseDoseX10(""))
        assertNull(parseDoseX10("abc"))
        assertNull(parseDoseX10("1.55"))
        assertNull(parseDoseX10("0"))
        assertNull(parseDoseX10("-1"))
        assertNull(parseDoseX10("."))
    }

    @Test
    fun `星期集合转周掩码 周一为 1 周日为 64`() {
        assertEquals(1, toWeekdaysMask(setOf(1)))
        assertEquals(64, toWeekdaysMask(setOf(7)))
        assertEquals(69, toWeekdaysMask(setOf(1, 3, 7)))
        assertEquals(127, toWeekdaysMask((1..7).toSet()))
        assertNull(toWeekdaysMask(emptySet()))
        assertNull(toWeekdaysMask(setOf(0)))
        assertNull(toWeekdaysMask(setOf(8)))
        assertEquals(setOf(2, 6), maskToWeekdays((1 shl 1) or (1 shl 5)))
    }

    @Test
    fun `每月 31 号在小月按当月最后一天判定`() {
        val schedule = draftToSchedule(
            form = form(recurrence = RecurrenceKind.MONTHLY, monthlyDayText = "31")
                .copy(startDate = LocalDate.of(2026, 1, 1)),
            medicineId = 1L,
            splittable = true
        ).schedule!!
        assertEquals(31, schedule.monthlyDay)
        assertTrue(schedule.isDueOn(LocalDate.of(2026, 2, 28)))
        assertFalse(schedule.isDueOn(LocalDate.of(2026, 2, 27)))
        assertTrue(schedule.isDueOn(LocalDate.of(2026, 1, 31)))
    }

    @Test
    fun `饭前偏移保存为负 饭后为正`() {
        val before = draftToSchedule(
            form = form(anchorType = AnchorType.MEAL, offsetMinText = "-30"),
            medicineId = 1L,
            splittable = true
        ).schedule!!
        assertEquals(AnchorType.MEAL, before.anchorType)
        assertEquals(-30, before.offsetMin)
        assertEquals(MealType.BREAKFAST, before.mealType)
        assertNull(before.clockHour)
        assertNull(before.clockMinute)

        val after = draftToSchedule(
            form = form(anchorType = AnchorType.MEAL, offsetMinText = "15"),
            medicineId = 1L,
            splittable = true
        ).schedule!!
        assertEquals(15, after.offsetMin)
    }

    @Test
    fun `固定时刻锚点保存时清除餐次字段`() {
        val schedule = draftToSchedule(
            form = form(anchorType = AnchorType.CLOCK),
            medicineId = 1L,
            splittable = true
        ).schedule!!
        assertEquals(AnchorType.CLOCK, schedule.anchorType)
        assertEquals(8, schedule.clockHour)
        assertEquals(0, schedule.clockMinute)
        assertNull(schedule.mealType)
        assertEquals(0, schedule.offsetMin)
    }

    @Test
    fun `PRN 与定时节奏互斥 不写入周掩码与月日`() {
        val schedule = draftToSchedule(
            form = form(
                recurrence = RecurrenceKind.WEEKLY,
                weekdays = setOf(1, 3),
                monthlyDayText = "15",
                everyNDaysText = "3",
                isPrn = true,
                prnMaxPerDayText = "3"
            ),
            medicineId = 7L,
            splittable = true
        ).schedule!!
        assertTrue(schedule.isPrn)
        assertNull(schedule.weekdaysMask)
        assertNull(schedule.monthlyDay)
        assertEquals(1, schedule.everyNDays)
        assertEquals(3, schedule.prnMaxPerDay)
    }

    @Test
    fun `不可掰开药品的非整单位剂量校验失败`() {
        val notSplittable = draftToSchedule(
            form = form(doseText = "0.5"),
            medicineId = 1L,
            splittable = false
        )
        assertNull(notSplittable.schedule)
        assertTrue(notSplittable.errors.contains(ScheduleFormError.DOSE_NOT_INTEGER))

        val splittable = draftToSchedule(
            form = form(doseText = "0.5"),
            medicineId = 1L,
            splittable = true
        )
        assertEquals(5, splittable.schedule!!.doseQtyX10)

        val wholeUnit = draftToSchedule(
            form = form(doseText = "2"),
            medicineId = 1L,
            splittable = false
        )
        assertEquals(20, wholeUnit.schedule!!.doseQtyX10)
    }

    @Test
    fun `每周节奏与结束日期往返一致`() {
        val endDate = LocalDate.of(2027, 1, 31)
        val schedule = draftToSchedule(
            form = form(
                recurrence = RecurrenceKind.WEEKLY,
                weekdays = setOf(1, 5),
                endDate = endDate,
                doseText = "1.5"
            ),
            medicineId = 2L,
            splittable = true
        ).schedule!!
        assertEquals(17, schedule.weekdaysMask) // 周一 1 + 周五 16
        assertEquals(endDate, schedule.endDate)
        assertEquals(15, schedule.doseQtyX10)

        val draft = scheduleToDraft(schedule)
        assertEquals(RecurrenceKind.WEEKLY, draft.recurrence)
        assertEquals(setOf(1, 5), draft.weekdays)
        assertEquals("1.5", draft.doseText)
        assertEquals(endDate, draft.endDate)
        assertEquals("30", draft.earlyText)
        assertEquals("60", draft.lateText)
    }

    @Test
    fun `缺少年月日或间隔非法时返回对应错误`() {
        val weekly = draftToSchedule(
            form = form(recurrence = RecurrenceKind.WEEKLY),
            medicineId = 1L,
            splittable = true
        )
        assertNull(weekly.schedule)
        assertTrue(weekly.errors.contains(ScheduleFormError.WEEKDAYS_EMPTY))

        val everyN = draftToSchedule(
            form = form(recurrence = RecurrenceKind.EVERY_N_DAYS, everyNDaysText = "1"),
            medicineId = 1L,
            splittable = true
        )
        assertTrue(everyN.errors.contains(ScheduleFormError.EVERY_N_DAYS_INVALID))

        val monthly = draftToSchedule(
            form = form(recurrence = RecurrenceKind.MONTHLY, monthlyDayText = "32"),
            medicineId = 1L,
            splittable = true
        )
        assertTrue(monthly.errors.contains(ScheduleFormError.MONTHLY_DAY_INVALID))
    }

    @Test
    fun `结束日期为空即长期 不参与校验`() {
        val longTerm = draftToSchedule(
            form = form(),
            medicineId = 1L,
            splittable = true
        )
        assertTrue(longTerm.errors.isEmpty())
        assertNull(longTerm.schedule!!.endDate)

        // 回填后仍然是长期，不会被兜底成某个具体日期
        assertNull(scheduleToDraft(longTerm.schedule).endDate)
    }

    @Test
    fun `结束日期早于开始日期校验失败`() {
        val result = draftToSchedule(
            form = form(endDate = startDate.minusDays(1)),
            medicineId = 1L,
            splittable = true
        )
        assertNull(result.schedule)
        assertTrue(result.errors.contains(ScheduleFormError.END_DATE_INVALID))
    }

    @Test
    fun `勾选多个餐次时生成多条计划且偏移各自独立`() {
        val result = draftToSchedules(
            form = form(anchorType = AnchorType.MEAL).copy(
                mealPlans = rowsOf(MealType.BREAKFAST to "-30", MealType.LUNCH to "20")
            ),
            medicineId = 7L,
            splittable = true
        )
        assertTrue(result.errors.isEmpty())
        assertEquals(2, result.schedules.size)

        val breakfast = result.schedules[0]
        val lunch = result.schedules[1]
        assertEquals(MealType.BREAKFAST, breakfast.mealType)
        assertEquals(-30, breakfast.offsetMin)
        assertEquals(MealType.LUNCH, lunch.mealType)
        assertEquals(20, lunch.offsetMin)

        // 其余字段完全共享
        result.schedules.forEach { schedule ->
            assertEquals(7L, schedule.medicineId)
            assertEquals(10, schedule.doseQtyX10)
            assertEquals(startDate, schedule.startDate)
            assertEquals(30, schedule.earlyMinutes)
            assertEquals(60, schedule.lateMinutes)
            assertEquals(0L, schedule.id)
        }
    }

    @Test
    fun `多条计划的产出顺序按餐次顺序`() {
        val result = draftToSchedules(
            form = form(anchorType = AnchorType.MEAL).copy(
                mealPlans = rowsOf(
                    MealType.BEDTIME to "-30",
                    MealType.BREAKFAST to "0",
                    MealType.DINNER to "15"
                )
            ),
            medicineId = 1L,
            splittable = true
        )
        assertEquals(
            listOf(MealType.BREAKFAST, MealType.DINNER, MealType.BEDTIME),
            result.schedules.map { it.mealType }
        )
    }

    @Test
    fun `固定时刻多行生成多条计划 重复时刻自动去重`() {
        val twoRows = form(anchorType = AnchorType.CLOCK).copy(
            timePlans = listOf(TimePlanDraft(8, 0), TimePlanDraft(20, 30))
        )
        val result = draftToSchedules(twoRows, medicineId = 1L, splittable = true)
        assertEquals(2, result.schedules.size)
        assertEquals(listOf(8, 20), result.schedules.map { it.clockHour })
        assertEquals(listOf(0, 30), result.schedules.map { it.clockMinute })
        assertTrue(result.schedules.all { it.mealType == null && it.offsetMin == 0 })

        val duplicated = twoRows.copy(
            timePlans = listOf(TimePlanDraft(8, 0), TimePlanDraft(8, 0))
        )
        assertEquals(1, draftToSchedules(duplicated, 1L, true).schedules.size)
    }

    @Test
    fun `勾选集合为空时兜底早饭`() {
        val empty = form(anchorType = AnchorType.MEAL).copy(
            mealPlans = defaultMealRows().map { it.copy(enabled = false) }
        )
        val result = draftToSchedules(empty, medicineId = 1L, splittable = true)
        assertEquals(1, result.schedules.size)
        assertEquals(MealType.BREAKFAST, result.schedules.single().mealType)
    }

    @Test
    fun `某行偏移非法时整体失败`() {
        val result = draftToSchedules(
            form = form(anchorType = AnchorType.MEAL).copy(
                mealPlans = rowsOf(MealType.BREAKFAST to "0", MealType.LUNCH to "abc")
            ),
            medicineId = 1L,
            splittable = true
        )
        assertTrue(result.schedules.isEmpty())
        assertTrue(result.errors.contains(ScheduleFormError.OFFSET_INVALID))
    }

    @Test
    fun `编辑态往返不丢餐次与偏移`() {
        val schedule = draftToSchedule(
            form = form(anchorType = AnchorType.MEAL).copy(
                mealPlans = rowsOf(MealType.DINNER to "-45")
            ),
            medicineId = 1L,
            splittable = true
        ).schedule!!

        val draft = scheduleToDraft(schedule)
        assertEquals(1, draft.enabledMealPlans.size)
        assertEquals(MealType.DINNER, draft.enabledMealPlans.single().meal)
        assertEquals("-45", draft.enabledMealPlans.single().offsetMinText)
        assertFalse(draft.hasMultipleSlots)

        val roundTrip = draftToSchedule(draft, 1L, true).schedule!!
        assertEquals(schedule.mealType, roundTrip.mealType)
        assertEquals(schedule.offsetMin, roundTrip.offsetMin)
    }
}