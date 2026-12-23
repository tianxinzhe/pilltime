package com.alex.pilltime.ui.today

import com.alex.pilltime.data.entity.AppSettings
import com.alex.pilltime.data.entity.DoseLog
import com.alex.pilltime.data.entity.Medicine
import com.alex.pilltime.data.entity.Schedule
import com.alex.pilltime.domain.MealTimes
import com.alex.pilltime.domain.model.AnchorType
import com.alex.pilltime.domain.model.DoseStatus
import com.alex.pilltime.domain.model.MedicineForm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 今日分组 → UI 状态映射（纯 JVM，不依赖 android.*）。 */
class TodayStateTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val date: LocalDate = LocalDate.of(2026, 11, 12)
    private val settings = AppSettings()

    /** 用固定格式模拟 strings.xml 的文案输出。 */
    private class FakeTexts : TodayTextProvider {
        private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")

        override fun date(date: LocalDate) = date.toString()
        override fun weekday(date: LocalDate) = date.dayOfWeek.toString()
        override fun time(time: LocalDateTime) = time.format(timeFormatter)
        override fun dose(qtyX10: Int, doseUnit: String) = "$qtyX10 $doseUnit"
        override fun status(status: DoseStatus) = when (status) {
            DoseStatus.DUE -> "Due"
            DoseStatus.MISSED -> "Unconfirmed"
            DoseStatus.TAKEN -> "Taken"
            DoseStatus.SKIPPED -> "Skipped"
            DoseStatus.UNCERTAIN -> "Unsure"
            DoseStatus.PENDING -> "Pending"
        }

        override fun notDueNext(nextDate: LocalDate) = "Not needed today · Next $nextDate"
        override fun stockDays(days: Int) = "In stock for about $days days"
        override fun stockLessThanOneDay() = "Less than 1 day left"
        override fun stockEmpty() = "Low stock, please restock"
    }

    private fun at(hour: Int, minute: Int): Instant =
        date.atTime(hour, minute).atZone(zone).toInstant()

    private fun clockSchedule(
        id: Long,
        medicineId: Long,
        hour: Int,
        minute: Int,
        everyNDays: Int = 1,
        startDate: LocalDate = date
    ) = Schedule(
        id = id,
        medicineId = medicineId,
        anchorType = AnchorType.CLOCK,
        clockHour = hour,
        clockMinute = minute,
        doseQtyX10 = 10,
        startDate = startDate,
        everyNDays = everyNDays
    )

    private fun medicine(id: Long, name: String) = Medicine(
        id = id,
        name = name,
        form = MedicineForm.TABLET,
        specValue = 500.0,
        specUnit = "mg",
        doseUnit = "片",
        splittable = true,
        packSize = 10
    )

    private fun build(
        now: Instant,
        schedules: List<Schedule>,
        medicines: List<Medicine>,
        logs: List<DoseLog> = emptyList(),
        nextDueDates: Map<Long, LocalDate> = emptyMap(),
        stockDays: Map<Long, Double> = emptyMap()
    ): TodayUiState = buildTodayUiState(
        date = date,
        now = now,
        zone = zone,
        medicines = medicines,
        schedules = schedules,
        taperStepsBySchedule = emptyMap(),
        logs = logs,
        settings = settings,
        meals = MealTimes.DEFAULT,
        nextDueDates = nextDueDates,
        stockDays = stockDays,
        texts = FakeTexts()
    )

    @Test
    fun `同一合并窗口内的时刻归为一组`() {
        val state = build(
            now = at(10, 0),
            schedules = listOf(
                clockSchedule(1, 1, 8, 0),
                clockSchedule(2, 2, 8, 8)
            ),
            medicines = listOf(medicine(1, "维生素 D3"), medicine(2, "钙片"))
        )

        assertEquals(1, state.groups.size)
        assertEquals("08:00", state.groups[0].timeText)
        assertEquals(2, state.groups[0].slots.size)
        assertEquals(2, state.totalCount)
        // 显示名带规格，同名不同剂量的药能区分
        assertEquals(
            listOf("维生素 D3 (500 mg)", "钙片 (500 mg)"),
            state.groups[0].slots.map { it.medicineName }
        )
    }

    @Test
    fun `同一时刻的记录组与正常组并成一个标题`() {
        // 早上 8:00 三个药：两个还有计划，一个的计划已删只剩记录。
        // 不能因为记录组自带 groupKey 就多出第二个「早晨 08:00」
        val orphanLog = DoseLog(
            id = 21,
            scheduleId = 99,
            medicineId = 3,
            plannedAt = at(8, 0),
            actedAt = at(8, 5),
            status = DoseStatus.TAKEN,
            delayMinutes = 5,
            doseQtyX10 = 10
        )

        val state = build(
            now = at(10, 0),
            schedules = listOf(clockSchedule(1, 1, 8, 0), clockSchedule(2, 2, 8, 0)),
            medicines = listOf(medicine(1, "维生素 D3"), medicine(2, "钙片"), medicine(3, "纷乐")),
            logs = listOf(orphanLog)
        )

        assertEquals(1, state.groups.size)
        assertEquals("08:00", state.groups[0].timeText)
        assertEquals(TodayPeriod.MORNING, state.groups[0].period)
        assertEquals(3, state.groups[0].slots.size)
        assertEquals(
            listOf("维生素 D3 (500 mg)", "钙片 (500 mg)", "纷乐 (500 mg)"),
            state.groups[0].slots.map { it.medicineName }
        )
    }

    @Test
    fun `有记录按记录状态展示 无记录按窗口判定`() {
        val schedules = listOf(
            clockSchedule(1, 1, 8, 0),
            clockSchedule(2, 2, 8, 10)
        )
        val medicines = listOf(medicine(1, "维生素 D3"), medicine(2, "钙片"))
        val log = DoseLog(
            id = 5,
            scheduleId = 1,
            medicineId = 1,
            plannedAt = at(8, 0),
            actedAt = at(8, 5),
            status = DoseStatus.TAKEN,
            delayMinutes = 5
        )

        // 09:00 尚未超过 08:10 计划的延迟窗口（+60 分钟），未记录的项应为待服用
        val due = build(
            now = at(9, 0),
            schedules = schedules,
            medicines = medicines,
            logs = listOf(log)
        )
        val recorded = due.groups[0].slots.first { it.scheduleId == 1L }
        val pending = due.groups[0].slots.first { it.scheduleId == 2L }

        assertEquals(DoseStatus.TAKEN, recorded.status)
        assertEquals("Taken", recorded.statusText)
        assertEquals(5L, recorded.logId)
        // 已服用/延迟服用不再限时间窗口：事后发现记错了也能改回未服用
        assertTrue(recorded.canUndo)
        assertEquals(DoseStatus.DUE, pending.status)
        assertEquals("Due", pending.statusText)

        // 10:00 已过窗口，未记录的项变为未确认
        val missed = build(
            now = at(10, 0),
            schedules = schedules,
            medicines = medicines,
            logs = listOf(log)
        )
        assertEquals(
            "Unconfirmed",
            missed.groups[0].slots.first { it.scheduleId == 2L }.statusText
        )
    }

    @Test
    fun `今天不吃的药进入今天不用服用列表`() {
        val state = build(
            now = at(10, 0),
            // 隔天药：昨天开始，今天不是服药日
            schedules = listOf(
                clockSchedule(1, 1, 8, 0),
                clockSchedule(3, 3, 8, 0, everyNDays = 2, startDate = date.minusDays(1))
            ),
            medicines = listOf(medicine(1, "维生素 D3"), medicine(3, "阿仑膦酸钠")),
            nextDueDates = mapOf(3L to date.plusDays(1))
        )

        assertEquals(1, state.notDueToday.size)
        assertEquals(3L, state.notDueToday[0].medicineId)
        assertEquals("阿仑膦酸钠 (500 mg)", state.notDueToday[0].medicineName)
        assertEquals(
            "Not needed today · Next ${date.plusDays(1)}",
            state.notDueToday[0].nextDateText
        )
    }

    @Test
    fun `已服与总数只统计今天有记录的项`() {
        val schedules = listOf(
            clockSchedule(1, 1, 8, 0),
            clockSchedule(2, 2, 8, 10)
        )
        val medicines = listOf(medicine(1, "维生素 D3"), medicine(2, "钙片"))

        val takenLog = DoseLog(
            id = 1,
            scheduleId = 1,
            medicineId = 1,
            plannedAt = at(8, 0),
            actedAt = at(8, 0),
            status = DoseStatus.TAKEN
        )
        val missedLog = DoseLog(
            id = 2,
            scheduleId = 2,
            medicineId = 2,
            plannedAt = at(8, 10),
            status = DoseStatus.MISSED
        )

        val state = build(
            now = at(10, 0),
            schedules = schedules,
            medicines = medicines,
            logs = listOf(takenLog, missedLog)
        )

        // 未确认不算"已服"，但计入总数与未确认汇总
        assertEquals(1, state.takenCount)
        assertEquals(2, state.totalCount)
        assertEquals(1, state.missedSummary)

        val skipped = build(
            now = at(10, 0),
            schedules = schedules,
            medicines = medicines,
            logs = listOf(
                takenLog,
                missedLog.copy(id = 3, status = DoseStatus.SKIPPED, actedAt = at(8, 10))
            )
        )
        assertEquals(2, skipped.takenCount)
        assertEquals(0, skipped.missedSummary)
    }

    @Test
    fun `库存天数与低库存文案`() {
        val state = build(
            now = at(10, 0),
            schedules = listOf(clockSchedule(1, 1, 8, 0), clockSchedule(2, 2, 8, 10)),
            medicines = listOf(medicine(1, "维生素 D3"), medicine(2, "钙片")),
            stockDays = mapOf(1L to 12.0, 2L to 0.0)
        )

        val first = state.groups[0].slots.first { it.medicineId == 1L }
        val empty = state.groups[0].slots.first { it.medicineId == 2L }

        assertEquals("In stock for about 12 days", first.stockText)
        assertFalse(first.lowStock)
        assertEquals("Low stock, please restock", empty.stockText)
        assertEquals(true, empty.lowStock)
    }

    @Test
    fun `有药但没有计划时只有 hasAnyMedicine 为真`() {
        val state = build(
            now = at(10, 0),
            schedules = emptyList(),
            medicines = listOf(medicine(1, "维生素 D3"), medicine(2, "钙片"))
        )

        assertEquals(true, state.hasAnyMedicine)
        assertFalse(state.hasAnyPlan)
    }

    @Test
    fun `没有药品时两个判断都为假`() {
        val state = build(
            now = at(10, 0),
            schedules = emptyList(),
            medicines = emptyList()
        )

        assertFalse(state.hasAnyMedicine)
        assertFalse(state.hasAnyPlan)
    }

    @Test
    fun `分组带时段且状态带星期文案`() {
        val state = build(
            now = at(10, 0),
            schedules = listOf(clockSchedule(1, 1, 21, 30)),
            medicines = listOf(medicine(1, "维生素 D3"))
        )

        // 2026-11-12 是周四
        assertEquals("THURSDAY", state.weekdayText)
        assertEquals(TodayPeriod.BEDTIME, state.groups.single().period)
    }

    @Test
    fun `时段按计划时刻的小时数划分`() {
        assertEquals(TodayPeriod.MORNING, periodOf(4))
        assertEquals(TodayPeriod.MORNING, periodOf(10))
        assertEquals(TodayPeriod.NOON, periodOf(12))
        assertEquals(TodayPeriod.AFTERNOON, periodOf(15))
        assertEquals(TodayPeriod.EVENING, periodOf(20))
        assertEquals(TodayPeriod.BEDTIME, periodOf(21))
        assertEquals(TodayPeriod.BEDTIME, periodOf(2))
    }

    @Test
    fun `图例计数按状态归类，延迟服用算已服用，未到时间算待服用`() {
        fun slot(status: DoseStatus) = TodaySlotUi(
            scheduleId = 1, medicineId = 1, medicineName = "x", doseText = "1",
            status = status, statusText = "", canUndo = false, logId = null,
            thumbPath = null, stockText = null, lowStock = false, imagePath = null,
            plannedAt = Instant.EPOCH
        )
        val state = TodayUiState(
            groups = listOf(
                TodayGroupUi(
                    "a", "08:00", TodayPeriod.MORNING,
                    listOf(slot(DoseStatus.TAKEN), slot(DoseStatus.TAKEN))
                ),
                TodayGroupUi(
                    "b", "12:00", TodayPeriod.NOON,
                    listOf(
                        slot(DoseStatus.DUE), slot(DoseStatus.PENDING), slot(DoseStatus.SKIPPED),
                        slot(DoseStatus.MISSED), slot(DoseStatus.UNCERTAIN)
                    )
                )
            )
        )

        val legend = state.legend()

        assertEquals(2, legend.taken)
        assertEquals(2, legend.pending)
        assertEquals(1, legend.skipped)
        assertEquals(1, legend.missed)
        assertEquals(1, legend.uncertain)
        assertEquals(7, legend.taken + legend.pending + legend.skipped + legend.missed + legend.uncertain)
    }

    @Test
    fun `计划被删除后今天已记录的动作仍然保留`() {
        // 计划删了，但今天确实吃过 / 跳过一次；记录不能跟着计划一起消失
        val takenLog = DoseLog(
            id = 7,
            scheduleId = 99,
            medicineId = 1,
            plannedAt = at(8, 0),
            actedAt = at(8, 5),
            status = DoseStatus.TAKEN,
            delayMinutes = 5,
            doseQtyX10 = 10
        )
        val skippedLog = DoseLog(
            id = 8,
            scheduleId = 98,
            medicineId = 2,
            plannedAt = at(12, 0),
            actedAt = at(12, 0),
            status = DoseStatus.SKIPPED,
            doseQtyX10 = 5
        )
        // 昨天的记录不能串到今天来
        val yesterdayLog = takenLog.copy(
            id = 9,
            scheduleId = 97,
            plannedAt = date.minusDays(1).atTime(8, 0).atZone(zone).toInstant()
        )
        // 别的档案的记录（药品不在当前档案里）不能混进来
        val otherProfileLog = takenLog.copy(id = 11, scheduleId = 95, medicineId = 42)

        val state = build(
            now = at(23, 0),
            schedules = emptyList(),
            medicines = listOf(medicine(1, "维生素 D3"), medicine(2, "钙片")),
            logs = listOf(takenLog, skippedLog, yesterdayLog, otherProfileLog)
        )

        val rows = state.groups.flatMap { it.slots }
        assertEquals(2, rows.size)
        assertEquals(listOf(DoseStatus.TAKEN, DoseStatus.SKIPPED), rows.map { it.status })
        assertEquals("10 片", rows[0].doseText)
        assertEquals("5 片", rows[1].doseText)
        // 计数要包含追加的行，否则「今天吃过几样」会对不上
        assertEquals(2, state.takenCount)
        assertEquals(2, state.totalCount)
        assertEquals(0, state.missedSummary)
        // 计划已不在，改不回状态，不给按钮
        assertFalse(rows[0].canUndo)
    }

    @Test
    fun `已删除的计划不会凭空生成未确认行`() {
        // 旧漏服记录属于已删除的计划：只陈述已有的记录，不为它补出新的未确认行
        val stale = DoseLog(
            id = 10,
            scheduleId = 96,
            medicineId = 1,
            plannedAt = at(8, 0),
            status = DoseStatus.MISSED,
            doseQtyX10 = 10
        )

        val state = build(
            now = at(23, 0),
            schedules = emptyList(),
            medicines = listOf(medicine(1, "维生素 D3")),
            logs = listOf(stale)
        )

        assertTrue(state.groups.isEmpty())
        assertEquals(0, state.totalCount)
        assertEquals(0, state.missedSummary)
    }

    @Test
    fun `库存不足一天时显示不足一天而不是零天`() {
        val state = build(
            now = at(10, 0),
            schedules = listOf(clockSchedule(1, 1, 8, 0)),
            medicines = listOf(medicine(1, "维生素 D3")),
            // 每天两次每次 1 片、只剩 1 片：可用 0.5 天
            stockDays = mapOf(1L to 0.5)
        )

        assertEquals("Less than 1 day left", state.groups[0].slots[0].stockText)
    }
}