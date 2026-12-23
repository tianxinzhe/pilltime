package com.alex.pilltime.ui.today

import com.alex.pilltime.data.entity.AppSettings
import com.alex.pilltime.data.entity.DoseLog
import com.alex.pilltime.data.entity.Medicine
import com.alex.pilltime.data.entity.Schedule
import com.alex.pilltime.data.entity.TaperStep
import com.alex.pilltime.domain.DoseLogMatcher
import com.alex.pilltime.domain.MealTimes
import com.alex.pilltime.domain.aggregateSlots
import com.alex.pilltime.domain.buildDaySlots
import com.alex.pilltime.ui.history.DOSE_UNKNOWN_TEXT
import com.alex.pilltime.domain.canUndo
import com.alex.pilltime.domain.displayName
import com.alex.pilltime.domain.doseQtyX10On
import com.alex.pilltime.domain.isLowStock
import com.alex.pilltime.domain.judgeDose
import com.alex.pilltime.domain.model.DoseStatus
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 今日服药单的界面状态。本文件只做纯数据映射，不依赖 android.*，便于 JVM 单元测试。
 */
data class TodayUiState(
    val loading: Boolean = true,
    val dateText: String = "",
    /** 正在查看的日期，界面的前后翻页基于它。 */
    val selectedDate: LocalDate = LocalDate.now(),
    /** 是否是今天：不是今天时给出"回到今天"入口。 */
    val isToday: Boolean = true,
    /** 未来日期只供预览，不允许标记服药。 */
    val isFuture: Boolean = false,
    /** 星期几的短文案，和日期一起显示，帮老人确认今天是哪天。 */
    val weekdayText: String = "",
    val groups: List<TodayGroupUi> = emptyList(),
    val prn: List<PrnUi> = emptyList(),
    val notDueToday: List<NotDueUi> = emptyList(),
    val takenCount: Int = 0,
    val totalCount: Int = 0,
    val missedSummary: Int = 0,
    val exactAlarmDegraded: Boolean = false,
    val notificationsDisabled: Boolean = false,
    val paused: Boolean = false,
    /** 有没有启用中的计划，决定今日是否有分组可渲染。 */
    val hasAnyPlan: Boolean = true,
    /** 有没有任何药品，与计划无关；默认 false，避免加载期间先闪空态。 */
    val hasAnyMedicine: Boolean = false
)

/**
 * 一天中的时段，作为分组标题；按计划时刻的小时数粗分，只用于帮用户快速定位"这是哪顿的药"。
 * 4–10 点算早晨，11–13 点算中午，14–16 点算下午，17–20 点算晚上，其余（21 点到次日 3 点）算睡前。
 */
enum class TodayPeriod { MORNING, NOON, AFTERNOON, EVENING, BEDTIME }

fun periodOf(hour: Int): TodayPeriod = when (hour) {
    in 4..10 -> TodayPeriod.MORNING
    in 11..13 -> TodayPeriod.NOON
    in 14..16 -> TodayPeriod.AFTERNOON
    in 17..20 -> TodayPeriod.EVENING
    else -> TodayPeriod.BEDTIME
}

data class TodayGroupUi(
    val groupKey: String,
    val timeText: String,
    val period: TodayPeriod,
    val slots: List<TodaySlotUi>
)

data class TodaySlotUi(
    val scheduleId: Long,
    val medicineId: Long,
    val medicineName: String,
    val doseText: String,
    val status: DoseStatus,
    val statusText: String,
    val canUndo: Boolean,
    val logId: Long?,
    val thumbPath: String?,
    val stockText: String?,
    val lowStock: Boolean,
    val imagePath: String?,
    /** 计划时刻，写记录时需要精确定位 slot。 */
    val plannedAt: Instant,
    /** 计划是否仍然存在：计划被删后这条只是历史快照，改不回状态，不给选项。 */
    val actionable: Boolean = true
)

data class NotDueUi(
    val medicineId: Long,
    val medicineName: String,
    val nextDateText: String
)

/** 按需用药条目：每日上限只用于提示，不参与拦截。 */
data class PrnUi(
    val scheduleId: Long,
    val medicineName: String,
    val doseText: String,
    val takenCount: Int,
    val maxPerDay: Int?
)

/**
 * 首页文案来源：由 UI 层用 strings.xml 实现，映射层只负责挑选与排序。
 */
interface TodayTextProvider {
    fun date(date: LocalDate): String
    fun weekday(date: LocalDate): String
    fun time(time: LocalDateTime): String
    fun dose(qtyX10: Int, doseUnit: String): String
    fun status(status: DoseStatus): String
    fun notDueNext(nextDate: LocalDate): String
    fun stockDays(days: Int): String
    /** 有库存但按当前用量支撑不足 1 天。 */
    fun stockLessThanOneDay(): String
    fun stockEmpty(): String
}

/** 已有有效记录、计入"已处理"的状态。 */
private val SETTLED_STATUSES = setOf(
    DoseStatus.TAKEN,
    DoseStatus.SKIPPED,
    DoseStatus.UNCERTAIN
)

/**
 * 把当天的计划、记录、库存与设置映射为界面状态。
 * [nextDueDates] 与 [stockDays] 由 ViewModel 预先从仓库取好，保持本函数可纯 JVM 测试。
 */
fun buildTodayUiState(
    date: LocalDate,
    now: Instant,
    zone: ZoneId,
    medicines: List<Medicine>,
    schedules: List<Schedule>,
    taperStepsBySchedule: Map<Long, List<TaperStep>>,
    logs: List<DoseLog>,
    settings: AppSettings,
    meals: MealTimes,
    nextDueDates: Map<Long, LocalDate>,
    stockDays: Map<Long, Double>,
    texts: TodayTextProvider,
    loading: Boolean = false,
    exactAlarmDegraded: Boolean = false,
    notificationsDisabled: Boolean = false,
    /**
     * 解析药名的药品全集（含已软删除），默认与 [medicines] 相同。
     * 今天刚记过、随后把药删了，这条记录仍要能显示药名。
     */
    medicinesForNameLookup: List<Medicine> = medicines
): TodayUiState {
    val slots = buildDaySlots(date, schedules, taperStepsBySchedule, meals, zone)
    val medicinesById = medicinesForNameLookup.associateBy { it.id }

    // 同一 slot 只认一条未作废记录；饭点改过之后旧记录靠同日回退匹配
    val logMatcher = DoseLogMatcher(logs, zone)

    val groups = aggregateSlots(slots, settings.mergeWindowMinutes).map { group ->
        TodayGroupUi(
            groupKey = group.groupKey,
            timeText = texts.time(group.slots.first().plannedLocal),
            period = periodOf(group.slots.first().plannedLocal.hour),
            slots = group.slots.map { slot ->
                val log = logMatcher.find(slot)
                val status = log?.status
                    ?: judgeDose(slot.plannedAt, null, now, slot.earlyMinutes, slot.lateMinutes).status
                val medicine = medicinesById[slot.medicineId]
                val days = stockDays[slot.medicineId]
                TodaySlotUi(
                    scheduleId = slot.scheduleId,
                    medicineId = slot.medicineId,
                    medicineName = medicine?.displayName().orEmpty(),
                    doseText = texts.dose(slot.doseQtyX10, medicine?.doseUnit.orEmpty()),
                    status = status,
                    statusText = texts.status(status),
                    // 已服用随时可以改回未服用（不再限 5 分钟）
                    canUndo = log != null && log.voidedAt == null && status == DoseStatus.TAKEN,
                    logId = log?.id,
                    thumbPath = medicine?.thumbPath,
                    stockText = stockText(days, texts),
                    lowStock = days != null &&
                        (days <= 0.0 || isLowStock(days, settings.lowStockDaysThreshold)),
                    imagePath = medicine?.imagePath,
                    plannedAt = slot.plannedAt
                )
            }
        )
    }

    // “今天要不要吃”只看当前计划产出的 slot；已记录的孤行稍后再单独追加
    val slotUis = groups.flatMap { it.slots }
    val slotsByMedicine = slotUis.groupBy { it.medicineId }

    // 按需用药不进入定时 slot，单独成块；每日上限仅展示，不阻止确认
    val prn = schedules
        .filter { it.enabled && it.isPrn }
        .mapNotNull { schedule ->
            val medicine = medicinesById[schedule.medicineId] ?: return@mapNotNull null
            val takenCount = logs.count { log ->
                log.voidedAt == null &&
                    log.scheduleId == schedule.id &&
                    log.status == DoseStatus.TAKEN
            }
            PrnUi(
                scheduleId = schedule.id,
                medicineName = medicine.displayName(),
                doseText = texts.dose(
                    schedule.doseQtyX10On(date, taperStepsBySchedule[schedule.id].orEmpty()),
                    medicine.doseUnit
                ),
                takenCount = takenCount,
                maxPerDay = schedule.prnMaxPerDay
            )
        }

    // 今天没有任务的药也要出现一行"今天不用服用"，避免隔天药被误认为漏服
    val notDueToday = medicines.mapNotNull { medicine ->
        if (medicine.id in slotsByMedicine) return@mapNotNull null
        val hasEnabledPlan = schedules.any {
            it.medicineId == medicine.id && it.enabled && !it.isPrn
        }
        if (!hasEnabledPlan) return@mapNotNull null
        val nextDate = nextDueDates[medicine.id] ?: return@mapNotNull null
        NotDueUi(
            medicineId = medicine.id,
            medicineName = medicine.displayName(),
            nextDateText = texts.notDueNext(nextDate)
        )
    }

    // 计划被删、停用或改了时刻之后，今天已经记过的动作仍要留在列表里：
    // 老人看到「明明吃了却消失」会以为记录丢了。这里只补记录本身说过的话，
    // 绝不为已经不存在的计划凭空生成未确认 / 漏服行。
    val schedulesById = schedules.associateBy { it.id }
    val recordedLogIds = slotUis.mapNotNullTo(mutableSetOf()) { it.logId }

    /** 已记录但今天没有对应 slot 的一条，状态只取记录本身。 */
    fun recordedGroup(log: DoseLog): TodayGroupUi {
        val local = log.plannedAt.atZone(zone).toLocalDateTime()
        val medicine = medicinesById[log.medicineId]
        val schedule = schedulesById[log.scheduleId]
        // 计划还在就用它的当天剂量兼底，计划没了只能依赖快照
        val doseX10 = log.doseQtyX10.takeIf { it > 0 }
            ?: schedule?.doseQtyX10On(date, taperStepsBySchedule[schedule.id].orEmpty())
            ?: 0
        val days = stockDays[log.medicineId]
        return TodayGroupUi(
            groupKey = "recorded@${log.id}",
            timeText = texts.time(local),
            period = periodOf(local.hour),
            slots = listOf(
                TodaySlotUi(
                    scheduleId = log.scheduleId,
                    medicineId = log.medicineId,
                    medicineName = medicine?.displayName().orEmpty(),
                    // 老记录没有剂量快照时显示占位，不能画成「0 片」
                    doseText = if (doseX10 > 0) {
                        texts.dose(doseX10, medicine?.doseUnit.orEmpty())
                    } else {
                        DOSE_UNKNOWN_TEXT
                    },
                    status = log.status,
                    statusText = texts.status(log.status),
                    // 计划已不在时改不回状态，不给按钮免得点了没反应
                    canUndo = schedule != null && log.status == DoseStatus.TAKEN,
                    actionable = schedule != null,
                    logId = log.id,
                    thumbPath = medicine?.thumbPath,
                    stockText = stockText(days, texts),
                    lowStock = days != null &&
                        (days <= 0.0 || isLowStock(days, settings.lowStockDaysThreshold)),
                    imagePath = medicine?.imagePath,
                    plannedAt = log.plannedAt
                )
            )
        )
    }

    val recordedGroups = logs.asSequence()
        .filter { it.voidedAt == null && it.status in SETTLED_STATUSES }
        .filter { it.id !in recordedLogIds }
        .filter { it.plannedAt.atZone(zone).toLocalDate() == date }
        // 记录订阅不分档案（按时间取），只认当前档案的药品，不把别人的记录弄到首页来
        .filter { it.medicineId in medicinesById }
        // 按需用药已经在上面的 PRN 区块里计数，不再重复成行
        .filter { schedulesById[it.scheduleId]?.isPrn != true }
        .sortedBy { it.plannedAt }
        .map { recordedGroup(it) }
        .toList()

    val allGroups = mergeSameTimeGroups(groups + recordedGroups)
    val allSlotUis = allGroups.flatMap { it.slots }

    return TodayUiState(
        loading = loading,
        dateText = texts.date(date),
        selectedDate = date,
        isToday = date == now.atZone(zone).toLocalDate(),
        isFuture = date.isAfter(now.atZone(zone).toLocalDate()),
        weekdayText = texts.weekday(date),
        groups = allGroups,
        prn = prn,
        notDueToday = notDueToday,
        takenCount = allSlotUis.count { it.status in SETTLED_STATUSES },
        totalCount = allSlotUis.size,
        missedSummary = allSlotUis.count { it.status == DoseStatus.MISSED },
        exactAlarmDegraded = exactAlarmDegraded,
        notificationsDisabled = notificationsDisabled,
        paused = settings.allPaused &&
            (settings.pausedUntil == null || settings.pausedUntil.isAfter(now)),
        hasAnyPlan = schedules.any { it.enabled },
        hasAnyMedicine = medicines.isNotEmpty()
    )
}

/**
 * 同一时刻只留一个标题：早上 8:00 要吃三种药时，三行都挂在同一个「早晨 08:00」下面，
 * 而不是每个药各占一张卡。
 *
 * aggregateSlots 已经按间隔合并过定时 slot，这里再兜一道：记录补出来的组
 *（groupKey 为 recorded@…，计划已被删或改了时间）自带独立 key，光靠间隔凑不到一起，
 * 不合并就会出现两个一模一样的「早晨 08:00」。
 */
private fun mergeSameTimeGroups(groups: List<TodayGroupUi>): List<TodayGroupUi> =
    groups.sortedBy { group -> group.slots.minOf { it.plannedAt } }
        .fold(mutableListOf<TodayGroupUi>()) { merged, group ->
            val last = merged.lastOrNull()
            if (last != null && last.period == group.period && last.timeText == group.timeText) {
                merged[merged.lastIndex] = last.copy(slots = last.slots + group.slots)
            } else {
                merged.add(group)
            }
            merged
        }

/** 库存为 0 提示补药；不足 1 天单独表达；无穷大表示按当前规则永远吃不完，不展示天数。 */
private fun stockText(days: Double?, texts: TodayTextProvider): String? = when {
    days == null -> null
    days <= 0.0 -> texts.stockEmpty()
    // 每天多次服药时库存可能只够半天，不能显示成「约剩 0 天」
    days < 1.0 -> texts.stockLessThanOneDay()
    days.isFinite() -> texts.stockDays(days.toInt())
    else -> null
}

/** 摘要卡图例的计数：已服用含延迟服用，待服用含还没到时间的。 */
data class TodayLegend(
    val taken: Int = 0,
    val pending: Int = 0,
    val skipped: Int = 0,
    val missed: Int = 0,
    val uncertain: Int = 0
)

fun TodayUiState.legend(): TodayLegend {
    val slots = groups.flatMap { it.slots }
    return TodayLegend(
        taken = slots.count { it.status == DoseStatus.TAKEN },
        pending = slots.count { it.status == DoseStatus.DUE || it.status == DoseStatus.PENDING },
        skipped = slots.count { it.status == DoseStatus.SKIPPED },
        missed = slots.count { it.status == DoseStatus.MISSED },
        uncertain = slots.count { it.status == DoseStatus.UNCERTAIN }
    )
}