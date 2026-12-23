package com.alex.pilltime.ui.settings

import android.app.TimePickerDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.DateFormat
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import com.alex.pilltime.BuildConfig
import com.alex.pilltime.R
import com.alex.pilltime.alarm.NotificationHelper
import com.alex.pilltime.alarm.ReminderChannelState
import com.alex.pilltime.ui.common.SectionCard
import com.alex.pilltime.ui.profile.ActiveProfileChip
import com.alex.pilltime.ui.profile.LocalActiveProfileName
import com.alex.pilltime.ui.theme.PillTimeTheme
import com.alex.pilltime.data.entity.AppSettings
import com.alex.pilltime.data.entity.ProfileSettings
import com.alex.pilltime.domain.MealTimes
import java.io.File
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** 上线前替换为正式隐私政策 URL。 */
private const val PRIVACY_POLICY_URL = "https://example.com/privacy"

/** 时间选择目标：四餐时间或静默时段起止。 */
private sealed interface TimeTarget {
    data class Meal(val slot: MealSlot) : TimeTarget
    data object QuietStart : TimeTarget
    data object QuietEnd : TimeTarget
}

@Composable
fun SettingsRoute(
    onNavigateToLanguage: () -> Unit,
    onNavigateToProfiles: () -> Unit,
    viewModel: SettingsViewModel = viewModel()
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { viewModel.refreshPermissions() }

    // 选中的备份先挂在本地，等用户在确认弹窗里点“恢复”后才真正覆盖数据
    var pendingRestoreUri by remember { mutableStateOf<Uri?>(null) }
    val restoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) pendingRestoreUri = uri }

    // 备份文件生成后立即拉起分享面板；事件消费完清掉，避免重组时重复弹出
    val backupFile by viewModel.backupFile.collectAsState()
    LaunchedEffect(backupFile) {
        backupFile?.let { file ->
            shareBackup(context, file)
            viewModel.consumeBackupFile()
        }
    }

    // 从系统设置返回时重新检测权限状态
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(state.notice) {
        val messageRes = when (state.notice) {
            SettingsNotice.NONE -> null
            SettingsNotice.TEST_SENT -> R.string.settings_test_reminder_toast
            SettingsNotice.INVALID_MINUTES -> R.string.settings_invalid_minutes
            SettingsNotice.BACKUP_DONE -> R.string.settings_backup_done
            SettingsNotice.BACKUP_FAILED -> R.string.settings_backup_failed
            SettingsNotice.RESTORE_DONE -> R.string.settings_restore_done
            SettingsNotice.RESTORE_CORRUPT -> R.string.settings_restore_corrupt
            SettingsNotice.RESTORE_SCHEMA -> R.string.settings_restore_schema
            SettingsNotice.RESTORE_FAILED -> R.string.settings_restore_failed
        }
        if (messageRes != null) {
            Toast.makeText(context, context.getString(messageRes), Toast.LENGTH_SHORT).show()
            viewModel.clearNotice()
        }
    }

    pendingRestoreUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingRestoreUri = null },
            title = { Text(stringResource(R.string.settings_restore_confirm_title)) },
            text = { Text(stringResource(R.string.settings_restore_confirm_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingRestoreUri = null
                        viewModel.restore(uri)
                    }
                ) { Text(stringResource(R.string.settings_restore_confirm_action)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestoreUri = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }

    SettingsScreen(
        state = state,
        onMealChange = viewModel::setMeal,
        onMinutesChange = viewModel::setMinutes,
        onResetMeal = viewModel::resetMeal,
        onResetMinutes = viewModel::resetMinutes,
        onQuietStartChange = viewModel::setQuietStart,
        onQuietEndChange = viewModel::setQuietEnd,
        onPause = viewModel::setPaused,
        onTestReminder = viewModel::sendTestReminder,
        onTestSound = viewModel::playSoundTest,
        onReminderSoundChange = viewModel::setReminderSound,
        onRequestNotificationPermission = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }
        },
        onOpenExactAlarmSettings = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                openSettings(
                    context,
                    Intent(
                        Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        packageUri(context)
                    )
                )
            }
        },
        onOpenNotificationSettings = {
            openSettings(
                context,
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            )
        },
        // 直达有声渠道的系统设置页：渠道声音只能用户自己改，App 改不回来
        onOpenReminderChannelSettings = {
            openSettings(
                context,
                Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    .putExtra(Settings.EXTRA_CHANNEL_ID, NotificationHelper.CHANNEL_REMINDER_SOUND)
            )
        },
        onOpenFullScreenSettings = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                openSettings(
                    context,
                    Intent(
                        Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                        packageUri(context)
                    )
                )
            }
        },
        onOpenAppSettings = {
            openSettings(
                context,
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri(context))
            )
        },
        onOpenPrivacyPolicy = {
            openSettings(context, Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_POLICY_URL)))
        },
        onBackup = viewModel::createBackup,
        // 优先系统识别为 zip，但部分文件管理器不认扩展名，所以放开 */* 兜底
        onRestore = { restoreLauncher.launch(arrayOf("application/zip", "*/*")) },
        onNavigateToLanguage = onNavigateToLanguage,
        onNavigateToProfiles = onNavigateToProfiles
    )
}

/**
 * 设置页。视觉规则：绿色只用于可操作与选中态；区块标题是灰字小标签（非主题色）；
 * 卡片 14dp 圆角、无阴影、细边分层；权限行整行可点 + 箭头，正常态只留一句灰字。
 */
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    onMealChange: (MealSlot, LocalTime) -> Unit,
    onMinutesChange: (MinutesField, Int) -> Unit,
    onResetMeal: (MealSlot) -> Unit,
    onResetMinutes: (MinutesField) -> Unit,
    onQuietStartChange: (LocalTime) -> Unit,
    onQuietEndChange: (LocalTime) -> Unit,
    onPause: (PauseOption) -> Unit,
    onTestReminder: () -> Unit,
    onTestSound: () -> Unit,
    onReminderSoundChange: (Boolean) -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenReminderChannelSettings: () -> Unit,
    onOpenFullScreenSettings: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenPrivacyPolicy: () -> Unit,
    onBackup: () -> Unit,
    onRestore: () -> Unit,
    onNavigateToLanguage: () -> Unit,
    onNavigateToProfiles: () -> Unit
) {
    val context = LocalContext.current
    val settings = state.settings
    // 饭点与提醒默认值读当前档案
    val profileSettings = state.profileSettings
    var timeTarget by remember { mutableStateOf<TimeTarget?>(null) }
    var minutesField by remember { mutableStateOf<MinutesField?>(null) }
    var minutesInput by remember { mutableStateOf("") }

    val locale = context.resources.configuration.locales[0]
    val pauseFormatter = remember(locale) {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withLocale(locale)
    }
    val profileName = LocalActiveProfileName.current
        ?: stringResource(R.string.profile_default_name)

    // 被改过的饭点 / 提前延迟量：决定卡片下方是否显示「恢复默认」，并只重置这些项
    val customizedMeals = remember(profileSettings) {
        buildList {
            if (profileSettings.breakfast != MealTimes.DEFAULT.breakfast) add(MealSlot.BREAKFAST)
            if (profileSettings.lunch != MealTimes.DEFAULT.lunch) add(MealSlot.LUNCH)
            if (profileSettings.dinner != MealTimes.DEFAULT.dinner) add(MealSlot.DINNER)
            if (profileSettings.bedtime != MealTimes.DEFAULT.bedtime) add(MealSlot.BEDTIME)
        }
    }
    val customizedMinutes = remember(profileSettings) {
        buildList {
            if (profileSettings.defaultEarlyMinutes != ProfileSettings.DEFAULT_EARLY_MINUTES) {
                add(MinutesField.EARLY)
            }
            if (profileSettings.defaultLateMinutes != ProfileSettings.DEFAULT_LATE_MINUTES) {
                add(MinutesField.LATE)
            }
        }
    }

    TimePickerLauncher(
        target = timeTarget,
        settings = settings,
        profileSettings = profileSettings,
        onDismiss = { timeTarget = null },
        onPicked = { target, time ->
            when (target) {
                is TimeTarget.Meal -> onMealChange(target.slot, time)
                TimeTarget.QuietStart -> onQuietStartChange(time)
                TimeTarget.QuietEnd -> onQuietEndChange(time)
            }
        }
    )

    minutesField?.let { field ->
        MinutesDialog(
            field = field,
            value = minutesInput,
            onValueChange = { minutesInput = it },
            onConfirm = {
                onMinutesChange(field, minutesInput.toIntOrNull() ?: -1)
                minutesField = null
            },
            onDismiss = { minutesField = null }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
        // 分区之间 12dp：比原来的 16dp 紧一档，首屏能多看到两个区块
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "title") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                // 当前用药人，点进去可切换档案
                ActiveProfileChip(onClick = onNavigateToProfiles)
            }
        }

        // 用药人档案：放在最上面，切换用药人是高频动作
        item(key = "profiles") {
            SettingsSection(stringResource(R.string.settings_profiles)) {
                SettingsCard {
                    // 区块标题已经是「用药人档案」，行标题不再重复一遍
                    SettingRow(
                        title = stringResource(R.string.settings_current_profile),
                        value = profileName,
                        onClick = onNavigateToProfiles
                    )
                }
            }
        }

        if (state.pauseActive) {
            item(key = "pause_banner") {
                PauseBanner(
                    text = settings.pausedUntil?.let {
                        stringResource(
                            R.string.settings_pause_status,
                            pauseFormatter.format(it.atZone(ZoneId.systemDefault()).toLocalDateTime())
                        )
                    } ?: stringResource(R.string.settings_pause_status_indefinite)
                )
            }
        }

        // 暂停全部提醒
        item(key = "pause") {
            SettingsSection(stringResource(R.string.settings_section_pause)) {
                PauseCard(paused = state.pauseActive, onPause = onPause)
            }
        }

        // 提醒方式：只控制声音，静音仍然会弹出提醒
        item(key = "reminder_style") {
            SettingsSection(stringResource(R.string.settings_section_reminder_style)) {
                SettingsCard {
                    ReminderStyleRow(
                        soundOn = settings.reminderSound,
                        onChange = onReminderSoundChange
                    )
                    // 选了有声却被系统掐掉声音时，必须给一条能点的出路，
                    // 否则用户只会觉得「提醒坏了」而不知道去哪儿开
                    if (settings.reminderSound &&
                        state.permissions.reminderChannel != ReminderChannelState.OK
                    ) {
                        RowDivider()
                        PermissionRow(
                            name = stringResource(R.string.settings_reminder_channel_blocked),
                            state = PermissionState.OFF,
                            hint = stringResource(R.string.settings_reminder_channel_blocked_hint),
                            onClick = onOpenReminderChannelSettings
                        )
                    }
                    RowDivider()
                    // 不必等一分钟：当场发一条同渠道的通知，听得到就是好的
                    TestReminderRow(
                        text = stringResource(R.string.settings_test_sound),
                        actionLabel = stringResource(R.string.settings_action_listen),
                        onTestReminder = onTestSound
                    )
                    CardParagraph(stringResource(R.string.settings_reminder_style_hint))
                }
            }
        }

        // 提醒权限自检：先看缺哪项，卡片底部当场试一条
        item(key = "permissions") {
            SettingsSection(stringResource(R.string.settings_section_permissions)) {
                SettingsCard {
                    PermissionRow(
                        name = stringResource(R.string.settings_perm_exact_alarm),
                        state = state.permissions.exactAlarm,
                        onClick = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            onOpenExactAlarmSettings
                        } else {
                            null
                        }
                    )
                    RowDivider()
                    PermissionRow(
                        name = stringResource(R.string.settings_perm_notifications),
                        state = state.permissions.notifications,
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                state.permissions.notifications != PermissionState.OK
                            ) {
                                onRequestNotificationPermission()
                            } else {
                                onOpenNotificationSettings()
                            }
                        }
                    )
                    RowDivider()
                    PermissionRow(
                        name = stringResource(R.string.settings_perm_full_screen),
                        state = state.permissions.fullScreen,
                        hint = stringResource(R.string.settings_full_screen_hint),
                        onClick = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                            onOpenFullScreenSettings
                        } else {
                            null
                        }
                    )
                    RowDivider()
                    PermissionRow(
                        name = stringResource(R.string.settings_perm_battery),
                        state = state.permissions.battery,
                        hint = stringResource(R.string.settings_battery_hint),
                        onClick = onOpenAppSettings
                    )
                    RowDivider()
                    // 检查完当场试一下，"检查 → 试一下"闭环
                    TestReminderRow(
                        text = stringResource(R.string.settings_test_reminder),
                        actionLabel = stringResource(R.string.settings_action_test),
                        onTestReminder = onTestReminder
                    )
                }
            }
        }

        // 提醒默认值
        item(key = "defaults") {
            SettingsSection(stringResource(R.string.settings_section_defaults)) {
                SettingsCard {
                    MinutesRow(
                        title = stringResource(R.string.settings_default_early),
                        value = profileSettings.defaultEarlyMinutes
                    ) {
                        minutesField = MinutesField.EARLY
                        minutesInput = profileSettings.defaultEarlyMinutes.toString()
                    }
                    RowDivider()
                    MinutesRow(
                        title = stringResource(R.string.settings_default_late),
                        value = profileSettings.defaultLateMinutes
                    ) {
                        minutesField = MinutesField.LATE
                        minutesInput = profileSettings.defaultLateMinutes.toString()
                    }
                    RowDivider()
                    MinutesRow(
                        title = stringResource(R.string.settings_merge_window),
                        value = settings.mergeWindowMinutes
                    ) {
                        minutesField = MinutesField.MERGE
                        minutesInput = settings.mergeWindowMinutes.toString()
                    }
                    RowDivider()
                    SettingRow(
                        title = stringResource(R.string.settings_quiet_start),
                        value = formatTime(context, settings.quietStart)
                    ) { timeTarget = TimeTarget.QuietStart }
                    RowDivider()
                    SettingRow(
                        title = stringResource(R.string.settings_quiet_end),
                        value = formatTime(context, settings.quietEnd)
                    ) { timeTarget = TimeTarget.QuietEnd }
                }
                // 合并窗口是设备级设置、没有「默认」概念，这里只恢复提前 / 延迟量
                if (customizedMinutes.isNotEmpty()) {
                    RestoreDefaultButton(onClick = { customizedMinutes.forEach(onResetMinutes) })
                }
            }
        }

        // 用餐时间
        item(key = "meal") {
            SettingsSection(stringResource(R.string.settings_section_meal_times)) {
                SettingsCard {
                    MealRow(
                        title = stringResource(R.string.settings_meal_breakfast),
                        time = profileSettings.breakfast
                    ) { timeTarget = TimeTarget.Meal(MealSlot.BREAKFAST) }
                    RowDivider()
                    MealRow(
                        title = stringResource(R.string.settings_meal_lunch),
                        time = profileSettings.lunch
                    ) { timeTarget = TimeTarget.Meal(MealSlot.LUNCH) }
                    RowDivider()
                    MealRow(
                        title = stringResource(R.string.settings_meal_dinner),
                        time = profileSettings.dinner
                    ) { timeTarget = TimeTarget.Meal(MealSlot.DINNER) }
                    RowDivider()
                    MealRow(
                        title = stringResource(R.string.settings_meal_bedtime),
                        time = profileSettings.bedtime
                    ) { timeTarget = TimeTarget.Meal(MealSlot.BEDTIME) }
                }
                // 有改过的饭点才显示，只重置改过的那几餐
                if (customizedMeals.isNotEmpty()) {
                    RestoreDefaultButton(onClick = { customizedMeals.forEach(onResetMeal) })
                }
            }
        }

        // 语言：只留一行摘要，点进去选
        item(key = "language") {
            SettingsSection(stringResource(R.string.settings_section_language)) {
                SettingsCard {
                    SettingRow(
                        title = stringResource(R.string.settings_section_language),
                        value = stringResource(appLanguageLabelRes(settings.appLanguage)),
                        onClick = onNavigateToLanguage
                    )
                }
            }
        }

        // 数据
        item(key = "data") {
            SettingsSection(stringResource(R.string.settings_section_data)) {
                SettingsCard {
                    SettingRow(
                        title = stringResource(R.string.settings_backup_data),
                        value = null,
                        onClick = onBackup
                    )
                    RowDivider()
                    SettingRow(
                        title = stringResource(R.string.settings_restore_data),
                        value = null,
                        onClick = onRestore
                    )
                }
            }
        }

        // 关于与合规
        item(key = "about") {
            SettingsSection(stringResource(R.string.settings_section_about)) {
                SettingsCard {
                    InfoRow(stringResource(R.string.settings_version, BuildConfig.VERSION_NAME))
                    CardParagraph(stringResource(R.string.settings_medical_disclaimer))
                    RowDivider()
                    SettingRow(
                        title = stringResource(R.string.settings_privacy_policy),
                        value = null,
                        onClick = onOpenPrivacyPolicy
                    )
                    // 药盒识别使用端侧模型，这里明确告知照片与识别过程不离开本机
                    CardParagraph(stringResource(R.string.settings_privacy_local_processing))
                }
            }
        }
    }
}

/**
 * 分区：灰字小标题 + 卡片放在同一个 item 里，列表滚动时不会被拆开。
 * 标题不用主题色：设置页里的绿色只留给可操作与选中态。
 */
@Composable
private fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.8.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp)
        )
        Spacer(modifier = Modifier.height(6.dp))
        content()
    }
}

/**
 * 设置页统一卡面：14dp 圆角、无阴影，靠 surfaceContainerLow 的色差 + 1dp 细边分层。
 * 内部行自带 16dp 左右内边距，分割线才能跟着缩进。
 */
@Composable
internal fun SettingsCardSurface(
    contentPadding: PaddingValues = PaddingValues(0.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    SectionCard(
        shape = RoundedCornerShape(14.dp),
        contentPadding = contentPadding,
        shadowElevation = 0.dp,
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        ),
        content = content
    )
}

/** 分区卡片：行的 16dp 内边距由各行自己带，分割线才能左右缩进。 */
@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    SettingsCardSurface(content = content)
}

/** 卡片内细分割线，与设计稿一致左右各留 16dp。 */
@Composable
private fun RowDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    )
}

/**
 * 设置行：左侧标题，右侧灰色值 + 箭头，整行可点，最小高度 56dp。
 * 标题列按剩余宽度自动换行，值列按内容宽度，长标题（如德语）不会把值挤窄。
 */
@Composable
private fun SettingRow(title: String, value: String?, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        if (value != null) {
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(4.dp))
        Chevron()
    }
}

/** 行尾箭头，纯装饰，不读屏。 */
@Composable
private fun Chevron() {
    Icon(
        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(24.dp)
    )
}

/** 只读信息行（如版本号）：不点也不带箭头，高度降到 44dp，值用灰字。 */
@Composable
private fun InfoRow(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** 卡片内的说明段落：紧贴上一行，底部与卡片竖向留白一致。 */
@Composable
private fun CardParagraph(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
    )
}

@Composable
private fun MealRow(title: String, time: LocalTime, onClick: () -> Unit) {
    SettingRow(
        title = title,
        value = formatTime(LocalContext.current, time),
        onClick = onClick
    )
}

@Composable
private fun MinutesRow(title: String, value: Int, onClick: () -> Unit) {
    SettingRow(
        title = title,
        value = stringResource(R.string.settings_minutes_value, value),
        onClick = onClick
    )
}

/**
 * 提醒方式：两个 FilterChip（有声 / 静音），与全站其他页面同一套 chip 样式，点一下立即生效。
 * 静音只是不出声不震动，提醒本身照旧弹出，因为走的是静音渠道。
 */
@Composable
private fun ReminderStyleRow(soundOn: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ReminderChip(
            label = stringResource(R.string.settings_reminder_sound_on),
            selected = soundOn,
            onClick = { onChange(true) },
            modifier = Modifier.weight(1f)
        )
        ReminderChip(
            label = stringResource(R.string.settings_reminder_sound_off),
            selected = !soundOn,
            onClick = { onChange(false) },
            modifier = Modifier.weight(1f)
        )
    }
}

/** 与全站一致的 FilterChip，只把圆角对齐设置页的 14dp；选中态用 secondaryContainer。 */
@Composable
private fun ReminderChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        label = { Text(text = label) },
        modifier = modifier
    )
}

/** 卡片底部的一行：左边说明、右边文字按钮，用来当场试一下（不描边）。 */
@Composable
private fun TestReminderRow(
    text: String,
    actionLabel: String,
    onTestReminder: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        TextButton(onClick = onTestReminder) {
            Text(
                text = actionLabel,
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

/**
 * 权限行：整行可点（点哪儿都进对应系统页），右侧是状态文字 + 箭头，不再放描边按钮。
 * 说明文字只在异常时出现，正常态不占高度；[onClick] 为 null 表示该系统版本没有对应设置页。
 */
@Composable
private fun PermissionRow(
    name: String,
    state: PermissionState,
    onClick: (() -> Unit)?,
    hint: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = name, style = MaterialTheme.typography.bodyLarge)
            if (hint != null && state != PermissionState.OK) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        PermissionStatusLabel(state)
        if (onClick != null) {
            Spacer(modifier = Modifier.width(2.dp))
            Chevron()
        }
    }
}

/**
 * 权限状态：正常态只留一句灰字，异常态才给淡色底片——
 * 已关闭 / 未授权用 errorContainer，建议调整用 tertiaryContainer。
 */
@Composable
private fun PermissionStatusLabel(state: PermissionState) {
    val scheme = MaterialTheme.colorScheme
    val container: Color? = when (state) {
        PermissionState.OK -> null
        PermissionState.OFF, PermissionState.DENIED -> scheme.errorContainer
        PermissionState.RECOMMENDED -> scheme.tertiaryContainer
    }
    val content = when (state) {
        PermissionState.OK -> scheme.onSurfaceVariant
        PermissionState.OFF, PermissionState.DENIED -> scheme.onErrorContainer
        PermissionState.RECOMMENDED -> scheme.onTertiaryContainer
    }
    val text = permissionStatusText(state)
    if (container == null) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = content
        )
    } else {
        Surface(
            color = container,
            contentColor = content,
            shape = RoundedCornerShape(14.dp)
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }
    }
}

@Composable
private fun permissionStatusText(state: PermissionState): String = when (state) {
    PermissionState.OK -> stringResource(R.string.settings_status_ok)
    PermissionState.DENIED -> stringResource(R.string.settings_status_denied)
    PermissionState.OFF -> stringResource(R.string.settings_status_off)
    PermissionState.RECOMMENDED -> stringResource(R.string.settings_status_recommended)
}

/** 卡片下方右对齐的「恢复默认」。 */
@Composable
private fun RestoreDefaultButton(onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        horizontalArrangement = Arrangement.End
    ) {
        TextButton(
            onClick = onClick,
            modifier = Modifier.heightIn(min = 48.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_action_restore_default),
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

/**
 * 暂停卡：一行两个轻量按钮（暂停 1 小时 / 暂停到今天结束），再加一个整行宽的“取消所有提醒”；
 * 44dp 高、不描边；暂停中在最上方加一个填充「恢复提醒」。
 */
@Composable
private fun PauseCard(paused: Boolean, onPause: (PauseOption) -> Unit) {
    SettingsCardSurface(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
        if (paused) {
            Button(
                onClick = { onPause(PauseOption.RESUME) },
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
            ) {
                Text(
                    text = stringResource(R.string.settings_pause_resume),
                    style = MaterialTheme.typography.labelLarge
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PauseSoftButton(
                text = stringResource(R.string.settings_pause_1h),
                onClick = { onPause(PauseOption.ONE_HOUR) },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
            PauseSoftButton(
                text = stringResource(R.string.settings_pause_today),
                onClick = { onPause(PauseOption.END_OF_TODAY) },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        // 取消所有提醒：不设截止时间，已排的闹钟全部撤掉，之后只能手动恢复
        PauseSoftButton(
            text = stringResource(R.string.settings_pause_off),
            onClick = { onPause(PauseOption.INDEFINITE) },
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/** 轻量按钮：surfaceContainerHigh 底 + onSurface 文字，44dp 高，无描边无阴影。 */
@Composable
private fun PauseSoftButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        elevation = null,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
        modifier = modifier.heightIn(min = 44.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center
        )
    }
}

/** 顶部暂停横幅：提醒当前处于暂停状态及截止时间。 */
@Composable
private fun PauseBanner(text: String) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        )
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Notifications,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
}

@Composable
private fun TimePickerLauncher(
    target: TimeTarget?,
    settings: AppSettings,
    profileSettings: ProfileSettings,
    onDismiss: () -> Unit,
    onPicked: (TimeTarget, LocalTime) -> Unit
) {
    val context = LocalContext.current
    LaunchedEffect(target) {
        val current = target ?: return@LaunchedEffect
        val initial = when (current) {
            is TimeTarget.Meal -> when (current.slot) {
                MealSlot.BREAKFAST -> profileSettings.breakfast
                MealSlot.LUNCH -> profileSettings.lunch
                MealSlot.DINNER -> profileSettings.dinner
                MealSlot.BEDTIME -> profileSettings.bedtime
            }

            TimeTarget.QuietStart -> settings.quietStart
            TimeTarget.QuietEnd -> settings.quietEnd
        }
        TimePickerDialog(
            context,
            { _, hour, minute ->
                onPicked(current, LocalTime.of(hour, minute))
                onDismiss()
            },
            initial.hour,
            initial.minute,
            DateFormat.is24HourFormat(context)
        ).apply {
            setOnDismissListener { onDismiss() }
        }.show()
    }
}

@Composable
private fun MinutesDialog(
    field: MinutesField,
    value: String,
    onValueChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val title = when (field) {
        MinutesField.EARLY -> stringResource(R.string.settings_default_early)
        MinutesField.LATE -> stringResource(R.string.settings_default_late)
        MinutesField.MERGE -> stringResource(R.string.settings_merge_window)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = title) },
        text = {
            Column {
                OutlinedTextField(
                    value = value,
                    onValueChange = { input ->
                        onValueChange(input.filter { it.isDigit() }.take(4))
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.settings_minutes_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.common_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        }
    )
}

private fun formatTime(context: Context, time: LocalTime): String {
    val locale = context.resources.configuration.locales[0]
    val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a"
    return time.format(DateTimeFormatter.ofPattern(pattern, locale))
}

private fun packageUri(context: Context): Uri = Uri.parse("package:${context.packageName}")

private fun openSettings(context: Context, intent: Intent) {
    try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        // 系统没有对应设置页时静默忽略
    }
}

/** 备份文件通过 FileProvider 交给系统分享面板，用户自行选“保存到文件”或发给别人。 */
private fun shareBackup(context: Context, file: File) {
    runCatching {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(send, context.getString(R.string.settings_backup_share_chooser))
        )
    }
}

/**
 * 预览：早饭改过（07:30，卡片下出现「恢复默认」），权限四种状态各占一行，
 * 检查整行可点、状态文字与箭头的布局。不触碰 ServiceLocator / Room。
 */
@Preview(showBackground = true, locale = "zh-rCN", heightDp = 1600)
@Composable
private fun SettingsScreenPreview() {
    val state = SettingsUiState(
        settings = AppSettings(),
        profileSettings = ProfileSettings(profileId = 0, breakfast = LocalTime.of(7, 30)),
        permissions = PermissionUiState(
            exactAlarm = PermissionState.OK,
            notifications = PermissionState.OFF,
            fullScreen = PermissionState.DENIED,
            battery = PermissionState.RECOMMENDED,
            reminderChannel = ReminderChannelState.MUTED
        ),
        pauseActive = false
    )
    CompositionLocalProvider(LocalActiveProfileName provides "默认档案") {
        PillTimeTheme {
            SettingsScreen(
                state = state,
                onMealChange = { _, _ -> },
                onMinutesChange = { _, _ -> },
                onResetMeal = {},
                onResetMinutes = {},
                onQuietStartChange = {},
                onQuietEndChange = {},
                onPause = {},
                onTestReminder = {},
                onTestSound = {},
                onReminderSoundChange = {},
                onRequestNotificationPermission = {},
                onOpenExactAlarmSettings = {},
                onOpenNotificationSettings = {},
                onOpenReminderChannelSettings = {},
                onOpenFullScreenSettings = {},
                onOpenAppSettings = {},
                onOpenPrivacyPolicy = {},
                onBackup = {},
                onRestore = {},
                onNavigateToLanguage = {},
                onNavigateToProfiles = {}
            )
        }
    }
}
