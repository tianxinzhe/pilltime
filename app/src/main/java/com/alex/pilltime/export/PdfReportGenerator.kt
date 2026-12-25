package com.alex.pilltime.export

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.alex.pilltime.R
import com.alex.pilltime.ui.history.HistoryStatus
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.time.format.DateTimeFormatter

/** 生成结果：文件与页数，页数用于预览卡片展示。 */
data class PdfReport(val file: File, val pageCount: Int)

/**
 * A4（595 × 842 pt）PDF 生成器，纯自绘，不依赖第三方库。
 *
 * 版面顺序固定：页眉 → 当前用药 → 服药概况 → 按日概览 → 异常提示 → 页脚声明。
 * 分页时先测量段落高度，放不下就换页；表格行整体测量，不会被截断。
 */
class PdfReportGenerator(private val context: Context) {

    fun generate(data: ReportData, outputFile: File): File =
        generateWithInfo(data, outputFile).file

    fun generateWithInfo(data: ReportData, outputFile: File): PdfReport {
        val document = PdfDocument()
        try {
            val writer = PageWriter(document, showPageNumber = true)
            writer.beginPage()
            drawHeader(writer, data)
            drawSummary(writer, data)
            drawDays(writer, data)
            drawAnomalies(writer, data)
            writer.finish()
            return writeOut(document, writer, outputFile)
        } finally {
            document.close()
        }
    }

    /** 库存清单：标题 → 生成日期 → 库存明细，每味药两行（药名 + 事实概要）。 */
    fun generateStockWithInfo(data: StockReportData, outputFile: File): PdfReport {
        val document = PdfDocument()
        try {
            val writer = PageWriter(document)
            writer.beginPage()
            writer.drawParagraph(
                context.getString(R.string.export_pdf_title_stock),
                titlePaint,
                6f
            )
            drawProfile(writer, data.profileName)
            writer.drawParagraph(
                context.getString(
                    R.string.export_pdf_generated,
                    data.generatedAt.format(ISO_DATE)
                ),
                bodyPaint,
                14f
            )
            drawStockTable(writer, data)
            writer.finish()
            return writeOut(document, writer, outputFile)
        } finally {
            document.close()
        }
    }

    private fun drawStockTable(writer: PageWriter, data: StockReportData) {
        writer.drawParagraph(
            context.getString(R.string.export_pdf_section_stock),
            sectionPaint,
            6f
        )
        if (data.rows.isEmpty()) {
            writer.drawParagraph(
                context.getString(R.string.export_pdf_stock_empty),
                bodyPaint,
                6f
            )
            return
        }

        val headers = listOf(
            R.string.export_pdf_col_name,
            R.string.export_pdf_col_dose,
            R.string.export_pdf_col_daily,
            R.string.export_pdf_col_remaining,
            R.string.export_pdf_col_days,
            R.string.export_pdf_col_status
        ).map { context.getString(it) }

        drawTableHeader(writer, headers)
        for (row in data.rows) {
            val cells = listOf(
                row.name,
                row.doseValue,
                row.dailyValue,
                row.remainingValue,
                row.daysText,
                row.statusText
            )
            // 一行放不下就换页，表头跟着重复
            val height = writer.tableRowHeight(cells, tableRowPaints, STOCK_COLUMN_WIDTHS)
            if (!writer.fits(height + TABLE_ROW_GAP)) {
                writer.beginPage()
                drawTableHeader(writer, headers)
            }
            writer.drawTableRow(cells, tableRowPaints, STOCK_COLUMN_WIDTHS, TABLE_ROW_GAP)
            writer.drawRowDivider()
        }
    }

    /** 用药计划清单：标题 → 生成日期 → 每次服药一行的五列表（药名/剂量/服药时间/服药量/备注）。 */
    fun generatePlansWithInfo(data: PlanReportData, outputFile: File): PdfReport {
        val document = PdfDocument()
        try {
            val writer = PageWriter(document, showPageNumber = true)
            writer.beginPage()
            writer.drawParagraph(
                context.getString(R.string.export_pdf_title_plans),
                titlePaint,
                6f
            )
            drawProfile(writer, data.profileName)
            writer.drawParagraph(
                context.getString(
                    R.string.export_pdf_generated,
                    data.generatedAt.format(ISO_DATE)
                ),
                bodyPaint,
                14f
            )
            drawPlansTable(writer, data)
            writer.finish()
            return writeOut(document, writer, outputFile)
        } finally {
            document.close()
        }
    }

    private fun drawPlansTable(writer: PageWriter, data: PlanReportData) {
        writer.drawParagraph(
            context.getString(R.string.export_pdf_section_plans),
            sectionPaint,
            6f
        )
        if (data.rows.isEmpty()) {
            writer.drawParagraph(
                context.getString(R.string.export_pdf_plans_none),
                bodyPaint,
                6f
            )
            return
        }
        // 只列启用中的计划；确实有停用计划时才补这句
        if (data.disabledPlanCount > 0) {
            writer.drawParagraph(
                context.getString(R.string.export_pdf_plans_hidden_note),
                bodyPaint,
                6f
            )
        }
        val headers = listOf(
            R.string.export_pdf_col_name,
            R.string.export_pdf_col_dose,
            R.string.export_pdf_col_plan_time,
            R.string.export_pdf_col_amount,
            R.string.export_pdf_col_note
        ).map { context.getString(it) }
        val headerPaints = List(headers.size) { recordCellBoldPaint }
        drawTableHeader(
            writer, headers, PLAN_DETAIL_WIDTHS, headerPaints, HEADER_BAND_COLOR, CELL_PAD
        )
        var zebra = false
        var prevKey: Pair<String, String>? = null
        for (row in data.rows) {
            val key = row.name to row.doseSpec
            // 药名+剂量与上一行相同则合并单元格（留空），只在首行显示
            val merge = key == prevKey
            var cells = listOf(
                if (merge) "" else row.name,
                if (merge) "" else row.doseSpec,
                row.timeText,
                row.amountText,
                row.noteText
            )
            val paints = List(cells.size) { recordCellPaint }
            val h = writer.tableRowHeight(cells, paints, PLAN_DETAIL_WIDTHS, CELL_PAD)
            if (!writer.fits(h + TABLE_ROW_GAP)) {
                writer.beginPage()
                drawTableHeader(
                    writer, headers, PLAN_DETAIL_WIDTHS, headerPaints, HEADER_BAND_COLOR, CELL_PAD
                )
                // 换页后补回药名与剂量，否则看不出这条属于哪味药
                cells = listOf(row.name, row.doseSpec, row.timeText, row.amountText, row.noteText)
            }
            writer.drawTableRow(
                cells, paints, PLAN_DETAIL_WIDTHS, TABLE_ROW_GAP, CELL_PAD,
                if (zebra) ZEBRA_COLOR else null
            )
            writer.drawRowDivider()
            prevKey = key
            zebra = !zebra
        }
    }

    private fun drawTableHeader(writer: PageWriter, headers: List<String>) {
        drawTableHeader(writer, headers, STOCK_COLUMN_WIDTHS, tableHeaderPaints)
    }

    private fun drawTableHeader(
        writer: PageWriter,
        headers: List<String>,
        widths: List<Float>,
        paints: List<TextPaint>,
        bandFill: Int? = null,
        cellPad: Float = 0f
    ) {
        writer.drawTableRow(headers, paints, widths, 4f, cellPad, bandFill)
        writer.drawRowDivider(thicker = true)
    }

    private fun writeOut(
        document: PdfDocument,
        writer: PageWriter,
        outputFile: File
    ): PdfReport {
        outputFile.parentFile?.mkdirs()
        try {
            FileOutputStream(outputFile).use { document.writeTo(it) }
        } catch (e: IOException) {
            outputFile.delete()
            throw e
        }
        return PdfReport(outputFile, writer.pageNumber)
    }

    /** 页眉的用药人行；档案名为空时不画，避免出现空标签。 */
    private fun drawProfile(writer: PageWriter, profileName: String) {
        if (profileName.isBlank()) return
        writer.drawParagraph(
            context.getString(R.string.export_pdf_profile, profileName),
            bodyPaint,
            2f
        )
    }

    private fun drawHeader(writer: PageWriter, data: ReportData) {
        writer.drawParagraph(context.getString(R.string.export_pdf_title), titlePaint, 6f)
        drawProfile(writer, data.profileName)
        writer.drawParagraph(
            context.getString(
                R.string.export_pdf_range,
                data.rangeFrom.format(ISO_DATE),
                data.rangeTo.format(ISO_DATE)
            ),
            bodyPaint,
            2f
        )
        writer.drawParagraph(
            context.getString(
                R.string.export_pdf_generated,
                data.generatedAt.format(ISO_DATE)
            ),
            bodyPaint,
            14f
        )
    }

    private fun drawSummary(writer: PageWriter, data: ReportData) {
        val counts = data.counts
        writer.drawParagraph(
            context.getString(R.string.export_pdf_section_summary),
            sectionPaint,
            6f
        )
        // 紧凑为一行（自动换行），不再六行各占一行
        val line = listOf(
            context.getString(R.string.export_pdf_count_on_time, counts.onTime),
            context.getString(R.string.export_pdf_count_late, counts.late),
            context.getString(R.string.export_pdf_count_unconfirmed, counts.unconfirmed),
            context.getString(R.string.export_pdf_count_uncertain, counts.uncertain),
            context.getString(R.string.export_pdf_count_skipped, counts.skipped),
            context.getString(R.string.export_pdf_count_total, counts.total)
        ).joinToString(" · ")
        writer.drawParagraph(line, bodyPaint, 10f)
    }

    private fun drawDays(writer: PageWriter, data: ReportData) {
        writer.drawParagraph(
            context.getString(R.string.export_pdf_section_days),
            sectionPaint,
            6f
        )
        if (data.days.isEmpty()) return
        val headers = listOf(
            R.string.export_pdf_col_time,
            R.string.export_pdf_col_name,
            R.string.export_pdf_col_dose,
            R.string.export_pdf_col_status
        ).map { context.getString(it) }
        val headerPaints = List(headers.size) { recordCellBoldPaint }
        drawTableHeader(
            writer, headers, RECORD_COLUMN_WIDTHS, headerPaints, HEADER_BAND_COLOR, CELL_PAD
        )
        var zebra = false
        for (day in data.days) {
            val heading = day.date.format(ISO_DATE)
            val bandHeight = writer.heightOf(heading, recordCellBoldPaint) + 6f
            val firstRowHeight = day.rows.firstOrNull()?.let {
                writer.tableRowHeight(recordCells(it), recordPaints(it), RECORD_COLUMN_WIDTHS, CELL_PAD)
            } ?: 0f
            // 日期带与首行保持在同一页；换页时补画表头
            val pageBefore = writer.pageNumber
            writer.ensureSpace(bandHeight + firstRowHeight + TABLE_ROW_GAP)
            if (writer.pageNumber != pageBefore) {
                drawTableHeader(
                    writer, headers, RECORD_COLUMN_WIDTHS, headerPaints, HEADER_BAND_COLOR, CELL_PAD
                )
            }
            writer.drawBand(heading, recordCellBoldPaint, DATE_BAND_COLOR)
            for (row in day.rows) {
                val cells = recordCells(row)
                val paints = recordPaints(row)
                val h = writer.tableRowHeight(cells, paints, RECORD_COLUMN_WIDTHS, CELL_PAD)
                if (!writer.fits(h + TABLE_ROW_GAP)) {
                    writer.beginPage()
                    drawTableHeader(
                        writer, headers, RECORD_COLUMN_WIDTHS, headerPaints, HEADER_BAND_COLOR, CELL_PAD
                    )
                    writer.drawBand(heading, recordCellBoldPaint, DATE_BAND_COLOR)
                }
                writer.drawTableRow(
                    cells, paints, RECORD_COLUMN_WIDTHS, TABLE_ROW_GAP, CELL_PAD,
                    if (zebra) ZEBRA_COLOR else null
                )
                writer.drawRowDivider()
                zebra = !zebra
            }
        }
        writer.addGap(4f)
    }

    private fun recordCells(row: ReportRow): List<String> =
        listOf(row.timeText, row.medicineName, row.doseText, row.statusText)

    private fun recordPaints(row: ReportRow): List<TextPaint> =
        listOf(recordCellPaint, recordCellPaint, recordCellPaint, statusPaint(row.status))

    private fun drawAnomalies(writer: PageWriter, data: ReportData) {
        writer.drawParagraph(
            context.getString(R.string.export_pdf_section_anomalies),
            sectionPaint,
            6f
        )
        if (data.anomalies.isEmpty()) {
            writer.drawParagraph(
                context.getString(R.string.export_pdf_anomalies_none),
                bodyPaint,
                4f
            )
            return
        }
        for (anomaly in data.anomalies) {
            writer.drawParagraph(anomaly, bodyPaint, 2f)
        }
        writer.addGap(4f)
    }

    private fun buildLayout(text: String, paint: TextPaint): StaticLayout =
        buildLayout(text, paint, CONTENT_WIDTH.toFloat())

    /** 表格单元格用：在固定列宽内换行。 */
    private fun buildLayout(text: String, paint: TextPaint, width: Float): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width.toInt().coerceAtLeast(1))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, 1.12f)
            .setIncludePad(false)
            .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            .build()

    /** 分页写入器：持有当前页，负责页脚与内容溢出换页。 */
    private inner class PageWriter(
        private val document: PdfDocument,
        private val showPageNumber: Boolean = false
    ) {

        private var page: PdfDocument.Page? = null
        private var canvas: Canvas? = null
        private var y = 0f

        var pageNumber: Int = 0
            private set

        fun beginPage() {
            finishPage()
            pageNumber += 1
            val newPage = document.startPage(
                PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
            )
            page = newPage
            canvas = newPage.canvas
            y = MARGIN
        }

        fun finish() {
            finishPage()
        }

        /** 当前页剩余空间不足时换页。 */
        fun ensureSpace(height: Float) {
            if (y + height > CONTENT_BOTTOM && y > MARGIN) beginPage()
        }

        fun addGap(gap: Float) {
            y += gap
        }

        /** 当前页是否还放得下这段高度。 */
        fun fits(height: Float): Boolean = y + height <= CONTENT_BOTTOM

        /** 表格一行的行高：取各列中最高的那个。 */
        fun tableRowHeight(
            cells: List<String>,
            paints: List<TextPaint>,
            widths: List<Float>,
            cellPad: Float = 0f
        ): Float =
            cells.indices.maxOf { i ->
                buildLayout(cells[i], paints[i], widths[i] - 2 * cellPad).height.toFloat()
            }

        /** 按列宽依次画出各单元格，整体作为一个整体换页。 */
        fun drawTableRow(
            cells: List<String>,
            paints: List<TextPaint>,
            widths: List<Float>,
            gapAfter: Float,
            cellPad: Float = 0f,
            rowFill: Int? = null
        ) {
            val height = tableRowHeight(cells, paints, widths, cellPad)
            ensureSpace(height)
            val target = canvas ?: return
            if (rowFill != null) {
                target.drawRect(MARGIN, y, MARGIN + CONTENT_WIDTH, y + height, Paint().apply { color = rowFill })
            }
            var x = MARGIN
            cells.forEachIndexed { index, text ->
                val layout = buildLayout(text, paints[index], widths[index] - 2 * cellPad)
                target.save()
                target.translate(x + cellPad, y)
                layout.draw(target)
                target.restore()
                x += widths[index]
            }
            y += height + gapAfter
        }

        /** 跨整行的日期/分组标题带：浅色底 + 粗体文字。 */
        fun drawBand(text: String, paint: TextPaint, fill: Int, padV: Float = 3f) {
            val layout = buildLayout(text, paint, CONTENT_WIDTH - 2 * CELL_PAD)
            val h = layout.height + 2 * padV
            ensureSpace(h)
            val target = canvas ?: return
            target.drawRect(MARGIN, y, MARGIN + CONTENT_WIDTH, y + h, Paint().apply { color = fill })
            target.save()
            target.translate(MARGIN + CELL_PAD, y + padV)
            layout.draw(target)
            target.restore()
            y += h
        }

        /** 行间细分隔线；表头下用粗一点的。 */
        fun drawRowDivider(thicker: Boolean = false) {
            val target = canvas ?: return
            target.drawLine(
                MARGIN,
                y,
                MARGIN + CONTENT_WIDTH,
                y,
                if (thicker) tableHeaderLinePaint else tableLinePaint
            )
        }

        fun heightOf(text: String, paint: TextPaint): Float =
            buildLayout(text, paint).height.toFloat()

        fun drawParagraph(text: String, paint: TextPaint, gapAfter: Float = 0f) {
            if (text.isEmpty()) return
            val layout = buildLayout(text, paint)
            val height = layout.height.toFloat()
            ensureSpace(height)
            val target = canvas ?: return
            target.save()
            target.translate(MARGIN, y)
            layout.draw(target)
            target.restore()
            y += height + gapAfter
        }

        private fun finishPage() {
            val target = canvas ?: return
            // 页脚声明每页重复
            val footer = buildLayout(
                context.getString(R.string.export_pdf_footer),
                footerPaint
            )
            target.save()
            target.translate(MARGIN, FOOTER_TOP)
            footer.draw(target)
            target.restore()

            // 页码右下角（仅用药记录启用，库存/计划保持原样）
            if (showPageNumber) {
                val pnText = context.getString(R.string.export_pdf_page, pageNumber)
                val pnWidth = footerPaint.measureText(pnText)
                target.drawText(
                    pnText,
                    MARGIN + CONTENT_WIDTH - pnWidth,
                    FOOTER_TOP + footerPaint.textSize,
                    footerPaint
                )
            }

            page?.let { document.finishPage(it) }
            canvas = null
            page = null
        }
    }

    private companion object {
        const val PAGE_WIDTH = 595
        const val PAGE_HEIGHT = 842
        const val MARGIN = 40f
        const val CONTENT_WIDTH = PAGE_WIDTH - 80
        const val CONTENT_BOTTOM = PAGE_HEIGHT - 80f
        const val FOOTER_TOP = PAGE_HEIGHT - 64f
        const val TEXT_COLOR = 0xFF111111.toInt()
        const val FOOTER_COLOR = 0xFF555555.toInt()

        /** 六列列宽，合计等于内容宽度 515pt。 */
        val STOCK_COLUMN_WIDTHS = listOf(130f, 85f, 80f, 85f, 70f, 65f)

        /** 计划清单五列：药名/剂量/服药时间/服药量/备注，合计 515pt。 */
        val PLAN_DETAIL_WIDTHS = listOf(110f, 70f, 110f, 65f, 160f)
        const val TABLE_ROW_GAP = 5f

        /** 用药记录按日表四列：时间/药品/剂量/状态，合计 515pt。 */
        val RECORD_COLUMN_WIDTHS = listOf(70f, 230f, 95f, 120f)
        const val CELL_PAD = 5f
        val HEADER_BAND_COLOR = 0xFFE8F5E9.toInt()
        val ZEBRA_COLOR = 0xFFF4F6F4.toInt()
        val DATE_BAND_COLOR = 0xFFE3EBE3.toInt()

        val ISO_DATE: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

        val normalTypeface: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        val boldTypeface: Typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }

    private val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = normalTypeface
        textSize = 10.5f
        color = TEXT_COLOR
    }

    private val sectionPaint = TextPaint(bodyPaint).apply {
        typeface = boldTypeface
        textSize = 11f
    }

    private val titlePaint = TextPaint(bodyPaint).apply {
        typeface = boldTypeface
        textSize = 16f
    }

    private val footerPaint = TextPaint(bodyPaint).apply {
        textSize = 10f
        color = FOOTER_COLOR
    }

    /** 表格正文：比段落小一号，才能在六列里装下中文与长语言。 */
    private val tablePaint = TextPaint(bodyPaint).apply {
        textSize = 9.5f
    }

    private val tableBoldPaint = TextPaint(tablePaint).apply {
        typeface = boldTypeface
    }

    private val tableRowPaints: List<TextPaint> = List(STOCK_COLUMN_WIDTHS.size) { tablePaint }
    private val tableHeaderPaints: List<TextPaint> = List(STOCK_COLUMN_WIDTHS.size) { tableBoldPaint }

    /** 用药记录表专用：稍大字号 + 状态色，仅记录 PDF 使用，不影响库存/计划。 */
    private val recordCellPaint = TextPaint(tablePaint).apply { textSize = 10f }
    private val recordCellBoldPaint = TextPaint(recordCellPaint).apply { typeface = boldTypeface }

    private fun statusPaint(status: HistoryStatus): TextPaint =
        TextPaint(recordCellBoldPaint).apply { color = statusColor(status) }

    private fun statusColor(status: HistoryStatus): Int = when (status) {
        HistoryStatus.ON_TIME -> 0xFF2E7D32.toInt()
        HistoryStatus.LATE -> 0xFF8A4B00.toInt()
        HistoryStatus.UNCONFIRMED -> 0xFFBA1A1A.toInt()
        HistoryStatus.UNCERTAIN -> 0xFF38656A.toInt()
        HistoryStatus.SKIPPED -> 0xFF555555.toInt()
    }

    private val tableLinePaint = Paint().apply {
        color = 0xFFCCCCCC.toInt()
        strokeWidth = 0.6f
    }

    private val tableHeaderLinePaint = Paint().apply {
        color = 0xFF888888.toInt()
        strokeWidth = 1f
    }
}