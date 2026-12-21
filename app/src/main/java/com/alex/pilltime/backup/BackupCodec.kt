package com.alex.pilltime.backup

import com.alex.pilltime.data.entity.AppSettings
import com.alex.pilltime.data.entity.DoseLog
import com.alex.pilltime.data.entity.Medicine
import com.alex.pilltime.data.entity.Profile
import com.alex.pilltime.data.entity.ProfileSettings
import com.alex.pilltime.data.entity.Schedule
import com.alex.pilltime.data.entity.StockChange
import com.alex.pilltime.data.entity.TaperStep
import com.alex.pilltime.domain.model.AnchorType
import com.alex.pilltime.domain.model.DoseStatus
import com.alex.pilltime.domain.model.MealType
import com.alex.pilltime.domain.model.MedicineForm
import com.alex.pilltime.domain.model.StockReason
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/** 备份文件读不懂时抛出。上层据此提示「文件已损坏」，绝不把半份数据写进库。 */
class BackupFormatException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** zip 内 meta.txt 的内容。 */
data class BackupMeta(
    val schema: Int,
    val createdAt: Long,
    val appVersion: String,
    val format: String = BackupCodec.FORMAT,
    val version: Int = BackupCodec.VERSION
)

/**
 * data.tsv / meta.txt 的编解码。
 *
 * 刻意保持纯 JVM（不引 android.*、不用 org.json）：备份格式是长期契约，
 * 只有能脱离设备跑单测，改结构时才敢动。格式如下：
 *
 * ```
 * #createdAt=1733900000000
 * #table:profile
 * #columns:id\tname\tisDefault
 * 1\t张三\ttrue
 * ```
 *
 * 单元格内 `\` → `\\`、TAB → `\t`、LF → `\n`、CR → `\r`，
 * 空值统一用 `\N`（字面反斜杠+N 会被转义成 `\\N`，因此不会与真正的空值混淆）。
 */
object BackupCodec {

    const val FORMAT = "pilltime-backup"

    /** 格式版本：只有不兼容的格式变更才递增，与数据库版本是两件事。 */
    const val VERSION = 1

    const val META_ENTRY = "meta.txt"
    const val DATA_ENTRY = "data.tsv"

    /** zip 内图片目录前缀。 */
    const val IMAGE_DIR = "images/"

    private const val NULL_CELL = "\\N"
    private const val CREATED_AT_PREFIX = "#createdAt="
    private const val TABLE_PREFIX = "#table:"
    private const val COLUMNS_PREFIX = "#columns:"
    private const val TAB = '\t'
    private const val MINUTES_PER_DAY = 24 * 60

    private const val TABLE_PROFILE = "profile"
    private const val TABLE_APP_SETTINGS = "app_settings"
    private const val TABLE_PROFILE_SETTINGS = "profile_settings"
    private const val TABLE_MEDICINE = "medicine"
    private const val TABLE_SCHEDULE = "schedule"
    private const val TABLE_TAPER_STEP = "taper_step"
    private const val TABLE_DOSE_LOG = "dose_log"
    private const val TABLE_STOCK_CHANGE = "stock_change"

    // 列顺序必须与实体声明顺序一致，decode 时按位置取值并校验表头，错位会立刻暴露
    private val PROFILE_COLUMNS = listOf("id", "name", "isDefault")

    private val APP_SETTINGS_COLUMNS = listOf(
        "id", "mergeWindowMinutes", "quietStart", "quietEnd", "allPaused", "pausedUntil",
        "onboardingDone", "activeProfileId", "lowStockDaysThreshold", "appLanguage",
        "reminderSound"
    )

    private val PROFILE_SETTINGS_COLUMNS = listOf(
        "profileId", "breakfast", "lunch", "dinner", "bedtime",
        "defaultEarlyMinutes", "defaultLateMinutes"
    )

    private val MEDICINE_COLUMNS = listOf(
        "id", "profileId", "name", "form", "specValue", "specUnit", "doseUnit", "splittable",
        "packSize", "imagePath", "thumbPath", "autoDeductStock", "note", "deletedAt"
    )

    private val SCHEDULE_COLUMNS = listOf(
        "id", "medicineId", "anchorType", "clockHour", "clockMinute", "mealType", "offsetMin",
        "doseQtyX10", "startDate", "endDate", "everyNDays", "weekdaysMask", "monthlyDay",
        "earlyMinutes", "lateMinutes", "enabled", "isPrn", "prnMaxPerDay", "taperEnabled"
    )

    private val TAPER_STEP_COLUMNS = listOf("id", "scheduleId", "startDate", "doseQtyX10")

    private val DOSE_LOG_COLUMNS = listOf(
        "id", "scheduleId", "medicineId", "profileId", "plannedAt", "actedAt", "status",
        "delayMinutes", "certain", "reason", "voidedAt", "doseQtyX10"
    )

    private val STOCK_CHANGE_COLUMNS =
        listOf("id", "medicineId", "deltaQtyX10", "reason", "refId", "at", "note")

    /** 表名 → 列定义，顺序即 data.tsv 里各段落的顺序。 */
    private val TABLE_COLUMNS: Map<String, List<String>> = linkedMapOf(
        TABLE_PROFILE to PROFILE_COLUMNS,
        TABLE_APP_SETTINGS to APP_SETTINGS_COLUMNS,
        TABLE_PROFILE_SETTINGS to PROFILE_SETTINGS_COLUMNS,
        TABLE_MEDICINE to MEDICINE_COLUMNS,
        TABLE_SCHEDULE to SCHEDULE_COLUMNS,
        TABLE_TAPER_STEP to TAPER_STEP_COLUMNS,
        TABLE_DOSE_LOG to DOSE_LOG_COLUMNS,
        TABLE_STOCK_CHANGE to STOCK_CHANGE_COLUMNS
    )

    /**
     * 旧版本的表头：只允许「新列追加在末尾」这一种演进。
     * 解码时按表头里是否出现该列取值，缺列就当默认值（dose_log 的旧行没有剂量快照 = 0），
     * 所以老备份能直接恢复；但列顺序依然严格比对，列错位照样报格式错误。
     */
    private val LEGACY_COLUMNS: Map<String, List<List<String>>> = mapOf(
        TABLE_DOSE_LOG to listOf(DOSE_LOG_COLUMNS.dropLast(1)),
        TABLE_MEDICINE to listOf(MEDICINE_COLUMNS.dropLast(1)),
        TABLE_APP_SETTINGS to listOf(APP_SETTINGS_COLUMNS.dropLast(1))
    )

    /** 把快照写成 data.tsv 文本。 */
    fun encode(data: BackupData): String = buildString {
        append(CREATED_AT_PREFIX).append(data.createdAt).append('\n')

        appendSection(
            this, TABLE_PROFILE, PROFILE_COLUMNS,
            data.profiles.map {
                listOf(
                    it.id.toString(),
                    text(it.name),
                    flag(it.isDefault)
                )
            }
        )

        data.appSettings?.let { settings ->
            appendSection(
                this, TABLE_APP_SETTINGS, APP_SETTINGS_COLUMNS,
                listOf(
                    listOf(
                        settings.id.toString(),
                        settings.mergeWindowMinutes.toString(),
                        time(settings.quietStart),
                        time(settings.quietEnd),
                        flag(settings.allPaused),
                        instant(settings.pausedUntil),
                        flag(settings.onboardingDone),
                        settings.activeProfileId.toString(),
                        settings.lowStockDaysThreshold.toString(),
                        text(settings.appLanguage),
                        flag(settings.reminderSound)
                    )
                )
            )
        }

        appendSection(
            this, TABLE_PROFILE_SETTINGS, PROFILE_SETTINGS_COLUMNS,
            data.profileSettings.map {
                listOf(
                    it.profileId.toString(),
                    time(it.breakfast),
                    time(it.lunch),
                    time(it.dinner),
                    time(it.bedtime),
                    it.defaultEarlyMinutes.toString(),
                    it.defaultLateMinutes.toString()
                )
            }
        )

        appendSection(
            this, TABLE_MEDICINE, MEDICINE_COLUMNS,
            data.medicines.map {
                listOf(
                    it.id.toString(),
                    it.profileId.toString(),
                    text(it.name),
                    text(it.form.name),
                    text(it.specValue.toString()),
                    text(it.specUnit),
                    text(it.doseUnit),
                    flag(it.splittable),
                    it.packSize.toString(),
                    text(it.imagePath),
                    text(it.thumbPath),
                    flag(it.autoDeductStock),
                    text(it.note),
                    instant(it.deletedAt)
                )
            }
        )

        appendSection(
            this, TABLE_SCHEDULE, SCHEDULE_COLUMNS,
            data.schedules.map {
                listOf(
                    it.id.toString(),
                    it.medicineId.toString(),
                    text(it.anchorType.name),
                    number(it.clockHour),
                    number(it.clockMinute),
                    text(it.mealType?.name),
                    it.offsetMin.toString(),
                    it.doseQtyX10.toString(),
                    date(it.startDate),
                    date(it.endDate),
                    it.everyNDays.toString(),
                    number(it.weekdaysMask),
                    number(it.monthlyDay),
                    it.earlyMinutes.toString(),
                    it.lateMinutes.toString(),
                    flag(it.enabled),
                    flag(it.isPrn),
                    number(it.prnMaxPerDay),
                    flag(it.taperEnabled)
                )
            }
        )

        appendSection(
            this, TABLE_TAPER_STEP, TAPER_STEP_COLUMNS,
            data.taperSteps.map {
                listOf(
                    it.id.toString(),
                    it.scheduleId.toString(),
                    date(it.startDate),
                    it.doseQtyX10.toString()
                )
            }
        )

        appendSection(
            this, TABLE_DOSE_LOG, DOSE_LOG_COLUMNS,
            data.doseLogs.map {
                listOf(
                    it.id.toString(),
                    it.scheduleId.toString(),
                    it.medicineId.toString(),
                    it.profileId.toString(),
                    instant(it.plannedAt),
                    instant(it.actedAt),
                    text(it.status.name),
                    number(it.delayMinutes),
                    flag(it.certain),
                    text(it.reason),
                    instant(it.voidedAt),
                    it.doseQtyX10.toString()
                )
            }
        )

        appendSection(
            this, TABLE_STOCK_CHANGE, STOCK_CHANGE_COLUMNS,
            data.stockChanges.map {
                listOf(
                    it.id.toString(),
                    it.medicineId.toString(),
                    it.deltaQtyX10.toString(),
                    text(it.reason.name),
                    number(it.refId),
                    instant(it.at),
                    text(it.note)
                )
            }
        )
    }

    /** 解析 data.tsv；任何结构或取值问题都抛 [BackupFormatException]。 */
    fun decode(source: String): BackupData {
        var createdAt = 0L
        val rows = TABLE_COLUMNS.keys.associateWith { mutableListOf<List<String>>() }
        // 实际表头：列可能比当前版本少（旧备份），取值时按它定位
        val headers = mutableMapOf<String, List<String>>()
        val seenTables = mutableSetOf<String>()
        var table: String? = null

        for (rawLine in source.split('\n')) {
            // 容忍手工编辑过的 CRLF，正文里的 CR 一律是转义后的 `\r`
            val line = rawLine.removeSuffix("\r")
            if (line.isEmpty()) continue
            when {
                line.startsWith(CREATED_AT_PREFIX) -> {
                    createdAt = line.removePrefix(CREATED_AT_PREFIX).toLongOrNull()
                        ?: throw BackupFormatException("createdAt 不是合法的毫秒时间戳")
                }

                line.startsWith(TABLE_PREFIX) -> {
                    val name = line.removePrefix(TABLE_PREFIX).trim()
                    if (!TABLE_COLUMNS.containsKey(name)) {
                        throw BackupFormatException("未知的表：$name")
                    }
                    if (!seenTables.add(name)) throw BackupFormatException("重复的表：$name")
                    table = name
                }

                line.startsWith(COLUMNS_PREFIX) -> {
                    val current = table ?: throw BackupFormatException("表头出现在表名之前")
                    val columns = line.removePrefix(COLUMNS_PREFIX).split(TAB)
                    // 只接受当前表头或历史表头（少掉后期追加的列），顺序不符照样拒绝
                    val expected = TABLE_COLUMNS.getValue(current)
                    val legacy = LEGACY_COLUMNS[current].orEmpty()
                    if (columns != expected && columns !in legacy) {
                        throw BackupFormatException("表 $current 的列定义与当前版本不符")
                    }
                    headers[current] = columns
                }

                else -> {
                    val current = table ?: throw BackupFormatException("数据行出现在表名之前")
                    val cells = line.split(TAB)
                    val expectedSize = headers[current]?.size
                        ?: TABLE_COLUMNS.getValue(current).size
                    if (cells.size != expectedSize) {
                        throw BackupFormatException("表 $current 的列数与表头不一致")
                    }
                    rows.getValue(current).add(cells)
                }
            }
        }

        if (seenTables.isEmpty()) throw BackupFormatException("data.tsv 里没有任何表数据")

        val settings = rows.getValue(TABLE_APP_SETTINGS)
        if (settings.size > 1) throw BackupFormatException("app_settings 只应有一行")

        // 剂量快照列是后追加的：旧备份里没有这一列，-1 表示按 0 读
        val doseQtyIndex = headers[TABLE_DOSE_LOG]?.indexOf("doseQtyX10") ?: -1
        // 软删除列同理：旧备份没有它，按 null（未删除）恢复
        val deletedAtIndex = headers[TABLE_MEDICINE]?.indexOf("deletedAt") ?: -1
        // 提醒方式同理：旧备份没有它，按有声（改造前的行为）恢复
        val reminderSoundIndex = headers[TABLE_APP_SETTINGS]?.indexOf("reminderSound") ?: -1

        return BackupData(
            createdAt = createdAt,
            profiles = rowsOf(rows, TABLE_PROFILE).map { row ->
                Profile(
                    id = row.long(0),
                    name = row.text(1) ?: throw BackupFormatException("档案缺少名称列"),
                    isDefault = row.bool(2)
                )
            },
            appSettings = settings.firstOrNull()?.let { cells ->
                val row = Row(TABLE_APP_SETTINGS, cells)
                AppSettings(
                    id = row.int(0),
                    mergeWindowMinutes = row.int(1),
                    quietStart = row.time(2),
                    quietEnd = row.time(3),
                    allPaused = row.bool(4),
                    pausedUntil = row.instantOrNull(5),
                    onboardingDone = row.bool(6),
                    activeProfileId = row.long(7),
                    lowStockDaysThreshold = row.int(8),
                    appLanguage = row.text(9) ?: "system",
                    reminderSound = row.boolOr(reminderSoundIndex, true)
                )
            },
            profileSettings = rowsOf(rows, TABLE_PROFILE_SETTINGS).map {
                ProfileSettings(
                    profileId = it.long(0),
                    breakfast = it.time(1),
                    lunch = it.time(2),
                    dinner = it.time(3),
                    bedtime = it.time(4),
                    defaultEarlyMinutes = it.int(5),
                    defaultLateMinutes = it.int(6)
                )
            },
            medicines = rowsOf(rows, TABLE_MEDICINE).map {
                Medicine(
                    id = it.long(0),
                    profileId = it.long(1),
                    name = it.text(2) ?: throw BackupFormatException("药品缺少名称列"),
                    form = it.enum<MedicineForm>(3),
                    specValue = it.text(4)?.toDoubleOrNull()
                        ?: throw BackupFormatException("specValue 不是合法数字"),
                    specUnit = it.text(5) ?: "",
                    doseUnit = it.text(6) ?: "",
                    splittable = it.bool(7),
                    packSize = it.int(8),
                    imagePath = it.text(9),
                    thumbPath = it.text(10),
                    autoDeductStock = it.bool(11),
                    note = it.text(12),
                    deletedAt = it.instantOrNullAt(deletedAtIndex)
                )
            },
            schedules = rowsOf(rows, TABLE_SCHEDULE).map {
                Schedule(
                    id = it.long(0),
                    medicineId = it.long(1),
                    anchorType = it.enum<AnchorType>(2),
                    clockHour = it.intOrNull(3),
                    clockMinute = it.intOrNull(4),
                    mealType = it.enumOrNull<MealType>(5),
                    offsetMin = it.int(6),
                    doseQtyX10 = it.int(7),
                    startDate = it.date(8),
                    endDate = it.dateOrNull(9),
                    everyNDays = it.int(10),
                    weekdaysMask = it.intOrNull(11),
                    monthlyDay = it.intOrNull(12),
                    earlyMinutes = it.int(13),
                    lateMinutes = it.int(14),
                    enabled = it.bool(15),
                    isPrn = it.bool(16),
                    prnMaxPerDay = it.intOrNull(17),
                    taperEnabled = it.bool(18)
                )
            },
            taperSteps = rowsOf(rows, TABLE_TAPER_STEP).map {
                TaperStep(
                    id = it.long(0),
                    scheduleId = it.long(1),
                    startDate = it.date(2),
                    doseQtyX10 = it.int(3)
                )
            },
            doseLogs = rowsOf(rows, TABLE_DOSE_LOG).map {
                DoseLog(
                    id = it.long(0),
                    scheduleId = it.long(1),
                    medicineId = it.long(2),
                    profileId = it.long(3),
                    plannedAt = it.instant(4),
                    actedAt = it.instantOrNull(5),
                    status = it.enum<DoseStatus>(6),
                    delayMinutes = it.intOrNull(7),
                    certain = it.bool(8),
                    reason = it.text(9),
                    voidedAt = it.instantOrNull(10),
                    doseQtyX10 = it.intOrZero(doseQtyIndex)
                )
            },
            stockChanges = rowsOf(rows, TABLE_STOCK_CHANGE).map {
                StockChange(
                    id = it.long(0),
                    medicineId = it.long(1),
                    deltaQtyX10 = it.int(2),
                    reason = it.enum<StockReason>(3),
                    refId = it.longOrNull(4),
                    at = it.instant(5),
                    note = it.text(6)
                )
            }
        )
    }

    /** 写 meta.txt。 */
    fun encodeMeta(meta: BackupMeta): String = buildString {
        append("format=").append(meta.format).append('\n')
        append("version=").append(meta.version).append('\n')
        append("schema=").append(meta.schema).append('\n')
        append("createdAt=").append(meta.createdAt).append('\n')
        append("appVersion=").append(meta.appVersion).append('\n')
    }

    /** 读 meta.txt；只校验语法，格式/版本/数据库版本的判断留给调用方给出对应提示。 */
    fun parseMeta(source: String): BackupMeta {
        val values = LinkedHashMap<String, String>()
        for (rawLine in source.split('\n')) {
            val line = rawLine.removeSuffix("\r").trim()
            if (line.isEmpty()) continue
            val separator = line.indexOf('=')
            if (separator <= 0) throw BackupFormatException("meta.txt 行格式错误：$line")
            values[line.substring(0, separator)] = line.substring(separator + 1)
        }
        return BackupMeta(
            format = values["format"] ?: throw BackupFormatException("meta.txt 缺少 format"),
            version = values["version"]?.toIntOrNull()
                ?: throw BackupFormatException("meta.txt 的 version 非法"),
            schema = values["schema"]?.toIntOrNull()
                ?: throw BackupFormatException("meta.txt 的 schema 非法"),
            createdAt = values["createdAt"]?.toLongOrNull()
                ?: throw BackupFormatException("meta.txt 的 createdAt 非法"),
            appVersion = values["appVersion"] ?: ""
        )
    }

    private fun rowsOf(rows: Map<String, List<List<String>>>, table: String): List<Row> =
        rows.getValue(table).map { Row(table, it) }

    private fun appendSection(
        out: StringBuilder,
        table: String,
        columns: List<String>,
        rows: List<List<String>>
    ) {
        out.append(TABLE_PREFIX).append(table).append('\n')
        out.append(COLUMNS_PREFIX).append(columns.joinToString(TAB.toString())).append('\n')
        for (row in rows) {
            out.append(row.joinToString(TAB.toString())).append('\n')
        }
    }

    /** 转义规则集中在这里：写入可逆、读出错即报格式错误。 */
    private fun escape(value: String): String = buildString(value.length) {
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                TAB -> append("\\t")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                else -> append(ch)
            }
        }
    }

    private fun unescape(cell: String): String? {
        if (cell == NULL_CELL) return null
        if (cell.indexOf('\\') < 0) return cell
        val out = StringBuilder(cell.length)
        var index = 0
        while (index < cell.length) {
            val ch = cell[index]
            if (ch != '\\') {
                out.append(ch)
                index++
                continue
            }
            val next = cell.getOrNull(index + 1)
                ?: throw BackupFormatException("单元格以单个反斜杠结尾")
            when (next) {
                '\\' -> out.append('\\')
                't' -> out.append(TAB)
                'n' -> out.append('\n')
                'r' -> out.append('\r')
                else -> throw BackupFormatException("未知的转义序列：\\$next")
            }
            index += 2
        }
        return out.toString()
    }

    private fun text(value: String?): String = value?.let(::escape) ?: NULL_CELL

    private fun number(value: Int?): String = value?.toString() ?: NULL_CELL

    private fun number(value: Long?): String = value?.toString() ?: NULL_CELL

    private fun flag(value: Boolean): String = if (value) "true" else "false"

    private fun instant(value: Instant?): String = value?.toEpochMilli()?.toString() ?: NULL_CELL

    private fun date(value: LocalDate?): String = value?.toEpochDay()?.toString() ?: NULL_CELL

    private fun time(value: LocalTime?): String =
        value?.let { (it.hour * 60 + it.minute).toString() } ?: NULL_CELL

    /** 解码时的一行：负责把原始单元格转成实体字段，并把解析失败统一成格式错误。 */
    private class Row(private val table: String, private val cells: List<String>) {

        fun text(index: Int): String? = unescape(cells[index])

        fun long(index: Int): Long = text(index)?.toLongOrNull()
            ?: throw BackupFormatException("$table 第 $index 列不是合法整数")

        fun longOrNull(index: Int): Long? = text(index)?.let {
            it.toLongOrNull() ?: throw BackupFormatException("$table 第 $index 列不是合法整数")
        }

        fun int(index: Int): Int = text(index)?.toIntOrNull()
            ?: throw BackupFormatException("$table 第 $index 列不是合法整数")

        fun intOrNull(index: Int): Int? = text(index)?.let {
            it.toIntOrNull() ?: throw BackupFormatException("$table 第 $index 列不是合法整数")
        }

        /** 读取后期追加的列：表头里没有这一列（旧备份）或单元格为空都按 0 处理。 */
        fun intOrZero(index: Int): Int =
            if (index !in cells.indices) 0 else intOrNull(index) ?: 0

        /** 读取后期追加的布尔列：表头里没有这一列（旧备份）时用调用方给的默认值。 */
        fun boolOr(index: Int, fallback: Boolean): Boolean =
            if (index !in cells.indices) fallback else bool(index)

        fun bool(index: Int): Boolean = when (text(index)) {
            "true" -> true
            "false" -> false
            null -> throw BackupFormatException("$table 第 $index 列不应为空")
            else -> throw BackupFormatException("$table 第 $index 列不是合法布尔值")
        }

        fun instant(index: Int): Instant = Instant.ofEpochMilli(long(index))

        fun instantOrNull(index: Int): Instant? = longOrNull(index)?.let(Instant::ofEpochMilli)

        /** 读取后期追加的可空列：表头里没有这一列（旧备份）或单元格为空都按 null 处理。 */
        fun instantOrNullAt(index: Int): Instant? =
            if (index !in cells.indices) null else instantOrNull(index)

        fun date(index: Int): LocalDate = LocalDate.ofEpochDay(long(index))

        fun dateOrNull(index: Int): LocalDate? = longOrNull(index)?.let(LocalDate::ofEpochDay)

        fun time(index: Int): LocalTime {
            val minutes = int(index)
            if (minutes !in 0 until MINUTES_PER_DAY) {
                throw BackupFormatException("$table 第 $index 列的分钟数越界：$minutes")
            }
            return LocalTime.of(minutes / 60, minutes % 60)
        }

        inline fun <reified T : Enum<T>> enum(index: Int): T {
            val name = text(index)
                ?: throw BackupFormatException("$table 第 $index 列不应为空")
            return enumValues<T>().firstOrNull { it.name == name }
                ?: throw BackupFormatException("$table 第 $index 列出现未知取值：$name")
        }

        inline fun <reified T : Enum<T>> enumOrNull(index: Int): T? {
            val name = text(index) ?: return null
            return enumValues<T>().firstOrNull { it.name == name }
                ?: throw BackupFormatException("$table 第 $index 列出现未知取值：$name")
        }
    }
}