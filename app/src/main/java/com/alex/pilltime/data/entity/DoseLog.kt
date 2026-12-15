package com.alex.pilltime.data.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.alex.pilltime.domain.model.DoseStatus
import java.time.Instant

/**
 * 服药记录。voidedAt 非空表示该条已作废（保留可追溯）。
 */
@Entity(
    tableName = "dose_log",
    indices = [Index(value = ["scheduleId", "plannedAt"]), Index("medicineId"), Index("plannedAt")]
)
data class DoseLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val scheduleId: Long,
    val medicineId: Long,
    val profileId: Long = 1,
    val plannedAt: Instant,
    val actedAt: Instant? = null,
    val status: DoseStatus,
    val delayMinutes: Int? = null,
    val certain: Boolean = true,
    val reason: String? = null,
    val voidedAt: Instant? = null,   // 撤销标记：非空表示该条已作废
    /**
     * 这次服药的剂量快照（最小单位 ×10），0 表示老数据没有记录。
     * 有了快照，计划被改剂量或整个删掉之后，历史记录仍能显示当时的用量。
     * 只能追加在最后：备份按列顺序读写，中间插列会让旧文件整体错位。
     */
    val doseQtyX10: Int = 0
)