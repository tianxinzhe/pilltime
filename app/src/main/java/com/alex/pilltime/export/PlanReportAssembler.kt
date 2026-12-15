package com.alex.pilltime.export

import com.alex.pilltime.data.entity.Medicine
import com.alex.pilltime.data.entity.Schedule
import com.alex.pilltime.data.entity.TaperStep
import com.alex.pilltime.domain.specToText
import java.time.LocalDate

/**
 * 一条计划：规则整句 + 可选的递减说明。
 * 药名与剂量提到 [PlanReportGroup] 上，同一味药的多条计划不再重复。
 */
data class PlanReportLine(
    val ruleText: String,
    /** 递减方案的当前阶段说明，没有递减方案时为 null。 */
    val taperText: String?
) {
    /** PDF 单元格文案：规则整句一行，递减说明另起一行。 */
    val summaryText: String
        get() = if (taperText.isNullOrBlank()) {
            ruleText
        } else {
            ruleText + "\n" + taperText
        }
}

/**
 * 一味药的计划分组：药名、规格剂量与该药的全部启用计划。
 * 分组键是药品 id，同名不同规格的药不会被并到一组。
 */
data class PlanReportGroup(
    val medicineId: Long,
    val name: String,
    /** 规格剂量，如「500 mg」；药品未填规格时为空串。 */
    val doseValue: String,
    /** 应用内预览带标签的剂量文案，如「剂量 500 mg」；无规格时为空串。 */
    val doseText: String,
    val plans: List<PlanReportLine>
)

/** 用药计划清单所需的全部数据，纯 JVM 可构造，便于单元测试。 */
data class PlanReportData(
    val generatedAt: LocalDate,
    val groups: List<PlanReportGroup>,
    /** 用药人档案名；空串表示不画这一行。 */
    val profileName: String = "",
    /** 被排除的停用计划数；大于 0 时报告里补一句说明。 */
    val disabledPlanCount: Int = 0
) {
    /** 计划总条数（不是分组数），用于预览卡片的「计划数」。 */
    val planCount: Int get() = groups.sumOf { it.plans.size }
}

/** 组装结果：没有可列计划（含无药品）的信号，或可直接生成 PDF 的数据。 */
sealed class PlanReportAssembly {
    data object Empty : PlanReportAssembly()
    data class Ready(val data: PlanReportData) : PlanReportAssembly()
}

/** 用药计划清单文案来源，Android 实现在 AndroidReportTextProvider 内。 */
interface PlanReportTextProvider {
    /** 带标签的规格剂量文案，如「剂量 500 mg」。 */
    fun planDose(spec: String): String

    /** 规则整句，与服药记录导出共用同一套回显。 */
    fun ruleText(schedule: Schedule, doseUnit: String): String

    /** 递减说明；未启用递减或没有步骤时返回 null。 */
    fun taperText(
        schedule: Schedule,
        steps: List<TaperStep>,
        doseUnit: String,
        today: LocalDate
    ): String?
}

/**
 * 组装用药计划清单：只列启用中的计划，按药名排序，组内按计划 id 排序，多次导出顺序稳定。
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

    val groups = medicines
        .sortedBy { it.name }
        .mapNotNull { medicine ->
            val plans = schedulesByMedicine[medicine.id].orEmpty()
                .filter { it.enabled }
                .sortedBy { it.id }
                .map { schedule ->
                    PlanReportLine(
                        ruleText = texts.ruleText(schedule, medicine.doseUnit),
                        taperText = texts.taperText(
                            schedule,
                            taperStepsBySchedule[schedule.id].orEmpty(),
                            medicine.doseUnit,
                            today
                        )
                    )
                }
            // 没有启用计划的药品不进列表
            if (plans.isEmpty()) return@mapNotNull null

            // 同名不同规格的药品靠这一行区分，与药品页、库存清单口径一致
            val doseSpec = if (medicine.specValue > 0.0 && medicine.specUnit.isNotBlank()) {
                "${specToText(medicine.specValue)} ${medicine.specUnit}"
            } else {
                ""
            }

            PlanReportGroup(
                medicineId = medicine.id,
                name = medicine.name,
                doseValue = doseSpec,
                doseText = if (doseSpec.isEmpty()) "" else texts.planDose(doseSpec),
                plans = plans
            )
        }

    if (groups.isEmpty()) return PlanReportAssembly.Empty

    // 只列启用中的计划，但要让读者知道有停用的没列出来
    val disabledCount = medicines.sumOf { medicine ->
        schedulesByMedicine[medicine.id].orEmpty().count { !it.enabled }
    }

    return PlanReportAssembly.Ready(
        PlanReportData(
            generatedAt = today,
            groups = groups,
            disabledPlanCount = disabledCount
        )
    )
}