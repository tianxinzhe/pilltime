package com.alex.pilltime.ui.medicine

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alex.pilltime.R
import com.alex.pilltime.ServiceLocator
import com.alex.pilltime.data.entity.TaperStep
import com.alex.pilltime.domain.MealTimes
import com.alex.pilltime.domain.displayName
import com.alex.pilltime.domain.formatDoseQty
import com.alex.pilltime.domain.model.MealType
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ScheduleEditUiState(
    val loading: Boolean = true,
    val medicineName: String = "",
    val doseUnit: String = "",
    val splittable: Boolean = true,
    val isNew: Boolean = true,
    val form: ScheduleForm = ScheduleForm(),
    val taperEnabled: Boolean = false,
    val taperSteps: List<TaperStepDraft> = emptyList(),
    val errors: Set<ScheduleFormError> = emptySet(),
    val previewText: String = "",
    /** 当前档案的饭点：餐次行后面要把“早饭 08:00”这种实际时刻回显出来。 */
    val meals: MealTimes = MealTimes.DEFAULT
)

/**
 * 计划编辑：锚点、节奏、剂量与提醒有效时段。
 * 表单每次变化都重算"规则预览"，保存前统一校验；不静默取整剂量。
 */
class ScheduleEditViewModel : ViewModel() {

    private val medicineRepository = ServiceLocator.medicineRepository
    private val scheduleRepository = ServiceLocator.scheduleRepository
    private val settingsRepository = ServiceLocator.settingsRepository
    private val alarmScheduler = ServiceLocator.alarmScheduler
    private val formatter = MedicineTextFormatter(ServiceLocator.appContext)
    private val context = ServiceLocator.appContext

    private val _uiState = MutableStateFlow(ScheduleEditUiState())
    val uiState: StateFlow<ScheduleEditUiState> = _uiState.asStateFlow()

    private val _close = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val close: SharedFlow<Unit> = _close.asSharedFlow()

    private var loadedMedicineId: Long = -1L
    private var loadedScheduleId: Long = -1L

    fun load(medicineId: Long, scheduleId: Long, defaultStartDate: LocalDate? = null) {
        if (loadedMedicineId == medicineId && loadedScheduleId == scheduleId) return
        loadedMedicineId = medicineId
        loadedScheduleId = scheduleId

        viewModelScope.launch {
            val medicine = medicineRepository.get(medicineId)
            // 新建计划的提醒窗口默认值取当前档案的设置
            val settings = settingsRepository.get()
            val profileSettings = settingsRepository.getProfileSettings(settings.activeProfileId)
            val existing = if (scheduleId != 0L) scheduleRepository.getById(scheduleId) else null
            val existingSteps = if (scheduleId != 0L) {
                scheduleRepository.getTaperSteps(scheduleId)
            } else {
                emptyList()
            }
            val form = existing?.let { scheduleToDraft(it) } ?: ScheduleForm(
                startDate = defaultStartDate ?: LocalDate.now(),
                earlyText = profileSettings.defaultEarlyMinutes.toString(),
                lateText = profileSettings.defaultLateMinutes.toString()
            )
            _uiState.value = ScheduleEditUiState(
                loading = false,
                medicineName = medicine?.displayName().orEmpty(),
                doseUnit = medicine?.doseUnit.orEmpty(),
                splittable = medicine?.splittable ?: true,
                isNew = existing == null,
                form = form,
                taperEnabled = existing?.taperEnabled ?: false,
                taperSteps = existingSteps.map { step ->
                    TaperStepDraft(
                        startDate = step.startDate,
                        doseText = formatDoseQty(step.doseQtyX10, Locale.US)
                    )
                },
                meals = settingsRepository.activeMealTimes()
            )
            refreshPreview()
        }
    }

    fun updateForm(transform: (ScheduleForm) -> ScheduleForm) {
        _uiState.update { it.copy(form = transform(it.form), errors = emptySet()) }
        refreshPreview()
    }

    /** 勾选/取消某个餐次行；始终至少保留一个勾选，避免保存出 0 条计划。 */
    fun toggleMealRow(meal: MealType) {
        updateForm { form ->
            val row = form.mealPlans.firstOrNull { it.meal == meal } ?: return@updateForm form
            if (row.enabled && form.enabledMealPlans.size <= 1) return@updateForm form
            form.copy(
                mealPlans = form.mealPlans.map {
                    if (it.meal == meal) it.copy(enabled = !it.enabled) else it
                }
            )
        }
    }

    /** 某个餐次行的偏移分钟（饭前为负）。 */
    fun setMealOffset(meal: MealType, text: String) {
        updateForm { form ->
            form.copy(
                mealPlans = form.mealPlans.map {
                    if (it.meal == meal) it.copy(offsetMinText = text) else it
                }
            )
        }
    }

    /** 加一行固定时刻：复制上一行并推后一小时，跨 24 点回绕。 */
    fun addTimePlan() {
        updateForm { form ->
            val last = form.timePlans.lastOrNull() ?: TimePlanDraft()
            form.copy(
                timePlans = form.timePlans +
                    TimePlanDraft((last.clockHour + 1) % 24, last.clockMinute)
            )
        }
    }

    /** 删一行固定时刻；只剩一行时忽略，避免保存出 0 条计划。 */
    fun removeTimePlan(index: Int) {
        updateForm { form ->
            if (form.timePlans.size <= 1 || index !in form.timePlans.indices) {
                return@updateForm form
            }
            form.copy(timePlans = form.timePlans.filterIndexed { i, _ -> i != index })
        }
    }

    fun setTimePlan(index: Int, hour: Int, minute: Int) {
        updateForm { form ->
            if (index !in form.timePlans.indices) return@updateForm form
            form.copy(
                timePlans = form.timePlans.mapIndexed { i, plan ->
                    if (i == index) TimePlanDraft(hour, minute) else plan
                }
            )
        }
    }

    fun save() {
        val state = _uiState.value
        // 按需用药没有固定节奏；递减方案挂在单条计划上，多条时不可用
        val taperActive = state.taperEnabled && !state.form.isPrn && !state.form.hasMultipleSlots
        val taperResult = if (taperActive) {
            buildTaperSteps(state.taperSteps, state.splittable)
        } else {
            TaperBuildResult()
        }
        val result = draftToSchedules(
            form = state.form,
            medicineId = loadedMedicineId,
            splittable = state.splittable,
            scheduleId = if (state.isNew) 0L else loadedScheduleId,
            taperEnabled = taperActive
        )
        if (result.schedules.isEmpty() || taperResult.errors.isNotEmpty()) {
            _uiState.update { it.copy(errors = result.errors + taperResult.errors) }
            return
        }
        viewModelScope.launch {
            val ids = scheduleRepository.saveAll(result.schedules)
            val singleId = ids.singleOrNull()
            if (taperActive && singleId != null) {
                scheduleRepository.saveTaperSteps(
                    scheduleId = singleId,
                    steps = taperResult.steps.map { step ->
                        TaperStep(
                            scheduleId = singleId,
                            startDate = step.startDate,
                            doseQtyX10 = step.doseQtyX10
                        )
                    }
                )
            }
            alarmScheduler.rescheduleAll()
            _close.emit(Unit)
        }
    }

    /** 开启时用当前表单生成第一步，关闭时清空步骤。 */
    fun setTaperEnabled(enabled: Boolean) {
        // 多条计划时递减方案没有归属，UI 已置灰，这里拦住直接调用
        if (enabled && _uiState.value.form.hasMultipleSlots) return
        _uiState.update { state ->
            state.copy(
                taperEnabled = enabled,
                taperSteps = if (enabled) {
                    state.taperSteps.ifEmpty {
                        listOf(
                            TaperStepDraft(
                                startDate = state.form.startDate,
                                doseText = state.form.doseText
                            )
                        )
                    }
                } else {
                    emptyList()
                },
                errors = emptySet()
            )
        }
    }

    fun addTaperStep() {
        _uiState.update { state ->
            val last = state.taperSteps.lastOrNull()
            val newStep = TaperStepDraft(
                startDate = (last?.startDate ?: state.form.startDate).plusDays(1),
                doseText = last?.doseText ?: state.form.doseText
            )
            state.copy(taperSteps = state.taperSteps + newStep, errors = emptySet())
        }
    }

    fun updateTaperStep(index: Int, startDate: LocalDate? = null, doseText: String? = null) {
        _uiState.update { state ->
            if (index !in state.taperSteps.indices) return@update state
            val steps = state.taperSteps.toMutableList()
            val current = steps[index]
            steps[index] = current.copy(
                startDate = startDate ?: current.startDate,
                doseText = doseText ?: current.doseText
            )
            state.copy(taperSteps = steps, errors = emptySet())
        }
    }

    fun removeTaperStep(index: Int) {
        _uiState.update { state ->
            if (index !in state.taperSteps.indices) return@update state
            state.copy(
                taperSteps = state.taperSteps.filterIndexed { i, _ -> i != index },
                errors = emptySet()
            )
        }
    }

    fun delete() {
        if (loadedScheduleId == 0L) return
        viewModelScope.launch {
            scheduleRepository.delete(loadedScheduleId)
            alarmScheduler.rescheduleAll()
            _close.emit(Unit)
        }
    }

    /** 表单变化后重算预览，非法输入按默认值兜底，保证始终有一句话。 */
    private fun refreshPreview() {
        val state = _uiState.value
        if (state.loading) return
        val previews = draftToPreviewSchedules(state.form, loadedMedicineId)
        val text = if (previews.size <= 1) {
            val rule = previews.firstOrNull()?.let { formatter.ruleText(it, state.doseUnit) }.orEmpty()
            context.getString(R.string.schedule_preview, rule)
        } else {
            // 多条时整句会重复「每天」，所以只拼「时刻 + 剂量」片段
            val anchors = previews.joinToString(
                context.getString(R.string.schedule_preview_separator)
            ) { formatter.anchorText(it, state.doseUnit) }
            context.getString(
                R.string.schedule_preview_multi,
                context.resources.getQuantityString(
                    R.plurals.schedule_times_per_day,
                    previews.size,
                    previews.size
                ),
                anchors
            )
        }
        _uiState.update { it.copy(previewText = text) }
    }
}