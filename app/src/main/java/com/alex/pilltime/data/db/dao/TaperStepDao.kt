package com.alex.pilltime.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.alex.pilltime.data.entity.TaperStep
import kotlinx.coroutines.flow.Flow

@Dao
interface TaperStepDao {

    @Query("SELECT * FROM taper_step WHERE scheduleId = :scheduleId ORDER BY startDate")
    fun observeBySchedule(scheduleId: Long): Flow<List<TaperStep>>

    @Query("SELECT * FROM taper_step WHERE scheduleId = :scheduleId ORDER BY startDate")
    suspend fun getBySchedule(scheduleId: Long): List<TaperStep>

    @Upsert
    suspend fun upsertAll(steps: List<TaperStep>)

    @Query("DELETE FROM taper_step WHERE scheduleId = :scheduleId")
    suspend fun deleteBySchedule(scheduleId: Long)

    /** 备份：导出全部减量步骤。 */
    @Query("SELECT * FROM taper_step")
    suspend fun getAll(): List<TaperStep>

    @Query("DELETE FROM taper_step")
    suspend fun deleteAll()
}