package com.alex.pilltime.ui.reminder

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.text.format.DateFormat
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.NotificationManagerCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.alex.pilltime.MainActivity
import com.alex.pilltime.R
import com.alex.pilltime.ServiceLocator
import com.alex.pilltime.alarm.AlarmIntents
import com.alex.pilltime.alarm.AlarmScheduler
import com.alex.pilltime.alarm.NotificationHelper
import com.alex.pilltime.alarm.ReminderActions
import com.alex.pilltime.alarm.ReminderGroup
import com.alex.pilltime.domain.displayName
import com.alex.pilltime.domain.formatDoseQty
import com.alex.pilltime.domain.model.DoseStatus
import com.alex.pilltime.ui.text.formatDoseText
import com.alex.pilltime.ui.theme.PillTimeTheme
import com.alex.pilltime.ui.theme.doseStatusStyle
import com.alex.pilltime.util.ImageStore
import com.alex.pilltime.widget.WidgetUpdater
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import java.time.Instant
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 提醒页：全屏沉浸，展示时间、药盒照片、药名与剂量。字号与今日页一致（不再用超大字）。
 * 与今日页一致，按**每个药**单独处理：每药一行状态 chip（已服/跳过/记不清/未服药），
 * 行内即可改这一个药的状态；底部另留「已全部服用 / 稍后提醒 / 关闭」三个整组快捷操作，
 * 顶部「查看今日」可直接进入应用的今日页。
 * 进入时自动 TTS 播报一次；所有操作写库幂等，库存不足只提示不拦截。
 */
class ReminderActivity : AppCompatActivity() {

    private val uiState = mutableStateOf(ReminderUiState())
    private var speaker: ReminderSpeaker? = null
    private var group: ReminderGroup? = null
    private var notificationId: Int = -1
    private var loadJob: Job? = null

    /** 防重复提交：写库期间置位，协程结束才复位。 */
    private var actionInFlight = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        hideSystemBars()
        speaker = ReminderSpeaker(this)

        setContent {
            PillTimeTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    ReminderScreen(
                        state = uiState.value,
                        onTakenAll = ::onTakenAll,
                        onSnooze = ::onSnooze,
                        onDismiss = ::onDismiss,
                        onOpenToday = ::openToday,
                        onItemStatus = ::onItemStatus,
                        onClose = ::finish
                    )
                }
            }
        }

        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onDestroy() {
        loadJob?.cancel()
        speaker?.release()
        speaker = null
        super.onDestroy()
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    /** 解析 extras 并刷新界面；数据缺失时展示兜底页，允许关闭。 */
    private fun handleIntent(intent: Intent?) {
        val parsed = AlarmIntents.readGroup(intent)
        if (parsed == null || parsed.slots.isEmpty()) {
            group = null
            loadJob?.cancel()
            uiState.value = ReminderUiState(loading = false, invalid = true)
            return
        }

        group = parsed
        notificationId = intent?.getIntExtra(AlarmIntents.EXTRA_NOTIFICATION_ID, -1)
            ?.takeIf { it >= 0 }
            ?: NotificationHelper.notificationIdFor(parsed.groupKey)

        actionInFlight = false
        uiState.value = ReminderUiState(loading = true)
        loadJob?.cancel()
        loadJob = lifecycleScope.launch {
            val loaded = try {
                loadUi(parsed)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (loaded == null) {
                uiState.value = ReminderUiState(loading = false, invalid = true)
                return@launch
            }
            uiState.value = loaded
            // 静音时页面本身也不能出声：语音朗读同样只在有声时播报
            if (reminderSoundEnabled()) speakReminder(loaded)
        }
    }

    /** 读不到设置时按有声处理，与通知渠道的选择保持一致。 */
    private suspend fun reminderSoundEnabled(): Boolean = try {
        ServiceLocator.settingsRepository.get().reminderSound
    } catch (_: Exception) {
        true
    }

    private suspend fun loadUi(reminderGroup: ReminderGroup): ReminderUiState {
        val lines = ReminderContent.lines(
            slots = reminderGroup.slots.map { slot ->
                val medicine = ServiceLocator.medicineRepository.get(slot.medicineId)
                ReminderSlotText(
                    medicineName = medicine?.displayName(),
                    doseQtyX10 = slot.doseQtyX10,
                    doseUnit = medicine?.doseUnit.orEmpty()
                )
            },
            unknownName = getString(R.string.reminder_unknown_medicine),
            formatDose = { qtyX10, doseUnit ->
                if (doseUnit.isBlank()) {
                    formatDoseQty(qtyX10)
                } else {
                    formatDoseText(this, qtyX10, doseUnit)
                }
            }
        )

        val items = reminderGroup.slots.mapIndexed { index, slot ->
            val medicine = ServiceLocator.medicineRepository.get(slot.medicineId)
            // 测试提醒 scheduleId 为 0，取不到计划：只展示，不给可写的状态选项
            val schedule = if (slot.scheduleId > 0L) {
                ServiceLocator.scheduleRepository.getById(slot.scheduleId)
            } else {
                null
            }
            val status = if (schedule != null) {
                ServiceLocator.doseRepository.getActive(slot.scheduleId, slot.plannedAt)?.status
                    ?: DoseStatus.DUE
            } else {
                DoseStatus.DUE
            }
            val lowStock = medicine != null &&
                ServiceLocator.stockRepository.currentStock(medicine.id) <= 0
            ReminderItemUi(
                line = lines[index],
                scheduleId = slot.scheduleId,
                plannedAt = slot.plannedAt,
                imagePath = medicine?.imagePath,
                status = status,
                actionable = schedule != null,
                lowStock = lowStock
            )
        }

        val timeFormat = DateFormat.getTimeFormat(this)
        return ReminderUiState(
            loading = false,
            timeText = ReminderContent.timeText(reminderGroup.triggerAt) { instant ->
                timeFormat.format(Date.from(instant))
            },
            items = items
        )
    }

    private fun speakReminder(state: ReminderUiState) {
        if (state.items.isEmpty()) return
        val text = ReminderContent.spokenText(
            lines = state.items.map { it.line },
            itemFormat = { name, dose -> getString(R.string.tts_item_format, name, dose) },
            separator = getString(R.string.tts_item_separator),
            template = { items -> getString(R.string.tts_reminder_text, items) }
        )
        speaker?.speak(text, resources.configuration.locales[0])
    }

    /**
     * 改单个药的状态：[status] 为 null 表示清除记录（未服药）。
     * 只写这一个 slot，行内即时刷新，不关闭页面——用户还要处理别的药。
     */
    private fun onItemStatus(item: ReminderItemUi, status: DoseStatus?) {
        if (actionInFlight || !item.actionable) return
        actionInFlight = true
        lifecycleScope.launch {
            try {
                val schedule = ServiceLocator.scheduleRepository.getById(item.scheduleId)
                if (schedule != null) {
                    if (status == null) {
                        ServiceLocator.doseRepository.clearLog(schedule, item.plannedAt)
                    } else {
                        ServiceLocator.doseRepository.setStatus(schedule, item.plannedAt, status)
                    }
                    WidgetUpdater.refreshAll(applicationContext)
                    val refreshed = ServiceLocator.doseRepository
                        .getActive(item.scheduleId, item.plannedAt)?.status ?: DoseStatus.DUE
                    uiState.value = uiState.value.copy(
                        items = uiState.value.items.map {
                            if (it.scheduleId == item.scheduleId && it.plannedAt == item.plannedAt) {
                                it.copy(status = refreshed)
                            } else {
                                it
                            }
                        }
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // 写库失败保持原状态，允许重试
            } finally {
                actionInFlight = false
            }
        }
    }

    /** 已全部服用：整组写 TAKEN → 取消通知 → 重排下一组 → 关闭。 */
    private fun onTakenAll() = runRecordAction { current -> ReminderActions.markTaken(current) }

    /** 整组写库后关闭页面（仅「已全部服用」走这里）。 */
    private fun runRecordAction(action: suspend (ReminderGroup) -> Unit) {
        val current = group ?: return
        if (actionInFlight) return
        actionInFlight = true
        uiState.value = uiState.value.copy(submitting = true)

        lifecycleScope.launch {
            try {
                action(current)
                cancelNotification()
                AlarmScheduler(applicationContext).rescheduleAll()
                finish()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                actionInFlight = false
                uiState.value = uiState.value.copy(submitting = false)
            }
        }
    }

    /** 稍后提醒：不写记录；独立排程，调用 rescheduleAll 反而会取消它。 */
    private fun onSnooze() {
        val current = group ?: return
        if (actionInFlight) return
        actionInFlight = true
        uiState.value = uiState.value.copy(submitting = true)
        AlarmScheduler(applicationContext).scheduleSnooze(current, SNOOZE_MINUTES)
        cancelNotification()
        finish()
    }

    /** 关闭：取消当前通知并重排下一组提醒；未处理的药仍由判定闹钟到点记漏服。 */
    private fun onDismiss() {
        if (actionInFlight) return
        actionInFlight = true
        lifecycleScope.launch {
            try {
                cancelNotification()
                AlarmScheduler(applicationContext).rescheduleAll()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // 重排失败也要让用户能关掉页面
            } finally {
                finish()
            }
        }
    }

    /** 查看今日：清栈启动 MainActivity（起始页即今日），并关掉提醒页。 */
    private fun openToday() {
        cancelNotification()
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        finish()
    }

    private fun cancelNotification() {
        val id = notificationId
        if (id >= 0) {
            NotificationManagerCompat.from(applicationContext).cancel(id)
        }
    }

    private companion object {
        const val SNOOZE_MINUTES = 10L
    }
}

private data class ReminderItemUi(
    val line: ReminderLine,
    val scheduleId: Long,
    val plannedAt: Instant,
    val imagePath: String?,
    val status: DoseStatus,
    /** 计划仍存在才给可写的状态选项；测试提醒/已删计划只展示。 */
    val actionable: Boolean,
    val lowStock: Boolean
)

private data class ReminderUiState(
    val loading: Boolean = true,
    val invalid: Boolean = false,
    val submitting: Boolean = false,
    val timeText: String = "",
    val items: List<ReminderItemUi> = emptyList()
) {
    /** 还有可确认的待服用项时，「已全部服用」才有意义。 */
    val anyDue: Boolean
        get() = items.any {
            it.actionable && (it.status == DoseStatus.DUE || it.status == DoseStatus.MISSED)
        }
    val anyLowStock: Boolean get() = items.any { it.lowStock }
}

@Composable
private fun ReminderScreen(
    state: ReminderUiState,
    onTakenAll: () -> Unit,
    onSnooze: () -> Unit,
    onDismiss: () -> Unit,
    onOpenToday: () -> Unit,
    onItemStatus: (ReminderItemUi, DoseStatus?) -> Unit,
    onClose: () -> Unit
) {
    when {
        state.loading -> LoadingContent()
        state.invalid -> InvalidContent(onClose = onClose)
        else -> ReminderContentColumn(
            state = state,
            onTakenAll = onTakenAll,
            onSnooze = onSnooze,
            onDismiss = onDismiss,
            onOpenToday = onOpenToday,
            onItemStatus = onItemStatus
        )
    }
}

@Composable
private fun LoadingContent() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

@Composable
private fun InvalidContent(onClose: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = stringResource(R.string.reminder_invalid_data),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = onClose,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
        ) {
            Text(text = stringResource(R.string.reminder_close), style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun ReminderContentColumn(
    state: ReminderUiState,
    onTakenAll: () -> Unit,
    onSnooze: () -> Unit,
    onDismiss: () -> Unit,
    onOpenToday: () -> Unit,
    onItemStatus: (ReminderItemUi, DoseStatus?) -> Unit
) {
    val context = LocalContext.current
    val keyguard = remember(context) {
        context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 16.dp)
        ) {
        // 时刻卡片：大号时刻 + 「共 N 种药品」副标题，比裸文字更醒目
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = state.timeText,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.medicine_list_count, state.items.size),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(12.dp))

        for (item in state.items) {
            ReminderItemCard(item = item, onItemStatus = onItemStatus)
            Spacer(Modifier.height(12.dp))
        }

        if (state.anyLowStock) {
            LowStockNotice()
            Spacer(Modifier.height(12.dp))
        }

        Button(
            onClick = onTakenAll,
            enabled = !state.submitting && state.anyDue,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
        ) {
            if (state.submitting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 3.dp,
                    color = LocalContentColor.current
                )
                Spacer(Modifier.width(12.dp))
            }
            Text(
                text = stringResource(R.string.reminder_screen_all_taken),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center
            )
        }

        Spacer(Modifier.height(12.dp))
        // 次操作并排：稍后提醒（描边）+ 关闭（文字），不再各占一整行
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onSnooze,
                enabled = !state.submitting,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 52.dp)
            ) {
                Text(
                    text = stringResource(R.string.notification_action_snooze),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center
                )
            }
            OutlinedButton(
                onClick = onDismiss,
                enabled = !state.submitting,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 52.dp)
            ) {
                Text(
                    text = stringResource(R.string.reminder_close),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        // 去今日页：底部说明用途的文字链接，比右上角裸文字更自然
        TextButton(
            onClick = onOpenToday,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = stringResource(R.string.reminder_manage_in_today),
                style = MaterialTheme.typography.labelLarge
            )
            Spacer(Modifier.width(4.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
        }
        }
        // 底部广告横幅：仅设备解锁时展示（锁屏不展示广告，符合 AdMob 政策）；
        // 无填充时高度收为 0，不留空白。当前无网络权限不会出广告（骨架）。
        if (!keyguard.isKeyguardLocked) {
            ReminderAdBanner(modifier = Modifier.fillMaxWidth())
        }
    }
}

/** 提醒页底部横幅广告位 ID：Google 测试 ID，上线前替换为正式 ID。 */
private const val BANNER_AD_UNIT_ID = "ca-app-pub-3940256099942544/6300978111"

/**
 * 底部自适应横幅。用 [AndroidView] 包 [AdView]；自适应尺寸按可用宽度计算。
 * 加载成功才占高，失败/无填充时高度收为 0，不留空白。
 */
@Composable
private fun ReminderAdBanner(modifier: Modifier = Modifier) {
    var loaded by remember { mutableStateOf(false) }
    val widthDp = (LocalConfiguration.current.screenWidthDp - 32).coerceAtLeast(1)
    AndroidView(
        modifier = if (loaded) {
            modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        } else {
            modifier.height(0.dp)
        },
        factory = { ctx ->
            AdView(ctx).apply {
                adUnitId = BANNER_AD_UNIT_ID
                setAdSize(
                    AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(ctx, widthDp)
                )
                adListener = object : AdListener() {
                    override fun onAdLoaded() {
                        loaded = true
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
                        loaded = false
                    }
                }
                loadAd(AdRequest.Builder().build())
            }
        }
    )
}

/** 一个药一张卡：照片 + 药名 + 剂量 + 当前状态 chip，下面一排只作用于这一个药的状态选项。字号同今日页。 */
@Composable
private fun ReminderItemCard(
    item: ReminderItemUi,
    onItemStatus: (ReminderItemUi, DoseStatus?) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MedicinePhoto(
                    imagePath = item.imagePath,
                    medicineName = item.line.medicineName,
                    description = stringResource(
                        R.string.cd_medicine_photo, item.line.medicineName
                    ),
                    size = 48.dp
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.line.medicineName,
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Text(
                        text = item.line.doseText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                StatusChip(status = item.status)
            }
            // 计划已删/测试提醒只展示，不摆一排点了没反应的按钮
            if (item.actionable) {
                Spacer(Modifier.height(10.dp))
                StatusSelector(item = item, onItemStatus = onItemStatus)
            }
        }
    }
}

/** 当前状态 chip：配色与字号复用今日页（[doseStatusStyle] + labelMedium）。 */
@Composable
private fun StatusChip(status: DoseStatus) {
    val style = doseStatusStyle(status)
    Surface(
        color = style.container,
        contentColor = style.content,
        shape = RoundedCornerShape(10.dp),
        border = style.border?.let { BorderStroke(1.dp, it) }
    ) {
        Text(
            text = statusText(status),
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun statusText(status: DoseStatus): String = stringResource(
    when (status) {
        DoseStatus.TAKEN -> R.string.today_status_taken
        DoseStatus.SKIPPED -> R.string.today_status_skipped
        DoseStatus.UNCERTAIN -> R.string.today_status_uncertain
        DoseStatus.MISSED -> R.string.today_status_missed
        DoseStatus.PENDING -> R.string.today_status_pending
        DoseStatus.DUE -> R.string.today_status_due
    }
)

/** 四个可行状态一字排开，当前状态高亮；窄屏或长语言下自动换行。只改这一个药。 */
@Composable
private fun StatusSelector(
    item: ReminderItemUi,
    onItemStatus: (ReminderItemUi, DoseStatus?) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        StatusOption(
            label = stringResource(R.string.notification_action_taken),
            selected = item.status == DoseStatus.TAKEN,
            selectedContainer = scheme.primary,
            selectedContent = scheme.onPrimary,
            onClick = { onItemStatus(item, DoseStatus.TAKEN) }
        )
        StatusOption(
            label = stringResource(R.string.notification_action_skip),
            selected = item.status == DoseStatus.SKIPPED,
            selectedContainer = scheme.outline,
            selectedContent = scheme.surface,
            onClick = { onItemStatus(item, DoseStatus.SKIPPED) }
        )
        StatusOption(
            label = stringResource(R.string.today_action_uncertain),
            selected = item.status == DoseStatus.UNCERTAIN,
            selectedContainer = scheme.tertiary,
            selectedContent = scheme.onTertiary,
            onClick = { onItemStatus(item, DoseStatus.UNCERTAIN) }
        )
        StatusOption(
            label = stringResource(R.string.today_status_not_taken),
            // 没有记录（待服用/未确认）就是「未服药」
            selected = item.status == DoseStatus.DUE ||
                item.status == DoseStatus.MISSED ||
                item.status == DoseStatus.PENDING,
            selectedContainer = scheme.surfaceContainerHighest,
            selectedContent = scheme.onSurfaceVariant,
            onClick = { onItemStatus(item, null) }
        )
    }
}

/** 单个状态选项：选中填色，未选中描边；字号同今日页 labelMedium，触控区括到 34dp。 */
@Composable
private fun StatusOption(
    label: String,
    selected: Boolean,
    selectedContainer: Color,
    selectedContent: Color,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (selected) selectedContainer else scheme.surfaceContainerLowest,
        contentColor = if (selected) selectedContent else scheme.onSurfaceVariant,
        border = if (selected) null else BorderStroke(1.dp, scheme.outlineVariant),
        modifier = Modifier.heightIn(min = 34.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

/** 有药盒照片显示圆角图，无图或加载失败显示首字圆形占位。 */
@Composable
private fun MedicinePhoto(
    imagePath: String?,
    medicineName: String,
    description: String,
    size: Dp
) {
    val bitmap by produceState<Bitmap?>(initialValue = null, imagePath) {
        value = if (imagePath.isNullOrBlank()) {
            null
        } else {
            withContext(Dispatchers.IO) {
                runCatching { ImageStore.loadImage(imagePath) }.getOrNull()
            }
        }
    }

    val loaded = bitmap
    if (loaded != null) {
        Image(
            bitmap = loaded.asImageBitmap(),
            contentDescription = description,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(12.dp))
        )
    } else {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = medicineName.take(1),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
}

/** 库存不足只提示，不禁用确认按钮。 */
@Composable
private fun LowStockNotice() {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Warning,
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = stringResource(R.string.today_stock_empty),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
        }
    }
}


