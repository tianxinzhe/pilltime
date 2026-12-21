package com.alex.pilltime.data.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.Instant
import java.time.LocalTime

/**
 * 设备级设置（单行表，id 固定为 1）。
 *
 * 只放与用药人无关的设置：合并窗口、静默时段、全局暂停、当前档案、低库存阈值与语言。
 * 饭点与提醒默认提前/延迟分钟随用药人变化，见 [ProfileSettings]。
 */
@Entity(tableName = "app_settings")
data class AppSettings(
    @PrimaryKey val id: Int = 1,
    val mergeWindowMinutes: Int = 10,
    val quietStart: LocalTime = LocalTime.of(22, 0),
    val quietEnd: LocalTime = LocalTime.of(7, 0),
    val allPaused: Boolean = false,
    val pausedUntil: Instant? = null,
    val onboardingDone: Boolean = false,
    val activeProfileId: Long = 1,
    val lowStockDaysThreshold: Int = 7,
    val appLanguage: String = "system",  // system / en / zh-CN / es / pt-BR ...
    /** 提醒是否有声音：true 走有声渠道并朗读，false 走静音渠道且不朗读。 */
    val reminderSound: Boolean = true
)