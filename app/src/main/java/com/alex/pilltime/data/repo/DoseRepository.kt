package com.alex.pilltime.data.repo

import androidx.room.withTransaction
import com.alex.pilltime.data.db.AppDatabase
import com.alex.pilltime.data.entity.DoseLog
import com.alex.pilltime.data.entity.Schedule
import com.alex.pilltime.data.entity.StockChange
import com.alex.pilltime.domain.MealTimes
import com.alex.pilltime.domain.buildDaySlots
import com.alex.pilltime.domain.canUndo
import com.alex.pilltime.domain.doseQtyX10On
import com.alex.pilltime.domain.isActedAtAcceptable
import com.alex.pilltime.domain.judgeDose
import com.alex.pilltime.domain.model.DoseStatus
import com.alex.pilltime.domain.model.StockReason
import com.alex.pilltime.domain.windowEnd
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow

/** 漏服补算结果：写入条数与涉及日期（升序去重）。 */
data class MissedRecomputeResult(val missedCount: Int, val affectedDates: List<LocalDate>)

/**
 * 服药记录仓库：状态判定、幂等写入与库存扣减/回补在同一事务内完成。
 * 幂等键为 (scheduleId, plannedAt)；饭点时刻改过之后旧记录的 plannedAt 与新 slot 不再相等，
 * 此时回退到「同一计划 + 同一本地日期」匹配，避免同一次服药被写成两条。
 */
class DoseRepository(
    private val db: AppDatabase,
    private val settingsRepository: SettingsRepository
) {

    private val doseLogDao = db.doseLogDao()
    private val medicineDao = db.medicineDao()
    private val scheduleDao = db.scheduleDao()
    private val stockChangeDao = db.stockChangeDao()
    private val taperStepDao = db.taperStepDao()

    /**
     * 确认服用。已存在有效记录时直接返回该条（不重复插入、不重复扣库存）。
     * actedAt 晚于当前 30 分钟以上时拒绝写入并返回 null。
     */
    suspend fun markTaken(
        schedule: Schedule,
        plannedAt: Instant,
        actedAt: Instant = Instant.now(),
        certain: Boolean = true
    ): DoseLog? {
        val now = Instant.now()
        if (!isActedAtAcceptable(actedAt, now)) return null

        return db.withTransaction {
            findActiveLog(schedule.id, plannedAt)?.let { return@withTransaction it }

            val decision = judgeDose(
                plannedAt = plannedAt,
                actedAt = actedAt,
                now = now,
                earlyMinutes = schedule.earlyMinutes,
                lateMinutes = schedule.lateMinutes
            )
            val qtyX10 = doseQtyFor(schedule, plannedAt)
            val log = DoseLog(
                scheduleId = schedule.id,
                medicineId = schedule.medicineId,
                profileId = profileIdOf(schedule.medicineId),
                plannedAt = plannedAt,
                actedAt = actedAt,
                status = decision.status,
                delayMinutes = decision.delayMinutes,
                certain = certain,
                doseQtyX10 = qtyX10
            )
            val saved = log.copy(id = doseLogDao.insert(log))
            deductStock(saved, schedule, qtyX10, actedAt)
            saved
        }
    }

    /** 跳过服药：不写库存流水。 */
    suspend fun markSkipped(
        schedule: Schedule,
        plannedAt: Instant,
        reason: String? = null,
        actedAt: Instant = Instant.now()
    ): DoseLog? = db.withTransaction {
        doseLogDao.findActive(schedule.id, plannedAt)?.let { return@withTransaction it }

        val log = DoseLog(
            scheduleId = schedule.id,
            medicineId = schedule.medicineId,
            profileId = profileIdOf(schedule.medicineId),
            plannedAt = plannedAt,
            actedAt = actedAt,
            status = DoseStatus.SKIPPED,
            reason = reason,
            doseQtyX10 = doseQtyFor(schedule, plannedAt)
        )
        log.copy(id = doseLogDao.insert(log))
    }

    /** 记不清是否服用：certain=false，不写库存流水。 */
    suspend fun markUncertain(
        schedule: Schedule,
        plannedAt: Instant,
        actedAt: Instant = Instant.now()
    ): DoseLog? = db.withTransaction {
        doseLogDao.findActive(schedule.id, plannedAt)?.let { return@withTransaction it }

        val log = DoseLog(
            scheduleId = schedule.id,
            medicineId = schedule.medicineId,
            profileId = profileIdOf(schedule.medicineId),
            plannedAt = plannedAt,
            actedAt = actedAt,
            status = DoseStatus.UNCERTAIN,
            certain = false,
            doseQtyX10 = doseQtyFor(schedule, plannedAt)
        )
        log.copy(id = doseLogDao.insert(log))
    }

    /** 写入漏服。已有有效记录时直接返回该条，不写库存。 */
    suspend fun markMissed(schedule: Schedule, plannedAt: Instant): DoseLog? = db.withTransaction {
        doseLogDao.findActive(schedule.id, plannedAt)?.let { return@withTransaction it }

        val log = DoseLog(
            scheduleId = schedule.id,
            medicineId = schedule.medicineId,
            profileId = profileIdOf(schedule.medicineId),
            plannedAt = plannedAt,
            status = DoseStatus.MISSED,
            certain = true,
            doseQtyX10 = doseQtyFor(schedule, plannedAt)
        )
        log.copy(id = doseLogDao.insert(log))
    }

    /**
     * 把这一次服药改成指定状态：随时可以改，不限制时间窗口。
     * 已有记录先作废（扣过库存则回补），再按新状态写一条，避免同一 slot 出现两条有效记录。
     */
    suspend fun setStatus(
        schedule: Schedule,
        plannedAt: Instant,
        status: DoseStatus,
        at: Instant = Instant.now(),
        certain: Boolean = status != DoseStatus.UNCERTAIN
    ): DoseLog? = db.withTransaction {
        voidActiveLog(schedule.id, plannedAt, at)

        // 快照与扣减用同一个剂量，避免递减计划两头对不上
        val qtyX10 = doseQtyFor(schedule, plannedAt)
        val log = DoseLog(
            scheduleId = schedule.id,
            medicineId = schedule.medicineId,
            profileId = profileIdOf(schedule.medicineId),
            plannedAt = plannedAt,
            actedAt = if (status == DoseStatus.TAKEN) at else null,
            status = status,
            delayMinutes = if (status == DoseStatus.TAKEN) {
                Duration.between(plannedAt, at).toMinutes().toInt()
            } else {
                null
            },
            certain = certain,
            doseQtyX10 = qtyX10
        )
        val saved = log.copy(id = doseLogDao.insert(log))
        if (status == DoseStatus.TAKEN) {
            deductStock(saved, schedule, qtyX10, at)
        }
        saved
    }

    /** 清除记录：变回未服药，状态重新由窗口判定（待服用 / 未确认）。 */
    suspend fun clearLog(
        schedule: Schedule,
        plannedAt: Instant,
        now: Instant = Instant.now()
    ): Boolean = db.withTransaction {
        voidActiveLog(schedule.id, plannedAt, now)
    }

    /** 作废该 slot 的有效记录；确实扣过库存时补一条 UNDO 正向流水。 */
    private suspend fun voidActiveLog(
        scheduleId: Long,
        plannedAt: Instant,
        now: Instant
    ): Boolean {
        val log = findActiveLog(scheduleId, plannedAt) ?: return false
        if (log.voidedAt != null) return false

        doseLogDao.update(log.copy(voidedAt = now))

        if (stockChangeDao.countTakenByRef(log.id) > 0) {
            val schedule = scheduleDao.getById(log.scheduleId)
            if (schedule != null) {
                val qty = doseQtyFor(schedule, log.plannedAt)
                stockChangeDao.insert(
                    StockChange(
                        medicineId = log.medicineId,
                        deltaQtyX10 = qty,
                        reason = StockReason.UNDO,
                        refId = log.id,
                        at = now
                    )
                )
            }
        }
        return true
    }

    suspend fun getActive(scheduleId: Long, plannedAt: Instant): DoseLog? =
        findActiveLog(scheduleId, plannedAt)

    /**
     * 查找与 slot 对应的有效记录：先精确匹配 plannedAt，再回退到同一本地日期。
     * 一个定时计划在同一本地日期最多产生一个 slot，因此回退不会认错记录。
     */
    private suspend fun findActiveLog(
        scheduleId: Long,
        plannedAt: Instant,
        zone: ZoneId = ZoneId.systemDefault()
    ): DoseLog? {
        doseLogDao.findActive(scheduleId, plannedAt)?.let { return it }
        val date = plannedAt.atZone(zone).toLocalDate()
        val from = date.atStartOfDay(zone).toInstant()
        val to = date.plusDays(1).atStartOfDay(zone).toInstant()
        // 与 DoseLogMatcher 口径一致：重复写入时取最新一条
        return doseLogDao.findActiveInRange(scheduleId, from, to).maxByOrNull { it.id }
    }

    fun observeDay(date: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Flow<List<DoseLog>> {
        val from = date.atStartOfDay(zone).toInstant()
        val to = date.plusDays(1).atStartOfDay(zone).toInstant()
        return doseLogDao.observeInRange(from, to)
    }

    fun observeRange(
        from: LocalDate,
        to: LocalDate,
        zone: ZoneId = ZoneId.systemDefault()
    ): Flow<List<DoseLog>> {
        val fromInstant = from.atStartOfDay(zone).toInstant()
        val toInstant = to.plusDays(1).atStartOfDay(zone).toInstant()
        return doseLogDao.observeInRange(fromInstant, toInstant)
    }

    /**
     * 补算漏服：回看 [lookBackDays] 天，对已过窗口且无有效记录的 slot 写入 MISSED。
     * 幂等：已有有效记录（含 MISSED）的 slot 不会被重复插入。
     */
    suspend fun recomputeMissed(
        now: Instant = Instant.now(),
        lookBackDays: Int = 7,
        zone: ZoneId = ZoneId.systemDefault()
    ): MissedRecomputeResult = db.withTransaction {
        val today = now.atZone(zone).toLocalDate()
        val from = today.minusDays(lookBackDays.toLong())
        val schedules = scheduleDao.getAllTimedEnabled()
        val stepsBySchedule = schedules.associate { it.id to taperStepDao.getBySchedule(it.id) }
        // 这里拿的是所有档案的计划，饭点必须按计划所属档案取，不能统一用当前档案
        val profileIdBySchedule = schedules.associate { it.id to profileIdOf(it.medicineId) }
        val mealsByProfile: Map<Long, MealTimes> = profileIdBySchedule.values.toSet()
            .associateWith { profileId ->
                settingsRepository.getProfileSettings(profileId).toMealTimes()
            }
        val schedulesByProfile = schedules.groupBy { profileIdBySchedule.getValue(it.id) }

        val affected = mutableListOf<LocalDate>()
        var missed = 0
        var date = from
        while (!date.isAfter(today)) {
            val slots = schedulesByProfile.flatMap { (profileId, profileSchedules) ->
                buildDaySlots(
                    date,
                    profileSchedules,
                    stepsBySchedule,
                    mealsByProfile.getValue(profileId),
                    zone
                )
            }
            for (slot in slots) {
                if (windowEnd(slot.plannedAt, slot.lateMinutes) > now) continue
                if (findActiveLog(slot.scheduleId, slot.plannedAt, zone) != null) continue

                doseLogDao.insert(
                    DoseLog(
                        scheduleId = slot.scheduleId,
                        medicineId = slot.medicineId,
                        profileId = profileIdOf(slot.medicineId),
                        plannedAt = slot.plannedAt,
                        status = DoseStatus.MISSED,
                        certain = true,
                        // 漏服也记下当时应服的剂量，之后计划被改也还能显示
                        doseQtyX10 = slot.doseQtyX10
                    )
                )
                missed++
                affected += date
            }
            date = date.plusDays(1)
        }
        MissedRecomputeResult(missed, affected.distinct().sorted())
    }

    /**
     * PRN 快捷记录：一次点击即一条 TAKEN。
     * prnMaxPerDay 仅作提示，不阻止写入；库存不足也不阻止。
     */
    suspend fun markPrnTaken(schedule: Schedule, at: Instant = Instant.now()): DoseLog? =
        db.withTransaction {
            val log = DoseLog(
                scheduleId = schedule.id,
                medicineId = schedule.medicineId,
                profileId = profileIdOf(schedule.medicineId),
                plannedAt = at,
                actedAt = at,
                status = DoseStatus.TAKEN,
                delayMinutes = 0,
                certain = true,
                doseQtyX10 = schedule.doseQtyX10
            )
            val saved = log.copy(id = doseLogDao.insert(log))
            deductStock(saved, schedule, schedule.doseQtyX10, at)
            saved
        }

    /** 按计划当天剂量（含递减步骤）扣库存；关闭自动扣减或已扣过则跳过。 */
    private suspend fun deductStock(log: DoseLog, schedule: Schedule, qtyX10: Int, at: Instant) {
        val medicine = medicineDao.getById(schedule.medicineId) ?: return
        if (!medicine.autoDeductStock) return
        if (stockChangeDao.countTakenByRef(log.id) > 0) return

        stockChangeDao.insert(
            StockChange(
                medicineId = log.medicineId,
                deltaQtyX10 = -qtyX10,
                reason = StockReason.TAKEN,
                refId = log.id,
                at = at
            )
        )
    }

    /** PRN 用计划自身剂量，定时计划按计划时刻所在本地日期取递减剂量。 */
    private suspend fun doseQtyFor(schedule: Schedule, plannedAt: Instant): Int =
        if (schedule.isPrn) {
            schedule.doseQtyX10
        } else {
            schedule.doseQtyX10On(
                plannedAt.atZone(ZoneId.systemDefault()).toLocalDate(),
                taperStepDao.getBySchedule(schedule.id)
            )
        }

    private suspend fun profileIdOf(medicineId: Long): Long =
        medicineDao.getById(medicineId)?.profileId ?: 1L
}