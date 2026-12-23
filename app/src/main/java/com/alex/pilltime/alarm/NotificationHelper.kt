package com.alex.pilltime.alarm

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import com.alex.pilltime.MainActivity
import com.alex.pilltime.R
import com.alex.pilltime.ServiceLocator
import com.alex.pilltime.domain.formatDoseQty
import com.alex.pilltime.ui.reminder.ReminderActivity
import kotlinx.coroutines.delay

/**
 * 通知构建与渠道管理。渠道 id 固定，重复创建只更新名称/描述。
 *
 * 提醒渠道只负责“弹出来”（重要性 HIGH，能弹横幅/全屏），**声音和震动由 App 自己播**
 *（[playReminderAlertIfEnabled]）：渠道声音只能填系统进程能读的 URI，
 * 自带的 android.resource:// 系统打不开（日志里连 AudioTrack 都不会起），
 * 而 MIUI 这类 ROM 还会把前台应用的通知声整个压掉，都不如自己播可靠。
 * 自带提示音让“够醒目”不再依赖机型：默认通知音在小米上只有一秒水滴，太轻；
 * 系统闹铃音又往往二十秒还带语音，太吵。
 */
class NotificationHelper(private val context: Context) {

    private val manager = NotificationManagerCompat.from(context)

    /** 每用相同 id 创建，语言变化后名称随之更新；系统不允许降级 importance。 */
    fun ensureChannel() {
        val systemManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        // 提醒渠道只弹声不发声，声音和震动由 App 自己播；
        // 旧的带声渠道逐个删掉，免得系统设置里列出一堆「服药提醒」：
        //   med_reminder / med_reminder_alarm / ..._v2 / ..._v3 / ..._v4
        //   med_reminder_silent —— 当时的“静音渠道”，现在只剩一个渠道
        // 注意不能用同一个 id 删了再建：系统会把用户此前的设置原样恢复回来。
        for (legacy in LEGACY_REMINDER_CHANNELS) {
            if (systemManager.getNotificationChannel(legacy) != null) {
                systemManager.deleteNotificationChannel(legacy)
            }
        }

        val reminderChannel = NotificationChannel(
            CHANNEL_REMINDER,
            context.getString(R.string.notification_channel_reminder_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.notification_channel_reminder_desc)
            // 声音与振动都由 playReminderAlertIfEnabled 直接发起，
            // 渠道再响一次的话同一部手机就响两遍了
            enableVibration(false)
            setSound(null, null)
        }

        val summaryChannel = NotificationChannel(
            CHANNEL_SUMMARY,
            context.getString(R.string.notification_channel_summary_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.notification_channel_summary_desc)
        }

        systemManager.createNotificationChannel(reminderChannel)
        systemManager.createNotificationChannel(summaryChannel)
    }

    /** 提醒通知：药名 + 剂量，最多列 3 条，超出显示"还有 N 项"。单条与合并多条都走这里。 */
    suspend fun showReminder(group: ReminderGroup) {
        ensureChannel()

        val medicineRepository = ServiceLocator.medicineRepository
        val visibleSlots = group.slots.take(MAX_LINES)
        val lines = visibleSlots.map { slot ->
            val medicine = medicineRepository.get(slot.medicineId)
            context.getString(
                R.string.reminder_item_format,
                medicine?.name ?: context.getString(R.string.reminder_unknown_medicine),
                formatDoseQty(slot.doseQtyX10),
                medicine?.doseUnit.orEmpty()
            )
        }
        val body = buildString {
            append(lines.joinToString("\n"))
            val remaining = group.slots.size - visibleSlots.size
            if (remaining > 0) {
                if (isNotEmpty()) append("\n")
                append(context.getString(R.string.notification_more_items, remaining))
            }
        }

        val notificationId = notificationIdFor(group.groupKey)
        val contentIntent = reminderActivityPendingIntent(group, notificationId)

        val builder = NotificationCompat.Builder(context, CHANNEL_REMINDER)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(context.getString(R.string.notification_title_reminder))
            .setContentText(lines.firstOrNull().orEmpty())
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .setFullScreenIntent(contentIntent, true)
            .addAction(
                0,
                context.getString(R.string.notification_action_taken),
                actionPendingIntent(AlarmIntents.ACTION_TAKEN, group, notificationId, 0x10000000)
            )
            .addAction(
                0,
                context.getString(R.string.notification_action_snooze),
                actionPendingIntent(AlarmIntents.ACTION_SNOOZE, group, notificationId, 0x08000000)
            )
            .addAction(
                0,
                context.getString(R.string.notification_action_skip),
                actionPendingIntent(AlarmIntents.ACTION_SKIP, group, notificationId, 0x04000000)
            )

        notifySafely(notificationId, builder.build())
    }

    /** 前台补算汇总通知（独立渠道，默认优先级）。 */
    fun showMissedSummary(count: Int) {
        if (count <= 0) return
        ensureChannel()

        val contentIntent = PendingIntent.getActivity(
            context,
            SUMMARY_NOTIFICATION_ID,
            Intent(context, MainActivity::class.java),
            PI_FLAGS
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_SUMMARY)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(context.getString(R.string.notification_missed_summary_title))
            .setContentText(context.getString(R.string.notification_missed_summary_text, count))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()

        notifySafely(SUMMARY_NOTIFICATION_ID, notification)
    }

    /** 取消某组提醒通知。 */
    fun cancel(groupKey: String) {
        manager.cancel(notificationIdFor(groupKey))
    }

    /**
     * 提醒到了：按闹铃音量播一遍提示音，并用与渠道同样的节奏震一下，整段放完才返回（约 5 秒）。
     * 调用方是闹钟接收器，靠 `goAsync()` 撑住进程，否则进程一回收声音就断了。
     *
     * 有声 / 静音只在这一处判定：静音时直接跳过，通知照样弹。
     */
    suspend fun playReminderAlertIfEnabled() {
        if (!reminderSoundEnabled()) return
        playTone()
        vibrate()
        delay(ALERT_DURATION_MS)
    }

    /** 按闹铃音量播一次打包的提示音（5 秒嘀嘀嘀）。 */
    private fun playTone() {
        try {
            val tone: Ringtone = RingtoneManager.getRingtone(context, reminderTone()) ?: return
            tone.audioAttributes = alarmAudioAttributes()
            tone.play()
        } catch (_: Exception) {
            // 铃声服务异常（部分 ROM 会抛）时不再提示，震动仍是有的
        }
    }

    /**
     * 按渠道同样的节奏震一下。
     *
     * 必须带 USAGE_ALARM：不带用途的 vibrate() 算 USAGE_UNKNOWN，
     * HyperOS/MIUI 会按「触感反馈」开关把它丢掉（日志里是 IGNORED_FOR_SETTINGS），
     * 而设备上的 haptic_feedback_enabled 默认就是关的。
     */
    private fun vibrate() {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager =
                    context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                manager.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            if (!vibrator.hasVibrator()) return
            val effect = VibrationEffect.createWaveform(VIBRATION_PATTERN, -1)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                vibrator.vibrate(
                    effect,
                    VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM)
                )
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(effect, alarmAudioAttributes())
            }
        } catch (_: Exception) {
            // 震动失败不影响提醒本身
        }
    }

    /** 读不到设置时按有声处理：宁可响一声也不要漏提醒。 */
    private suspend fun reminderSoundEnabled(): Boolean = try {
        ServiceLocator.settingsRepository.get().reminderSound
    } catch (_: Exception) {
        true
    }

    /**
     * 提醒铃声：用打包在 res/raw 里的提示音（5 秒、四轮三声短嘀）。
     *
     * 不复用系统铃声：默认通知音在各机型长短不一（小米是 1 秒水滴声，太轻），
     * 闹铃音又往往二十秒还带语音，太吵。自带一段才能控制成“嘀嘀嘀”这种提醒声。
     */
    private fun reminderTone(): Uri =
        "android.resource://${context.packageName}/${R.raw.reminder_tone}".toUri()

    /** 闹铃音频属性：让提醒声走闹铃音量，手机处于振动/静音模式时也听得到。 */
    private fun alarmAudioAttributes(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    private fun notifySafely(id: Int, notification: android.app.Notification) {
        try {
            manager.notify(id, notification)
        } catch (_: SecurityException) {
            // 无通知权限时静默失败，闹钟链路本身仍然有效
        }
    }

    private fun reminderActivityPendingIntent(group: ReminderGroup, requestCode: Int): PendingIntent {
        val intent = AlarmIntents.putGroup(
            Intent(context, ReminderActivity::class.java),
            group
        )
        return PendingIntent.getActivity(context, requestCode, intent, PI_FLAGS)
    }

    private fun actionPendingIntent(
        action: String,
        group: ReminderGroup,
        notificationId: Int,
        requestCodeOffset: Int
    ): PendingIntent {
        val intent = AlarmIntents.putGroup(
            Intent(context, DoseActionReceiver::class.java).setAction(action),
            group
        ).putExtra(AlarmIntents.EXTRA_NOTIFICATION_ID, notificationId)
        return PendingIntent.getBroadcast(
            context,
            notificationId xor requestCodeOffset,
            intent,
            PI_FLAGS
        )
    }

    companion object {
        /** 提醒渠道：重要性 HIGH，只负责弹横幅/全屏，声音与震动由 App 自己播。 */
        const val CHANNEL_REMINDER = "med_reminder_plain"

        /**
         * 旧提醒渠道 id，已废弃，由 [ensureChannel] 删除：
         * med_reminder / med_reminder_alarm / ..._v2 / _v3 / _v4 是历次搬家的带声渠道；
         * med_reminder_silent 是旧的“静音渠道”（现在只剩一个渠道）。
         */
        private val LEGACY_REMINDER_CHANNELS = listOf(
            "med_reminder",
            "med_reminder_alarm",
            "med_reminder_alarm_v2",
            "med_reminder_alarm_v3",
            "med_reminder_alarm_v4",
            "med_reminder_silent"
        )

        /** 提醒提示音的长度（5 秒）加一点余量，等它放完再放进程走。 */
        private const val ALERT_DURATION_MS = 5_200L

        const val CHANNEL_SUMMARY = "med_summary"

        /** 通知正文最多列出的条目数。 */
        private const val MAX_LINES = 3

        /** 震动节奏：震一下停一下再震两下，比默认单震更容易被注意到。 */
        private val VIBRATION_PATTERN = longArrayOf(0, 500, 300, 500, 300, 500)

        private const val SUMMARY_NOTIFICATION_ID = 0x5A5A5A

        private val PI_FLAGS =
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

        /** 组通知 id 由稳定 groupKey 推导。 */
        fun notificationIdFor(groupKey: String): Int = groupKey.hashCode() and 0x3FFFFFFF
    }
}
