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
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import com.alex.pilltime.BuildConfig
import com.alex.pilltime.R
import com.alex.pilltime.ui.common.SectionCard
import com.alex.pilltime.ui.common.SectionTitle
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
    onNavigateToExport: () -> Unit,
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
        onLanguageChange = viewModel::setLanguage,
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
        onNavigateToExport = onNavigateToExport,
        onNavigateToProfiles = onNavigateToProfiles
    )
}

/**
 * 设置页。按 Stitch 设计稿：每个分区是「主题色小标题 + 白卡」，
 * 卡内行高至少 56dp，左侧标题、右侧灰色值 + 箭头；权限行右侧是状态 chip + 描边按钮。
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
    onLanguageChange: (String) -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenFullScreenSettings: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenPrivacyPolicy: () -> Unit,
    onBackup: () -> Unit,
    onRestore: () -> Unit,
    onNavigateToExport: () -> Unit,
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
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(key = "title") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                // 当前用药人，点进去可切换档案
                ActiveProfileChip(onClick = onNavigateToProfiles)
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

        // 提醒权限自检
        item(key = "permissions") {
            SettingsSection(stringResource(R.string.settings_section_permissions)) {
                SettingsCard {
                    PermissionRow(
                        name = stringResource(R.string.settings_perm_exact_alarm),
                        state = state.permissions.exactAlarm,
                        actionText = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            stringResource(R.string.settings_action_open)
                        } else {
                            null
                        },
                        onAction = onOpenExactAlarmSettings
                    )
                    RowDivider()
                    PermissionRow(
                        name = stringResource(R.string.settings_perm_notifications),
                        state = state.permissions.notifications,
                        actionText = stringResource(R.string.settings_action_allow),
                        onAction = {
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
                        actionText = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                            stringResource(R.string.settings_action_open)
                        } else {
                            null
                        },
                        onAction = onOpenFullScreenSettings
                    )
                    RowDivider()
                    PermissionRow(
                        name = stringResource(R.string.settings_perm_battery),
                        state = state.permissions.battery,
                        hint = stringResource(R.string.settings_battery_hint),
                        actionText = stringResource(R.string.settings_action_open),
                        onAction = onOpenAppSettings
                    )
                }
            }
        }

        // 测试
        item(key = "test") {
            SettingsSection(stringResource(R.string.settings_section_tools)) {
                SettingsCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.settings_test_reminder),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        ActionOutlinedButton(
                            text = stringResource(R.string.settings_action_test),
                            onClick = onTestReminder
                        )
                    }
                }
            }
        }

        // 暂停全部提醒
        item(key = "pause") {
            SettingsSection(stringResource(R.string.settings_section_pause)) {
                PauseCard(paused = state.pauseActive, onPause = onPause)
            }
        }

        // 用药人档案
        item(key = "profiles") {
            SettingsSection(stringResource(R.string.settings_profiles)) {
                SettingsCard {
                    SettingRow(
                        title = stringResource(R.string.settings_profiles),
                        value = profileName,
                        onClick = onNavigateToProfiles
                    )
                }
            }
        }

        // 语言
        item(key = "language") {
            SettingsSection(stringResource(R.string.settings_section_language)) {
                SettingsCard {
                    appLanguages.forEachIndexed { index, language ->
                        if (index > 0) RowDivider()
                        LanguageRow(
                            label = stringResource(language.labelRes),
                            selected = settings.appLanguage == language.tag
                        ) { onLanguageChange(language.tag) }
                    }
                }
            }
        }

        // 数据
        item(key = "data") {
            SettingsSection(stringResource(R.string.settings_section_data)) {
                SettingsCard {
                    SettingRow(
                        title = stringResource(R.string.settings_export_report),
                        value = null,
                        onClick = onNavigateToExport
                    )
                    RowDivider()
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

/** 分区：主题色小标题 + 卡片放在同一个 item 里，列表滚动时不会被拆开。 */
@Composable
private fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        SectionTitle(text = title)
        Spacer(modifier = Modifier.height(4.dp))
        content()
    }
}

/** 分区卡片：行的 16dp 内边距由各行自己带，分割线才能左右缩进。 */
@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    SectionCard(contentPadding = PaddingValues(0.dp), content = content)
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

/** 只读信息行（如版本号），没有箭头。 */
@Composable
private fun InfoRow(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge
        )
    }
}

/** 卡片内的说明段落：紧贴上一行，底部留 16dp。 */
@Composable
private fun CardParagraph(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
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

/** 语言行：语言名在左，单选钮在右，整行可点。 */
@Composable
private fun LanguageRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        RadioButton(selected = selected, onClick = null)
    }
}

/**
 * 权限行：左侧名称（可带一行说明），右侧状态 chip + 描边操作按钮。
 * 按钮文字为 null 时不显示（系统版本过低没有对应设置页）。
 */
@Composable
private fun PermissionRow(
    name: String,
    state: PermissionState,
    actionText: String?,
    onAction: () -> Unit,
    hint: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = if (hint != null) 12.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = name, style = MaterialTheme.typography.bodyLarge)
            if (hint != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = hint,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        StatusChip(state)
        if (actionText != null) {
            Spacer(modifier = Modifier.width(8.dp))
            ActionOutlinedButton(text = actionText, onClick = onAction)
        }
    }
}

/**
 * 权限状态 chip：正常绿、已关闭灰、建议调整琥珀、未授权红。
 * 琥珀色主题里没有，与其他页面的「待服用」chip 共用同一组深浅色。
 */
@Composable
private fun StatusChip(state: PermissionState) {
    val scheme = MaterialTheme.colorScheme
    val container: Color
    val content: Color
    when (state) {
        PermissionState.OK -> {
            container = scheme.primary.copy(alpha = 0.14f)
            content = scheme.primary
        }

        PermissionState.OFF -> {
            container = scheme.surfaceContainerHigh
            content = scheme.onSurfaceVariant
        }

        PermissionState.RECOMMENDED -> if (isSystemInDarkTheme()) {
            container = Color(0xFF4A2E00)
            content = Color(0xFFFFB77D)
        } else {
            container = Color(0xFFFFF1C2)
            content = Color(0xFF8A4B00)
        }

        PermissionState.DENIED -> {
            container = scheme.errorContainer
            content = scheme.onErrorContainer
        }
    }
    Surface(
        color = container,
        contentColor = content,
        shape = RoundedCornerShape(10.dp)
    ) {
        Text(
            text = permissionStatusText(state),
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun permissionStatusText(state: PermissionState): String = when (state) {
    PermissionState.OK -> stringResource(R.string.settings_status_ok)
    PermissionState.DENIED -> stringResource(R.string.settings_status_denied)
    PermissionState.OFF -> stringResource(R.string.settings_status_off)
    PermissionState.RECOMMENDED -> stringResource(R.string.settings_status_recommended)
}

/** 行内描边按钮（允许 / 打开 / 测试）：主题色描边与文字，8dp 圆角，触控高度 48dp。 */
@Composable
private fun ActionOutlinedButton(text: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = MaterialTheme.colorScheme.primary
        ),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        modifier = Modifier
            .widthIn(min = 76.dp)
            .heightIn(min = 48.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
            maxLines = 2
        )
    }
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
 * 暂停卡：两个并排的描边按钮（暂停 1 小时 / 暂停到今天结束）；
 * 暂停中在最上方加一个实心「恢复提醒」。文字较长时按钮等高、自动换行。
 */
@Composable
private fun PauseCard(paused: Boolean, onPause: (PauseOption) -> Unit) {
    SectionCard(contentPadding = PaddingValues(16.dp)) {
        if (paused) {
            Button(
                onClick = { onPause(PauseOption.RESUME) },
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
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
            PauseOutlineButton(
                text = stringResource(R.string.settings_pause_1h),
                onClick = { onPause(PauseOption.ONE_HOUR) },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
            PauseOutlineButton(
                text = stringResource(R.string.settings_pause_today),
                onClick = { onPause(PauseOption.END_OF_TODAY) },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
        }
    }
}

@Composable
private fun PauseOutlineButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = MaterialTheme.colorScheme.primary
        ),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
        modifier = modifier.heightIn(min = 48.dp)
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
        shape = RoundedCornerShape(16.dp),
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
 * 检查卡片、状态 chip 与行内按钮的布局。不触碰 ServiceLocator / Room。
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
            battery = PermissionState.RECOMMENDED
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
                onLanguageChange = {},
                onRequestNotificationPermission = {},
                onOpenExactAlarmSettings = {},
                onOpenNotificationSettings = {},
                onOpenFullScreenSettings = {},
                onOpenAppSettings = {},
                onOpenPrivacyPolicy = {},
                onBackup = {},
                onRestore = {},
                onNavigateToExport = {},
                onNavigateToProfiles = {}
            )
        }
    }
}
