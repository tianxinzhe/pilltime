package com.alex.pilltime.data.repo

import androidx.room.withTransaction
import com.alex.pilltime.data.db.AppDatabase
import com.alex.pilltime.data.entity.Medicine
import java.time.Instant
import kotlinx.coroutines.flow.Flow

/**
 * 药品仓库。本轮只覆盖基础增删查；规则一句话、剩余量等展示逻辑下一轮实现。
 */
class MedicineRepository(private val db: AppDatabase) {

    private val dao = db.medicineDao()

    fun observeMedicines(profileId: Long): Flow<List<Medicine>> = dao.observeByProfile(profileId)

    /** 含已软删除的药品，只给历史 / 报告解析药名用。 */
    fun observeMedicinesIncludingDeleted(profileId: Long): Flow<List<Medicine>> =
        dao.observeByProfileIncludingDeleted(profileId)

    fun observeMedicine(id: Long): Flow<Medicine?> = dao.observeById(id)

    suspend fun get(id: Long): Medicine? = dao.getById(id)

    /** 同一档案里是否已有同名药品（不区分大小写），排除正在编辑的 [excludeId]。 */
    suspend fun findSameName(profileId: Long, name: String, excludeId: Long): Medicine? =
        dao.findSameName(profileId, name, excludeId)

    suspend fun save(medicine: Medicine): Long = dao.upsert(medicine)

    /**
     * 删除药品：只打删除标记，药品行留在表里。
     *
     * 因此外键级联不会再触发，计划必须显式删除（taper_step 随计划级联）；
     * dose_log 与 stock_change 刻意保留——历史页、库存流水和服药记录 PDF 都要靠它们，
     * 药名与剂量单位也从保留的药品行里查。图片文件同样保留，历史行还要显示缩略图。
     */
    suspend fun delete(id: Long) {
        db.withTransaction {
            dao.markDeleted(id, Instant.now())
            db.scheduleDao().deleteByMedicine(id)
        }
    }
}