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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** 备份文本格式（纯 JVM，不依赖 android.*）：往返一致、转义可逆、脏数据必抛格式错误。 */
class BackupCodecTest {

    /** 覆盖全部表，并让每类可空字段都出现 null 与非 null 两种取值。 */
    private fun sample(): BackupData = BackupData(
        createdAt = 1_733_900_000_000,
        profiles = listOf(
            Profile(id = 1, name = "妈妈", isDefault = true),
            Profile(id = 2, name = "爸爸", isDefault = false)
        ),
        appSettings = AppSettings(
            id = 1,
            mergeWindowMinutes = 15,
            quietStart = LocalTime.of(22, 30),
            quietEnd = LocalTime.of(7, 5),
            allPaused = true,
            pausedUntil = Instant.ofEpochMilli(1_733_999_000_000),
            onboardingDone = true,
            activeProfileId = 2,
            lowStockDaysThreshold = 5,
            appLanguage = "zh-CN"
        ),
        profileSettings = listOf(
            ProfileSettings(
                profileId = 1,
                breakfast = LocalTime.of(7, 30),
                lunch = LocalTime.of(12, 0),
                dinner = LocalTime.of(18, 30),
                bedtime = LocalTime.of(22, 15),
                defaultEarlyMinutes = 20,
                defaultLateMinutes = 45
            ),
            ProfileSettings(profileId = 2)
        ),
        medicines = listOf(
            Medicine(
                id = 1,
                profileId = 1,
                name = "阿司匹林肠溶片",
                form = MedicineForm.TABLET,
                specValue = 100.5,
                specUnit = "mg",
                doseUnit = "片",
                splittable = false,
                packSize = 30,
                imagePath = "med_1.jpg",
                thumbPath = "med_1_thumb.jpg",
                autoDeductStock = true,
                note = null,
                deletedAt = Instant.ofEpochMilli(1_733_950_000_000)
            ),
            Medicine(
                id = 2,
                profileId = 2,
                name = "维生素 C",
                form = MedicineForm.CAPSULE,
                specValue = 500.0,
                specUnit = "mg",
                doseUnit = "粒",
                splittable = true,
                packSize = 60,
                imagePath = null,
                thumbPath = null,
                autoDeductStock = false,
                note = "饭后吃"
            )
        ),
        schedules = listOf(
            Schedule(
                id = 1,
                medicineId = 1,
                anchorType = AnchorType.CLOCK,
                clockHour = 8,
                clockMinute = 30,
                mealType = null,
                offsetMin = 0,
                doseQtyX10 = 10,
                startDate = LocalDate.of(2026, 1, 1),
                endDate = null,
                everyNDays = 1,
                weekdaysMask = 0b0011111,
                monthlyDay = null,
                earlyMinutes = 30,
                lateMinutes = 60,
                enabled = true,
                isPrn = false,
                prnMaxPerDay = null,
                taperEnabled = false
            ),
            Schedule(
                id = 2,
                medicineId = 2,
                anchorType = AnchorType.MEAL,
                clockHour = null,
                clockMinute = null,
                mealType = MealType.DINNER,
                offsetMin = -15,
                doseQtyX10 = 20,
                startDate = LocalDate.of(2026, 2, 1),
                endDate = LocalDate.of(2026, 3, 1),
                everyNDays = 2,
                weekdaysMask = null,
                monthlyDay = 15,
                earlyMinutes = 0,
                lateMinutes = 120,
                enabled = false,
                isPrn = true,
                prnMaxPerDay = 3,
                taperEnabled = true
            )
        ),
        taperSteps = listOf(
            TaperStep(id = 1, scheduleId = 2, startDate = LocalDate.of(2026, 2, 5), doseQtyX10 = 15),
            TaperStep(id = 2, scheduleId = 2, startDate = LocalDate.of(2026, 2, 12), doseQtyX10 = 10)
        ),
        doseLogs = listOf(
            DoseLog(
                id = 1,
                scheduleId = 1,
                medicineId = 1,
                profileId = 1,
                plannedAt = Instant.ofEpochMilli(1_700_000_000_000),
                actedAt = Instant.ofEpochMilli(1_700_000_060_000),
                status = DoseStatus.TAKEN,
                delayMinutes = 60,
                certain = true,
                reason = null,
                voidedAt = null,
                doseQtyX10 = 15
            ),
            DoseLog(
                id = 2,
                scheduleId = 2,
                medicineId = 2,
                profileId = 2,
                plannedAt = Instant.ofEpochMilli(1_700_100_000_000),
                actedAt = null,
                status = DoseStatus.UNCERTAIN,
                delayMinutes = null,
                certain = false,
                reason = "记不清",
                voidedAt = Instant.ofEpochMilli(1_700_100_500_000)
            )
        ),
        stockChanges = listOf(
            StockChange(
                id = 1,
                medicineId = 1,
                deltaQtyX10 = 300,
                reason = StockReason.PURCHASE,
                refId = null,
                at = Instant.ofEpochMilli(1_699_000_000_000),
                note = null
            ),
            StockChange(
                id = 2,
                medicineId = 1,
                deltaQtyX10 = -10,
                reason = StockReason.TAKEN,
                refId = 1,
                at = Instant.ofEpochMilli(1_700_000_000_000),
                note = "早饭后"
            )
        )
    )

    @Test
    fun `encode then decode keeps every table`() {
        val data = sample()
        assertEquals(data, BackupCodec.decode(BackupCodec.encode(data)))
    }

    @Test
    fun `missing app settings row decodes as null`() {
        val data = sample().copy(appSettings = null)
        val decoded = BackupCodec.decode(BackupCodec.encode(data))
        assertNull(decoded.appSettings)
        assertEquals(data, decoded)
    }

    @Test
    fun `empty tables survive round trip`() {
        val data = BackupData(createdAt = 42)
        assertEquals(data, BackupCodec.decode(BackupCodec.encode(data)))
    }

    @Test
    fun `tab newline carriage return and backslash are escaped`() {
        val tricky = "a\tb\nc\rd\\e"
        val data = sample().copy(
            medicines = listOf(sample().medicines.first().copy(note = tricky))
        )
        val encoded = BackupCodec.encode(data)

        assertTrue("TAB 必须被转义", encoded.contains("a\\tb\\nc\\rd\\\\e"))
        assertTrue("单元格里不能出现裸 TAB", !encoded.contains("a\tb"))

        // 解码后药品行仍是 14 列，说明转义没有把一格拆成多格
        val decoded = BackupCodec.decode(encoded)
        assertEquals(tricky, decoded.medicines.single().note)
    }

    @Test
    fun `literal null token is not confused with null value`() {
        val data = sample().copy(
            medicines = listOf(
                sample().medicines.first().copy(note = null),
                sample().medicines.first().copy(id = 2, note = "\\N")
            )
        )
        val decoded = BackupCodec.decode(BackupCodec.encode(data))

        assertNull(decoded.medicines[0].note)
        assertEquals("\\N", decoded.medicines[1].note)
    }

    @Test
    fun `empty string and null stay different`() {
        val data = sample().copy(
            medicines = listOf(
                sample().medicines.first().copy(note = ""),
                sample().medicines.first().copy(id = 2, note = null)
            )
        )
        val decoded = BackupCodec.decode(BackupCodec.encode(data))

        assertEquals("", decoded.medicines[0].note)
        assertNull(decoded.medicines[1].note)
    }

    @Test
    fun `decode rejects garbage`() {
        val garbage = listOf(
            "",
            "hello world",
            "{\"profiles\":[]}",
            "#table:unknown_table\n#columns:id\n1\n",
            "#table:profile\n#columns:id\tname\n1\t妈妈\n",
            "#table:profile\n#columns:id\tname\tisDefault\n1\t妈妈\n",
            "#table:profile\n#columns:id\tname\tisDefault\nx\t妈妈\ttrue\n",
            "#table:profile\n#columns:id\tname\tisDefault\n1\t妈妈\tmaybe\n",
            "#table:medicine\n#columns:${MEDICINE_HEADER}\n" +
                "1\t1\t药\tNOT_A_FORM\t1.0\tmg\t片\ttrue\t10\t\\N\t\\N\ttrue\t\\N\t\\N\n",
            "#table:dose_log\n#columns:${DOSE_LOG_HEADER}\n" +
                "1\t1\t1\t1\t1700000000000\t\\N\tBOGUS\t\\N\ttrue\t\\N\t\\N\t0\n"
        )
        for (text in garbage) {
            try {
                BackupCodec.decode(text)
                fail("应当抛出 BackupFormatException：$text")
            } catch (_: BackupFormatException) {
                // 预期行为：脏数据一律拒绝，绝不返回半份数据
            }
        }
    }

    @Test
    fun `旧版本备份缺剂量快照列时按 0 恢复`() {
        // 升级前导出的 data.tsv：dose_log 只有 11 列
        val legacy = "#table:dose_log\n#columns:$LEGACY_DOSE_LOG_HEADER\n" +
            "1\t1\t1\t1\t1700000000000\t1700000060000\tTAKEN\t60\ttrue\t\\N\t\\N\n"

        val decoded = BackupCodec.decode(legacy)

        val log = decoded.doseLogs.single()
        assertEquals(DoseStatus.TAKEN, log.status)
        assertEquals(0, log.doseQtyX10)
    }

    @Test
    fun `剂量快照列参与往返且不减损`() {
        val data = sample()
        val encoded = BackupCodec.encode(data)

        assertTrue("表头必须带上新列", encoded.contains("#columns:$DOSE_LOG_HEADER"))
        assertEquals(15, BackupCodec.decode(encoded).doseLogs.first().doseQtyX10)
    }

    @Test
    fun `剂量快照列错位时必须报错`() {
        // 只允许在末尾追加：把新列插到中间就视为列错位
        val reordered = "id\tscheduleId\tmedicineId\tprofileId\tdoseQtyX10\tplannedAt\tactedAt" +
            "\tstatus\tdelayMinutes\tcertain\treason\tvoidedAt"
        val text = "#table:dose_log\n#columns:$reordered\n" +
            "1\t1\t1\t1\t0\t1700000000000\t\\N\tTAKEN\t\\N\ttrue\t\\N\t\\N\n"
        try {
            BackupCodec.decode(text)
            fail("列顺序不符应当抛 BackupFormatException")
        } catch (_: BackupFormatException) {
            // 预期行为
        }
    }

    @Test
    fun `旧版本备份缺软删除列时按未删除恢复`() {
        // 升级前导出的 data.tsv：medicine 只有 13 列，没有 deletedAt
        val legacy = "#table:medicine\n#columns:$LEGACY_MEDICINE_HEADER\n" +
            "1\t1\t阿司匹林\tTABLET\t100.0\tmg\t片\tfalse\t30\t\\N\t\\N\ttrue\t\\N\n"

        val medicine = BackupCodec.decode(legacy).medicines.single()

        assertEquals("阿司匹林", medicine.name)
        assertNull("旧备份里的药一律视为未删除", medicine.deletedAt)
    }

    @Test
    fun `软删除时间参与往返且不减损`() {
        val data = sample()
        val encoded = BackupCodec.encode(data)

        assertTrue("表头必须带上软删除列", encoded.contains("#columns:$MEDICINE_HEADER"))
        val decoded = BackupCodec.decode(encoded).medicines
        assertEquals(Instant.ofEpochMilli(1_733_950_000_000), decoded[0].deletedAt)
        assertNull(decoded[1].deletedAt)
    }

    @Test
    fun `提醒方式参与往返且默认为有声`() {
        val muted = sample().copy(
            appSettings = sample().appSettings?.copy(reminderSound = false)
        )
        val encoded = BackupCodec.encode(muted)
        // 表头必须带上新列，否则旧解码器会把列当成不存在的字段
        assertTrue(encoded.contains("#columns:$APP_SETTINGS_HEADER"))

        assertFalse(BackupCodec.decode(encoded).appSettings!!.reminderSound)
        assertTrue(
            "默认值必须仍是有声，否则老用户升级后会被悄悄静音",
            BackupCodec.decode(BackupCodec.encode(sample())).appSettings!!.reminderSound
        )
    }

    @Test
    fun `旧版本备份缺提醒方式列时按有声恢复`() {
        // 升级前导出的 data.tsv：app_settings 只有 10 列，没有 reminderSound
        val legacy = "#table:app_settings\n#columns:$LEGACY_APP_SETTINGS_HEADER\n" +
            "1\t10\t1320\t420\tfalse\t\\N\tfalse\t1\t7\tsystem\n"

        val settings = BackupCodec.decode(legacy).appSettings!!

        assertEquals("system", settings.appLanguage)
        assertTrue("旧备份恢复后应当有声", settings.reminderSound)
    }

    @Test
    fun `decode rejects trailing backslash inside a cell`() {
        val broken = BackupCodec.encode(sample())
            .replaceFirst("妈妈", "妈妈\\")
        try {
            BackupCodec.decode(broken)
            fail("反转义失败应当抛 BackupFormatException")
        } catch (_: BackupFormatException) {
            // 预期行为
        }
    }

    @Test
    fun `meta round trip`() {
        val meta = BackupMeta(schema = 3, createdAt = 1_733_900_000_000, appVersion = "0.1.0")
        assertEquals(meta, BackupCodec.parseMeta(BackupCodec.encodeMeta(meta)))
    }

    @Test
    fun `meta decode rejects garbage`() {
        val garbage = listOf(
            "",
            "just some text",
            "format=pilltime-backup\nversion=one\nschema=3\ncreatedAt=1\n",
            "format=pilltime-backup\nversion=1\nschema=3\n"
        )
        for (text in garbage) {
            try {
                BackupCodec.parseMeta(text)
                fail("应当抛出 BackupFormatException：$text")
            } catch (_: BackupFormatException) {
                // 预期行为
            }
        }
    }

    private companion object {
        const val MEDICINE_HEADER =
            "id\tprofileId\tname\tform\tspecValue\tspecUnit\tdoseUnit\tsplittable\tpackSize" +
                "\timagePath\tthumbPath\tautoDeductStock\tnote\tdeletedAt"

        /** 旧版本的表头：没有软删除列，必须仍能恢复。 */
        const val LEGACY_MEDICINE_HEADER =
            "id\tprofileId\tname\tform\tspecValue\tspecUnit\tdoseUnit\tsplittable\tpackSize" +
                "\timagePath\tthumbPath\tautoDeductStock\tnote"

        const val APP_SETTINGS_HEADER =
            "id\tmergeWindowMinutes\tquietStart\tquietEnd\tallPaused\tpausedUntil" +
                "\tonboardingDone\tactiveProfileId\tlowStockDaysThreshold\tappLanguage" +
                "\treminderSound"

        /** 旧版本的表头：没有提醒方式列，必须仍能恢复。 */
        const val LEGACY_APP_SETTINGS_HEADER =
            "id\tmergeWindowMinutes\tquietStart\tquietEnd\tallPaused\tpausedUntil" +
                "\tonboardingDone\tactiveProfileId\tlowStockDaysThreshold\tappLanguage"

        const val DOSE_LOG_HEADER =
            "id\tscheduleId\tmedicineId\tprofileId\tplannedAt\tactedAt\tstatus\tdelayMinutes" +
                "\tcertain\treason\tvoidedAt\tdoseQtyX10"

        /** 旧版本的表头：没有剂量快照列，必须仍能恢复。 */
        const val LEGACY_DOSE_LOG_HEADER =
            "id\tscheduleId\tmedicineId\tprofileId\tplannedAt\tactedAt\tstatus\tdelayMinutes" +
                "\tcertain\treason\tvoidedAt"
    }
}