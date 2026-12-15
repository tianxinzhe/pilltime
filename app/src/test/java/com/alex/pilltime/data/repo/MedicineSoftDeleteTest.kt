package com.alex.pilltime.data.repo

import androidx.room.Room
import com.alex.pilltime.data.db.AppDatabase
import com.alex.pilltime.data.entity.AppSettings
import com.alex.pilltime.data.entity.DoseLog
import com.alex.pilltime.data.entity.Medicine
import com.alex.pilltime.data.entity.Profile
import com.alex.pilltime.data.entity.Schedule
import com.alex.pilltime.data.entity.StockChange
import com.alex.pilltime.data.entity.TaperStep
import com.alex.pilltime.domain.displayName
import com.alex.pilltime.domain.model.AnchorType
import com.alex.pilltime.domain.model.DoseStatus
import com.alex.pilltime.domain.model.MedicineForm
import com.alex.pilltime.domain.model.StockReason
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

/**
 * 药品软删除的真实 SQL 行为：业务查询要过滤，历史 / 备份查询要包含。
 * 这些断言只能靠内存数据库验证，因此跑在 Robolectric 提供的 Android 运行时里。
 */
@RunWith(RobolectricTestRunner::class)
// 不启动真实 Application：它会在 onCreate 里初始化全局数据库，与本测试的库互不干扰
@Config(application = android.app.Application::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class MedicineSoftDeleteTest {

    private lateinit var db: AppDatabase
    private lateinit var repository: MedicineRepository

    /** 最近一次建好的计划 id。 */
    private var scheduleId = 0L

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            AppDatabase::class.java
        ).allowMainThreadQueries().build()
        repository = MedicineRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `软删除后药品列表不再返回它`() = runTest {
        val medicineId = insertMedicineWithRelations()

        repository.delete(medicineId)

        assertTrue(db.medicineDao().observeByProfile(PROFILE_ID).first().isEmpty())
        assertTrue(db.medicineDao().getAllOnce(PROFILE_ID).isEmpty())
        assertEquals(0, db.medicineDao().count(PROFILE_ID))
    }

    @Test
    fun `软删除只碰计划，服药记录与库存流水一条不少`() = runTest {
        val medicineId = insertMedicineWithRelations()

        repository.delete(medicineId)

        // 核心断言：历史页与服药记录 PDF 依赖的记录必须原样保留
        assertEquals(2, db.doseLogDao().getAll().count { it.medicineId == medicineId })
        assertEquals(2, db.stockChangeDao().getAll().count { it.medicineId == medicineId })
        // 计划原本靠外键级联删除，药品行留下后必须显式删，否则提醒还会继续响
        assertTrue(db.scheduleDao().getByMedicine(medicineId).isEmpty())
        // 递减步骤随计划级联
        assertTrue(db.taperStepDao().getAll().none { it.scheduleId == scheduleId })
    }

    @Test
    fun `软删除只写标记列，其他字段不动`() = runTest {
        val medicineId = insertMedicineWithRelations()
        val before = db.medicineDao().getById(medicineId)!!

        repository.delete(medicineId)

        val after = db.medicineDao().getById(medicineId)!!
        assertNotNull(after.deletedAt)
        assertEquals(before.copy(deletedAt = null), after.copy(deletedAt = null))
    }

    @Test
    fun `历史与报告仍能解析出已删除药品的药名`() = runTest {
        val medicineId = insertMedicineWithRelations()
        val name = db.medicineDao().getById(medicineId)!!.displayName()

        repository.delete(medicineId)

        // 历史 / 报告走这条查询，能看到软删除行，记录才不会变成空白名字
        val visible = db.medicineDao().getAllOnceIncludingDeleted(PROFILE_ID)
        assertEquals(1, visible.size)
        assertEquals(name, visible.single().displayName())
        assertEquals(1, db.medicineDao().observeByProfileIncludingDeleted(PROFILE_ID).first().size)
    }

    @Test
    fun `软删除后可以重新添加同名药品`() = runTest {
        val medicineId = insertMedicineWithRelations()
        val name = db.medicineDao().getById(medicineId)!!.name
        // 删除前同名会被拦住
        assertNotNull(repository.findSameName(PROFILE_ID, name, excludeId = 0L))

        repository.delete(medicineId)

        assertNull(repository.findSameName(PROFILE_ID, name, excludeId = 0L))
        val newId = insertMedicineWithRelations(name = name)
        assertEquals(1, db.medicineDao().getAllOnce(PROFILE_ID).count { it.id == newId })
    }

    @Test
    fun `备份导出保留已软删除的药品`() = runTest {
        val medicineId = insertMedicineWithRelations()

        repository.delete(medicineId)

        val backup = db.medicineDao().getAll()
        assertEquals(1, backup.size)
        assertNotNull(backup.single().deletedAt)
    }

    @Test
    fun `删除档案时软删除的药品一并硬删`() = runTest {
        val medicineId = insertMedicineWithRelations()
        repository.delete(medicineId)
        // 档案 2 非默认、非当前档案，才允许删除
        db.profileDao().upsert(Profile(id = 1, name = "", isDefault = true))
        db.profileDao().upsert(Profile(id = PROFILE_ID, name = "妈妈"))
        db.settingsDao().upsert(AppSettings(id = 1, activeProfileId = 1))

        val removed = ProfileRepository(db).delete(PROFILE_ID)

        assertTrue(removed)
        assertTrue(db.medicineDao().getAll().none { it.id == medicineId })
    }

    /** 建一条药品 + 一条计划 + 递减步骤 + 两条记录 + 两条库存流水。 */
    private suspend fun insertMedicineWithRelations(name: String = "阿司匹林肠溶片"): Long {
        val medicineId = db.medicineDao().upsert(
            Medicine(
                profileId = PROFILE_ID,
                name = name,
                form = MedicineForm.TABLET,
                specValue = 100.0,
                specUnit = "mg",
                doseUnit = "片",
                splittable = false,
                packSize = 30
            )
        )
        scheduleId = db.scheduleDao().upsert(
            Schedule(
                medicineId = medicineId,
                anchorType = AnchorType.CLOCK,
                clockHour = 8,
                clockMinute = 0,
                doseQtyX10 = 10,
                startDate = LocalDate.of(2026, 1, 1)
            )
        )
        db.taperStepDao().upsertAll(
            listOf(
                TaperStep(
                    scheduleId = scheduleId,
                    startDate = LocalDate.of(2026, 6, 1),
                    doseQtyX10 = 5
                )
            )
        )
        repeat(2) { index ->
            db.doseLogDao().insert(
                DoseLog(
                    scheduleId = scheduleId,
                    medicineId = medicineId,
                    profileId = PROFILE_ID,
                    plannedAt = Instant.ofEpochMilli(BASE_MILLIS + index * DAY_MILLIS),
                    actedAt = Instant.ofEpochMilli(BASE_MILLIS + index * DAY_MILLIS + 60_000),
                    status = DoseStatus.TAKEN,
                    doseQtyX10 = 10
                )
            )
        }
        repeat(2) { index ->
            db.stockChangeDao().insert(
                StockChange(
                    medicineId = medicineId,
                    deltaQtyX10 = if (index == 0) 300 else -10,
                    reason = if (index == 0) StockReason.PURCHASE else StockReason.TAKEN,
                    at = Instant.ofEpochMilli(BASE_MILLIS - DAY_MILLIS + index * DAY_MILLIS)
                )
            )
        }
        return medicineId
    }

    private companion object {
        const val PROFILE_ID = 2L
        const val BASE_MILLIS = 1_700_000_000_000L
        const val DAY_MILLIS = 86_400_000L
    }
}