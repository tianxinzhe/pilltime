package com.alex.pilltime.backup

import com.alex.pilltime.data.entity.AppSettings
import com.alex.pilltime.data.entity.DoseLog
import com.alex.pilltime.data.entity.Medicine
import com.alex.pilltime.data.entity.Profile
import com.alex.pilltime.data.entity.ProfileSettings
import com.alex.pilltime.data.entity.Schedule
import com.alex.pilltime.data.entity.StockChange
import com.alex.pilltime.data.entity.TaperStep

/**
 * 备份内容的内存快照。
 *
 * 备份在文件里的样子（zip 结构、文本编码）只由 [BackupCodec] 关心，
 * 仓库层只在这份快照与 Room 之间搬运，两件事分开才好单测。
 * [appSettings] 是可空的单行表，[createdAt] 为备份生成时刻（epochMilli）。
 */
data class BackupData(
    val createdAt: Long,
    val profiles: List<Profile> = emptyList(),
    val appSettings: AppSettings? = null,
    val profileSettings: List<ProfileSettings> = emptyList(),
    val medicines: List<Medicine> = emptyList(),
    val schedules: List<Schedule> = emptyList(),
    val taperSteps: List<TaperStep> = emptyList(),
    val doseLogs: List<DoseLog> = emptyList(),
    val stockChanges: List<StockChange> = emptyList()
)