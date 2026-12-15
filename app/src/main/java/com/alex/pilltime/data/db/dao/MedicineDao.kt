package com.alex.pilltime.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.alex.pilltime.data.entity.Medicine
import java.time.Instant
import kotlinx.coroutines.flow.Flow

/**
 * 药品查询一律排除软删除（deletedAt IS NULL），
 * 只有备份导出与「历史/报告解析药名」需要看到已删除的药品。
 */
@Dao
interface MedicineDao {

    @Query(
        "SELECT * FROM medicine WHERE profileId = :profileId AND deletedAt IS NULL ORDER BY name"
    )
    fun observeByProfile(profileId: Long): Flow<List<Medicine>>

    /** 历史 / 报告解析药名用：包含已软删除的药品，否则旧记录会变成空白名字。 */
    @Query("SELECT * FROM medicine WHERE profileId = :profileId ORDER BY name")
    fun observeByProfileIncludingDeleted(profileId: Long): Flow<List<Medicine>>

    @Query("SELECT * FROM medicine WHERE id = :id")
    fun observeById(id: Long): Flow<Medicine?>

    @Query("SELECT * FROM medicine WHERE id = :id")
    suspend fun getById(id: Long): Medicine?

    @Query("SELECT * FROM medicine WHERE profileId = :profileId AND deletedAt IS NULL")
    suspend fun getAllOnce(profileId: Long): List<Medicine>

    /** 档案整档清理与历史解析用：包含已软删除的药品。 */
    @Query("SELECT * FROM medicine WHERE profileId = :profileId")
    suspend fun getAllOnceIncludingDeleted(profileId: Long): List<Medicine>

    /**
     * 同名检查：同一档案内按名称（不区分大小写）查，排除正在编辑的这一条。
     * 必须排除软删除，否则删掉的药会让同名新药永远加不进来。
     */
    @Query(
        "SELECT * FROM medicine WHERE profileId = :profileId AND name = :name COLLATE NOCASE " +
            "AND id != :excludeId AND deletedAt IS NULL LIMIT 1"
    )
    suspend fun findSameName(profileId: Long, name: String, excludeId: Long): Medicine?

    @Upsert
    suspend fun upsert(medicine: Medicine): Long

    /** 软删除：只写标记列，不覆盖整行，避免并发下丢掉别的字段。 */
    @Query("UPDATE medicine SET deletedAt = :deletedAt WHERE id = :id")
    suspend fun markDeleted(id: Long, deletedAt: Instant)

    /** 硬删除：只给「删除档案」与备份恢复清表使用。 */
    @Query("DELETE FROM medicine WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT COUNT(*) FROM medicine WHERE profileId = :profileId AND deletedAt IS NULL")
    suspend fun count(profileId: Long): Int

    /** 备份：跨档案导出全部药品，含已软删除的（备份要完整）。 */
    @Query("SELECT * FROM medicine")
    suspend fun getAll(): List<Medicine>

    /** 恢复前清空本表（子表先删，见 BackupRepository）。 */
    @Query("DELETE FROM medicine")
    suspend fun deleteAll()
}