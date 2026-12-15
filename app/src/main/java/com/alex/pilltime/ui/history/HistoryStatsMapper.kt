package com.alex.pilltime.ui.history

import com.alex.pilltime.data.entity.DoseLog
import com.alex.pilltime.domain.DoseSlot
import com.alex.pilltime.domain.model.DoseStatus
import com.alex.pilltime.domain.windowEnd
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * 历史统计口径：按时 / 延迟 / 未确认三类，记不清与跳过单列。
 * 五类之和恒等于应服总次数，不再额外给出百分比结论。
 */
enum class HistoryStatus { ON_TIME, LATE, UNCONFIRMED, UNCERTAIN, SKIPPED }

/** 一条历史记录（纯数据，不含文案）。 */
data class HistoryDayItem(
    /** 该 slot 所属的计划日期，按日分组时使用。 */
    val date: LocalDate,
    val scheduleId: Long,
    val medicineId: Long,
    val plannedAt: Instant,
    val doseQtyX10: Int,
    val status: HistoryStatus,
    /** 仅延迟记录有值，单位分钟。 */
    val delayMinutes: Int?,
    /** 补记或记不清为 false，用于界面区分来源。 */
    val certain: Boolean
)

/** 汇总结果。total 始终等于其余五项之和。 */
data class HistoryCounts(
    val onTime: Int = 0,
    val late: Int = 0,
    val unconfirmed: Int = 0,
    val uncertain: Int = 0,
    val skipped: Int = 0,
    val total: Int = 0
)

/** 历史页文案来源，由 UI 层用 strings.xml 实现，映射层不硬编码文案。 */
interface HistoryTextProvider {
    fun date(date: LocalDate): String
    fun time(plannedAt: Instant): String
    fun dose(qtyX10: Int, doseUnit: String): String
    fun status(status: HistoryStatus): String
    fun late(minutes: Int): String
}

/** 老记录没有剂量快照时的占位文案，避免把「未知」画成「0 片」。 */
const val DOSE_UNKNOWN_TEXT = "—"

/**
 * 把某一天的应服 slot 与服药记录合并成当天全部条目。
 *
 * 口径：
 * - 记录状态直接映射；作废记录（voidedAt 非空）视为不存在。
 * - 剂量以记录里的快照为准，只有老记录（快照为 0）才回退到 slot 的剂量。
 * - 无记录且已过提醒窗口 → 未确认；尚未到窗口终点 → 不属于任何统计项，直接丢弃。
 * - 未确认包含“已写入的 MISSED”和“已过窗口但没有记录”两种来源。
 * - 记录没有指向计划的外键：计划被改时刻、停用或删除后，当天已经记过的记录
 *   仍按记录本身输出（状态取记录、剂量取快照），不会因为计划消失而抹掉历史。
 * - [logs] 是整个范围的记录，孤立记录只认同一天内的，不会串到别的日期。
 */
fun mergeDayRecords(
    day: LocalDate,
    slots: List<DoseSlot>,
    logs: List<DoseLog>,
    now: Instant,
    zone: ZoneId = ZoneId.systemDefault()
): List<HistoryDayItem> {
    val activeLogs = logs.filter { it.voidedAt == null }
    // 同一 slot 只认一条未作废记录，重复写入时取最新一条
    val logBySlot = activeLogs
        .groupBy { it.scheduleId to it.plannedAt }
        .mapValues { (_, entries) -> entries.maxByOrNull { it.id }!! }

    val fromSlots = slots.mapNotNull { slot ->
        val log = logBySlot[slot.scheduleId to slot.plannedAt]
        val windowPassed = !now.isBefore(windowEnd(slot.plannedAt, slot.lateMinutes))
        val status = if (log != null) {
            historyStatusOf(log.status, windowPassed) ?: return@mapNotNull null
        } else {
            if (windowPassed) HistoryStatus.UNCONFIRMED else return@mapNotNull null
        }

        HistoryDayItem(
            date = day,
            scheduleId = slot.scheduleId,
            medicineId = slot.medicineId,
            plannedAt = slot.plannedAt,
            // 计划剂量可能被改过，记录快照优先
            doseQtyX10 = log?.doseQtyX10?.takeIf { it > 0 } ?: slot.doseQtyX10,
            status = status,
            delayMinutes = delayOf(status, slot.plannedAt, log),
            certain = log?.certain ?: true
        )
    }

    // 按 (scheduleId, plannedAt) 精确判定是否已对上 slot：
    // 计划被删除、或计划时刻被改过，旧记录都会落到下面按快照输出。
    val matchedKeys = slots.mapTo(mutableSetOf()) { it.scheduleId to it.plannedAt }
    val orphanItems = activeLogs.asSequence()
        .filter { (it.scheduleId to it.plannedAt) !in matchedKeys }
        .filter { it.plannedAt.atZone(zone).toLocalDate() == day }
        .mapNotNull { log ->
            // 计划的窗口长度已经无从得知，用计划时刻本身判过期
            val windowPassed = !now.isBefore(log.plannedAt)
            val status = historyStatusOf(log.status, windowPassed) ?: return@mapNotNull null
            HistoryDayItem(
                date = day,
                scheduleId = log.scheduleId,
                medicineId = log.medicineId,
                plannedAt = log.plannedAt,
                doseQtyX10 = log.doseQtyX10,
                status = status,
                delayMinutes = delayOf(status, log.plannedAt, log),
                certain = log.certain
            )
        }
        .toList()

    return (fromSlots + orphanItems).sortedBy { it.plannedAt }
}

/** 记录状态 → 历史口径；返回 null 表示这一条还不该出现在列表里。 */
private fun historyStatusOf(status: DoseStatus, windowPassed: Boolean): HistoryStatus? = when (status) {
    DoseStatus.TAKEN -> HistoryStatus.ON_TIME
    DoseStatus.MISSED -> HistoryStatus.UNCONFIRMED
    DoseStatus.SKIPPED -> HistoryStatus.SKIPPED
    DoseStatus.UNCERTAIN -> HistoryStatus.UNCERTAIN
    // PENDING / DUE 是计算态，窗口结束后按未确认处理
    DoseStatus.PENDING, DoseStatus.DUE -> if (windowPassed) HistoryStatus.UNCONFIRMED else null
}

/** 延迟分钟数只对延迟记录有意义；本版本不再产出 LATE，保留供旧记录换算。 */
private fun delayOf(status: HistoryStatus, plannedAt: Instant, log: DoseLog?): Int? =
    when (status) {
        HistoryStatus.LATE -> log?.delayMinutes ?: log?.actedAt?.let {
            Duration.between(plannedAt, it).toMinutes().toInt()
        }
        else -> null
    }

/** 统计汇总；total 直接取条目数，保证三类之和与应服总次数一致（TC-EXP-09）。 */
fun summarize(items: List<HistoryDayItem>): HistoryCounts = HistoryCounts(
    onTime = items.count { it.status == HistoryStatus.ON_TIME },
    late = items.count { it.status == HistoryStatus.LATE },
    unconfirmed = items.count { it.status == HistoryStatus.UNCONFIRMED },
    uncertain = items.count { it.status == HistoryStatus.UNCERTAIN },
    skipped = items.count { it.status == HistoryStatus.SKIPPED },
    total = items.size
)