package com.alex.pilltime.ui.medicine

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alex.pilltime.R
import com.alex.pilltime.ServiceLocator
import com.alex.pilltime.data.entity.AppSettings
import com.alex.pilltime.data.entity.Medicine
import com.alex.pilltime.data.entity.Schedule
import com.alex.pilltime.domain.isLowStock
import java.util.Locale
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 药品列表的一行。 */
data class MedicineRowUi(
    val id: Long,
    val name: String,
    val thumbPath: String?,
    /** 基本参数：剂型 + 规格，如"片剂 · 500 mg"。 */
    val paramsText: String,
    /** 全部启用的计划，逐条展示；为空表示还没建计划。 */
    val rules: List<MedicineRuleUi>,
    val stockText: String?,
    val lowStock: Boolean,
    /** 排序权重：0 缺货 / 1 低库存 / 2 充足 / 3 无法估算。 */
    val sortRank: Int = 2,
    /** 排序用的剩余天数，无法估算时为 [Double.MAX_VALUE]。 */
    val sortDays: Double = Double.MAX_VALUE
)

/** 一条计划在列表里的展示：规则整句 + 可选的递减说明。 */
data class MedicineRuleUi(val ruleText: String, val taperText: String?)

/** 列表排序：按名称（默认，与数据库顺序一致）或按「快用完」优先。 */
enum class MedicineListSort { NAME, URGENCY }

data class MedicineListUiState(
    val loading: Boolean = true,
    val query: String = "",
    val sort: MedicineListSort = MedicineListSort.NAME,
    val rows: List<MedicineRowUi> = emptyList(),
    /** 不受搜索影响的药品总数；大于 0 而 rows 为空说明是「没有匹配」。 */
    val totalCount: Int = 0
)

/**
 * 药品列表：药品、计划与库存一起映射成行。
 * 每行展开该药全部启用的计划，不再折成"另有 N 条规则"。
 * 排序与搜索在这一层完成，页面只负责渲染。
 */
class MedicineListViewModel : ViewModel() {

    private val medicineRepository = ServiceLocator.medicineRepository
    private val scheduleRepository = ServiceLocator.scheduleRepository
    private val stockRepository = ServiceLocator.stockRepository
    private val settingsRepository = ServiceLocator.settingsRepository
    private val alarmScheduler = ServiceLocator.alarmScheduler
    private val formatter = MedicineTextFormatter(ServiceLocator.appContext)
    private val context = ServiceLocator.appContext

    private val queryFlow = MutableStateFlow("")
    private val sortFlow = MutableStateFlow(MedicineListSort.NAME)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val allRows: Flow<List<MedicineRowUi>> = settingsRepository.settings
        .flatMapLatest { settings ->
            combine(
                medicineRepository.observeMedicines(settings.activeProfileId),
                scheduleRepository.observeSchedules(settings.activeProfileId)
            ) { medicines, schedules -> medicines to schedules }
                .map { (medicines, schedules) -> buildRows(medicines, schedules, settings) }
        }

    val uiState: StateFlow<MedicineListUiState> =
        combine(allRows, queryFlow, sortFlow) { rows, query, sort ->
            val needle = query.trim()
            val filtered = if (needle.isEmpty()) {
                rows
            } else {
                rows.filter { it.name.contains(needle, ignoreCase = true) }
            }
            MedicineListUiState(
                loading = false,
                query = query,
                sort = sort,
                rows = sortRows(filtered, sort),
                totalCount = rows.size
            )
        }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = MedicineListUiState()
            )

    fun setQuery(value: String) {
        queryFlow.value = value
    }

    fun setSort(value: MedicineListSort) {
        sortFlow.value = value
    }

    /** 删除药品：软删除（计划随之清掉，记录与库存流水保留），随后重排闹钟。 */
    fun delete(medicineId: Long) {
        viewModelScope.launch {
            medicineRepository.delete(medicineId)
            alarmScheduler.rescheduleAll()
        }
    }

    /**
     * 按名称时直接沿用数据库顺序（ORDER BY name），不再二次排序，
     * 保证默认列表与改动前完全一致。
     */
    private fun sortRows(rows: List<MedicineRowUi>, sort: MedicineListSort): List<MedicineRowUi> =
        when (sort) {
            MedicineListSort.NAME -> rows

            // 缺货 → 低库存 → 充足 → 无法估算；同组按天数再按名称
            MedicineListSort.URGENCY -> rows.sortedWith(
                compareBy<MedicineRowUi> { it.sortRank }
                    .thenBy { it.sortDays }
                    .thenBy { it.name.lowercase(Locale.ROOT) }
            )
        }

    private suspend fun buildRows(
        medicines: List<Medicine>,
        schedules: List<Schedule>,
        settings: AppSettings
    ): List<MedicineRowUi> {
        val schedulesByMedicine = schedules.groupBy { it.medicineId }
        return medicines.map { medicine ->
            val enabledSchedules = schedulesByMedicine[medicine.id].orEmpty()
                .filter { it.enabled }
                .sortedBy { it.id }
            val stockQty = stockRepository.currentStock(medicine.id)
            val days = stockRepository.remainingDays(medicine.id)
            val lowStock = stockQty <= 0 || isLowStock(days, settings.lowStockDaysThreshold)

            MedicineRowUi(
                id = medicine.id,
                name = medicine.name,
                thumbPath = medicine.thumbPath ?: medicine.imagePath,
                paramsText = context.getString(formLabelRes(medicine.form)) +
                    " · " + specToText(medicine.specValue) + " " + medicine.specUnit,
                rules = enabledSchedules.map { schedule ->
                    MedicineRuleUi(
                        ruleText = formatter.ruleText(schedule, medicine.doseUnit),
                        taperText = formatter.taperText(
                            schedule,
                            scheduleRepository.getTaperSteps(schedule.id),
                            medicine.doseUnit
                        )
                    )
                },
                stockText = when {
                    // 没库存时提示补药；有库存时展示剩余量，能估算时附剩余天数
                    stockQty <= 0 -> context.getString(R.string.medicine_stock_low)
                    days.isFinite() -> context.getString(
                        R.string.medicine_stock_qty,
                        formatter.doseText(stockQty, medicine.doseUnit)
                    ) + " · " + if (days < 1.0) {
                        // 每天多次服药时库存可能只够半天，不能显示成「约剩 0 天」
                        context.getString(R.string.stock_days_less_than_one)
                    } else {
                        context.getString(R.string.medicine_stock_days, days.toInt())
                    }
                    else -> context.getString(
                        R.string.medicine_stock_qty,
                        formatter.doseText(stockQty, medicine.doseUnit)
                    )
                },
                lowStock = lowStock,
                sortRank = when {
                    stockQty <= 0 -> 0
                    lowStock -> 1
                    days.isFinite() -> 2
                    else -> 3
                },
                sortDays = if (days.isFinite()) days else Double.MAX_VALUE
            )
        }
    }
}