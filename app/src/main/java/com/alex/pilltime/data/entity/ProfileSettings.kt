package com.alex.pilltime.data.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.alex.pilltime.domain.MealTimes
import java.time.LocalTime

/**
 * 按用药人档案存的设置：饭点与提醒默认提前/延迟分钟。
 *
 * 这些值随用药人变化，因此从设备级 [AppSettings] 拆出。
 * 静默时段、合并窗口与低库存阈值仍留在设备级 [AppSettings]。
 */
@Entity(tableName = "profile_settings")
data class ProfileSettings(
    @PrimaryKey val profileId: Long,
    val breakfast: LocalTime = MealTimes.DEFAULT.breakfast,
    val lunch: LocalTime = MealTimes.DEFAULT.lunch,
    val dinner: LocalTime = MealTimes.DEFAULT.dinner,
    val bedtime: LocalTime = MealTimes.DEFAULT.bedtime,
    val defaultEarlyMinutes: Int = DEFAULT_EARLY_MINUTES,
    val defaultLateMinutes: Int = DEFAULT_LATE_MINUTES
) {
    fun toMealTimes(): MealTimes = MealTimes(breakfast, lunch, dinner, bedtime)

    companion object {
        /** 默认提前量（分钟），也是设置页判定「默认 / 自定义」的基准。 */
        const val DEFAULT_EARLY_MINUTES = 30

        /** 默认延迟量（分钟）。 */
        const val DEFAULT_LATE_MINUTES = 60
    }
}