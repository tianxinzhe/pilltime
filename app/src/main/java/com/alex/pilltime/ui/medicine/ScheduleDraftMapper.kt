package com.alex.pilltime.ui.medicine

import com.alex.pilltime.data.entity.Schedule
import com.alex.pilltime.domain.formatDoseQty
import com.alex.pilltime.domain.model.AnchorType
import com.alex.pilltime.domain.model.MealType
import java.time.LocalDate
import java.util.Locale

/** 计划节奏：界面上四选一。 */
enum class RecurrenceKind { DAILY, EVERY_N_DAYS, WEEKLY, MONTHLY }

/** 计划表单校验错误。 */
enum class ScheduleFormError {
    DOSE_INVALID,
    DOSE_NOT_INTEGER,
    EVERY_N_DAYS_INVALID,
    WEEKDAYS_EMPTY,
    MONTHLY_DAY_INVALID,
    OFFSET_INVALID,
    WINDOW_INVALID,
    END_DATE_INVALID,
    PRN_LIMIT_INVALID,
    TAPER_EMPTY,
    TAPER_DATE_DUPLICATE,
    TAPER_DOSE_INVALID,
    TAPER_DOSE_NOT_INTEGER
}

/** 递减方案的一步草稿：起始日期 + 剂量文本。 */
data class TaperStepDraft(
    val startDate: LocalDate,
    val doseText: String
)

/** 递减步骤解析结果：成功时 [steps] 按日期升序；失败时 [errors] 非空。 */
data class TaperBuildResult(
    val steps: List<TaperStepInput> = emptyList(),
    val errors: Set<ScheduleFormError> = emptySet()
)

/** 校验通过的递减步骤（剂量已转成 ×10 整数）。 */
data class TaperStepInput(
    val startDate: LocalDate,
    val doseQtyX10: Int
)

/** 一个餐次行：是否勾选 + 该行自己的偏移分钟（饭前为负）。 */
data class MealPlanDraft(
    val meal: MealType,
    val enabled: Boolean = meal == MealType.BREAKFAST,
    val offsetMinText: String = "0"
)

/** 一个固定时刻行。 */
data class TimePlanDraft(
    val clockHour: Int = 8,
    val clockMinute: Int = 0
)

/** 四个餐次行的默认顺序：早饭 → 午饭 → 晚饭 → 睡前，只有早饭勾选。 */
fun defaultMealRows(): List<MealPlanDraft> =
    MealType.values().map { MealPlanDraft(meal = it, enabled = it == MealType.BREAKFAST) }

/**
 * 计划编辑表单的原始输入。数值字段保留为文本，便于边输入边校验。
 * [weekdays] 用 ISO 星期编号（周一 = 1 … 周日 = 7）。
 * 默认锚点是「跟随餐次」：饭点时刻在设置里按用药人配置，新建计划不必再选钟点。
 * 餐次与时刻都是「一行一条」，一次保存可生成多条计划。
 *
 * 计划的有效期只由 [startDate] 与 [endDate] 表达：[endDate] 为 null 即长期，不再单独存开关。
 */
data class ScheduleForm(
    val anchorType: AnchorType = AnchorType.MEAL,
    val mealPlans: List<MealPlanDraft> = defaultMealRows(),
    val timePlans: List<TimePlanDraft> = listOf(TimePlanDraft()),
    val recurrence: RecurrenceKind = RecurrenceKind.DAILY,
    val everyNDaysText: String = "2",
    val weekdays: Set<Int> = emptySet(),
    val monthlyDayText: String = "1",
    val startDate: LocalDate = LocalDate.now(),
    /** 结束日期；null 表示长期，与 [Schedule.endDate] 的语义一致。 */
    val endDate: LocalDate? = null,
    val doseText: String = "1",
    val earlyText: String = "30",
    val lateText: String = "60",
    val isPrn: Boolean = false,
    val prnMaxPerDayText: String = "",
    val enabled: Boolean = true
)

/** 勾选中的餐次行，顺序与 [ScheduleForm.mealPlans] 一致。 */
val ScheduleForm.enabledMealPlans: List<MealPlanDraft>
    get() = mealPlans.filter { it.enabled }

/** 本次保存会生成的计划条数：固定时刻按时间去重后的行数，餐次按勾选数，至少 1。 */
val ScheduleForm.slotCount: Int
    get() = if (isPrn || anchorType == AnchorType.CLOCK) {
        distinctClockTimes().size.coerceAtLeast(1)
    } else {
        enabledMealPlans.size.coerceAtLeast(1)
    }

/** 是否一次生成多条计划。多条时递减方案不可用，因为它挂在单条计划上。 */
val ScheduleForm.hasMultipleSlots: Boolean
    get() = slotCount > 1

/** 固定时刻行按时间值去重：两行填同一时刻只应生成一条计划。 */
private fun ScheduleForm.distinctClockTimes(): List<TimePlanDraft> =
    timePlans
        .ifEmpty { listOf(TimePlanDraft()) }
        .distinctBy { it.clockHour to it.clockMinute }

/** 转换结果：成功时 [schedule] 非空，失败时 [errors] 非空。 */
data class ScheduleBuildResult(
    val schedule: Schedule?,
    val errors: Set<ScheduleFormError> = emptySet()
)

/** 批量转换结果：成功时 [schedules] 至少 1 条，失败时 [errors] 非空、[schedules] 为空。 */
data class SchedulesBuildResult(
    val schedules: List<Schedule> = emptyList(),
    val errors: Set<ScheduleFormError> = emptySet()
)

private val DOSE_PATTERN = Regex("^(\\d{1,7})(?:\\.(\\d))?$")

/**
 * 剂量文本转 ×10 整数：只接受最多一位小数，全部用整数运算，避免浮点误差。
 * "0.5" → 5，"1" → 10，"1.5" → 15；空串、负数、多位小数与 0 都返回 null。
 */
fun parseDoseX10(input: String): Int? {
    val text = input.trim().replace(',', '.')
    val match = DOSE_PATTERN.matchEntire(text) ?: return null
    val whole = match.groupValues[1].toLongOrNull() ?: return null
    val tenth = match.groupValues[2].takeIf { it.isNotEmpty() }?.toInt() ?: 0
    val total = whole * 10 + tenth
    if (total <= 0) return null
    return total.toInt()
}

/**
 * 递减步骤校验：至少 1 步、日期唯一、剂量合法；不可掰开药品要求整单位。
 * 返回的步骤按起始日期升序，便于存储与回显。
 */
fun buildTaperSteps(
    drafts: List<TaperStepDraft>,
    splittable: Boolean
): TaperBuildResult {
    if (drafts.isEmpty()) {
        return TaperBuildResult(errors = setOf(ScheduleFormError.TAPER_EMPTY))
    }
    val errors = mutableSetOf<ScheduleFormError>()
    val steps = mutableListOf<TaperStepInput>()
    for (draft in drafts) {
        val dose = parseDoseX10(draft.doseText)
        when {
            dose == null -> errors += ScheduleFormError.TAPER_DOSE_INVALID
            !splittable && dose % 10 != 0 -> errors += ScheduleFormError.TAPER_DOSE_NOT_INTEGER
            else -> steps += TaperStepInput(draft.startDate, dose)
        }
    }
    if (drafts.map { it.startDate }.distinct().size != drafts.size) {
        errors += ScheduleFormError.TAPER_DATE_DUPLICATE
    }
    return TaperBuildResult(steps = steps.sortedBy { it.startDate }, errors = errors)
}

/** 星期集合转周掩码：周一 = 1，周二 = 2 … 周日 = 64；空集合或越界返回 null。 */
fun toWeekdaysMask(days: Set<Int>): Int? {
    if (days.isEmpty()) return null
    if (days.any { it !in 1..7 }) return null
    return days.fold(0) { mask, day -> mask or (1 shl (day - 1)) }
}

/** 周掩码转星期集合。 */
fun maskToWeekdays(mask: Int?): Set<Int> =
    if (mask == null) {
        emptySet()
    } else {
        (1..7).filter { mask and (1 shl (it - 1)) != 0 }.toSet()
    }

/** 一条计划的锚点取值：把多行表单收敛成单行，再复用单条转换逻辑。 */
private sealed interface SlotKey {
    data class Meal(val meal: MealType, val offsetMinText: String) : SlotKey
    data class Clock(val hour: Int, val minute: Int) : SlotKey
}

/** 表单要生成的全部行：固定时刻按时间去重，餐次按勾选顺序。空集合兜底一行。 */
private fun ScheduleForm.slotKeys(): List<SlotKey> = when {
    isPrn || anchorType == AnchorType.CLOCK ->
        distinctClockTimes().map { SlotKey.Clock(it.clockHour, it.clockMinute) }

    else -> enabledMealPlans
        .ifEmpty { listOf(MealPlanDraft(MealType.BREAKFAST, enabled = true)) }
        .map { SlotKey.Meal(it.meal, it.offsetMinText) }
}

/** 把表单收敛成恰好一条计划：只有 [key] 对应的行被启用。 */
private fun ScheduleForm.singleSlot(key: SlotKey): ScheduleForm = when (key) {
    is SlotKey.Clock -> copy(
        anchorType = AnchorType.CLOCK,
        timePlans = listOf(TimePlanDraft(key.hour, key.minute))
    )

    is SlotKey.Meal -> {
        val rows = mealPlans
            .ifEmpty { defaultMealRows() }
            .map { row ->
                if (row.meal == key.meal) {
                    row.copy(enabled = true, offsetMinText = key.offsetMinText)
                } else {
                    row.copy(enabled = false)
                }
            }
        copy(
            anchorType = AnchorType.MEAL,
            mealPlans = if (rows.any { it.meal == key.meal }) {
                rows
            } else {
                rows + MealPlanDraft(key.meal, enabled = true, offsetMinText = key.offsetMinText)
            }
        )
    }
}

/**
 * 表单转计划实体。校验失败时返回 null 与错误集合，不做任何静默取整或截断。
 * [splittable] 为 false 时剂量必须是整单位（×10 后能被 10 整除）。
 *
 * 只处理表单里**第一条**启用的行（餐次行或时间行）。多条请用 [draftToSchedules]；
 * 编辑已有计划时表单恒为单行，语义与改造前一致。
 */
fun draftToSchedule(
    form: ScheduleForm,
    medicineId: Long,
    splittable: Boolean,
    scheduleId: Long = 0L,
    taperEnabled: Boolean = false
): ScheduleBuildResult {
    val errors = mutableSetOf<ScheduleFormError>()

    val dose = parseDoseX10(form.doseText)
    if (dose == null) {
        errors += ScheduleFormError.DOSE_INVALID
    } else if (!splittable && dose % 10 != 0) {
        errors += ScheduleFormError.DOSE_NOT_INTEGER
    }

    val mealRow = form.enabledMealPlans.firstOrNull()
    val offset = mealRow?.offsetMinText?.trim()?.toIntOrNull()
    if (!form.isPrn && form.anchorType == AnchorType.MEAL && offset == null) {
        errors += ScheduleFormError.OFFSET_INVALID
    }

    val early = form.earlyText.trim().toIntOrNull()?.takeIf { it >= 0 }
    val late = form.lateText.trim().toIntOrNull()?.takeIf { it >= 0 }
    if (early == null || late == null) {
        errors += ScheduleFormError.WINDOW_INVALID
    }

    val prnMax = if (form.prnMaxPerDayText.isBlank()) {
        null
    } else {
        form.prnMaxPerDayText.trim().toIntOrNull()?.takeIf { it > 0 }
    }
    if (form.isPrn && form.prnMaxPerDayText.isNotBlank() && prnMax == null) {
        errors += ScheduleFormError.PRN_LIMIT_INVALID
    }

    var everyNDays = 1
    var weekdaysMask: Int? = null
    var monthlyDay: Int? = null
    // PRN 与定时节奏互斥：按需用药时不写入任何节奏字段
    if (!form.isPrn) {
        when (form.recurrence) {
            RecurrenceKind.DAILY -> Unit
            RecurrenceKind.EVERY_N_DAYS -> {
                val n = form.everyNDaysText.trim().toIntOrNull()
                if (n == null || n < 2) {
                    errors += ScheduleFormError.EVERY_N_DAYS_INVALID
                } else {
                    everyNDays = n
                }
            }
            RecurrenceKind.WEEKLY -> {
                val mask = toWeekdaysMask(form.weekdays)
                if (mask == null) {
                    errors += ScheduleFormError.WEEKDAYS_EMPTY
                } else {
                    weekdaysMask = mask
                }
            }
            RecurrenceKind.MONTHLY -> {
                val day = form.monthlyDayText.trim().toIntOrNull()?.takeIf { it in 1..31 }
                if (day == null) {
                    errors += ScheduleFormError.MONTHLY_DAY_INVALID
                } else {
                    monthlyDay = day
                }
            }
        }
    }

    // null 即长期，不参与校验；有结束日期时不得早于开始日期
    val endDate = form.endDate
    if (endDate != null && endDate.isBefore(form.startDate)) {
        errors += ScheduleFormError.END_DATE_INVALID
    }

    val doseX10 = dose ?: return ScheduleBuildResult(null, errors)
    if (errors.isNotEmpty()) return ScheduleBuildResult(null, errors)

    val isClock = form.isPrn || form.anchorType == AnchorType.CLOCK
    val clock = form.timePlans.firstOrNull() ?: TimePlanDraft()
    val schedule = Schedule(
        id = scheduleId,
        medicineId = medicineId,
        anchorType = if (form.isPrn) AnchorType.CLOCK else form.anchorType,
        clockHour = if (isClock) clock.clockHour else null,
        clockMinute = if (isClock) clock.clockMinute else null,
        mealType = if (!isClock) mealRow?.meal ?: MealType.BREAKFAST else null,
        offsetMin = if (!isClock) offset ?: 0 else 0,
        doseQtyX10 = doseX10,
        startDate = form.startDate,
        endDate = endDate,
        everyNDays = everyNDays,
        weekdaysMask = weekdaysMask,
        monthlyDay = monthlyDay,
        earlyMinutes = early ?: 0,
        lateMinutes = late ?: 0,
        enabled = form.enabled,
        isPrn = form.isPrn,
        prnMaxPerDay = if (form.isPrn) prnMax else null,
        taperEnabled = taperEnabled
    )
    return ScheduleBuildResult(schedule)
}

/**
 * 表单转多条计划：每个勾选餐次 / 每个不同时刻各一条，其余字段完全共享。
 * 任一行校验失败则整体失败，不返回部分结果。
 */
fun draftToSchedules(
    form: ScheduleForm,
    medicineId: Long,
    splittable: Boolean,
    scheduleId: Long = 0L,
    taperEnabled: Boolean = false
): SchedulesBuildResult {
    val results = form.slotKeys().map { key ->
        draftToSchedule(form.singleSlot(key), medicineId, splittable, scheduleId, taperEnabled)
    }
    val errors = results.flatMapTo(mutableSetOf()) { it.errors }
    if (errors.isNotEmpty()) return SchedulesBuildResult(errors = errors)
    return SchedulesBuildResult(schedules = results.mapNotNull { it.schedule })
}

/** 预览用：逐行生成计划实体，供规则预览拼接。 */
fun draftToPreviewSchedules(form: ScheduleForm, medicineId: Long): List<Schedule> =
    form.slotKeys().map { draftToPreviewSchedule(form.singleSlot(it), medicineId) }

/** 计划实体回填表单；与 [draftToSchedule] 互逆。 */
fun scheduleToDraft(schedule: Schedule): ScheduleForm {
    val recurrence = when {
        schedule.weekdaysMask != null -> RecurrenceKind.WEEKLY
        schedule.monthlyDay != null -> RecurrenceKind.MONTHLY
        schedule.everyNDays > 1 -> RecurrenceKind.EVERY_N_DAYS
        else -> RecurrenceKind.DAILY
    }
    return ScheduleForm(
        anchorType = schedule.anchorType,
        mealPlans = defaultMealRows().map { row ->
            if (row.meal == schedule.mealType) {
                row.copy(enabled = true, offsetMinText = schedule.offsetMin.toString())
            } else {
                row.copy(enabled = false)
            }
        },
        timePlans = listOf(TimePlanDraft(schedule.clockHour ?: 8, schedule.clockMinute ?: 0)),
        recurrence = recurrence,
        everyNDaysText = schedule.everyNDays.coerceAtLeast(2).toString(),
        weekdays = maskToWeekdays(schedule.weekdaysMask),
        monthlyDayText = (schedule.monthlyDay ?: 1).toString(),
        startDate = schedule.startDate,
        endDate = schedule.endDate,
        doseText = formatDoseQty(schedule.doseQtyX10, Locale.US),
        earlyText = schedule.earlyMinutes.toString(),
        lateText = schedule.lateMinutes.toString(),
        isPrn = schedule.isPrn,
        prnMaxPerDayText = schedule.prnMaxPerDay?.toString().orEmpty(),
        enabled = schedule.enabled
    )
}

/** 按药合并回显结果：[form] 为统一表单；[rulesConflict] 表示现有计划规则不一致，保存会统一成表单规则。 */
data class MergedScheduleDraft(
    val form: ScheduleForm,
    val rulesConflict: Boolean
)

/** 同一药所有行共享的字段；任一项不同即视为规则冲突。 */
private fun Schedule.sharedRuleKey(): List<Any?> = listOf(
    anchorType, isPrn, prnMaxPerDay, doseQtyX10, startDate, endDate,
    everyNDays, weekdaysMask, monthlyDay, earlyMinutes, lateMinutes, enabled, taperEnabled
)

/**
 * 把一种药的全部计划合并成一张统一表单（按药编辑）。
 *
 * 共享字段以最早创建的一条为准；餐次/时刻行从全部计划收集。
 * 规则不一致、或同一餐次/同一时刻出现多行时 [MergedScheduleDraft.rulesConflict] 为 true，
 * 界面要提示「保存后将统一为当前表单」。
 */
fun schedulesToDraft(schedules: List<Schedule>): MergedScheduleDraft {
    require(schedules.isNotEmpty()) { "schedulesToDraft requires at least one schedule" }
    val sorted = schedules.sortedBy { it.id }
    val base = scheduleToDraft(sorted.first())

    val mealPlans = defaultMealRows().map { row ->
        val match = sorted.firstOrNull {
            it.anchorType == AnchorType.MEAL && it.mealType == row.meal
        }
        if (match != null) {
            row.copy(enabled = true, offsetMinText = match.offsetMin.toString())
        } else {
            row.copy(enabled = false)
        }
    }
    val timePlans = sorted
        .filter { it.anchorType == AnchorType.CLOCK }
        .map { TimePlanDraft(it.clockHour ?: 8, it.clockMinute ?: 0) }
        .distinctBy { it.clockHour to it.clockMinute }
        .sortedBy { it.clockHour * 60 + it.clockMinute }
        .ifEmpty { base.timePlans }

    val conflict = sorted.map { it.sharedRuleKey() }.distinct().size > 1 ||
        sorted.filter { it.anchorType == AnchorType.MEAL }
            .groupingBy { it.mealType }.eachCount().any { it.value > 1 } ||
        sorted.filter { it.anchorType == AnchorType.CLOCK }
            .groupingBy { (it.clockHour ?: 8) to (it.clockMinute ?: 0) }
            .eachCount().any { it.value > 1 }

    return MergedScheduleDraft(
        form = base.copy(mealPlans = mealPlans, timePlans = timePlans),
        rulesConflict = conflict
    )
}

/**
 * 整体替换前按「同一槽位」复用旧计划 id：餐次行按餐次匹配、时刻行按时分匹配、PRN 匹配 PRN。
 * 这样未变动槽位的服药记录 scheduleId 仍指向同一条计划，历史关联不断。
 * 每个旧 id 最多用一次；匹配不上的新行保持 id=0 走自增。
 */
fun reuseScheduleIds(new: List<Schedule>, old: List<Schedule>): List<Schedule> {
    val remaining = old.toMutableList()
    return new.map { schedule ->
        val match = remaining.firstOrNull { candidate ->
            candidate.isPrn == schedule.isPrn && when {
                schedule.isPrn -> true
                schedule.anchorType == AnchorType.CLOCK ->
                    candidate.anchorType == AnchorType.CLOCK &&
                        candidate.clockHour == schedule.clockHour &&
                        candidate.clockMinute == schedule.clockMinute
                else ->
                    candidate.anchorType == AnchorType.MEAL &&
                        candidate.mealType == schedule.mealType
            }
        }
        if (match == null) {
            schedule
        } else {
            remaining.remove(match)
            schedule.copy(id = match.id)
        }
    }
}

/**
 * 规则预览用：对非法输入按默认值兜底，只求能立刻拼出一句话，不做持久化。
 */
private fun draftToPreviewSchedule(form: ScheduleForm, medicineId: Long): Schedule {
    val recurrence = if (form.isPrn) RecurrenceKind.DAILY else form.recurrence
    val isClock = form.isPrn || form.anchorType == AnchorType.CLOCK
    val mealRow = form.enabledMealPlans.firstOrNull()
    val clock = form.timePlans.firstOrNull() ?: TimePlanDraft()
    val offset = mealRow?.offsetMinText?.trim()?.toIntOrNull() ?: 0
    val everyN = form.everyNDaysText.trim().toIntOrNull()?.coerceAtLeast(2) ?: 2
    return Schedule(
        medicineId = medicineId,
        anchorType = if (form.isPrn) AnchorType.CLOCK else form.anchorType,
        clockHour = if (isClock) clock.clockHour else null,
        clockMinute = if (isClock) clock.clockMinute else null,
        mealType = if (isClock) null else mealRow?.meal ?: MealType.BREAKFAST,
        offsetMin = if (isClock) 0 else offset,
        doseQtyX10 = parseDoseX10(form.doseText) ?: 10,
        startDate = form.startDate,
        endDate = form.endDate,
        everyNDays = if (recurrence == RecurrenceKind.EVERY_N_DAYS) everyN else 1,
        weekdaysMask = if (recurrence == RecurrenceKind.WEEKLY) {
            toWeekdaysMask(form.weekdays) ?: 1
        } else {
            null
        },
        monthlyDay = if (recurrence == RecurrenceKind.MONTHLY) {
            form.monthlyDayText.trim().toIntOrNull()?.takeIf { it in 1..31 } ?: 1
        } else {
            null
        },
        earlyMinutes = form.earlyText.trim().toIntOrNull()?.takeIf { it >= 0 } ?: 30,
        lateMinutes = form.lateText.trim().toIntOrNull()?.takeIf { it >= 0 } ?: 60,
        enabled = form.enabled,
        isPrn = form.isPrn,
        prnMaxPerDay = if (form.isPrn) form.prnMaxPerDayText.trim().toIntOrNull() else null
    )
}