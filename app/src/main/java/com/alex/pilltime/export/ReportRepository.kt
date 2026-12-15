package com.alex.pilltime.export

import android.content.Context
import com.alex.pilltime.R
import com.alex.pilltime.ServiceLocator
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * 报告仓库：读取当前档案的药品、计划、记录与库存，组装 ReportData 并输出 PDF。
 * 所有数据库读取与文件写入都在 IO 线程完成。
 */
class ReportRepository(private val context: Context) {

    private val texts = AndroidReportTextProvider(context)
    private val generator = PdfReportGenerator(context)

    /**
     * 当前用药人的显示名，供三类报告的页眉使用。
     * 档案名允许为空（默认档案），此时回退到「默认档案」文案。
     */
    private suspend fun activeProfileLabel(): String {
        val id = ServiceLocator.settingsRepository.get().activeProfileId
        val raw = ServiceLocator.database.profileDao().getById(id)?.name?.trim().orEmpty()
        return raw.ifEmpty { context.getString(R.string.profile_default_name) }
    }

    /** 组装所选范围的报告；范围为空时返回 Empty，不产生文件。 */
    suspend fun assemble(
        rangeDays: Int,
        today: LocalDate = LocalDate.now()
    ): ReportAssembly = withContext(Dispatchers.IO) {
        val days = if (rangeDays in RANGE_OPTIONS) rangeDays else DEFAULT_RANGE_DAYS
        val zone = ZoneId.systemDefault()
        val settings = ServiceLocator.settingsRepository.get()
        // 饭点按当前档案取
        val meals = ServiceLocator.settingsRepository
            .getProfileSettings(settings.activeProfileId)
            .toMealTimes()
        val medicines = ServiceLocator.medicineRepository
            .observeMedicines(settings.activeProfileId)
            .first()
        // 药名解析要含已软删除的药品，否则删掉的药在往年记录里只剩空白
        val medicinesIncludingDeleted = ServiceLocator.medicineRepository
            .observeMedicinesIncludingDeleted(settings.activeProfileId)
            .first()
        val schedules = ServiceLocator.scheduleRepository
            .observeSchedules(settings.activeProfileId)
            .first()
        val from = today.minusDays(days.toLong() - 1)
        val logs = ServiceLocator.doseRepository.observeRange(from, today, zone).first()
            .filter { it.profileId == settings.activeProfileId }
        val taperSteps = ServiceLocator.scheduleRepository.getAllTaperSteps()
        val stockX10ByMedicine = medicines.associate { medicine ->
            medicine.id to ServiceLocator.stockRepository.currentStock(medicine.id)
        }

        val assembly = assembleReport(
            rangeDays = days,
            today = today,
            zone = zone,
            meals = meals,
            medicines = medicines,
            schedules = schedules,
            taperSteps = taperSteps,
            logs = logs,
            stockX10ByMedicine = stockX10ByMedicine,
            texts = texts,
            now = Instant.now(),
            medicinesForNameLookup = medicinesIncludingDeleted
        )
        when (assembly) {
            is ReportAssembly.Empty -> assembly
            is ReportAssembly.Ready ->
                ReportAssembly.Ready(assembly.data.copy(profileName = activeProfileLabel()))
        }
    }

    /** 组装当前档案的库存清单；没有药品时返回 Empty，不产生文件。 */
    suspend fun assembleStock(
        today: LocalDate = LocalDate.now()
    ): StockReportAssembly = withContext(Dispatchers.IO) {
        val settings = ServiceLocator.settingsRepository.get()
        val medicines = ServiceLocator.medicineRepository
            .observeMedicines(settings.activeProfileId)
            .first()
        if (medicines.isEmpty()) return@withContext StockReportAssembly.Empty

        val stockX10ByMedicine = medicines.associate { medicine ->
            medicine.id to ServiceLocator.stockRepository.currentStock(medicine.id)
        }
        val daysByMedicine = medicines.associate { medicine ->
            medicine.id to ServiceLocator.stockRepository.remainingDays(medicine.id, today)
        }
        // 日均消耗与剩余天数用同一个 30 天窗口，两项数字才对得上
        val dailyX10ByMedicine = medicines.associate { medicine ->
            medicine.id to ServiceLocator.stockRepository.dailyDoseX10(medicine.id, today)
        }

        val assembly = assembleStockReport(
            medicines = medicines,
            stockX10ByMedicine = stockX10ByMedicine,
            daysByMedicine = daysByMedicine,
            dailyX10ByMedicine = dailyX10ByMedicine,
            lowStockDaysThreshold = settings.lowStockDaysThreshold,
            texts = texts,
            today = today
        )
        when (assembly) {
            is StockReportAssembly.Empty -> assembly
            is StockReportAssembly.Ready ->
                StockReportAssembly.Ready(assembly.data.copy(profileName = activeProfileLabel()))
        }
    }

    /** 组装当前档案的用药计划清单；没有药品或没有启用计划时返回 Empty。 */
    suspend fun assemblePlans(
        today: LocalDate = LocalDate.now()
    ): PlanReportAssembly = withContext(Dispatchers.IO) {
        val settings = ServiceLocator.settingsRepository.get()
        val medicines = ServiceLocator.medicineRepository
            .observeMedicines(settings.activeProfileId)
            .first()
        if (medicines.isEmpty()) return@withContext PlanReportAssembly.Empty

        val schedules = ServiceLocator.scheduleRepository
            .observeSchedules(settings.activeProfileId)
            .first()
        // 只为要列出的启用计划读递减步骤，不为无关计划多做查询
        val enabledScheduleIds = schedules.filter { it.enabled }.map { it.id }
        val taperSteps = ServiceLocator.scheduleRepository.getTaperStepsFor(enabledScheduleIds)

        val assembly = assemblePlanReport(
            medicines = medicines,
            schedulesByMedicine = schedules.groupBy { it.medicineId },
            taperStepsBySchedule = taperSteps,
            texts = texts,
            today = today
        )
        when (assembly) {
            is PlanReportAssembly.Empty -> assembly
            is PlanReportAssembly.Ready ->
                PlanReportAssembly.Ready(assembly.data.copy(profileName = activeProfileLabel()))
        }
    }

    /** 输出到 cache/reports，写入前清空旧文件，避免缓存膨胀。 */
    suspend fun export(data: ReportData): PdfReport = withContext(Dispatchers.IO) {
        val output = prepareOutputFile(
            context.getString(R.string.export_file_prefix),
            data.generatedAt
        )
        generator.generateWithInfo(data, output)
    }

    /** 库存清单单独用文件名前缀，避免与服药记录互相覆盖。 */
    suspend fun exportStock(data: StockReportData): PdfReport = withContext(Dispatchers.IO) {
        val output = prepareOutputFile(
            context.getString(R.string.export_file_prefix_stock),
            data.generatedAt
        )
        generator.generateStockWithInfo(data, output)
    }

    /** 用药计划清单同样独立前缀，三类导出互不覆盖。 */
    suspend fun exportPlans(data: PlanReportData): PdfReport = withContext(Dispatchers.IO) {
        val output = prepareOutputFile(
            context.getString(R.string.export_file_prefix_plans),
            data.generatedAt
        )
        generator.generatePlansWithInfo(data, output)
    }

    private fun prepareOutputFile(prefix: String, date: LocalDate): File {
        val dir = File(context.cacheDir, REPORTS_DIR)
        if (!dir.exists() && !dir.mkdirs()) {
            throw IOException("Unable to create report directory")
        }
        dir.listFiles()?.forEach { file ->
            if (file.isFile) file.delete()
        }
        return File(dir, reportFileName(prefix, date))
    }

    private companion object {
        val RANGE_OPTIONS = setOf(7, 30, 90)
        const val DEFAULT_RANGE_DAYS = 30
        const val REPORTS_DIR = "reports"
    }
}