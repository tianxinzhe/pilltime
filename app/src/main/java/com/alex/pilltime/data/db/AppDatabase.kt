package com.alex.pilltime.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.alex.pilltime.data.db.dao.DoseLogDao
import com.alex.pilltime.data.db.dao.MedicineDao
import com.alex.pilltime.data.db.dao.ProfileDao
import com.alex.pilltime.data.db.dao.ProfileSettingsDao
import com.alex.pilltime.data.db.dao.ScheduleDao
import com.alex.pilltime.data.db.dao.SettingsDao
import com.alex.pilltime.data.db.dao.StockChangeDao
import com.alex.pilltime.data.db.dao.TaperStepDao
import com.alex.pilltime.data.entity.AppSettings
import com.alex.pilltime.data.entity.DoseLog
import com.alex.pilltime.data.entity.Medicine
import com.alex.pilltime.data.entity.Profile
import com.alex.pilltime.data.entity.ProfileSettings
import com.alex.pilltime.data.entity.Schedule
import com.alex.pilltime.data.entity.StockChange
import com.alex.pilltime.data.entity.TaperStep
import kotlinx.coroutines.flow.first

/**
 * 数据库版本：备份文件要在 meta.txt 里写入它，恢复时据此判断结构是否兼容。
 * 改表结构时这里与 [Database] 的版本号必须一起改。
 */
const val APP_DATABASE_VERSION = 7

@Database(
    entities = [
        Medicine::class,
        Schedule::class,
        DoseLog::class,
        StockChange::class,
        AppSettings::class,
        Profile::class,
        TaperStep::class,
        ProfileSettings::class
    ],
    version = APP_DATABASE_VERSION,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {

    abstract fun medicineDao(): MedicineDao
    abstract fun scheduleDao(): ScheduleDao
    abstract fun doseLogDao(): DoseLogDao
    abstract fun stockChangeDao(): StockChangeDao
    abstract fun settingsDao(): SettingsDao
    abstract fun profileDao(): ProfileDao
    abstract fun taperStepDao(): TaperStepDao
    abstract fun profileSettingsDao(): ProfileSettingsDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "pilltime.db"
                )
                    // 未发布前字段删减直接重建；已发布的版本号必须配增量迁移
                    // 这里少了迁移就会走下面的破坏式重建，等于清空用户全部数据
                    .addMigrations(
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7
                    )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build().also { INSTANCE = it }
            }
    }
}

/**
 * v3 → v4：去掉了「延迟服用」状态，旧的 LATE 记录统一归为已服用。
 * 不做这一步的话 Room 读枚举时会抛异常。
 */
private val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("UPDATE dose_log SET status = 'TAKEN' WHERE status = 'LATE'")
    }
}

/**
 * v4 → v5：服药记录增加剂量快照列。
 * 旧行没有这个值，默认 0 表示「未记录」，读取时回退到计划剂量；
 * 之后新写入的记录都会带上当时实际服用的剂量。
 */
private val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE dose_log ADD COLUMN doseQtyX10 INTEGER NOT NULL DEFAULT 0")
    }
}

/**
 * v5 → v6：药品改为软删除，增加删除时间列。
 * 存量行一律为 NULL（未删除），与改造前的行为一致。
 */
private val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE medicine ADD COLUMN deletedAt INTEGER")
    }
}

/**
 * v6 → v7：提醒方式增加「是否有声」开关。
 * 存量用户默认有声，与改造前的行为一致；静音渠道在首次发提醒时创建。
 */
private val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE app_settings ADD COLUMN reminderSound INTEGER NOT NULL DEFAULT 1")
    }
}

/**
 * 幂等种子数据：默认档案与默认设置。
 * 先插入档案，再保证 settings.activeProfileId 指向该档案；
 * 最后为每个已存在的档案补一条默认 ProfileSettings。
 */
suspend fun AppDatabase.ensureSeeded() {
    var createdProfileId: Long? = null
    if (profileDao().count() == 0) {
        createdProfileId = profileDao().upsert(Profile(name = "", isDefault = true))
    }

    val current = settingsDao().get()
    if (current == null) {
        val activeId = createdProfileId
            ?: profileDao().observeAll().first().firstOrNull()?.id
            ?: 1L
        settingsDao().upsert(AppSettings(activeProfileId = activeId))
    } else if (createdProfileId != null && current.activeProfileId != createdProfileId) {
        settingsDao().upsert(current.copy(activeProfileId = createdProfileId))
    }

    // 每个档案一份设置：缺失才写入，重复调用不会覆盖用户改过的值
    for (profile in profileDao().observeAll().first()) {
        if (profileSettingsDao().get(profile.id) == null) {
            profileSettingsDao().upsert(ProfileSettings(profileId = profile.id))
        }
    }
}