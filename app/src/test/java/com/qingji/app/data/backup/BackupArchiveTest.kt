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
import com.qingji.app.domain.BackupExportBudget
import com.qingji.app.domain.BackupManifest
import com.qingji.app.domain.BackupManifestSpec
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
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
    fun `v1_5_7饮食贴纸进备份恢复后重映射到贴纸目录`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val imageDir = File(context.filesDir, PhotoDirs.IMAGES_DIR).apply { mkdirs() }
        val stickerDir = File(context.filesDir, PhotoDirs.STICKERS_DIR).apply { mkdirs() }
        val image = File(imageDir, "meal-${UUID.randomUUID()}.jpg").apply { writeText("meal-bytes") }
        val sticker = File(stickerDir, "sticker-${UUID.randomUUID()}.png")
            .apply { writeText("sticker-bytes") }
        db.foodLogDao().insert(
            com.qingji.app.data.local.entity.FoodLog(
                date = LocalDate.of(2026, 12, 25),
                mealType = "lunch",
                foodName = "牛肉面",
                grams = 450.0,
                kcal = 600.0,
                source = "image",
                imagePath = image.absolutePath,
                stickerPath = sticker.absolutePath
            )
        )

        val exported = archive.exportV2().getOrThrow().file
        val preview = archive.inspectFile(exported).getOrThrow()
        assertEquals(2, preview.attachmentCount)

        archive.importFile(exported, RestoreMode.REPLACE).getOrThrow()
        val restored = db.foodLogDao().findAll().single()
        assertNotEquals(image.absolutePath, restored.imagePath)
        assertEquals("meal-bytes", File(restored.imagePath!!).readText())
        assertNotNull(restored.stickerPath)
        assertNotEquals(sticker.absolutePath, restored.stickerPath)
        assertTrue(
            "贴纸应恢复到 stickers 目录：${restored.stickerPath}",
            restored.stickerPath!!.contains("/${PhotoDirs.STICKERS_DIR}/")
        )
        assertEquals("sticker-bytes", File(restored.stickerPath!!).readText())
        // 旧原图与旧贴纸已无引用，恢复后安全清理
        assertFalse(image.exists())
        assertFalse(sticker.exists())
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
        assertEquals(12, preview.version)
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
        assertEquals(38, manifest.dbSchemas["main"]) // Room 38：food_log 贴纸来源列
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
        // 关掉的 Room 库查询时会被重开、造不出读失败，走 aiBackupHook 注入（同 restoreHook 模式）
        val brokenManager = BackupManager(
            context,
            dbOverride = db,
            aiDbOverride = aiDb,
            aiSettingWriter = {},
            widgetRefresher = {}
        ).apply { aiBackupHook = { throw IllegalStateException("ai db broken") } }
        val brokenArchive = BackupArchive(brokenManager)
        val report = brokenArchive.exportV2().getOrThrow()
        assertTrue(
            "AI 库读失败必须带警告，实际 warnings=${report.warnings}",
            report.warnings.any { it.contains("AI 数据读取失败") }
        )
        val preview = brokenArchive.inspectFile(report.file).getOrThrow()
        assertTrue(preview.warnings.any { it.contains("AI 数据读取失败") })
    }

    @Test
    fun `导出预算与导入上限同口径`() {
        val mb = 1024L * 1024
        // 单文件超限
        assertEquals(
            BackupExportBudget.Decision.SKIP_SINGLE_TOO_LARGE,
            BackupExportBudget.decide(51 * mb, 0, 0, 1024)
        )
        // 总量：payload + manifest 预留 + 已接受 + 本附件超过 500MB
        assertEquals(
            BackupExportBudget.Decision.SKIP_TOTAL_TOO_LARGE,
            BackupExportBudget.decide(
                attachmentBytes = 10 * mb,
                acceptedCount = 10,
                acceptedBytes = 495 * mb,
                payloadBytes = 1024
            )
        )
        // 条目数：manifest + payload 占 2 个，附件到上限就跳过
        assertEquals(
            BackupExportBudget.Decision.SKIP_TOO_MANY_ENTRIES,
            BackupExportBudget.decide(
                attachmentBytes = 1024,
                acceptedCount = BackupManifestSpec.MAX_ENTRIES - 2,
                acceptedBytes = 0,
                payloadBytes = 1024
            )
        )
        // 正常附件接受
        assertEquals(
            BackupExportBudget.Decision.ACCEPT,
            BackupExportBudget.decide(1024, 0, 0, 1024)
        )
    }

    @Test
    fun `导出中途失败清理staging不残留附件副本`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val dir = File(context.filesDir, PhotoDirs.PROGRESS_DIR).apply { mkdirs() }
        val image = File(dir, "staging-photo.txt").apply { writeText("photo-bytes") }
        db.progressPhotoDao().insert(
            ProgressPhoto(date = LocalDate.of(2026, 1, 4), path = image.absolutePath, note = "t")
        )
        archive.exportStagingHook = { throw IllegalStateException("disk full") }

        val result = archive.exportV2()

        assertTrue(result.isFailure)
        val stagingBase = File(context.filesDir, "backup_staging")
        val leftovers = stagingBase.listFiles()
            ?.filter { it.name.startsWith("export_") }
            .orEmpty()
        assertTrue("导出失败后 staging 不许残留: $leftovers", leftovers.isEmpty())
        Unit
    }

    @Test
    fun `单附件超限跳过并明示不生成坏包`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val dir = File(context.filesDir, PhotoDirs.PROGRESS_DIR).apply { mkdirs() }
        val big = File(dir, "big-photo.bin")
        java.io.RandomAccessFile(big, "rw").use {
            it.setLength(BackupManifestSpec.MAX_SINGLE_BYTES + 1)
        }
        db.progressPhotoDao().insert(
            ProgressPhoto(date = LocalDate.of(2026, 1, 5), path = big.absolutePath, note = "big")
        )

        val report = archive.exportV2().getOrThrow()

        assertTrue(
            "超限附件必须进导出警告，实际 warnings=${report.warnings}",
            report.warnings.any { it.contains("附件超过单文件上限") }
        )
        // 包本身仍可预览导入（不含超限附件），不是注定失败的坏包。
        val preview = archive.inspectFile(report.file).getOrThrow()
        assertEquals(0, preview.attachmentCount)
        big.delete()
        Unit
    }

    @Test
    fun `主库已提交AI库失败报部分完成且保留旧附件`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val dir = File(context.filesDir, PhotoDirs.PROGRESS_DIR).apply { mkdirs() }
        val image = File(dir, "partial-photo.txt").apply { writeText("photo-bytes") }
        db.progressPhotoDao().insert(
            ProgressPhoto(date = LocalDate.of(2026, 1, 6), path = image.absolutePath, note = "t")
        )
        val exported = archive.exportV2().getOrThrow().file

        // 主库恢复会成功，AI 库恢复注入失败：跨库没有共同事务，
        // 必须明示部分完成，旧附件不许在部分失败状态下被清理。
        manager.aiRestoreHook = { throw IllegalStateException("ai db broken") }
        val report = archive.importFile(exported, RestoreMode.REPLACE).getOrThrow()

        assertFalse(report.aiRestored)
        assertTrue("跨库部分失败必须明示", report.partialFailure)
        assertTrue(
            "警告要说清业务已恢复、AI 未恢复，实际 warnings=${report.warnings}",
            report.warnings.any { it.contains("部分完成") && it.contains("AI") }
        )
        assertTrue("部分失败保留旧附件供重试", image.exists())
        // 主库确实已恢复（不是整单失败）。
        assertEquals(1, db.progressPhotoDao().findAll().size)
        Unit
    }

    @Test
    fun `系统云备份全关换机直传带主库和图片不带AI库`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()

        fun rules(resId: Int): List<Triple<String, String, String>> {
            val parser = context.resources.getXml(resId)
            val out = mutableListOf<Triple<String, String, String>>()
            var section = ""
            var event = parser.eventType
            while (event != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                if (event == org.xmlpull.v1.XmlPullParser.START_TAG) {
                    when (parser.name) {
                        "cloud-backup", "device-transfer", "full-backup-content" ->
                            section = parser.name
                        "include", "exclude" -> out += Triple(
                            section,
                            parser.name + ":" + parser.getAttributeValue(null, "domain") +
                                ":" + parser.getAttributeValue(null, "path"),
                            parser.getAttributeValue(null, "requireFlags") ?: ""
                        )
                    }
                }
                event = parser.next()
            }
            return out
        }

        val extraction = rules(com.qingji.app.R.xml.data_extraction_rules)
        // 云备份：所有域全排除，健康主库不上云。
        listOf("root", "file", "database", "sharedpref", "external").forEach { domain ->
            assertTrue(
                "cloud-backup 必须排除 $domain: $extraction",
                extraction.any { it.first == "cloud-backup" && it.second == "exclude:$domain:." }
            )
        }
        assertFalse(
            "cloud-backup 不许有任何 include",
            extraction.any { it.first == "cloud-backup" && it.second.startsWith("include:") }
        )
        // 换机直传：主库 + 图片目录一起走，AI 库排除，聊天图片不走。
        assertTrue(extraction.any {
            it.first == "device-transfer" && it.second == "include:database:."
        })
        listOf("images/", "progress/", "food_group_covers/").forEach { dir ->
            assertTrue(
                "device-transfer 必须带图片目录 $dir",
                extraction.any { it.first == "device-transfer" && it.second == "include:file:$dir" }
            )
        }
        assertTrue(extraction.any {
            it.first == "device-transfer" && it.second == "exclude:database:qingji_ai.db"
        })
        assertFalse(extraction.any { it.second.contains("chat_images") })

        // Android 11 及以下：include 全部只限换机直传，云备份什么都不带。
        val legacy = rules(com.qingji.app.R.xml.backup_rules)
        assertTrue(legacy.isNotEmpty())
        legacy.filter { it.second.startsWith("include:") }.forEach {
            assertEquals(
                "旧版规则 include 必须只限直传: $it",
                "deviceToDeviceTransfer", it.third
            )
        }
        assertTrue(legacy.any { it.second == "exclude:database:qingji_ai.db" })
    }

    @Test
    fun `未来版本备份预览与导入都拒绝且不写库`() = runBlocking {
        // 本机先有一条数据：未来备份覆盖导入被拒后它必须原样还在。
        db.weightLogDao().save(WeightLog(date = LocalDate.of(2026, 3, 1), weightKg = 90.0))
        val payload = "{\"app\":\"qingji\",\"version\":12}"
        val manifest = BackupManifest(
            appVersionCode = com.qingji.app.BuildConfig.VERSION_CODE + 1,
            dbSchemas = mapOf("main" to AppDatabase.SCHEMA_VERSION + 1),
            payloadChecksum = BackupManifest.sha256(payload.toByteArray(Charsets.UTF_8)),
            payloadFormatVersion = 12
        )
        val file = File(
            ApplicationProvider.getApplicationContext<android.content.Context>().cacheDir,
            "future-${UUID.randomUUID()}.qjbackup"
        )
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry(BackupManifestSpec.MANIFEST_FILE))
            zip.write(manifest.toJson().toString().toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry(BackupManifestSpec.PAYLOAD_FILE))
            zip.write(payload.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        val preview = archive.inspectFile(file)
        assertTrue("未来版本预览阶段就必须拒绝", preview.isFailure)
        assertTrue(
            preview.exceptionOrNull()?.message?.contains("升级") == true
        )
        assertTrue(
            "绕过预览直导同样拒绝",
            archive.importFile(file, RestoreMode.REPLACE).isFailure
        )
        val weights = db.weightLogDao().findAll()
        assertEquals(1, weights.size)
        assertEquals(90.0, weights.single().weightKg, 0.0)
        file.delete()
        Unit
    }

    @Test
    fun `合并导入不误报AI恢复失败`() = runBlocking {
        val exported = archive.exportV2().getOrThrow().file
        val report = archive.importFile(exported, RestoreMode.MERGE).getOrThrow()
        assertFalse(report.partialFailure)
        assertFalse(
            "合并模式不恢复 AI 是既定语义，摘要不许说 AI 没能恢复: ${report.summary}",
            report.summary.contains("AI 对话与记忆这次没能恢复")
        )
        Unit
    }
}
