package com.alex.pilltime.domain

import com.alex.pilltime.data.entity.DoseLog
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * slot 与服药记录的匹配器。
 *
 * 匹配顺序：
 * 1. 精确的 `(scheduleId, plannedAt)`；
 * 2. 回退到同一本地日期的 `(scheduleId, 本地日期)`。
 *
 * 为什么需要回退：饭点时刻可以随时修改，而 slot 的 plannedAt 每次都用**当前**饭点实时推导，
 * 记录里的 plannedAt 却是写入当时的快照。两者一旦不再相等，同一次服药会同时出现
 * 「旧时刻的已记录条目」与「新时刻的待服条目」（孤儿记录 + 重复行）。
 *
 * 回退按日期是安全的：一个定时计划在同一本地日期最多产生一个 slot（PRN 计划不产生 slot，
 * 也不走这条匹配路径），所以 `(scheduleId, 本地日期)` 不会出现歧义。
 */
class DoseLogMatcher(logs: List<DoseLog>, zone: ZoneId = ZoneId.systemDefault()) {

    private val byExactTime: Map<Pair<Long, Instant>, DoseLog>
    private val byLocalDate: Map<Pair<Long, LocalDate>, DoseLog>

    init {
        val active = logs.filter { it.voidedAt == null }
        // 同一次服药可能写入多条（重复提交），一律取最新一条
        byExactTime = active
            .groupBy { it.scheduleId to it.plannedAt }
            .mapValues { (_, entries) -> entries.maxByOrNull { it.id }!! }
        byLocalDate = active
            .groupBy { it.scheduleId to it.plannedAt.atZone(zone).toLocalDate() }
            .mapValues { (_, entries) -> entries.maxByOrNull { it.id }!! }
    }

    /** 与 [slot] 对应的有效记录；没有则返回 null。 */
    fun find(slot: DoseSlot): DoseLog? =
        byExactTime[slot.scheduleId to slot.plannedAt]
            ?: byLocalDate[slot.scheduleId to slot.plannedLocal.toLocalDate()]
}