package com.qingji.app.data.backup

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.local.FoodCatalogDatabase
import com.qingji.app.data.local.PhotoDirs
import com.qingji.app.data.local.ai.AiDatabase
import com.qingji.app.data.local.entity.ExternalHealthRecordEntity
import com.qingji.app.data.local.entity.ProgressPhoto
import com.qingji.app.data.local.entity.SleepRecordEntity
import com.qingji.app.data.local.entity.WeightLog
import com.qingji.app.domain.BackupManifest
import com.qingji.app.domain.BackupManifestSpec
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.LocalDate
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** QJ-NEXT-A：备份 V2 容器、两段式导入、路径重映射与 Zip 安全防护。 */
@RunWith(RobolectricTestRunner::class)
class BackupArchiveTest {

    private lateinit var db: AppDatabase
    private lateinit var aiDb: AiDatabase
    private lateinit var manager: BackupManager
    private lateinit var archive: BackupArchive

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries().build()
        aiDb = Room.inMemoryDatabaseBuilder(context, AiDatabase::class.java)
            .allowMainThreadQueries().build()
        manager = BackupManager(
            context,
            dbOverride = db,
            aiDbOverride = aiDb,
            aiSettingWriter = {},
            widgetRefresher = {}
        )
        archive = BackupArchive(manager)
    }

    @After
    fun tearDown() {
        db.close()
        aiDb.close()
    }

    @Test
    fun `V2备份带真实附件并且恢复后路径重映射`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val dir = File(context.filesDir, PhotoDirs.PROGRESS_DIR).apply { mkdirs() }
        val image = File(dir, "old-photo.txt").apply { writeText("photo-bytes") }
        db.progressPhotoDao().insert(
            ProgressPhoto(date = LocalDate.of(2026, 1, 2), path = image.absolutePath, note = "test")
        )

        val exported = archive.exportV2().getOrThrow().file
        val preview = archive.inspectFile(exported).getOrThrow()
        assertTrue(preview.isV2)
        assertTrue(preview.checksumOk)
        assertEquals(1, preview.attachmentCount)

        val report = archive.importFile(exported, RestoreMode.REPLACE).getOrThrow()
        assertEquals(1, report.attachmentsInstalled)

        val restored = db.progressPhotoDao().findAll().single()
        assertNotEquals("DB 里的路径必须指向新写入的附件", image.absolutePath, restored.path)
        assertEquals("photo-bytes", File(restored.path).readText())
        // 旧文件已不再被任何记录引用，恢复成功后安全清理
        assertFalse(image.exists())
    }

    @Test
    fun `v10备份包含睡眠与外部健康记录`() = runBlocking {
        db.sleepDao().insert(
            SleepRecordEntity(
                date = LocalDate.of(2026, 4, 1),
                startTime = 1_000L,
                endTime = 1_000L + 480 * 60_000L,
                durationMinutes = 480
            )
        )
        db.externalHealthRecordDao().insertIgnore(
            ExternalHealthRecordEntity(
                recordType = "steps",
                recordDate = LocalDate.of(2026, 4, 1),
                sourcePackage = "test.pkg",
                externalRecordId = "ext-1",
                fingerprint = "fp-1",
                primaryValue = 8000.0
            )
        )

        val exported = archive.exportV2().getOrThrow().file
        val preview = archive.inspectFile(exported).getOrThrow()
        assertTrue(preview.domains.contains("sleep"))
        assertTrue(preview.domains.contains("externalHealthRecords"))

        archive.importFile(exported, RestoreMode.REPLACE).getOrThrow()
        assertEquals(1, db.sleepDao().findAll().size)
        assertEquals(480, db.sleepDao().findAll().single().durationMinutes)
        assertEquals(1, db.externalHealthRecordDao().findAll().size)
        assertEquals(8000.0, db.externalHealthRecordDao().findAll().single().primaryValue, 0.0)
    }

    @Test
    fun `旧版JSON备份仍可导入`() = runBlocking {
        val json = manager.exportJsonText()
        val file = File(
            ApplicationProvider.getApplicationContext<android.content.Context>().cacheDir,
            "legacy-${UUID.randomUUID()}.json"
        ).apply { writeText(json) }

        val preview = archive.inspectFile(file).getOrThrow()
        assertFalse(preview.isV2)
        assertEquals(10, preview.version)
        val report = archive.importFile(file, RestoreMode.REPLACE).getOrThrow()
        assertEquals(RestoreMode.REPLACE, report.mode)
        assertEquals(0, report.attachmentsInstalled)
    }

    @Test
    fun `路径穿越的备份包被拒绝`() = runBlocking {
        val payload = "{\"app\":\"qingji\",\"version\":10}"
        val manifest = BackupManifest(
            payloadChecksum = BackupManifest.sha256(payload.toByteArray(Charsets.UTF_8))
        )
        val file = File(
            ApplicationProvider.getApplicationContext<android.content.Context>().cacheDir,
            "evil-${UUID.randomUUID()}.qjbackup"
        )
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry(BackupManifestSpec.MANIFEST_FILE))
            zip.write(manifest.toJson().toString().toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry(BackupManifestSpec.PAYLOAD_FILE))
            zip.write(payload.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("../evil.txt"))
            zip.write("bad".toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        assertTrue("包含 ../ 的包必须预览失败", archive.inspectFile(file).isFailure)
        file.delete()
        Unit
    }

    @Test
    fun `校验和不匹配的备份包预览标记失败且拒绝导入`() = runBlocking {
        val payload = "{\"app\":\"qingji\",\"version\":10}"
        val manifest = BackupManifest(payloadChecksum = "wrong")
        val file = File(
            ApplicationProvider.getApplicationContext<android.content.Context>().cacheDir,
            "bad checksum-${UUID.randomUUID()}.qjbackup"
        )
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry(BackupManifestSpec.MANIFEST_FILE))
            zip.write(manifest.toJson().toString().toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry(BackupManifestSpec.PAYLOAD_FILE))
            zip.write(payload.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        val preview = archive.inspectFile(file).getOrThrow()
        assertFalse(preview.checksumOk)
        assertTrue("导入必须因校验失败而拒绝", archive.importFile(file, RestoreMode.REPLACE).isFailure)
        file.delete()
        Unit
    }

    @Test
    fun `合并导入按日期去重不覆盖本机已有记录`() = runBlocking {
        db.weightLogDao().save(WeightLog(date = LocalDate.of(2026, 3, 1), weightKg = 90.0))
        val backup = ParsedBackup(
            weights = listOf(
                WeightLog(date = LocalDate.of(2026, 3, 1), weightKg = 80.0),
                WeightLog(date = LocalDate.of(2026, 3, 2), weightKg = 70.0)
            )
        )
        archive.mergeInto(db, backup)
        val all = db.weightLogDao().findAll()
        assertEquals(2, all.size)
        assertEquals(90.0, all.first { it.date == LocalDate.of(2026, 3, 1) }.weightKg, 0.0)
        assertEquals(70.0, all.first { it.date == LocalDate.of(2026, 3, 2) }.weightKg, 0.0)
    }

    @Test
    fun `P1-8 manifest schema读常量且完整导出无警告`() = runBlocking {
        val report = archive.exportV2().getOrThrow()
        // 完整导出：既定隐私说明只进 manifest，不算「不完整」警告
        assertTrue(report.warnings.isEmpty())
        val manifest = ZipFile(report.file).use { zip ->
            val entry = zip.getEntry(BackupManifestSpec.MANIFEST_FILE)
            BackupManifest.fromJson(
                org.json.JSONObject(zip.getInputStream(entry).readBytes().toString(Charsets.UTF_8))
            )
        }
        assertEquals(AppDatabase.SCHEMA_VERSION, manifest.dbSchemas["main"])
        assertEquals(AiDatabase.SCHEMA_VERSION, manifest.dbSchemas["ai"])
        assertEquals(FoodCatalogDatabase.SCHEMA_VERSION, manifest.dbSchemas["catalog"])
        assertEquals(28, manifest.dbSchemas["main"])
    }

    @Test
    fun `P1-8 附件丢失警告进导出报告不只写manifest`() = runBlocking {
        db.progressPhotoDao().insert(
            ProgressPhoto(
                date = LocalDate.of(2026, 1, 3),
                path = "/nonexistent/qj-p18-missing.jpg",
                note = "missing"
            )
        )
        val report = archive.exportV2().getOrThrow()
        assertTrue(
            "附件丢失必须上 UI（导出报告）",
            report.warnings.any { it.contains("附件文件已丢失") }
        )
        val preview = archive.inspectFile(report.file).getOrThrow()
        assertTrue(preview.warnings.any { it.contains("附件文件已丢失") })
    }

    @Test
    fun `P1-8 AI库读失败导出带警告不静默报成功`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val brokenAiDb = Room.inMemoryDatabaseBuilder(context, AiDatabase::class.java)
            .allowMainThreadQueries().build()
        brokenAiDb.close()
        val brokenArchive = BackupArchive(
            BackupManager(
                context,
                dbOverride = db,
                aiDbOverride = brokenAiDb,
                aiSettingWriter = {},
                widgetRefresher = {}
            )
        )
        val report = brokenArchive.exportV2().getOrThrow()
        assertTrue(
            "AI 库读失败必须带警告，实际 warnings=${report.warnings}",
            report.warnings.any { it.contains("AI 数据读取失败") }
        )
        val preview = brokenArchive.inspectFile(report.file).getOrThrow()
        assertTrue(preview.warnings.any { it.contains("AI 数据读取失败") })
    }
}
