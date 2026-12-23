package com.alex.pilltime.alarm

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.alex.pilltime.MainActivity
import com.alex.pilltime.R
import com.alex.pilltime.ServiceLocator
import com.alex.pilltime.domain.formatDoseQty
import com.alex.pilltime.ui.reminder.ReminderActivity

/** 有声提醒渠道在系统里的真实状态：用户或 ROM 都能把它改掉，App 改不回来。 */
enum class ReminderChannelState {
    /** 渠道正常：重要性够高且带声音。 */
    OK,

    /** 渠道还在，但被调成静音或降级到不出声。 */
    MUTED,

    /** 渠道被关掉，提醒根本不会弹出。 */
    BLOCKED
}

/**
 * 通知构建与渠道管理。渠道 id 固定，重复创建只更新名称/描述。
 *
 * Android O+ 的渠道一旦创建就不能改声音，所以「有声 / 静音」必须建成两个渠道，
 * 发提醒时按设置选渠道；两个渠道重要性都是 HIGH，静音只是不响铃、不震动。
 *
 * 有声渠道的音频属性用 [AudioAttributes.USAGE_ALARM]：提醒声走闹铃音量，手机调成
 * 振动/静音时照样响。漏听一次吃药提醒的代价太大，不能跟着铃声音量走。
 */
class NotificationHelper(private val context: Context) {

    private val manager = NotificationManagerCompat.from(context)

    /** 每用相同 id 创建，语言变化后名称随之更新；系统不允许降级 importance。 */
    fun ensureChannel() {
        val systemManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        // 旧有声渠道的声音走通知音量，振动模式下听不见，而渠道声音建好就改不了，
        // 只能换新 id 重建；旧渠道删掉，免得系统设置里出现两个「用药提醒」。
        // 注意不能用同一个 id 删了再建：系统会把用户此前的设置原样恢复回来。
        if (systemManager.getNotificationChannel(CHANNEL_REMINDER_LEGACY) != null) {
            systemManager.deleteNotificationChannel(CHANNEL_REMINDER_LEGACY)
        }

        val reminderChannel = NotificationChannel(
            CHANNEL_REMINDER_SOUND,
            context.getString(R.string.notification_channel_reminder_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.notification_channel_reminder_desc)
            enableVibration(true)
            vibrationPattern = VIBRATION_PATTERN
            setSound(reminderTone(), alarmAudioAttributes())
        }

        // 静音渠道：重要性仍为 HIGH 才能弹横幅/全屏，只是不出声不震动。
        // 老用户库里没有这个渠道，首次发提醒时创建即可（重复创建是幂等的）。
        val silentReminderChannel = NotificationChannel(
            CHANNEL_REMINDER_SILENT,
            context.getString(R.string.notification_channel_reminder_silent_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.notification_channel_reminder_silent_desc)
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
        systemManager.createNotificationChannel(silentReminderChannel)
        systemManager.createNotificationChannel(summaryChannel)
    }

    /** 提醒通知：药名 + 剂量，最多列 3 条，超出显示"还有 N 项"。单条与合并多条都走这里。 */
    suspend fun showReminder(group: ReminderGroup) {
        ensureChannel()

        // 声音只由渠道决定（渠道创建后不能改），所以在这里按设置选渠道
        val channelId = channelIdFor(reminderSoundEnabled())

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

        val builder = NotificationCompat.Builder(context, channelId)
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

    /**
     * 立即发一条测试提醒：不带操作按钮、不写任何记录，只为当场确认能不能听到声音。
     * 走的是与真实提醒相同的渠道，所以「试听没声」就等于真提醒也没声。
     */
    suspend fun showSoundTest() {
        ensureChannel()

        val contentIntent = PendingIntent.getActivity(
            context,
            SOUND_TEST_NOTIFICATION_ID,
            Intent(context, MainActivity::class.java),
            PI_FLAGS
        )
        val notification = NotificationCompat.Builder(context, channelIdFor(reminderSoundEnabled()))
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(context.getString(R.string.notification_test_sound_title))
            .setContentText(context.getString(R.string.notification_test_sound_text))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()

        notifySafely(SOUND_TEST_NOTIFICATION_ID, notification)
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
     * 自检有声渠道：渠道的声音与重要性都能被用户（或部分 ROM）在系统设置里改掉，
     * App 改不回来，只能读出来告诉用户去哪儿开。渠道还没建时按正常处理。
     */
    fun soundChannelState(): ReminderChannelState {
        val systemManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = systemManager.getNotificationChannel(CHANNEL_REMINDER_SOUND)
            ?: return ReminderChannelState.OK
        return when {
            channel.importance == NotificationManager.IMPORTANCE_NONE -> ReminderChannelState.BLOCKED
            // LOW/MIN 不出声；声音被清空同样听不见
            (channel.importance < NotificationManager.IMPORTANCE_DEFAULT ||
                channel.sound == null) -> ReminderChannelState.MUTED
            else -> ReminderChannelState.OK
        }
    }

    /** 有声 / 静音各走一个渠道：渠道建好后声音改不了，只能选渠道。 */
    private fun channelIdFor(soundEnabled: Boolean): String =
        if (soundEnabled) CHANNEL_REMINDER_SOUND else CHANNEL_REMINDER_SILENT

    /** 读不到设置时按有声处理：宁可响一声也不要漏提醒。 */
    private suspend fun reminderSoundEnabled(): Boolean = try {
        ServiceLocator.settingsRepository.get().reminderSound
    } catch (_: Exception) {
        true
    }

    /** 提醒铃声：默认通知音取不到时依次退回铃声、闹铃音，不能拿到 null 变成静音渠道。 */
    private fun reminderTone(): Uri =
        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: Settings.System.DEFAULT_NOTIFICATION_URI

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
        /** 有声提醒渠道：闹铃音频属性，振动/静音模式下也会响。 */
        const val CHANNEL_REMINDER_SOUND = "med_reminder_alarm"

        /** 静音提醒渠道：重要性同为 HIGH，但不出声不震动。 */
        const val CHANNEL_REMINDER_SILENT = "med_reminder_silent"

        /** 旧有声渠道 id：声音走通知音量，已废弃，由 [ensureChannel] 删除。 */
        private const val CHANNEL_REMINDER_LEGACY = "med_reminder"

        const val CHANNEL_SUMMARY = "med_summary"

        /** 通知正文最多列出的条目数。 */
        private const val MAX_LINES = 3

        /** 震动节奏：震一下停一下再震两下，比默认单震更容易被注意到。 */
        private val VIBRATION_PATTERN = longArrayOf(0, 500, 300, 500, 300, 500)

        private const val SUMMARY_NOTIFICATION_ID = 0x5A5A5A

        /** 试听提醒声音用的通知 id：与真实提醒、汇总通知都不同，互不覆盖。 */
        private const val SOUND_TEST_NOTIFICATION_ID = 0x5A5A5B

        private val PI_FLAGS =
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

        /** 组通知 id 由稳定 groupKey 推导。 */
        fun notificationIdFor(groupKey: String): Int = groupKey.hashCode() and 0x3FFFFFFF
    }
}
