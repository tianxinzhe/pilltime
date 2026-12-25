package com.alex.pilltime.export

import com.alex.pilltime.data.entity.Medicine
import com.alex.pilltime.data.entity.Schedule
import com.alex.pilltime.data.entity.TaperStep
import com.alex.pilltime.domain.specToText
import java.time.LocalDate

/**
 * 计划清单一行 = 一次服药。参照计划页：药名 / 剂量(规格) / 服药时间 / 服药量 / 备注。
 * 一天多次的药拆成多行；备注含重复规则与阶段用药明细。
 */
data class PlanReportRow(
    val name: String,
    /** 规格剂量，如「500 mg」；未填规格时为空串。 */
    val doseSpec: String,
    /** 服药时间：餐前/餐后/随餐/睡前（带分钟）或固定时刻。 */
    val timeText: String,
    /** 每次服药量；阶段用药写「见备注」。 */
    val amountText: String,
    /** 备注：每天/隔天/每周X/每月X号/按需 + 阶段用药日期范围。 */
    val noteText: String
)

/** 用药计划清单所需的全部数据，纯 JVM 可构造，便于单元测试。 */
data class PlanReportData(
    val generatedAt: LocalDate,
    val rows: List<PlanReportRow>,
    /** 用药人档案名；空串表示不画这一行。 */
    val profileName: String = "",
    /** 被排除的停用计划数；大于 0 时报告里补一句说明。 */
    val disabledPlanCount: Int = 0
) {
    /** 计划总条数（每次服药算一条），用于预览卡片。 */
    val planCount: Int get() = rows.size
}

/** 组装结果：没有可列计划（含无药品）的信号，或可直接生成 PDF 的数据。 */
sealed class PlanReportAssembly {
    data object Empty : PlanReportAssembly()
    data class Ready(val data: PlanReportData) : PlanReportAssembly()
}

/** 用药计划清单文案来源，Android 实现在 AndroidReportTextProvider 内。 */
interface PlanReportTextProvider {
    /** 服药时间列：餐前/餐后/随餐/睡前（带分钟）或固定时刻；按需为空串。 */
    fun planTimeLabel(schedule: Schedule): String

    /** 服药量列：每次剂量；阶段用药返回「见备注」。 */
    fun planAmountLabel(schedule: Schedule, doseUnit: String): String

    /** 备注列：重复规则 + 阶段用药日期范围。 */
    fun planNoteLabel(schedule: Schedule, steps: List<TaperStep>, doseUnit: String): String
}

/**
 * 组装用药计划清单：只列启用中的计划，按药名排序、组内按计划 id 排序，一次服药一行。
 * 没有药品或一条启用计划都没有时返回 Empty。
 */
fun assemblePlanReport(
    medicines: List<Medicine>,
    schedulesByMedicine: Map<Long, List<Schedule>>,
    taperStepsBySchedule: Map<Long, List<TaperStep>>,
    texts: PlanReportTextProvider,
    today: LocalDate = LocalDate.now()
): PlanReportAssembly {
    if (medicines.isEmpty()) return PlanReportAssembly.Empty

    val rows = medicines
        .sortedBy { it.name }
        .flatMap { medicine ->
            // 同名不同规格靠规格列区分，与药品页、库存清单口径一致
            val doseSpec = if (medicine.specValue > 0.0 && medicine.specUnit.isNotBlank()) {
                "${specToText(medicine.specValue)} ${medicine.specUnit}"
            } else {
                ""
            }
            schedulesByMedicine[medicine.id].orEmpty()
                .filter { it.enabled }
                .sortedBy { it.id }
                .map { schedule ->
                    PlanReportRow(
                        name = medicine.name,
                        doseSpec = doseSpec,
                        timeText = texts.planTimeLabel(schedule),
                        amountText = texts.planAmountLabel(schedule, medicine.doseUnit),
                        noteText = texts.planNoteLabel(
                            schedule,
                            taperStepsBySchedule[schedule.id].orEmpty(),
                            medicine.doseUnit
                        )
                    )
                }
        }

    if (rows.isEmpty()) return PlanReportAssembly.Empty

    // 只列启用中的计划，但要让读者知道有停用的没列出来
    val disabledCount = medicines.sumOf { medicine ->
        schedulesByMedicine[medicine.id].orEmpty().count { !it.enabled }
    }

    return PlanReportAssembly.Ready(
        PlanReportData(
            generatedAt = today,
            rows = rows,
            disabledPlanCount = disabledCount
        )
    )
}
