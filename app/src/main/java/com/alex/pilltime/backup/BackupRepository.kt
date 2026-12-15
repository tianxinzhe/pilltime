package com.alex.pilltime.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.alex.pilltime.BuildConfig
import com.alex.pilltime.ServiceLocator
import com.alex.pilltime.data.db.APP_DATABASE_VERSION
import com.alex.pilltime.data.db.ensureSeeded
import com.alex.pilltime.data.entity.Medicine
import com.alex.pilltime.widget.WidgetUpdater
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** 恢复结果：只有 [Success] 会改动本地数据，其余情况本地数据保持原样。 */
sealed class RestoreResult {
    data object Success : RestoreResult()

    /** 不是本应用的备份，或内容已损坏。 */
    data object Corrupt : RestoreResult()

    /** 是本应用的备份，但来自更新的数据库结构版本，本机读不懂。 */
    data object SchemaMismatch : RestoreResult()
}

/**
 * 备份与恢复。
 *
 * 备份 = 全库快照 + 药盒照片，打包成 zip 放在 cache/backups，交给系统分享面板另存；
 * 恢复 = 先完整校验（meta → data.tsv），校验通过后才在一个事务里整库替换，
 * 因此「选错文件」不会毁掉现有数据，这是这段代码最重要的不变量。
 *
 * 数据库与文件操作全部在 IO 线程，异常不吞掉：IO 错误抛给调用方给提示，
 * 格式错误收敛成 [RestoreResult.Corrupt] / [RestoreResult.SchemaMismatch]。
 */
class BackupRepository(private val context: Context) {

    private val database get() = ServiceLocator.database

    /** 生成备份文件并返回；同名旧文件先清掉，避免缓存里堆一堆备份。 */
    suspend fun createBackup(): File = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val snapshot = BackupData(
            createdAt = now,
            profiles = database.profileDao().observeAll().first(),
            appSettings = database.settingsDao().get(),
            profileSettings = database.profileSettingsDao().getAll(),
            medicines = database.medicineDao().getAll(),
            schedules = database.scheduleDao().getAll(),
            taperSteps = database.taperStepDao().getAll(),
            doseLogs = database.doseLogDao().getAll(),
            stockChanges = database.stockChangeDao().getAll()
        )

        // 绝对路径换机就失效，备份里只留文件名，恢复时再拼回当前设备的 filesDir
        val portable = snapshot.copy(
            medicines = snapshot.medicines.map {
                it.copy(
                    imagePath = fileNameOf(it.imagePath),
                    thumbPath = fileNameOf(it.thumbPath)
                )
            }
        )
        val images = snapshot.medicines
            .flatMap { listOfNotNull(it.imagePath, it.thumbPath) }
            .map(::File)
            .filter { it.isFile }
            .distinctBy { it.name }

        val dir = File(context.cacheDir, BACKUP_DIR)
        if (!dir.exists() && !dir.mkdirs()) {
            throw IOException("Cannot create backup directory: ${dir.absolutePath}")
        }
        dir.listFiles()?.forEach { if (it.isFile) it.delete() }

        val output = File(dir, "${FILE_PREFIX}-${FILE_TIME.format(Instant.ofEpochMilli(now))}.zip")
        val meta = BackupMeta(
            schema = APP_DATABASE_VERSION,
            createdAt = now,
            appVersion = BuildConfig.VERSION_NAME
        )
        writeZip(output, BackupCodec.encodeMeta(meta), BackupCodec.encode(portable), images)
        output
    }

    /** 用备份替换全部本地数据。 */
    suspend fun restore(uri: Uri): RestoreResult = withContext(Dispatchers.IO) {
        // 不是 zip、缺 meta.txt / data.tsv 都算“文件不对”，与 IO 错误区分开给不同提示
        val payload = try {
            readZip(uri)
        } catch (_: BackupFormatException) {
            return@withContext RestoreResult.Corrupt
        }

        val meta = try {
            BackupCodec.parseMeta(payload.meta)
        } catch (_: BackupFormatException) {
            return@withContext RestoreResult.Corrupt
        }
        if (meta.format != BackupCodec.FORMAT || meta.version != BackupCodec.VERSION) {
            return@withContext RestoreResult.Corrupt
        }
        // 只拒绝来自更新版本的备份。旧版本备份里缺的新列按默认值补（如 dose_log.doseQtyX10 = 0），
        // 不能因为版本号不同就把用户的老备份判死
        if (meta.schema > APP_DATABASE_VERSION) {
            return@withContext RestoreResult.SchemaMismatch
        }

        val data = try {
            BackupCodec.decode(payload.data)
        } catch (_: BackupFormatException) {
            return@withContext RestoreResult.Corrupt
        }

        // 到此格式已全部校验通过，才开始写文件与改库
        val imagesDir = File(context.filesDir, IMAGES_DIR)
        val medicines = data.medicines.map {
            it.copy(
                imagePath = extractImage(imagesDir, payload.images, it.imagePath),
                thumbPath = extractImage(imagesDir, payload.images, it.thumbPath)
            )
        }

        replaceAll(data, medicines)

        // 备份可能来自更早的版本或缺行，补一次种子数据保证设置页与档案可用
        database.ensureSeeded()
        ServiceLocator.alarmScheduler.rescheduleAll()
        WidgetUpdater.refreshAll(context)
        deleteOrphanImages(imagesDir, medicines)
        RestoreResult.Success
    }

    /** 整库替换：子表 → 父表删除，父表 → 子表插入，一次事务内完成。 */
    private suspend fun replaceAll(data: BackupData, medicines: List<Medicine>) {
        database.withTransaction {
            database.doseLogDao().deleteAll()
            database.stockChangeDao().deleteAll()
            database.taperStepDao().deleteAll()
            database.scheduleDao().deleteAll()
            database.medicineDao().deleteAll()
            database.profileSettingsDao().deleteAll()
            database.profileDao().deleteAll()
            database.settingsDao().deleteAll()

            data.profiles.forEach { database.profileDao().upsert(it) }
            data.appSettings?.let { database.settingsDao().upsert(it) }
            data.profileSettings.forEach { database.profileSettingsDao().upsert(it) }
            // Upsert/Insert 都保留备份里的原 id，父子外键才对得上
            medicines.forEach { database.medicineDao().upsert(it) }
            data.schedules.forEach { database.scheduleDao().upsert(it) }
            if (data.taperSteps.isNotEmpty()) {
                database.taperStepDao().upsertAll(data.taperSteps)
            }
            if (data.doseLogs.isNotEmpty()) {
                database.doseLogDao().insertAll(data.doseLogs)
            }
            if (data.stockChanges.isNotEmpty()) {
                database.stockChangeDao().insertAll(data.stockChanges)
            }
        }
    }

    /** 写出图片并返回新的绝对路径；备份里没有这张图就丢掉引用，避免留下死路径。 */
    private fun extractImage(imagesDir: File, images: Map<String, ByteArray>, name: String?): String? {
        if (name.isNullOrBlank()) return null
        val bytes = images[name] ?: return null
        val file = File(imagesDir, name)
        if (!imagesDir.exists() && !imagesDir.mkdirs()) {
            throw IOException("Cannot create image directory: ${imagesDir.absolutePath}")
        }
        file.writeBytes(bytes)
        return file.absolutePath
    }

    /** 恢复后清掉没有任何药品引用的旧照片；失败不影响恢复结果。 */
    private fun deleteOrphanImages(imagesDir: File, medicines: List<Medicine>) {
        val keep = medicines
            .flatMap { listOfNotNull(it.imagePath, it.thumbPath) }
            .map { File(it).name }
            .toSet()
        runCatching {
            imagesDir.listFiles()?.forEach { file ->
                if (file.isFile && file.name !in keep) file.delete()
            }
        }
    }

    private fun writeZip(output: File, meta: String, data: String, images: List<File>) {
        ZipOutputStream(BufferedOutputStream(output.outputStream())).use { zip ->
            zip.putNextEntry(ZipEntry(BackupCodec.META_ENTRY))
            zip.write(meta.toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            zip.putNextEntry(ZipEntry(BackupCodec.DATA_ENTRY))
            zip.write(data.toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            for (image in images) {
                zip.putNextEntry(ZipEntry(BackupCodec.IMAGE_DIR + image.name))
                image.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    /** 读出 zip 全部内容。非 zip 或条目损坏抛 [BackupFormatException]，读流失败抛 [IOException]。 */
    private fun readZip(uri: Uri): ZipPayload {
        var meta: String? = null
        var data: String? = null
        val images = LinkedHashMap<String, ByteArray>()

        val stream = context.contentResolver.openInputStream(uri)
            ?: throw IOException("Cannot open backup file: $uri")
        try {
            ZipInputStream(BufferedInputStream(stream)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (!entry.isDirectory) {
                        when {
                            entry.name == BackupCodec.META_ENTRY ->
                                meta = readLimited(zip).toString(Charsets.UTF_8)

                            entry.name == BackupCodec.DATA_ENTRY ->
                                data = readLimited(zip).toString(Charsets.UTF_8)

                            entry.name.startsWith(BackupCodec.IMAGE_DIR) -> {
                                val name = entry.name.removePrefix(BackupCodec.IMAGE_DIR)
                                // 只接受纯文件名，挡住 ../ 之类的路径穿越
                                if (isPlainFileName(name)) images[name] = readLimited(zip)
                            }
                        }
                    }
                    zip.closeEntry()
                }
            }
        } catch (e: ZipException) {
            throw BackupFormatException("Not a valid zip archive", e)
        } finally {
            runCatching { stream.close() }
        }

        val metaText = meta ?: throw BackupFormatException("Missing ${BackupCodec.META_ENTRY}")
        val dataText = data ?: throw BackupFormatException("Missing ${BackupCodec.DATA_ENTRY}")
        return ZipPayload(metaText, dataText, images)
    }

    private fun readLimited(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > MAX_ENTRY_BYTES) throw BackupFormatException("Entry too large")
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun isPlainFileName(name: String): Boolean =
        name.isNotEmpty() && name != "." && name != ".." && File(name).name == name

    private fun fileNameOf(path: String?): String? =
        path?.takeIf { it.isNotBlank() }?.let { File(it).name }

    private class ZipPayload(
        val meta: String,
        val data: String,
        val images: Map<String, ByteArray>
    )

    private companion object {
        const val BACKUP_DIR = "backups"
        const val FILE_PREFIX = "PillTime-backup"
        const val IMAGES_DIR = "images"

        /** 单个条目上限：防止畸形备份把内存吃光。 */
        const val MAX_ENTRY_BYTES = 32 * 1024 * 1024

        val FILE_TIME: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneId.systemDefault())
    }
}