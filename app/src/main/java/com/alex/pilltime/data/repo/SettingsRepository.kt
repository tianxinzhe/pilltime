package com.alex.pilltime.data.repo

import com.alex.pilltime.data.db.dao.ProfileSettingsDao
import com.alex.pilltime.data.db.dao.SettingsDao
import com.alex.pilltime.data.entity.AppSettings
import com.alex.pilltime.data.entity.ProfileSettings
import com.alex.pilltime.domain.MealTimes
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * 设置仓库。无数据时使用默认值，不阻塞。
 * 设备级设置来自 app_settings，饭点等按档案的设置来自 profile_settings。
 */
class SettingsRepository(
    private val dao: SettingsDao,
    private val profileSettingsDao: ProfileSettingsDao
) {

    val settings: Flow<AppSettings> = dao.observe().map { it ?: AppSettings() }

    suspend fun get(): AppSettings = dao.get() ?: AppSettings()

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        dao.upsert(transform(get()))
    }

    /** pausedUntil 为空表示恢复；非空表示暂停至该时刻。 */
    suspend fun setPaused(pausedUntil: Instant?) {
        update { it.copy(allPaused = pausedUntil != null, pausedUntil = pausedUntil) }
    }

    /**
     * 取消所有提醒：allPaused 为 true 且不设截止时刻（与 setPaused(null) 的“恢复”区分开）。
     * 这种状态下 AlarmScheduler 不再排任何闹钟，也不会排“暂停到期”闹钟，只能手动恢复。
     */
    suspend fun setPausedIndefinitely() {
        update { it.copy(allPaused = true, pausedUntil = null) }
    }

    suspend fun setActiveProfile(id: Long) {
        update { it.copy(activeProfileId = id) }
    }

    suspend fun setLanguage(tag: String) {
        update { it.copy(appLanguage = tag) }
    }

    /** 提醒是否有声音；下次发提醒时按新值选通知渠道。 */
    suspend fun setReminderSound(enabled: Boolean) {
        update { it.copy(reminderSound = enabled) }
    }

    /** 某个档案的设置；缺行时用默认值兜底。 */
    fun observeProfileSettings(profileId: Long): Flow<ProfileSettings> =
        profileSettingsDao.observe(profileId).map { it ?: ProfileSettings(profileId) }

    /** 某个档案的设置；缺行时直接返回默认值，不在只读路径写库。 */
    suspend fun getProfileSettings(profileId: Long): ProfileSettings =
        profileSettingsDao.get(profileId) ?: ProfileSettings(profileId = profileId)

    suspend fun updateProfileSettings(
        profileId: Long,
        transform: (ProfileSettings) -> ProfileSettings
    ) {
        profileSettingsDao.upsert(transform(getProfileSettings(profileId)))
    }

    /** 当前档案的饭点，供领域层算时刻用。 */
    suspend fun activeMealTimes(): MealTimes =
        getProfileSettings(get().activeProfileId).toMealTimes()
}