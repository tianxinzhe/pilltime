package com.alex.pilltime.ui.medicine

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alex.pilltime.ServiceLocator
import com.alex.pilltime.data.entity.Medicine
import com.alex.pilltime.domain.displayName
import com.alex.pilltime.domain.model.MedicineForm
import com.alex.pilltime.scan.MedicineBoxInfo
import com.alex.pilltime.scan.MedicineBoxParser
import com.alex.pilltime.scan.MlKitRecognizer
import com.alex.pilltime.ui.stock.parseQuantityX10
import com.alex.pilltime.util.ImageStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlin.math.abs
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 药盒识别的展示模型：既带原始识别值（用于写表单），
 * 也带已本地化的展示文案（对话框直接显示，不在界面里再拼字符串）。
 */
data class MedicineBoxScanUi(
    val nameChoices: List<String> = emptyList(),
    val selectedNameIndex: Int = 0,
    val form: MedicineForm? = null,
    val formText: String? = null,
    val specValue: Double? = null,
    val specUnit: String? = null,
    val specText: String? = null,
    val packSize: Int? = null
)

/** 药品编辑页里的一条计划。 */
data class MedicineScheduleUi(
    val id: Long,
    val ruleText: String,
    val taperText: String?,
    val enabled: Boolean
)

data class MedicineEditUiState(
    val loading: Boolean = true,
    val medicineId: Long = 0L,
    val isNew: Boolean = true,
    val name: String = "",
    val form: MedicineForm = MedicineForm.TABLET,
    val specValue: String = "",
    val specUnit: String = "mg",
    val doseUnit: String = "片",
    val splittable: Boolean = true,
    val packSize: String = "",
    /** 新建时录入的当前库存（可选）；编辑已有药品时不显示该字段。 */
    val initialStock: String = "",
    val autoDeductStock: Boolean = true,
    val note: String = "",
    val imagePath: String? = null,
    val thumbPath: String? = null,
    val schedules: List<MedicineScheduleUi> = emptyList(),
    val nameError: Boolean = false,
    val specError: Boolean = false,
    /** 当前库存格式非法或超出范围。 */
    val stockInvalid: Boolean = false,
    /** 不可拆分剂型时，当前库存必须是整数。 */
    val stockNotInteger: Boolean = false,
    val photoError: Boolean = false,
    /** 药盒识别中：驱动输入框的加载状态。 */
    val boxScanRunning: Boolean = false,
    /** 待用户确认的药盒识别结果，非空时弹出确认对话框。 */
    val boxScanSuggestion: MedicineBoxScanUi? = null,
    val boxScanFailed: Boolean = false,
    /** 保存时发现同一档案已有同名药品，等用户确认；非空时弹出对话框。 */
    val duplicateWarning: MedicineDuplicateUi? = null
)

/** 同名药品确认框的内容：已有药品的显示名（带规格），以及规格是否与当前填写的一致。 */
data class MedicineDuplicateUi(
    val existingName: String,
    val sameSpec: Boolean
)

/**
 * 药品编辑：字段先放在内存态里，保存时一次性写库；计划列表由仓库 Flow 驱动，
 * 因此从计划编辑页返回后会自动刷新。
 */
class MedicineEditViewModel : ViewModel() {

    private val medicineRepository = ServiceLocator.medicineRepository
    private val stockRepository = ServiceLocator.stockRepository
    private val scheduleRepository = ServiceLocator.scheduleRepository
    private val settingsRepository = ServiceLocator.settingsRepository
    private val alarmScheduler = ServiceLocator.alarmScheduler
    private val formatter = MedicineTextFormatter(ServiceLocator.appContext)
    private val context = ServiceLocator.appContext
    private val recognizer = MlKitRecognizer()

    private val _uiState = MutableStateFlow(MedicineEditUiState())
    val uiState: StateFlow<MedicineEditUiState> = _uiState.asStateFlow()

    private val _close = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val close: SharedFlow<Unit> = _close.asSharedFlow()

    /**
     * 与当前输入药名同名的全部药品（同一档案、不区分大小写），包括正在编辑的这一条，
     * 这样同名不同规格的药能同时看到；页面会把当前这条标为「当前」。
     * 随输入实时计算：页面据此提示"可能已经添加过"，并可直达其他同名药品。
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val sameNameMedicines: StateFlow<List<Medicine>> = combine(
        settingsRepository.settings.flatMapLatest { settings ->
            medicineRepository.observeMedicines(settings.activeProfileId)
        },
        uiState
    ) { medicines, state ->
        val name = state.name.trim()
        if (name.isEmpty()) {
            emptyList()
        } else {
            val matched = medicines.filter { it.name.equals(name, ignoreCase = true) }
            // 除了自己之外还有同名药才提示；只有这一盒时不报「已有同名药品」
            if (matched.none { it.id != state.medicineId }) emptyList() else matched
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private var loadedId: Long? = null
    /** 数据库里原有的图片路径，保存成功且更换后才删除，避免取消编辑时丢图。 */
    private var originalImagePath: String? = null
    private var originalThumbPath: String? = null
    private var stagedImagePath: String? = null
    private var stagedThumbPath: String? = null

    fun load(medicineId: Long) {
        if (loadedId == medicineId) return
        loadedId = medicineId
        if (medicineId == 0L) {
            originalImagePath = null
            originalThumbPath = null
            _uiState.value = MedicineEditUiState(loading = false, medicineId = 0L, isNew = true)
            return
        }
        viewModelScope.launch {
            val medicine = medicineRepository.get(medicineId)
            if (medicine == null) {
                _uiState.value = MedicineEditUiState(loading = false, medicineId = medicineId, isNew = false)
                return@launch
            }
            originalImagePath = medicine.imagePath
            originalThumbPath = medicine.thumbPath
            _uiState.value = medicine.toUiState()
            scheduleRepository.observeMedicineWithSchedules(medicineId).collect { schedules ->
                val stepsBySchedule = scheduleRepository.getTaperStepsFor(schedules.map { it.id })
                _uiState.update { state ->
                    state.copy(
                        schedules = schedules.map { schedule ->
                            MedicineScheduleUi(
                                id = schedule.id,
                                ruleText = formatter.ruleText(schedule, medicine.doseUnit),
                                taperText = formatter.taperText(
                                    schedule,
                                    stepsBySchedule[schedule.id].orEmpty(),
                                    medicine.doseUnit
                                ),
                                enabled = schedule.enabled
                            )
                        }
                    )
                }
            }
        }
    }

    fun onNameChange(value: String) =
        _uiState.update { it.copy(name = value, nameError = false) }

    /** 切换剂型时联动：剂量单位切到该剂型的默认值，掰开设置只在片剂下保留用户选择。 */
    fun onFormChange(value: MedicineForm) = _uiState.update { switchForm(it, value) }

    /**
     * 切换剂型的唯一实现，手动切换与药盒识别回填都走这里，避免两套联动逻辑走岔。
     * 规格单位只在用户没改过（为空或仍是旧剂型默认值）时才会回落，手填的单位保留。
     */
    private fun switchForm(state: MedicineEditUiState, value: MedicineForm): MedicineEditUiState {
        val unitOptions = formDoseUnitOptions(value)
        val specUnit = if (
            state.specUnit.isBlank() || state.specUnit == formDefaultSpecUnit(state.form)
        ) {
            formDefaultSpecUnit(value)
        } else {
            state.specUnit
        }
        return state.copy(
            form = value,
            doseUnit = if (state.doseUnit in unitOptions) {
                state.doseUnit
            } else {
                formDefaultDoseUnit(value)
            },
            splittable = if (isSplittableByUser(value)) {
                state.splittable
            } else {
                formFixedSplittable(value)
            },
            specUnit = specUnit,
            specError = false
        )
    }

    fun onSpecValueChange(value: String) =
        _uiState.update { it.copy(specValue = value, specError = false) }

    fun onSpecUnitChange(value: String) =
        _uiState.update { it.copy(specUnit = value, specError = false) }

    fun onDoseUnitChange(value: String) =
        _uiState.update { it.copy(doseUnit = value, specError = false) }

    fun onSplittableChange(value: Boolean) = _uiState.update { it.copy(splittable = value) }

    fun onPackSizeChange(value: String) = _uiState.update { it.copy(packSize = value) }

    fun onInitialStockChange(value: String) = _uiState.update {
        it.copy(initialStock = value, stockInvalid = false, stockNotInteger = false)
    }

    fun onAutoDeductChange(value: Boolean) = _uiState.update { it.copy(autoDeductStock = value) }

    fun onNoteChange(value: String) = _uiState.update { it.copy(note = value) }

    /** 端侧识别是否可用；不可用时界面隐藏识别入口。 */
    fun isScanAvailable(): Boolean = recognizer.isAvailable(context)

    /** 识别药盒文字并提取药名/剂型/规格/每盒数量，结果只进待确认弹窗，不直接写表单。 */
    fun scanMedicineBox(uri: Uri) {
        if (_uiState.value.boxScanRunning) return
        _uiState.update {
            it.copy(boxScanRunning = true, boxScanFailed = false, boxScanSuggestion = null)
        }
        viewModelScope.launch {
            val lines = recognizer.recognizeText(context, uri)
            val suggestion = MedicineBoxParser.parse(lines).toScanUi()
            _uiState.update {
                it.copy(
                    boxScanRunning = false,
                    boxScanSuggestion = suggestion,
                    // 四个字段一个都没识别到才算失败，界面提示手动填写
                    boxScanFailed = suggestion == null
                )
            }
        }
    }

    /** 多个药名候选时在弹窗里单选。 */
    fun selectBoxScanName(index: Int) = _uiState.update { state ->
        val suggestion = state.boxScanSuggestion ?: return@update state
        val lastIndex = suggestion.nameChoices.lastIndex.coerceAtLeast(0)
        state.copy(
            boxScanSuggestion = suggestion.copy(selectedNameIndex = index.coerceIn(0, lastIndex))
        )
    }

    /**
     * 用户确认后才写入表单，且只填空字段：已填过的药名/剂型/规格/数量一律保留。
     * 剂型的联动（剂量单位、掰开、规格单位）复用 switchForm，与手动切换完全一致。
     */
    fun applyBoxScan() = _uiState.update { state ->
        val suggestion = state.boxScanSuggestion ?: return@update state
        var next = state.copy(boxScanSuggestion = null, boxScanFailed = false)

        // 药名：空才写，多候选时用弹窗里选中的那个
        if (next.name.isBlank()) {
            val picked = suggestion.nameChoices.getOrNull(suggestion.selectedNameIndex)
            if (picked != null) next = next.copy(name = picked, nameError = false)
        }

        // 剂型：与当前不同才切换
        val form = suggestion.form
        if (form != null && form != next.form) next = switchForm(next, form)

        // 规格：数值与单位当成一个整体；数值为空（用户没填过）且单位与剂型相容才写入，
        // 避免出现「片剂 3 ml」这种自相矛盾的组合
        if (next.specValue.isBlank() &&
            suggestion.specValue != null &&
            formAcceptsSpecUnit(next.form, suggestion.specUnit)
        ) {
            next = next.copy(
                specValue = specToText(suggestion.specValue),
                specUnit = suggestion.specUnit ?: next.specUnit,
                specError = false
            )
        }

        // 每盒数量：空才写
        if (next.packSize.isBlank() && suggestion.packSize != null) {
            next = next.copy(packSize = suggestion.packSize.toString())
        }
        next
    }

    fun dismissBoxScan() = _uiState.update { it.copy(boxScanSuggestion = null) }

    /**
     * 选图后的唯一入口：先按原有逻辑压缩落盘并刷新预览，再决定要不要识别。
     * 只有新建态才自动识别——编辑已有药品时用户多半只是想换张照片，
     * 突然弹出的识别结果容易把已经填好的内容带偏，所以编辑态留给「从照片识别并填入」手动触发。
     */
    fun onPhotoPicked(uri: Uri) {
        attachPhoto(uri)
        if (_uiState.value.isNew && isScanAvailable()) {
            scanMedicineBox(uri)
        }
    }

    /** 对当前已保存的照片重新识别：编辑态不自动识别，这里给一个手动重试的入口。 */
    fun rescanPhoto() {
        val path = _uiState.value.imagePath ?: return
        if (!isScanAvailable()) return
        scanMedicineBox(Uri.fromFile(File(path)))
    }

    /** 解析结果转展示模型；四个字段全空返回 null，界面据此提示手动填写。 */
    private fun MedicineBoxInfo.toScanUi(): MedicineBoxScanUi? {
        if (nameCandidates.isEmpty() && form == null && specValue == null && packSize == null) {
            return null
        }
        return MedicineBoxScanUi(
            nameChoices = nameCandidates,
            form = form,
            formText = form?.let { context.getString(formLabelRes(it)) },
            specValue = specValue,
            specUnit = specUnit,
            specText = if (specValue != null && specUnit != null) {
                "${specToText(specValue)} $specUnit"
            } else {
                null
            },
            packSize = packSize
        )
    }

    /** 选图后立即压缩落盘并更新预览，真正写库在保存时进行。 */
    fun attachPhoto(uri: Uri) {
        viewModelScope.launch {
            runCatching { ImageStore.save(context, uri) }
                .onSuccess { (imagePath, thumbPath) ->
                    // 同一药品在保存前多次选图时，清掉上一次尚未落库的临时文件
                    val abandonedImage = stagedImagePath
                    val abandonedThumb = stagedThumbPath
                    stagedImagePath = imagePath
                    stagedThumbPath = thumbPath
                    withContext(Dispatchers.IO) {
                        ImageStore.delete(abandonedImage, abandonedThumb)
                    }
                    _uiState.update {
                        it.copy(imagePath = imagePath, thumbPath = thumbPath, photoError = false)
                    }
                }
                .onFailure {
                    _uiState.update { it.copy(photoError = true) }
                }
        }
    }

    /** 只清空表单里的照片，文件在保存成功后才删除，避免取消编辑时误删原图。 */
    fun removePhoto() {
        val abandonedImage = stagedImagePath
        val abandonedThumb = stagedThumbPath
        stagedImagePath = null
        stagedThumbPath = null
        _uiState.update { it.copy(imagePath = null, thumbPath = null, photoError = false) }
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                ImageStore.delete(abandonedImage, abandonedThumb)
            }
        }
    }

    fun save() {
        val state = _uiState.value
        val name = state.name.trim()
        val specValue = state.specValue.trim().replace(',', '.').toDoubleOrNull()
        val specUnit = state.specUnit.trim()
        val doseUnit = state.doseUnit.trim()

        // 非片剂剂型没有掰开开关，按剂型固定，避免旧数据里残留 true；
        // 库存校验也要用它判断「必须整数」，所以提前到校验之前算
        val splittable = if (isSplittableByUser(state.form)) {
            state.splittable
        } else {
            formFixedSplittable(state.form)
        }

        val nameError = name.isEmpty()
        val specError = specValue == null || specValue <= 0.0 ||
            specUnit.isEmpty() || doseUnit.isEmpty()

        // 当前库存只在新建时录入；留空表示不填，填 0 合法但不会写入库流水
        val stockText = state.initialStock.trim().replace(',', '.')
        val stockX10 = if (stockText.isEmpty()) null else parseQuantityX10(stockText)
        val stockInvalid = state.isNew && stockText.isNotEmpty() && stockX10 == null
        val stockNotInteger = state.isNew && stockX10 != null && !splittable && stockX10 % 10 != 0

        if (nameError || specError || stockInvalid || stockNotInteger) {
            _uiState.update {
                it.copy(
                    nameError = nameError,
                    specError = specError,
                    stockInvalid = stockInvalid,
                    stockNotInteger = stockNotInteger
                )
            }
            return
        }

        viewModelScope.launch {
            // 同名检查：同一档案里已有同名药品时先让用户确认，避免扫药盒或手误建出重复项；
            // 用户点「仍要新建」后跳过这一次检查
            if (!skipDuplicateCheck) {
                val activeProfileId = settingsRepository.get().activeProfileId
                val duplicate = medicineRepository.findSameName(activeProfileId, name, state.medicineId)
                if (duplicate != null) {
                    val sameSpec = isSameSpec(duplicate, specValue ?: 0.0, specUnit)
                    _uiState.update {
                        it.copy(
                            duplicateWarning = MedicineDuplicateUi(
                                existingName = duplicate.displayName(),
                                sameSpec = sameSpec
                            )
                        )
                    }
                    return@launch
                }
            }
            skipDuplicateCheck = false

            val existing = if (state.medicineId != 0L) medicineRepository.get(state.medicineId) else null
            // 新药品必须归属当前档案，避免落到默认档案造成串档
            val activeProfileId = settingsRepository.get().activeProfileId
            val base = existing ?: Medicine(
                name = name,
                profileId = activeProfileId,
                form = state.form,
                specValue = specValue ?: 0.0,
                specUnit = specUnit,
                doseUnit = doseUnit,
                splittable = splittable,
                packSize = 0
            )
            val savedId = medicineRepository.save(
                base.copy(
                    name = name,
                    form = state.form,
                    specValue = specValue ?: base.specValue,
                    specUnit = specUnit,
                    doseUnit = doseUnit,
                    splittable = splittable,
                    packSize = state.packSize.trim().toIntOrNull() ?: 0,
                    imagePath = state.imagePath,
                    thumbPath = state.thumbPath,
                    autoDeductStock = state.autoDeductStock,
                    note = state.note.trim().ifEmpty { null }
                )
            )
            // 新建时录入的当前库存记一条入库流水；留空或填 0 都不写（没有意义）
            val stockQty = stockX10 ?: 0
            if (state.isNew && stockQty > 0) {
                stockRepository.addPurchase(savedId, stockQty)
            }
            alarmScheduler.rescheduleAll()
            // 图片更换或删除在保存成功后才清理旧文件
            if (originalImagePath != state.imagePath || originalThumbPath != state.thumbPath) {
                withContext(Dispatchers.IO) {
                    ImageStore.delete(originalImagePath, originalThumbPath)
                }
            }
            _close.emit(Unit)
        }
    }

    /** 同名确认框里点了「仍要新建」：下一次保存跳过同名检查。 */
    fun confirmSaveDuplicate() {
        skipDuplicateCheck = true
        _uiState.update { it.copy(duplicateWarning = null) }
        save()
    }

    fun dismissDuplicate() {
        _uiState.update { it.copy(duplicateWarning = null) }
    }

    private var skipDuplicateCheck = false

    /** 规格相同：含量相等且单位一致（单位不区分大小写）。 */
    private fun isSameSpec(existing: Medicine, specValue: Double, specUnit: String): Boolean =
        abs(existing.specValue - specValue) < 1e-9 &&
            existing.specUnit.trim().equals(specUnit.trim(), ignoreCase = true)

    fun setScheduleEnabled(scheduleId: Long, enabled: Boolean) {
        viewModelScope.launch {
            scheduleRepository.setEnabled(scheduleId, enabled)
            alarmScheduler.rescheduleAll()
        }
    }

    fun deleteSchedule(scheduleId: Long) {
        viewModelScope.launch {
            scheduleRepository.delete(scheduleId)
            alarmScheduler.rescheduleAll()
        }
    }

    /** 删除药品：外键级联删除计划与记录，图片文件一并清理后重排闹钟。 */
    fun deleteMedicine() {
        val id = _uiState.value.medicineId
        if (id == 0L) return
        viewModelScope.launch {
            medicineRepository.delete(id)
            alarmScheduler.rescheduleAll()
            _close.emit(Unit)
        }
    }

    private fun Medicine.toUiState(): MedicineEditUiState = MedicineEditUiState(
        loading = false,
        medicineId = id,
        isNew = false,
        name = name,
        form = form,
        specValue = specToText(specValue),
        specUnit = specUnit,
        doseUnit = doseUnit,
        splittable = splittable,
        packSize = if (packSize > 0) packSize.toString() else "",
        autoDeductStock = autoDeductStock,
        note = note.orEmpty(),
        imagePath = imagePath,
        thumbPath = thumbPath
    )
}