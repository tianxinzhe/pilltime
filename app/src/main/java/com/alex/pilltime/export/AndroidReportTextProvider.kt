package com.alex.pilltime.export

import android.content.Context
import com.alex.pilltime.R
import com.alex.pilltime.data.entity.Schedule
import com.alex.pilltime.data.entity.TaperStep
import com.alex.pilltime.domain.model.AnchorType
import com.alex.pilltime.domain.model.MealType
import com.alex.pilltime.ui.history.HistoryStatus
import com.alex.pilltime.ui.medicine.MedicineTextFormatter
import com.alex.pilltime.ui.text.AndroidRuleTextResources
import com.alex.pilltime.ui.text.formatDoseText
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * 报告文案的 Android 实现：规则整句复用 MedicineTextFormatter（内部走 describeRule），
 * 其余状态词、提示语全部取自 strings.xml。
 */
class AndroidReportTextProvider(private val context: Context) :
    ReportTextProvider, StockReportTextProvider, PlanReportTextProvider {

    private val medicineTexts = MedicineTextFormatter(context)
    private val ruleResources = AndroidRuleTextResources(context)

    // 全 App 统一 24 小时制，不跟系统 12/24 切换跑
    private val timeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern(
        "HH:mm",
        context.resources.configuration.locales[0]
    )

    override fun ruleText(schedule: Schedule, doseUnit: String): String =
        medicineTexts.ruleText(schedule, doseUnit)

    override fun doseText(qtyX10: Int, doseUnit: String): String =
        formatDoseText(context, qtyX10, doseUnit)

    override fun timeText(time: LocalTime): String = timeFormatter.format(time)

    override fun statusText(status: HistoryStatus): String = context.getString(
        when (status) {
            HistoryStatus.ON_TIME -> R.string.export_status_on_time
            HistoryStatus.LATE -> R.string.export_status_late
            HistoryStatus.UNCONFIRMED -> R.string.export_status_unconfirmed
            HistoryStatus.UNCERTAIN -> R.string.export_status_uncertain
            HistoryStatus.SKIPPED -> R.string.export_status_skipped
        }
    )

    override fun remaining(stockText: String): String =
        context.getString(R.string.export_remaining, stockText)

    override fun ruleSeparator(): String = context.getString(R.string.export_rule_separator)

    override fun unconfirmedAnomaly(period: ReportPeriod, count: Int): String =
        context.getString(
            when (period) {
                ReportPeriod.MORNING -> R.string.export_anomaly_morning
                ReportPeriod.AFTERNOON -> R.string.export_anomaly_afternoon
                ReportPeriod.EVENING -> R.string.export_anomaly_evening
            },
            count
        )

    override fun backfilledAnomaly(count: Int): String =
        context.getString(R.string.export_anomaly_backfilled, count)

    override fun stockDays(days: Int): String =
        context.getString(R.string.export_pdf_stock_days, days)

    override fun stockLessThanOneDay(): String =
        context.getString(R.string.export_pdf_stock_less_than_one_day)

    override fun stockDose(spec: String): String =
        context.getString(R.string.export_pdf_stock_dose, spec)

    override fun stockDaily(qty: String): String =
        context.getString(R.string.export_pdf_stock_daily, qty)

    override fun stockNotSet(): String = context.getString(R.string.common_not_set)

    override fun stockLongTerm(): String =
        context.getString(R.string.export_pdf_stock_long_term)

    override fun stockStatusOk(): String =
        context.getString(R.string.export_pdf_stock_status_ok)

    override fun stockStatusLow(): String =
        context.getString(R.string.export_pdf_stock_status_low)

    override fun stockStatusEmpty(): String =
        context.getString(R.string.export_pdf_stock_status_empty)

    override fun stockRemaining(qty: String): String =
        context.getString(R.string.export_pdf_stock_remaining, qty)

    override fun stockQty(qtyX10: Int, doseUnit: String): String =
        formatDoseText(context, qtyX10, doseUnit)

    // 计划清单分列文案：服药时间 / 服药量 / 备注（重复规则 + 阶段用药）
    override fun planTimeLabel(schedule: Schedule): String {
        if (schedule.isPrn) return ""
        if (schedule.anchorType == AnchorType.CLOCK) {
            return medicineTexts.timeText(schedule.clockHour ?: 8, schedule.clockMinute ?: 0)
        }
        val meal = schedule.mealType ?: MealType.BREAKFAST
        val offset = schedule.offsetMin
        if (meal == MealType.BEDTIME) {
            return if (offset < 0) {
                context.getString(R.string.plan_time_bedtime_before, -offset)
            } else {
                context.getString(R.string.plan_time_bedtime)
            }
        }
        val mealName = context.getString(mealResId(meal))
        return when {
            offset < 0 -> context.getString(R.string.plan_time_meal_before, mealName, -offset)
            offset > 0 -> context.getString(R.string.plan_time_meal_after, mealName, offset)
            else -> context.getString(R.string.plan_time_meal_on, mealName)
        }
    }

    override fun planAmountLabel(schedule: Schedule, doseUnit: String): String =
        if (schedule.taperEnabled) {
            context.getString(R.string.plan_amount_see_note)
        } else {
            formatDoseText(context, schedule.doseQtyX10, doseUnit)
        }

    override fun planNoteLabel(
        schedule: Schedule,
        steps: List<TaperStep>,
        doseUnit: String
    ): String {
        val recurrence = when {
            schedule.isPrn -> context.getString(R.string.plan_note_prn)
            schedule.weekdaysMask != null ->
                context.getString(R.string.plan_note_weekly, ruleResources.weekdayList(schedule.weekdaysMask))
            schedule.monthlyDay != null ->
                context.getString(R.string.plan_note_monthly, schedule.monthlyDay)
            schedule.everyNDays <= 1 -> context.getString(R.string.plan_note_daily)
            schedule.everyNDays == 2 -> context.getString(R.string.plan_note_every_other)
            else -> context.getString(R.string.plan_note_every_n, schedule.everyNDays)
        }
        if (!schedule.taperEnabled || steps.isEmpty()) return recurrence
        val sorted = steps.sortedBy { it.startDate }
        val fmt = DateTimeFormatter.ofPattern("MM-dd")
        val ranges = sorted.mapIndexed { i, step ->
            val from = fmt.format(step.startDate)
            val dose = formatDoseText(context, step.doseQtyX10, doseUnit)
            if (i < sorted.lastIndex) {
                context.getString(
                    R.string.plan_taper_range,
                    from,
                    fmt.format(sorted[i + 1].startDate.minusDays(1)),
                    dose
                )
            } else {
                context.getString(R.string.plan_taper_range_open, from, dose)
            }
        }.joinToString("；")
        return "$recurrence；$ranges"
    }

    private fun mealResId(meal: MealType): Int = when (meal) {
        MealType.BREAKFAST -> R.string.meal_breakfast
        MealType.LUNCH -> R.string.meal_lunch
        MealType.DINNER -> R.string.meal_dinner
        MealType.BEDTIME -> R.string.meal_bedtime
    }
}