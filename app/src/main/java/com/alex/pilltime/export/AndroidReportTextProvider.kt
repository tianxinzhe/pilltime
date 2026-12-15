package com.alex.pilltime.export

import android.content.Context
import android.text.format.DateFormat
import com.alex.pilltime.R
import com.alex.pilltime.data.entity.Schedule
import com.alex.pilltime.data.entity.TaperStep
import com.alex.pilltime.domain.taperDisplay
import com.alex.pilltime.ui.history.HistoryStatus
import com.alex.pilltime.ui.medicine.MedicineTextFormatter
import com.alex.pilltime.ui.text.formatDoseText
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * 报告文案的 Android 实现：规则整句复用 MedicineTextFormatter（内部走 describeRule），
 * 其余状态词、提示语全部取自 strings.xml。
 */
class AndroidReportTextProvider(private val context: Context) :
    ReportTextProvider, StockReportTextProvider, PlanReportTextProvider {

    private val medicineTexts = MedicineTextFormatter(context)

    private val timeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern(
        if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a",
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

    // 计划清单的递减说明按导出当天取阶段，与计划页显示保持一致
    override fun planDose(spec: String): String =
        context.getString(R.string.export_pdf_stock_dose, spec)

    override fun taperText(
        schedule: Schedule,
        steps: List<TaperStep>,
        doseUnit: String,
        today: LocalDate
    ): String? {
        val display = schedule.taperDisplay(today, steps) ?: return null
        return context.getString(
            R.string.medicine_taper_summary,
            formatDoseText(context, display.currentDoseX10, doseUnit),
            display.stageCount
        )
    }
}