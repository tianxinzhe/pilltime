package com.alex.pilltime.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.alex.pilltime.data.entity.ProfileSettings
import kotlinx.coroutines.flow.Flow

/** 按档案存的设置。缺行即表示未配置，调用方用默认值兜底。 */
@Dao
interface ProfileSettingsDao {

    @Query("SELECT * FROM profile_settings WHERE profileId = :profileId")
    fun observe(profileId: Long): Flow<ProfileSettings?>

    @Query("SELECT * FROM profile_settings WHERE profileId = :profileId")
    suspend fun get(profileId: Long): ProfileSettings?

    @Upsert
    suspend fun upsert(settings: ProfileSettings)

    @Query("DELETE FROM profile_settings WHERE profileId = :profileId")
    suspend fun deleteByProfile(profileId: Long)

    /** 备份：一次导出全部档案的设置。 */
    @Query("SELECT * FROM profile_settings")
    suspend fun getAll(): List<ProfileSettings>

    @Query("DELETE FROM profile_settings")
    suspend fun deleteAll()
}