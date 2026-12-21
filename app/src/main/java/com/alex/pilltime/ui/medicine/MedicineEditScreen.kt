package com.alex.pilltime.ui.medicine

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import com.alex.pilltime.R
import com.alex.pilltime.ui.common.SectionCard
import com.alex.pilltime.domain.displayName
import com.alex.pilltime.domain.model.MedicineForm
import com.alex.pilltime.util.ImageStore
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** 药品编辑入口。 */
@Composable
fun MedicineEditRoute(
    medicineId: Long,
    onBack: () -> Unit,
    onOpenExisting: (Long) -> Unit,
    viewModel: MedicineEditViewModel = viewModel()
) {
    val state by viewModel.uiState.collectAsState()

    LaunchedEffect(medicineId) { viewModel.load(medicineId) }
    LaunchedEffect(viewModel) { viewModel.close.collect { onBack() } }

    MedicineEditScreen(
        state = state,
        viewModel = viewModel,
        onBack = onBack,
        onOpenExisting = onOpenExisting
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MedicineEditScreen(
    state: MedicineEditUiState,
    viewModel: MedicineEditViewModel,
    onBack: () -> Unit,
    onOpenExisting: (Long) -> Unit
) {
    // 同名药品随药名输入实时更新
    val sameName by viewModel.sameNameMedicines.collectAsState()
    // 唯一的选图入口：选完即落盘（新建态还会顺带自动识别回填）
    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) viewModel.onPhotoPicked(uri)
    }
    val scanAvailable = remember { viewModel.isScanAvailable() }

    var confirmMedicineDelete by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(
                            if (state.isNew) {
                                R.string.medicine_edit_title_new
                            } else {
                                R.string.medicine_edit_title
                            }
                        )
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.common_back)
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        if (state.loading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }

        // 先消费 Scaffold 的边距再加 imePadding：键盘弹出时可视区域缩到键盘上方，
        // 获得焦点的输入框会被滚进可视区，而不是被键盘盖住
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // 药盒照片挪到表单最上方：先看图，再看自动填入的字
            PhotoSection(
                state = state,
                scanAvailable = scanAvailable,
                onPick = {
                    photoPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                onScan = viewModel::rescanPhoto,
                onRemove = viewModel::removePhoto
            )

            LabeledTextField(
                value = state.name,
                onValueChange = viewModel::onNameChange,
                label = stringResource(R.string.medicine_name_label),
                isError = state.nameError,
                // 已填过药名时给个「×」，点一下清空，不用长按全选再删
                trailingIcon = if (state.name.isNotEmpty()) {
                    { ClearTrailingIcon(onClick = { viewModel.onNameChange("") }) }
                } else {
                    null
                }
            )
            if (state.nameError) {
                FieldError(text = stringResource(R.string.medicine_name_required))
            }

            // 药名输入时实时提示同名药品，避免重复添加；每条都可直接打开已有药品
            if (sameName.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                        Text(
                            text = stringResource(R.string.medicine_duplicate_title),
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                        for (medicine in sameName) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = medicine.displayName(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f)
                                )
                                // 正在编辑的这一条只标记，不提供跳转
                                if (medicine.id == state.medicineId) {
                                    Text(
                                        text = stringResource(R.string.profile_current),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                    )
                                } else {
                                    TextButton(
                                        onClick = { onOpenExisting(medicine.id) },
                                        modifier = Modifier.heightIn(min = 40.dp)
                                    ) {
                                        Text(text = stringResource(R.string.medicine_duplicate_open))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 剂型与剂量单位并排；剂量单位由剂型决定，只有液体/滴剂需要二选一，旧数据里的单位也保留可选
            val unitChoices = formDoseUnitOptions(state.form)
            val unitOptions = if (state.doseUnit in unitChoices) {
                unitChoices
            } else {
                unitChoices + state.doseUnit
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DropdownField(
                    label = stringResource(R.string.medicine_form_label),
                    selectedText = stringResource(formLabelRes(state.form)),
                    options = MedicineForm.entries.map { it to stringResource(formLabelRes(it)) },
                    onSelect = viewModel::onFormChange,
                    modifier = Modifier.weight(1f)
                )
                if (unitOptions.size > 1) {
                    DropdownField(
                        label = stringResource(R.string.medicine_dose_unit_label),
                        selectedText = stringResource(doseUnitLabelRes(state.doseUnit)),
                        options = unitOptions.map { it to stringResource(doseUnitLabelRes(it)) },
                        onSelect = viewModel::onDoseUnitChange,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // 液体/滴剂/注射笔的浓度示例（例如 5 mg/ml）已从标签移到辅助说明，
            // 标签只保留“浓度”，这样浮起时不会被折成两行
            val specHint = specValueHintRes(state.form)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LabeledTextField(
                    value = state.specValue,
                    onValueChange = viewModel::onSpecValueChange,
                    label = stringResource(specValueLabelRes(state.form)),
                    keyboardType = KeyboardType.Decimal,
                    isError = state.specError,
                    modifier = Modifier.weight(1.2f)
                )
                LabeledTextField(
                    value = state.specUnit,
                    onValueChange = viewModel::onSpecUnitChange,
                    label = stringResource(R.string.medicine_spec_unit_label),
                    isError = state.specError,
                    // 新建时这里只是默认单位（如 mg）：还没填规格数值前用浅色显示，
                    // 免得看上去像已经填好的内容
                    dimmed = state.isNew && state.specValue.isBlank(),
                    modifier = Modifier.weight(0.8f)
                )
            }
            // 浓度示例放在两个字段下方共用的说明行，保证左右两个输入框等高
            if (state.specError) {
                FieldError(text = stringResource(R.string.medicine_spec_required))
            } else if (specHint != null) {
                Text(
                    text = stringResource(specHint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // "可以掰开"只对片剂有意义：胶囊/滴/喷/U 无法取半，液体 ml 天然支持小数
            if (isSplittableByUser(state.form)) {
                SwitchRow(
                    label = stringResource(R.string.medicine_splittable_label),
                    checked = state.splittable,
                    onCheckedChange = viewModel::onSplittableChange
                )
            }

            // 包装数量与当前库存并排：标签只说“是什么”，单位作为输入框右侧后缀
            val stockUnit = stringResource(doseUnitLabelRes(state.doseUnit))
            val stockError = state.stockInvalid || state.stockNotInteger
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LabeledTextField(
                    value = state.packSize,
                    onValueChange = viewModel::onPackSizeChange,
                    label = stringResource(packSizeLabelRes(state.form)),
                    suffix = stockUnit,
                    keyboardType = KeyboardType.Number,
                    modifier = Modifier.weight(1f)
                )
                // 当前库存（可选）：填写后保存时记一条入库流水
                if (state.isNew) {
                    LabeledTextField(
                        value = state.initialStock,
                        onValueChange = viewModel::onInitialStockChange,
                        label = stringResource(R.string.medicine_initial_stock_label),
                        suffix = stockUnit,
                        keyboardType = KeyboardType.Decimal,
                        isError = stockError,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            if (state.isNew) {
                // 辅助说明与错误提示二选一，避免两种小字挤在一起
                if (stockError) {
                    if (state.stockInvalid) {
                        FieldError(text = stringResource(R.string.stock_qty_invalid))
                    }
                    if (state.stockNotInteger) {
                        FieldError(
                            text = stringResource(R.string.schedule_dose_integer_error, stockUnit)
                        )
                    }
                } else {
                    Text(
                        text = stringResource(R.string.medicine_initial_stock_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            SwitchRow(
                label = stringResource(R.string.medicine_auto_deduct_label),
                checked = state.autoDeductStock,
                onCheckedChange = viewModel::onAutoDeductChange
            )

            LabeledTextField(
                value = state.note,
                onValueChange = viewModel::onNoteChange,
                label = stringResource(R.string.medicine_note_label),
                singleLine = false,
                minLines = 2,
                // 备注同药名：有内容时给一个清空按钮
                trailingIcon = if (state.note.isNotEmpty()) {
                    { ClearTrailingIcon(onClick = { viewModel.onNoteChange("") }) }
                } else {
                    null
                }
            )

            Button(
                onClick = viewModel::save,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
            ) {
                Text(
                    text = stringResource(R.string.common_save),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center
                )
            }

            if (!state.isNew) {
                OutlinedButton(
                    onClick = { confirmMedicineDelete = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                ) {
                    Text(
                        text = stringResource(R.string.medicine_delete_action),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }

    if (confirmMedicineDelete) {
        AlertDialog(
            onDismissRequest = { confirmMedicineDelete = false },
            title = { Text(text = stringResource(R.string.medicine_delete_title)) },
            text = {
                Text(text = stringResource(R.string.medicine_delete_message, state.name))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmMedicineDelete = false
                        viewModel.deleteMedicine()
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(text = stringResource(R.string.common_delete))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmMedicineDelete = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(text = stringResource(R.string.common_cancel))
                }
            }
        )
    }

    // 同名药品确认：规格相同建议编辑已有药品，规格不同则可直接新增
    state.duplicateWarning?.let { warning ->
        AlertDialog(
            onDismissRequest = viewModel::dismissDuplicate,
            title = { Text(text = stringResource(R.string.medicine_duplicate_title)) },
            text = {
                Text(
                    text = stringResource(
                        if (warning.sameSpec) {
                            R.string.medicine_duplicate_same_spec
                        } else {
                            R.string.medicine_duplicate_diff_spec
                        },
                        warning.existingName
                    )
                )
            },
            confirmButton = {
                TextButton(
                    onClick = viewModel::confirmSaveDuplicate,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(text = stringResource(R.string.medicine_duplicate_continue))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = viewModel::dismissDuplicate,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(text = stringResource(R.string.common_cancel))
                }
            }
        )
    }

    val suggestion = state.boxScanSuggestion
    if (suggestion != null) {
        BoxScanDialog(
            state = state,
            suggestion = suggestion,
            onSelectName = viewModel::selectBoxScanName,
            onConfirm = viewModel::applyBoxScan,
            onDismiss = viewModel::dismissBoxScan
        )
    }
}

/**
 * 药盒识别结果弹窗：逐行列出识别到的字段与实际会写入的值。
 * 只做预填，已填过内容的字段标注「保留现有内容」且不可选，仍需手动保存才会落库。
 * 这里的可写入判定必须与 ViewModel 的 applyBoxScan 保持一致，否则弹窗会边说边不算。
 */
@Composable
private fun BoxScanDialog(
    state: MedicineEditUiState,
    suggestion: MedicineBoxScanUi,
    onSelectName: (Int) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val nameFillable = state.name.isBlank() && suggestion.nameChoices.isNotEmpty()
    val formFillable = suggestion.form != null && suggestion.form != state.form
    // 与 applyBoxScan 同一判定：剂型会先按识别结果切换，单位与切换后的剂型不相容时不回填
    val effectiveForm = suggestion.form ?: state.form
    val specFillable = state.specValue.isBlank() &&
        suggestion.specText != null &&
        formAcceptsSpecUnit(effectiveForm, suggestion.specUnit)
    val packFillable = state.packSize.isBlank() && suggestion.packSize != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.medicine_scan_box_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (suggestion.nameChoices.isNotEmpty()) {
                    BoxScanField(
                        label = stringResource(R.string.medicine_name_label),
                        value = if (nameFillable) {
                            suggestion.nameChoices.getOrNull(suggestion.selectedNameIndex)
                                ?: suggestion.nameChoices.first()
                        } else {
                            suggestion.nameChoices.first()
                        },
                        keepExisting = !nameFillable
                    )
                    // 多候选时才给单选，单选结果就是要写入的药名
                    if (nameFillable && suggestion.nameChoices.size > 1) {
                        for ((index, candidate) in suggestion.nameChoices.withIndex()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable { onSelectName(index) },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = index == suggestion.selectedNameIndex,
                                    onClick = null
                                )
                                Spacer(Modifier.size(8.dp))
                                Text(text = candidate, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                }
                if (suggestion.formText != null) {
                    BoxScanField(
                        label = stringResource(R.string.medicine_form_label),
                        value = suggestion.formText,
                        keepExisting = !formFillable
                    )
                }
                if (suggestion.specText != null) {
                    BoxScanField(
                        label = stringResource(R.string.medicine_spec_value_label),
                        value = suggestion.specText,
                        keepExisting = !specFillable
                    )
                }
                if (suggestion.packSize != null) {
                    BoxScanField(
                        label = stringResource(R.string.medicine_pack_size_label),
                        value = suggestion.packSize.toString(),
                        keepExisting = !packFillable
                    )
                }
                Text(
                    text = stringResource(R.string.medicine_scan_box_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(text = stringResource(R.string.medicine_scan_box_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(text = stringResource(R.string.common_cancel))
            }
        }
    )
}

/** 一行识别结果：左侧字段名，右侧识别值；已有内容时补一行次要色说明。 */
@Composable
private fun BoxScanField(label: String, value: String, keepExisting: Boolean) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = Alignment.End
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.End
            )
            if (keepExisting) {
                Text(
                    text = stringResource(R.string.medicine_scan_box_keep_existing),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End
                )
            }
        }
    }
}

/** 剂型与剂量单位的显示文案都由 strings.xml 提供，数据里保存稳定值。 */
private fun doseUnitLabelRes(unit: String): Int = when (unit.trim().lowercase()) {
    "片", "tablet", "tablets" -> R.string.dose_unit_tablet
    "粒", "capsule", "capsules" -> R.string.dose_unit_capsule
    "ml" -> R.string.dose_unit_ml
    "滴", "drop", "drops" -> R.string.dose_unit_drop
    "喷", "spray", "sprays" -> R.string.dose_unit_spray
    "u", "unit", "units" -> R.string.dose_unit_unit
    else -> R.string.dose_unit_other
}

/** 规格含量标签：片/粒/喷按单个单位，液体/滴剂/笔按浓度。 */
private fun specValueLabelRes(form: MedicineForm): Int = when (form) {
    MedicineForm.TABLET -> R.string.medicine_spec_tablet_label
    MedicineForm.CAPSULE -> R.string.medicine_spec_capsule_label
    MedicineForm.LIQUID, MedicineForm.DROPS -> R.string.medicine_spec_liquid_label
    MedicineForm.SPRAY -> R.string.medicine_spec_spray_label
    MedicineForm.PEN -> R.string.medicine_spec_pen_label
}

/** 包装数量标签：片/胶囊按盒，液体/滴剂/喷剂按瓶，笔按支。
 * 标签不再拼接单位，单位由输入框的 suffix 展示，避免长语言下折行。
 */
private fun packSizeLabelRes(form: MedicineForm): Int = when (form) {
    MedicineForm.TABLET, MedicineForm.CAPSULE -> R.string.medicine_pack_size_label
    MedicineForm.LIQUID, MedicineForm.DROPS, MedicineForm.SPRAY -> R.string.medicine_pack_bottle_label
    MedicineForm.PEN -> R.string.medicine_pack_pen_label
}

/** 规格含量的示例文案：只有液体/滴剂（浓度）和注射笔需要，其余剂型返回 null。 */
private fun specValueHintRes(form: MedicineForm): Int? = when (form) {
    MedicineForm.LIQUID, MedicineForm.DROPS -> R.string.medicine_spec_liquid_hint
    MedicineForm.PEN -> R.string.medicine_spec_pen_hint
    else -> null
}

/**
 * 药盒照片：整个表单唯一的选图入口，压成一行——左边缩略图（点击选图），中间说明与识别状态，
 * 右边小按钮；有照片时再在下方给出识别与删除。
 * 选图后由 ViewModel 决定是否自动识别，识别失败与识别中的反馈都留在这里，
 * 因为语义上它们属于「这张照片」，而不是某一个输入框。
 */
@Composable
private fun PhotoSection(
    state: MedicineEditUiState,
    scanAvailable: Boolean,
    onPick: () -> Unit,
    onScan: () -> Unit,
    onRemove: () -> Unit
) {
    val photoTitle = stringResource(R.string.medicine_photo_title)
    val bitmap = remember(state.imagePath) { ImageStore.loadImage(state.imagePath) }
    var showFullPhoto by remember { mutableStateOf(false) }
    SectionCard(contentPadding = PaddingValues(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 72dp 缩略图：有照片显示照片，没有则显示加号
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable(enabled = !state.boxScanRunning) {
                        // 已经有照片时点开大图看细节，没照片时才是选图入口
                        if (bitmap != null) showFullPhoto = true else onPick()
                    },
                contentAlignment = Alignment.Center
            ) {
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = stringResource(
                            R.string.cd_medicine_photo,
                            state.name.ifEmpty { photoTitle }
                        ),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = stringResource(R.string.medicine_photo_pick),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = photoTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (state.boxScanRunning) {
                        Spacer(Modifier.width(8.dp))
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                    }
                }
                // 状态行：识别失败或保存失败时替换说明文字，其余时候提示选图可自动识别
                val statusRes = when {
                    state.photoError -> R.string.medicine_photo_error
                    state.boxScanFailed -> R.string.medicine_scan_box_failed
                    else -> R.string.medicine_photo_scan_hint
                }
                Text(
                    text = stringResource(statusRes),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state.photoError) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
            Spacer(Modifier.width(8.dp))
            // 识别中禁用重拍，避免每次都重新落盘、又把识别结果绕回起点
            OutlinedButton(
                onClick = onPick,
                enabled = !state.boxScanRunning,
                modifier = Modifier.heightIn(min = 40.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
            ) {
                Text(
                    text = stringResource(
                        if (state.imagePath == null) {
                            R.string.medicine_photo_pick
                        } else {
                            R.string.medicine_photo_retake
                        }
                    )
                )
            }
        }
        // 识别只对已保存的照片有意义：编辑态不自动识别，这里给手动重跑
        if (state.imagePath != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (scanAvailable) {
                    TextButton(
                        onClick = onScan,
                        enabled = !state.boxScanRunning,
                        modifier = Modifier.heightIn(min = 40.dp)
                    ) {
                        Text(text = stringResource(R.string.medicine_photo_scan_action))
                    }
                }
                TextButton(
                    onClick = onRemove,
                    enabled = !state.boxScanRunning,
                    modifier = Modifier.heightIn(min = 40.dp)
                ) {
                    Text(text = stringResource(R.string.medicine_photo_delete))
                }
            }
        }
    }

    // 大图：药盒上印的用法用量字很小，缩略图里根本看不清
    if (showFullPhoto && bitmap != null) {
        PhotoPreviewDialog(
            bitmap = bitmap,
            label = state.name.ifEmpty { photoTitle },
            onDismiss = { showFullPhoto = false }
        )
    }
}

/**
 * 点缩略图后的全屏看图：黑底、等比缩放、点任意处或右上角「×」关闭。
 * 直接复用缩略图那份已解码的位图，不再从磁盘重读一次。
 */
@Composable
private fun PhotoPreviewDialog(bitmap: Bitmap, label: String, onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center
        ) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = stringResource(R.string.cd_medicine_photo, label),
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.common_close),
                    tint = Color.White
                )
            }
        }
    }
}

@Composable
private fun SwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun DateFieldButton(label: String, value: String?, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
    ) {
        Text(
            text = stringResource(
                R.string.medicine_date_value,
                label,
                value ?: stringResource(R.string.common_not_set)
            ),
            textAlign = TextAlign.Center
        )
    }
}

/** 所有数值/文本输入共用，统一最小触控高度。 */
@Composable
internal fun LabeledTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    isError: Boolean = false,
    singleLine: Boolean = true,
    minLines: Int = 1,
    readOnly: Boolean = false,
    trailingIcon: (@Composable () -> Unit)? = null,
    supportingText: String? = null,
    suffix: String? = null,
    dimmed: Boolean = false
) {
    // 辅助说明用次要色小字，与错误提示同为 bodySmall，保持版式一致
    val supporting: (@Composable () -> Unit)? = if (supportingText == null) {
        null
    } else {
        {
            Text(
                text = supportingText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        // 输入文字用 bodyMedium（16sp）：仍是适老下限，但比 bodyLarge 更紧凑
        textStyle = MaterialTheme.typography.bodyMedium,
        // 浮起标签强制单行省略：长语言（德语等）下不再折成两行压到边框上
        label = { Text(text = label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        modifier = modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        isError = isError,
        singleLine = singleLine,
        minLines = minLines,
        readOnly = readOnly,
        trailingIcon = trailingIcon,
        supportingText = supporting,
        colors = OutlinedTextFieldDefaults.colors(
            // 空输入框里那颗 label 就是占位提示：默认的 onSurfaceVariant(#43483F)
            // 与正文几乎同深，看着像已经填好了；换成 outline(占位色)才像“等你输入”
            unfocusedLabelColor = MaterialTheme.colorScheme.outline,
            // 默认值（如新建时的 mg）同样用占位色；点进去开始输入后恢复常规文字色
            unfocusedTextColor = if (dimmed) {
                MaterialTheme.colorScheme.outline
            } else {
                MaterialTheme.colorScheme.onSurface
            }
        ),
        // 单位/后缀放在输入框右侧，替代原来拼进 label 的写法；同样用占位色，
        // 避免空输入框里那段深色单位看起来像已经填了内容
        suffix = suffix?.let { text ->
            {
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.outline
                )
            }
        }
    )
}

/**
 * 输入框右侧的「×」：点一下清空当前内容。
 * 只在格子里真的有内容时才由调用方挂上去，空框里不会白占一块触控区。
 */
@Composable
private fun ClearTrailingIcon(onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(40.dp)
    ) {
        Icon(
            imageVector = Icons.Filled.Close,
            contentDescription = stringResource(R.string.common_clear),
            tint = MaterialTheme.colorScheme.outline
        )
    }
}

@Composable
internal fun FieldError(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error
    )
}

/** 表单下拉框：只读文本框 + 菜单，选项文案已由调用方本地化。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun <T> DropdownField(
    label: String,
    selectedText: String,
    options: List<Pair<T, String>>,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    // modifier 加在外层 Box 上：并排时 weight 才会作用到整个下拉框，而不是只给输入框
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        modifier = modifier
    ) {
        OutlinedTextField(
            value = selectedText,
            onValueChange = {},
            readOnly = true,
            label = { Text(text = label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            for ((value, text) in options) {
                DropdownMenuItem(
                    text = { Text(text = text) },
                    onClick = {
                        onSelect(value)
                        expanded = false
                    }
                )
            }
        }
    }
}

/**
 * 日期选择：确认回调本地日期，清除回调 null。
 *
 * [onClear] 不为 null 时，按钮区的“清除”换成更具体的“长期”：对这个字段而言，清空就等于长期。
 * 其余调用点不传，行为与改造前一致。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MedicineDatePickerDialog(
    initialDate: LocalDate?,
    onConfirm: (LocalDate?) -> Unit,
    onDismiss: () -> Unit,
    onClear: (() -> Unit)? = null
) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initialDate?.toEpochDay()?.times(86_400_000L)
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val millis = state.selectedDateMillis
                    onConfirm(
                        millis?.let {
                            Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
                        }
                    )
                },
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(text = stringResource(R.string.common_ok))
            }
        },
        dismissButton = {
            Row {
                if (onClear != null) {
                    TextButton(
                        onClick = {
                            onClear()
                            onDismiss()
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(text = stringResource(R.string.schedule_long_term))
                    }
                } else {
                    TextButton(
                        onClick = { onConfirm(null) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(text = stringResource(R.string.common_clear))
                    }
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(text = stringResource(R.string.common_cancel))
                }
            }
        }
    ) {
        DatePicker(state = state)
    }
}