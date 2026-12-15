package com.alex.pilltime.ui.history

import com.alex.pilltime.data.entity.DoseLog
import com.alex.pilltime.domain.DoseSlot
import com.alex.pilltime.domain.model.DoseStatus
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 历史统计口径（纯 JVM，不依赖 android.*）。 */
class HistoryStatsMapperTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val day: LocalDate = LocalDate.of(2026, 11, 12)

    private fun at(hour: Int, minute: Int): Instant =
        day.atTime(hour, minute).atZone(zone).toInstant()

    private fun slot(scheduleId: Long, medicineId: Long, hour: Int, minute: Int) = DoseSlot(
        scheduleId = scheduleId,
        medicineId = medicineId,
        plannedAt = at(hour, minute),
        plannedLocal = day.atTime(hour, minute),
        doseQtyX10 = 10,
        earlyMinutes = 30,
        lateMinutes = 60
    )

    private fun log(
        id: Long,
        slot: DoseSlot,
        status: DoseStatus,
        actedAt: Instant? = null,
        delayMinutes: Int? = null,
        certain: Boolean = true,
        voidedAt: Instant? = null,
        doseQtyX10: Int = 0
    ) = DoseLog(
        id = id,
        scheduleId = slot.scheduleId,
        medicineId = slot.medicineId,
        plannedAt = slot.plannedAt,
        actedAt = actedAt,
        status = status,
        delayMinutes = delayMinutes,
        certain = certain,
        voidedAt = voidedAt,
        doseQtyX10 = doseQtyX10
    )

    /** 计划被删后的孤立记录：没有对应的 slot，只能靠记录本身还原。 */
    private fun orphanLog(
        id: Long,
        medicineId: Long,
        at: Instant,
        status: DoseStatus,
        doseQtyX10: Int
    ) = DoseLog(
        id = id,
        scheduleId = 900 + id,
        medicineId = medicineId,
        plannedAt = at,
        actedAt = if (status == DoseStatus.TAKEN) at else null,
        status = status,
        certain = true,
        doseQtyX10 = doseQtyX10
    )

    @Test
    fun `按时延迟未确认三类之和等于应服总次数`() {
        val taken = slot(1, 1, 8, 0)
        val late = slot(2, 2, 12, 0)
        val missed = slot(3, 3, 18, 0)
        val noLog = slot(4, 4, 20, 0)
        val slots = listOf(taken, late, missed, noLog)

        val items = mergeDayRecords(
            day = day,
            slots = slots,
            logs = listOf(
                log(1, taken, DoseStatus.TAKEN, actedAt = at(8, 0)),
                log(2, late, DoseStatus.TAKEN, actedAt = at(14, 0), delayMinutes = 120),
                log(3, missed, DoseStatus.MISSED)
            ),
            now = at(23, 0)
        )
        val counts = summarize(items)

        assertEquals(2, counts.onTime)
        // 不再区分延迟服用：晚吃也算按时（延迟分钟数仍记录在明细里）
        assertEquals(0, counts.late)
        assertEquals(2, counts.unconfirmed)
        assertEquals(0, counts.uncertain)
        assertEquals(0, counts.skipped)
        assertEquals(4, counts.total)
        assertEquals(
            counts.total,
            counts.onTime + counts.late + counts.unconfirmed + counts.uncertain + counts.skipped
        )
    }

    @Test
    fun `跳过计入应服总次数但不计入未确认`() {
        val taken = slot(1, 1, 8, 0)
        val skipped = slot(2, 2, 12, 0)

        val counts = summarize(
            mergeDayRecords(
                day = day,
                slots = listOf(taken, skipped),
                logs = listOf(
                    log(1, taken, DoseStatus.TAKEN, actedAt = at(8, 0)),
                    log(2, skipped, DoseStatus.SKIPPED, actedAt = at(12, 0))
                ),
                now = at(23, 0)
            )
        )

        assertEquals(1, counts.skipped)
        assertEquals(1, counts.onTime)
        assertEquals(0, counts.unconfirmed)
        assertEquals(2, counts.total)
    }

    @Test
    fun `记不清单列且不重复计入未确认`() {
        val uncertain = slot(1, 1, 8, 0)

        val counts = summarize(
            mergeDayRecords(
                day = day,
                slots = listOf(uncertain),
                logs = listOf(log(1, uncertain, DoseStatus.UNCERTAIN, certain = false)),
                now = at(23, 0)
            )
        )

        assertEquals(1, counts.uncertain)
        assertEquals(0, counts.unconfirmed)
        assertEquals(1, counts.total)
    }

    @Test
    fun `未到提醒窗口终点的时刻不算未确认`() {
        val future = slot(1, 1, 20, 0)

        val items = mergeDayRecords(
            day = day,
            slots = listOf(future),
            logs = emptyList(),
            // 计划 20:00、延迟 60 分钟，20:30 尚未到窗口终点 21:00
            now = at(20, 30)
        )

        assertTrue(items.isEmpty())
        assertEquals(0, summarize(items).total)
    }

    @Test
    fun `计划被删除后孤立记录仍出现在当天且带剂量快照`() {
        val orphan = orphanLog(5, medicineId = 3, at = at(9, 15), DoseStatus.TAKEN, 15)

        val items = mergeDayRecords(
            day = day,
            // 计划已删：当天没有任何 slot
            slots = emptyList(),
            logs = listOf(orphan),
            now = at(23, 0),
            zone = zone
        )

        val item = items.single()
        assertEquals(HistoryStatus.ON_TIME, item.status)
        assertEquals(15, item.doseQtyX10)
        assertEquals(3L, item.medicineId)
        assertEquals(day, item.date)
        assertEquals(1, summarize(items).onTime)
    }

    @Test
    fun `记录剂量优先于计划剂量`() {
        // 模拟「计划剂量被改过」：记录里留着当时服下的 20，slot 现在是 10
        val taken = slot(1, 1, 8, 0)

        val items = mergeDayRecords(
            day = day,
            slots = listOf(taken),
            logs = listOf(
                log(1, taken, DoseStatus.TAKEN, actedAt = at(8, 0), doseQtyX10 = 20)
            ),
            now = at(23, 0),
            zone = zone
        )

        assertEquals(20, items.single().doseQtyX10)
    }

    @Test
    fun `记录没有剂量快照时回退到计划剂量`() {
        val taken = slot(1, 1, 8, 0)

        val items = mergeDayRecords(
            day = day,
            slots = listOf(taken),
            logs = listOf(log(1, taken, DoseStatus.TAKEN, actedAt = at(8, 0))),
            now = at(23, 0),
            zone = zone
        )

        assertEquals(10, items.single().doseQtyX10)
    }

    @Test
    fun `孤立记录不会被算到错误的那一天`() {
        val yesterdayAt = day.minusDays(1).atTime(9, 0).atZone(zone).toInstant()
        val yesterdayLog = orphanLog(7, medicineId = 2, yesterdayAt, DoseStatus.TAKEN, 10)
        val todayLog = orphanLog(6, medicineId = 2, at(9, 0), DoseStatus.TAKEN, 10)

        val todayItems = mergeDayRecords(
            day = day,
            slots = emptyList(),
            logs = listOf(yesterdayLog, todayLog),
            now = at(23, 0),
            zone = zone
        )

        assertEquals(1, todayItems.size)
        assertEquals(at(9, 0), todayItems.single().plannedAt)

        // 反过来查昨天，昨天的记录也不能被今天那条顶掉
        val yesterdayItems = mergeDayRecords(
            day = day.minusDays(1),
            slots = emptyList(),
            logs = listOf(yesterdayLog, todayLog),
            now = at(23, 0),
            zone = zone
        )

        assertEquals(1, yesterdayItems.size)
        assertEquals(yesterdayAt, yesterdayItems.single().plannedAt)
    }

    @Test
    fun `孤立记录与 slot 条目按计划时刻合并不重复`() {
        val taken = slot(1, 1, 8, 0)
        val orphan = orphanLog(8, medicineId = 3, at = at(12, 30), DoseStatus.SKIPPED, 5)

        val items = mergeDayRecords(
            day = day,
            slots = listOf(taken),
            logs = listOf(
                log(1, taken, DoseStatus.TAKEN, actedAt = at(8, 0), doseQtyX10 = 10),
                orphan
            ),
            now = at(23, 0),
            zone = zone
        )

        assertEquals(listOf(HistoryStatus.ON_TIME, HistoryStatus.SKIPPED), items.map { it.status })
        assertEquals(2, summarize(items).total)
    }

    @Test
    fun `作废记录不参与统计`() {
        val taken = slot(1, 1, 8, 0)
        val voided = log(
            id = 1,
            slot = taken,
            status = DoseStatus.TAKEN,
            actedAt = at(8, 0),
            voidedAt = at(8, 2)
        )

        val counts = summarize(
            mergeDayRecords(
                day = day,
                slots = listOf(taken),
                logs = listOf(voided),
                now = at(23, 0)
            )
        )

        assertEquals(0, counts.onTime)
        assertEquals(1, counts.unconfirmed)
        assertEquals(1, counts.total)
    }
}