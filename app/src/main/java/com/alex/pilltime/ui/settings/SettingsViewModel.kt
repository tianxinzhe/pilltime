package com.alex.pilltime.ui.settings

import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.app.NotificationManagerCompat
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alex.pilltime.ServiceLocator
import com.alex.pilltime.alarm.NotificationHelper
import com.alex.pilltime.alarm.ReminderChannelState
import com.alex.pilltime.backup.BackupRepository
import com.alex.pilltime.backup.RestoreResult
import com.alex.pilltime.data.entity.AppSettings
import com.alex.pilltime.data.entity.ProfileSettings
import com.alex.pilltime.domain.MealTimes
import com.alex.pilltime.domain.model.MealType
import java.io.File
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 权限自检状态：正常 / 未授权 / 已关闭 / 建议调整。 */
enum class PermissionState { OK, DENIED, OFF, RECOMMENDED }

/** 提醒相关权限与通知渠道的当前状态。 */
data class PermissionUiState(
    val exactAlarm: PermissionState = PermissionState.OK,
    val notifications: PermissionState = PermissionState.OK,
    val fullScreen: PermissionState = PermissionState.OK,
    val battery: PermissionState = PermissionState.OK,
    /** 有声提醒渠道的系统状态：被静音或关掉时设置页给出可点的提示行。 */
    val reminderChannel: ReminderChannelState = ReminderChannelState.OK
)

/** 操作反馈：一次性提示，界面消费后调 clearNotice 复位。 */
enum class SettingsNotice {
    NONE,
    TEST_SENT,
    INVALID_MINUTES,
    BACKUP_DONE,
    BACKUP_FAILED,
    RESTORE_DONE,
    RESTORE_CORRUPT,
    RESTORE_SCHEMA,
    RESTORE_FAILED
}

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    /** 当前档案的饭点与提醒默认值。 */
    val profileSettings: ProfileSettings = ProfileSettings(profileId = 0),
    val permissions: PermissionUiState = PermissionUiState(),
    val pauseActive: Boolean = false,
    val notice: SettingsNotice = SettingsNotice.NONE
)

/** 用餐时间对应的四个设置字段。 */
enum class MealSlot { BREAKFAST, LUNCH, DINNER, BEDTIME }

/** 可编辑的分钟数设置字段。 */
enum class MinutesField { EARLY, LATE, MERGE }

/**
 * 设置页状态：设置来自 Room Flow，权限状态在每次回到前台时重新检测。
 * 影响排程的修改统一调用 [com.alex.pilltime.alarm.AlarmScheduler.rescheduleAll]。
 */
class SettingsViewModel : ViewModel() {

    private val settingsRepository = ServiceLocator.settingsRepository
    private val alarmScheduler = ServiceLocator.alarmScheduler
    private val context = ServiceLocator.appContext
    private val backupRepository = BackupRepository(context)

    private val noticeFlow = MutableStateFlow(SettingsNotice.NONE)

    // 备份产物是「一次性的界面事件」：分享面板打开后必须被清掉，否则旋转屏幕会重复分享
    private val backupFileFlow = MutableStateFlow<File?>(null)
    val backupFile: StateFlow<File?> = backupFileFlow.asStateFlow()

    /** 备份/恢复耗时较长，用简单开关挡住重复点击。 */
    private var busy = false
    private val permissionFlow = MutableStateFlow(readPermissions())
    // 仅用于触发暂停状态的重新判定
    private val tickFlow = MutableStateFlow(0L)

    @OptIn(ExperimentalCoroutinesApi::class)
    val uiState: StateFlow<SettingsUiState> = settingsRepository.settings
        // 切换档案后自动跟随该档案的设置
        .flatMapLatest { settings ->
            combine(
                settingsRepository.observeProfileSettings(settings.activeProfileId),
                permissionFlow,
                noticeFlow,
                tickFlow
            ) { profileSettings, permissions, notice, _ ->
                SettingsUiState(
                    settings = settings,
                    profileSettings = profileSettings,
                    permissions = permissions,
                    pauseActive = isPauseActive(
                        allPaused = settings.allPaused,
                        pausedUntil = settings.pausedUntil,
                        now = Instant.now()
                    ),
                    notice = notice
                )
            }
        }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState()
    )

    /** 页面回到前台时重新检测权限与暂停状态。 */
    fun refreshPermissions() {
        permissionFlow.value = readPermissions()
        tickFlow.value = System.nanoTime()
    }

    fun clearNotice() {
        noticeFlow.value = SettingsNotice.NONE
    }

    fun setMeal(slot: MealSlot, time: LocalTime) {
        updateProfileSettings { current ->
            when (slot) {
                MealSlot.BREAKFAST -> current.copy(breakfast = time)
                MealSlot.LUNCH -> current.copy(lunch = time)
                MealSlot.DINNER -> current.copy(dinner = time)
                MealSlot.BEDTIME -> current.copy(bedtime = time)
            }
        }
    }

    /** 恢复某个餐次的默认饭点。 */
    fun resetMeal(slot: MealSlot) {
        setMeal(slot, MealTimes.DEFAULT.timeOf(slot.toMealType()))
    }

    fun setQuietStart(time: LocalTime) {
        updateSettings { it.copy(quietStart = time) }
    }

    fun setQuietEnd(time: LocalTime) {
        updateSettings { it.copy(quietEnd = time) }
    }

    /** 分钟数超出 0..720 视为非法，用提示告知用户。 */
    fun setMinutes(field: MinutesField, minutes: Int) {
        if (minutes !in 0..MAX_MINUTES) {
            noticeFlow.value = SettingsNotice.INVALID_MINUTES
            return
        }
        when (field) {
            // 提前/延迟量随用药人变化，写档案级设置
            MinutesField.EARLY -> updateProfileSettings {
                it.copy(defaultEarlyMinutes = minutes)
            }
            MinutesField.LATE -> updateProfileSettings {
                it.copy(defaultLateMinutes = minutes)
            }
            // 合并窗口仍为设备级
            MinutesField.MERGE -> updateSettings {
                it.copy(mergeWindowMinutes = minutes)
            }
        }
    }

    /** 恢复默认提前/延迟分钟；合并窗口为设备级设置，不受影响。 */
    fun resetMinutes(field: MinutesField) {
        when (field) {
            MinutesField.EARLY -> setMinutes(
                MinutesField.EARLY,
                ProfileSettings.DEFAULT_EARLY_MINUTES
            )
            MinutesField.LATE -> setMinutes(
                MinutesField.LATE,
                ProfileSettings.DEFAULT_LATE_MINUTES
            )
            MinutesField.MERGE -> Unit
        }
    }

    /** 暂停 / 恢复全部提醒，随后重排闹钟。 */
    fun setPaused(option: PauseOption) {
        viewModelScope.launch {
            when (option) {
                // 无截止时刻：取消所有提醒，只能手动恢复
                PauseOption.INDEFINITE -> settingsRepository.setPausedIndefinitely()
                // 恢复
                PauseOption.RESUME -> settingsRepository.setPaused(null)
                else -> settingsRepository.setPaused(
                    pauseUntil(Instant.now(), ZoneId.systemDefault(), option)
                )
            }
            alarmScheduler.rescheduleAll()
            tickFlow.value = System.nanoTime()
        }
    }

    /** 安排 1 分钟后的测试提醒。 */
    fun sendTestReminder() {
        viewModelScope.launch {
            alarmScheduler.scheduleTestReminder()
            noticeFlow.value = SettingsNotice.TEST_SENT
        }
    }

    /** 立即试听提醒声音：走与真实提醒相同的渠道，不排闹钟也不写记录。 */
    fun playSoundTest() {
        viewModelScope.launch {
            try {
                NotificationHelper(context).showSoundTest()
            } catch (_: Exception) {
                // 发不出去（通知权限被关等）时不额外提示，权限行已经写明原因
            }
        }
    }

    /** 生成备份文件交给界面分享；失败只给提示，不影响其它状态。 */
    fun createBackup() {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                backupFileFlow.value = backupRepository.createBackup()
                noticeFlow.value = SettingsNotice.BACKUP_DONE
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                noticeFlow.value = SettingsNotice.BACKUP_FAILED
            } finally {
                busy = false
            }
        }
    }

    /** 分享面板已拉起，清掉一次性产物。 */
    fun consumeBackupFile() {
        backupFileFlow.value = null
    }

    /** 用选中的备份替换本地数据；校验失败时本地数据保持不变。 */
    fun restore(uri: Uri) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                noticeFlow.value = when (backupRepository.restore(uri)) {
                    RestoreResult.Success -> SettingsNotice.RESTORE_DONE
                    RestoreResult.Corrupt -> SettingsNotice.RESTORE_CORRUPT
                    RestoreResult.SchemaMismatch -> SettingsNotice.RESTORE_SCHEMA
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 读不到文件（权限、拔卡、投递流中断）统一当作失败提示
                noticeFlow.value = SettingsNotice.RESTORE_FAILED
            } finally {
                busy = false
            }
        }
    }

    /** 提醒是否有声音：只写设置，不动排程，下一条提醒就按新值选渠道。 */
    fun setReminderSound(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setReminderSound(enabled)
        }
    }

    /** 切换应用语言：写设置、重建通知渠道并应用 LocaleList。 */
    fun setLanguage(language: String) {
        viewModelScope.launch {
            settingsRepository.setLanguage(language)
            NotificationHelper(context).ensureChannel()
            val locales = localeTagOrNull(language)
                ?.let { LocaleListCompat.forLanguageTags(it) }
                ?: LocaleListCompat.getEmptyLocaleList()
            AppCompatDelegate.setApplicationLocales(locales)
        }
    }

    /** 修改会影响排程的设置后统一重排。 */
    private fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            settingsRepository.update(transform)
            alarmScheduler.rescheduleAll()
        }
    }

    /** 修改当前档案的设置后同样需要重排：饭点与提醒窗口都会影响时刻。 */
    private fun updateProfileSettings(transform: (ProfileSettings) -> ProfileSettings) {
        viewModelScope.launch {
            settingsRepository.updateProfileSettings(
                settingsRepository.get().activeProfileId,
                transform
            )
            alarmScheduler.rescheduleAll()
        }
    }

    /** 设置页餐次到领域餐次的映射。 */
    private fun MealSlot.toMealType(): MealType = when (this) {
        MealSlot.BREAKFAST -> MealType.BREAKFAST
        MealSlot.LUNCH -> MealType.LUNCH
        MealSlot.DINNER -> MealType.DINNER
        MealSlot.BEDTIME -> MealType.BEDTIME
    }

    private fun readPermissions(): PermissionUiState = PermissionUiState(
        exactAlarm = if (alarmScheduler.canScheduleExactAlarms()) {
            PermissionState.OK
        } else {
            PermissionState.DENIED
        },
        notifications = if (NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            PermissionState.OK
        } else {
            PermissionState.OFF
        },
        fullScreen = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (manager.canUseFullScreenIntent()) PermissionState.OK else PermissionState.DENIED
        } else {
            PermissionState.OK
        },
        battery = if (isIgnoringBatteryOptimizations()) {
            PermissionState.OK
        } else {
            PermissionState.RECOMMENDED
        },
        // 渠道的声音与重要性只能由用户在系统设置里改，这里只负责读出来
        reminderChannel = NotificationHelper(context).soundChannelState()
    )

    private fun isIgnoringBatteryOptimizations(): Boolean {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return powerManager.isIgnoringBatteryOptimizations(context.packageName)
    }

    private companion object {
        /** 提醒提前量、延迟量与合并窗口允许的上限（分钟）。 */
        const val MAX_MINUTES = 720
    }
}