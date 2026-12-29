package com.qingji.app.data.backup

import com.qingji.app.util.logFailure

import android.net.Uri
import androidx.room.withTransaction
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.local.FoodCatalogDatabase
import com.qingji.app.data.local.ai.AiDatabase
import com.qingji.app.data.local.PhotoDirs
import com.qingji.app.data.prefs.SettingsStore
import com.qingji.app.domain.AppClock
import com.qingji.app.domain.BackupAttachment
import com.qingji.app.domain.BackupExportBudget
import com.qingji.app.domain.BackupFormat
import com.qingji.app.domain.BackupManifest
import com.qingji.app.domain.BackupManifestSpec
import com.qingji.app.domain.BackupVersionGate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import com.qingji.app.ui.i18n.sNow

/**
 * 恢复后孤儿图片挑选（纯逻辑可测）。
 *
 * 跨设备恢复时旧设备图片路径在本机不存在，旧清理只遍历 manifest
 * 的 sourcePath，扫不到本机被覆盖恢复解除引用的旧图，越积越多。
 * 现在扫本机图片目录：不在引用集、且（是本次装入但没被引用的附件，
 * 或早于本次恢复开始就存在）的文件才算孤儿；恢复期间并发新写的
 * 文件（识别贴纸等）不在本次装入集里、又晚于开始时刻，不误删。
 */
internal object OrphanImageCleanup {

    data class Candidate(val path: String, val lastModifiedMs: Long)

    fun selectOrphans(
        candidates: List<Candidate>,
        referencedPaths: Set<String>,
        installedPaths: Set<String>,
        restoreStartedAtMs: Long
    ): List<String> = candidates.filter { candidate ->
        candidate.path !in referencedPaths &&
            (candidate.path in installedPaths ||
                candidate.lastModifiedMs < restoreStartedAtMs)
    }.map { it.path }
}

/** 恢复方式：Replace = 清空后覆盖；Merge = 只补不存在的记录。 */
enum class RestoreMode { REPLACE, MERGE }

/** 导入前的只读摘要；界面先展示，用户确认后才允许写库。 */
data class BackupPreview(
    val isV2: Boolean,
    val version: Int,
    val exportedAt: String,
    val appVersionName: String,
    val domains: List<String>,
    val attachmentCount: Int,
    val checksumOk: Boolean,
    val warnings: List<String>,
    val summary: String,
    /** 阶段 4：待恢复识别任务数，确认导入前明示（恢复不自动执行）。 */
    val recognitionTaskCount: Int = 0
)

/** 导入结果：逐项报告，失败项不伪装成成功。 */
data class RestoreReport(
    val summary: String,
    val mode: RestoreMode,
    val attachmentsInstalled: Int,
    val warnings: List<String>,
    val aiRestored: Boolean,
    /**
     * 跨库部分失败：主库已提交、AI 库没恢复。两个库没有共同事务，
     * 这种状态必须明示为「部分完成」，不能只靠 warnings 里一行带过。
     */
    val partialFailure: Boolean = false
)

/** P1-8：导出结果。warnings 非空 = 备份不完整，UI 必须明示，不能只弹文件名。 */
data class ExportReport(
    val file: File,
    val warnings: List<String> = emptyList()
)

private data class AttachmentSource(val domain: String, val path: String)
private data class Unpacked(val manifest: BackupManifest?, val payload: String?)

/**
 * QJ-NEXT-A · 备份 V2（ZIP 容器）与两段式导入。
 *
 * 关键取舍：附件先用唯一新文件名落盘、确认全部成功后再开 Room 事务改路径字段。
 * 这样「DB 已提交但附件没到位」这个无法用 Room 补偿的状态从根上不存在；
 * 事务失败时新附件还没被任何记录引用，直接删掉即可完整回滚。
 */
internal class BackupArchive(private val manager: BackupManager) {

    /**
     * FIX-02：导出 staging 建好后的测试钩子，生产为空操作。仅测试注入
     * 异常，验证导出中途失败时 staging/临时包被 finally 清理干净。
     */
    internal var exportStagingHook: () -> Unit = {}

    private val context = manager.appContext
    private val db: AppDatabase = manager.database
    private val aiDb = manager.aiDatabase

    private fun stagingBase(): File = File(context.filesDir, "backup_staging").apply { mkdirs() }

    // 导出暂存走内部缓存，不再往 Android/data 写源文件残留；
    // 用户拿到的那份由界面层存到 Download/QingJi 或另存自选位置。
    private fun backupDir(): File =
        File(context.cacheDir, "backup_export").apply { mkdirs() }

    private fun localVersions() = BackupVersionGate.LocalVersions(
        appVersionCode = com.qingji.app.BuildConfig.VERSION_CODE,
        dbSchemas = mapOf(
            "main" to AppDatabase.SCHEMA_VERSION,
            "ai" to AiDatabase.SCHEMA_VERSION,
            "catalog" to FoodCatalogDatabase.SCHEMA_VERSION
        )
    )

    /**
     * 未来版本门禁：任一版本高于本机整份拒绝，不覆盖本机数据。
     * 预览阶段先拦（用户确认前就明示），导入阶段再复核，防绕过预览直导。
     */
    private fun enforceVersionGate(manifest: BackupManifest?, payloadVersion: Int) {
        val rejections = BackupVersionGate.evaluate(manifest, payloadVersion, localVersions())
        if (rejections.isNotEmpty()) {
            throw IllegalStateException(
                sNow("这份备份来自更新版本的轻记，请先升级 App 再导入，本机数据未改动") +
                    "（" + rejections.joinToString(", ") { it.detail } + "）"
            )
        }
    }

    /** 只读 payload 的 version/段证据做门禁，不先全量解析未来格式。 */
    private fun payloadVersionOf(text: String): Int =
        runCatching { BackupVersionInference.infer(JSONObject(text)) }.getOrDefault(1)

    // ============================================================
    // 导出
    // ============================================================

    /** 导出 V2：payload.json + manifest.json + 真实附件二进制。 */
    suspend fun exportV2(): Result<ExportReport> = withContext(Dispatchers.IO) {
        runCatching {
            val exported = manager.exportJsonWithWarnings()
            val payload = exported.text.toByteArray(Charsets.UTF_8)
            // 导入侧单条目上限同样卡 payload：超了就明确失败，
            // 不生成一个自己都导不回来的包。
            require(payload.size.toLong() <= BackupManifestSpec.MAX_SINGLE_BYTES) {
                sNow("备份数据过大，超过单文件上限，无法导出可恢复的备份包")
            }
            val staging = File(stagingBase(), "export_${UUID.randomUUID()}")
            var tmpOut: File? = null
            try {
                staging.mkdirs()
                exportStagingHook()
                val warnings = exported.warnings.toMutableList()
                val sources = mutableListOf<AttachmentSource>()
                fun add(path: String?, domain: String) {
                    if (!path.isNullOrBlank()) sources += AttachmentSource(domain, path)
                }

                db.progressPhotoDao().findAll().forEach { add(it.path, "progress") }
                db.foodLogDao().findAll().forEach {
                    add(it.imagePath, "food_log")
                    // v1.5.7：饮食贴纸随包走（mulin 定贴纸进备份）
                    add(it.stickerPath, "food_sticker")
                }
                db.diaryDao().findAll().forEach { d ->
                    d.imagePaths.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                        .forEach { add(it, "diary") }
                }
                db.userFoodGroupDao().backupGroups().forEach { add(it.coverUri, "food_group") }
                // v11：未终结识别任务的留档图 + 上传图随包走（与 payload 筛选同口径）
                val recognitionExport = RecognitionBackup.forExport(
                    db.recognitionDao().allTasks(), db.recognitionDao().allCandidates()
                )
                recognitionExport.tasks.forEach { task ->
                    com.qingji.app.data.recognition.RecognitionImagePaths
                        .decode(task.imagePathsJson)
                        .forEach { ref ->
                            add(ref.archivePath, "recognition_task")
                            add(ref.uploadPath, "recognition_task")
                        }
                }
                // A3 隐私优先：AI 聊天附件默认不打包（manifest warnings 注明），
                // 恢复时聊天消息图片引用清空降级，饮食/日记/进度/封面图随包走。

                val entries = mutableListOf<BackupAttachment>()
                var acceptedBytes = 0L
                sources.distinctBy { it.path }.forEachIndexed { index, source ->
                    val file = runCatching { File(source.path) }.getOrNull()
                    if (file == null || !file.exists() || !file.isFile) {
                        warnings += sNow("附件文件已丢失，未写入包内：") + (source.path)
                        return@forEachIndexed
                    }
                    // P1-9：导出侧同样过白名单，被污染的图片路径不能把沙箱文件带进备份包
                    if (!PhotoDirs.isAllowedImagePath(context, source.path)) {
                        warnings += sNow("附件路径不在本 App 图片目录内，未写入包内：") + (source.path)
                        return@forEachIndexed
                    }
                    // FIX-02：先用 length 过导出预算（单文件/总量/条目数，
                    // 与导入上限同口径），超限跳过并明示，不先把大文件读进内存。
                    when (BackupExportBudget.decide(
                        attachmentBytes = file.length(),
                        acceptedCount = entries.size,
                        acceptedBytes = acceptedBytes,
                        payloadBytes = payload.size.toLong()
                    )) {
                        BackupExportBudget.Decision.SKIP_SINGLE_TOO_LARGE -> {
                            warnings += sNow("附件超过单文件上限，未写入包内：") + (source.path)
                            return@forEachIndexed
                        }
                        BackupExportBudget.Decision.SKIP_TOTAL_TOO_LARGE -> {
                            warnings += sNow("附件会使备份包超过总容量上限，未写入包内：") +
                                (source.path)
                            return@forEachIndexed
                        }
                        BackupExportBudget.Decision.SKIP_TOO_MANY_ENTRIES -> {
                            warnings += sNow("附件数量超过备份包条目上限，未写入包内：") +
                                (source.path)
                            return@forEachIndexed
                        }
                        BackupExportBudget.Decision.ACCEPT -> Unit
                    }
                    val bytes = file.readBytes()
                    val safeName = file.name.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "attachment" }
                    val relative = "${BackupManifestSpec.ATTACHMENTS_ROOT}/${source.domain}/${index}-$safeName"
                    val target = File(staging, relative)
                    target.parentFile?.mkdirs()
                    target.writeBytes(bytes)
                    acceptedBytes += bytes.size
                    entries += BackupAttachment(
                        relativePath = relative,
                        sizeBytes = bytes.size.toLong(),
                        sha256 = BackupManifest.sha256(bytes),
                        sourcePath = source.path,
                        domain = source.domain
                    )
                }

                val manifest = BackupManifest(
                    appVersionName = com.qingji.app.BuildConfig.VERSION_NAME,
                    appVersionCode = com.qingji.app.BuildConfig.VERSION_CODE,
                    dbSchemas = mapOf(
                        "main" to AppDatabase.SCHEMA_VERSION,
                        "ai" to AiDatabase.SCHEMA_VERSION,
                        "catalog" to FoodCatalogDatabase.SCHEMA_VERSION
                    ),
                    createdAt = Instant.now().toString(),
                    exportedDomains = listOf(
                        "profile", "weights", "foods", "foodFavorites", "foodLogs", "water",
                        "diaries", "usage", "bodyMeasures", "photos", "exercises", "fastings",
                        "exercisePresets", "training", "selfDiscipline", "userBrands",
                        "userFoodGroups", "aiConfigs", "aiData", "sleep", "externalHealthRecords", "recognition", "cycle"
                    ),
                    payloadChecksum = BackupManifest.sha256(payload),
                    payloadFormatVersion = BackupFormat.VERSION,
                    attachments = entries,
                    warnings = warnings + sNow("AI 聊天附件图片未打包（隐私优先），恢复后聊天图片不显示")
                )
                val manifestBytes = manifest.toJson().toString().toByteArray(Charsets.UTF_8)
                // 预算已预留 manifest 空间，这里再兜底核对一次真实总量。
                require(
                    payload.size.toLong() + manifestBytes.size + acceptedBytes <=
                        BackupManifestSpec.MAX_TOTAL_BYTES
                ) { sNow("备份包超过总容量上限，无法导出可恢复的备份包") }

                val out = File(
                    backupDir(),
                    BackupFormat.backupFileName(
                        "backup-v2", "qjbackup", BackupFormat.stamp(AppClock.now())
                    )
                )
                val tmp = File(backupDir(), out.name + ".tmp")
                tmpOut = tmp
                ZipOutputStream(FileOutputStream(tmp)).use { zip ->
                    zip.putNextEntry(ZipEntry(BackupManifestSpec.MANIFEST_FILE))
                    zip.write(manifestBytes)
                    zip.closeEntry()
                    zip.putNextEntry(ZipEntry(BackupManifestSpec.PAYLOAD_FILE))
                    zip.write(payload)
                    zip.closeEntry()
                    entries.forEach { a ->
                        val file = File(staging, a.relativePath)
                        zip.putNextEntry(ZipEntry(a.relativePath))
                        file.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
                }
                if (!tmp.renameTo(out)) { tmp.copyTo(out, overwrite = true); tmp.delete() }
                // warnings 只含「不完整」项（AI 读失败/附件丢失或超限）；
                // 「AI 聊天附件未打包」是既定隐私策略、导出页已明示，只写 manifest 不弹警告。
                ExportReport(out, warnings)
            } finally {
                // FIX-02：成功失败都清 staging 与临时包，旧实现只在成功
                // 路径删，导出中途失败会把整份附件副本残留在私有目录。
                staging.deleteRecursively()
                tmpOut?.delete()
            }
        }
    }

    // ============================================================
    // 预览（只读）
    // ============================================================

    suspend fun inspect(uri: Uri): Result<BackupPreview> = withContext(Dispatchers.IO) {
        val temp = copyUriToTemp(uri)
        try {
            inspectFile(temp)
        } finally {
            temp.delete()
        }
    }

    internal suspend fun inspectFile(file: File): Result<BackupPreview> = runCatching {
        if (isZip(file)) {
            val staging = File(stagingBase(), "inspect_${UUID.randomUUID()}")
            try {
                val unpacked = unpack(file, staging)
                val manifest = unpacked.manifest
                    ?: throw IllegalStateException(sNow("备份包缺少 manifest.json"))
                val payload = unpacked.payload
                    ?: throw IllegalStateException(sNow("备份包缺少 payload.json"))
                val checksumOk = BackupManifest.sha256(payload.toByteArray(Charsets.UTF_8)) ==
                    manifest.payloadChecksum
                enforceVersionGate(manifest, payloadVersionOf(payload))
                val parsed = parseBackup(payload).getOrElse { throw it }
                val warnings = manifest.warnings.toMutableList()
                if (!checksumOk) warnings += sNow("数据校验失败：payload.json 与清单哈希不一致")
                // P1-9：确认导入前就提醒 AI 服务地址变更（预览警告会展示给用户）
                warnings += aiBaseUrlChangeWarnings(
                    runCatching { db.aiConfigDao().getAll() }.getOrDefault(emptyList()), parsed
                )
                if (parsed.recognition.tasks.isNotEmpty()) {
                    warnings += sNow("含识别任务 ") + parsed.recognition.tasks.size +
                        sNow(" 个：恢复后待确认可直接确认，排队/识别中的不会自动调用 AI，需手动重试")
                }
                if (parsed.cycle.periods.isNotEmpty() || parsed.cycle.dayLogs.isNotEmpty()) {
                    warnings += sNow("含生理周期数据 ") + parsed.cycle.periods.size +
                        sNow(" 段（敏感健康数据，只存本机）")
                }
                BackupPreview(
                    isV2 = true,
                    version = manifest.formatVersion,
                    exportedAt = manifest.createdAt,
                    appVersionName = manifest.appVersionName,
                    domains = manifest.exportedDomains,
                    attachmentCount = manifest.attachments.size,
                    checksumOk = checksumOk,
                    warnings = warnings,
                    summary = sNow("V2 备份 · ") + (manifest.createdAt) + sNow(" · 附件 ") + (manifest.attachments.size) + sNow(" 个 · ") +
                        (if (parsed.recognition.tasks.isNotEmpty()) {
                            sNow("识别任务 ") + parsed.recognition.tasks.size + sNow(" 个 · ")
                        } else "") +
                        (if (checksumOk) sNow("校验通过") else sNow("校验失败")),
                    recognitionTaskCount = parsed.recognition.tasks.size
                )
            } finally {
                staging.deleteRecursively()
            }
        } else {
            val text = file.readText(Charsets.UTF_8)
            enforceVersionGate(null, payloadVersionOf(text))
            val parsed = parseBackup(text).getOrElse { throw it }
            BackupPreview(
                isV2 = false,
                version = parsed.version,
                exportedAt = parsed.exportedAt,
                appVersionName = "",
                domains = listOf(sNow("旧版 JSON（v") + (parsed.version) + "）"),
                attachmentCount = 0,
                checksumOk = true,
                warnings = listOf(sNow("旧版 JSON 备份，不含附件；按原有覆盖恢复方式导入")) +
                    aiBaseUrlChangeWarnings(
                        runCatching { db.aiConfigDao().getAll() }.getOrDefault(emptyList()), parsed
                    ),
                summary = sNow("旧版 JSON 备份 · v") + (parsed.version) +
                    (if (parsed.recognition.tasks.isNotEmpty()) {
                        sNow(" · 识别任务 ") + parsed.recognition.tasks.size + sNow(" 个")
                    } else ""),
                recognitionTaskCount = parsed.recognition.tasks.size
            )
        }
    }

    // ============================================================
    // 导入（两段式）
    // ============================================================

    suspend fun import(uri: Uri, mode: RestoreMode): Result<RestoreReport> = withContext(Dispatchers.IO) {
        val temp = copyUriToTemp(uri)
        try {
            importFile(temp, mode)
        } finally {
            temp.delete()
        }
    }

    internal suspend fun importFile(file: File, mode: RestoreMode): Result<RestoreReport> = runCatching {
        val restoreStartedAtMs = System.currentTimeMillis()
        val staging = File(stagingBase(), "import_${UUID.randomUUID()}")
        staging.mkdirs()
        val installed = mutableListOf<File>()
        val warnings = mutableListOf<String>()

        try {
            // A3：空间不足在碰数据库前就报错，不半恢复（解包+落盘约需包体积 3 倍）。
            val usable = stagingBase().usableSpace
            if (usable in 1 until file.length() * 3 + 10L * 1024 * 1024) {
                throw IllegalStateException(sNow("存储空间不足，无法恢复备份，请先清理空间"))
            }
            val (manifest, payload, parsed) = if (isZip(file)) {
                val unpacked = unpack(file, staging)
                val m = unpacked.manifest ?: throw IllegalStateException(sNow("备份包缺少 manifest.json"))
                val p = unpacked.payload ?: throw IllegalStateException(sNow("备份包缺少 payload.json"))
                if (BackupManifest.sha256(p.toByteArray(Charsets.UTF_8)) != m.payloadChecksum) {
                    throw IllegalStateException(sNow("备份数据校验失败：文件可能被改动过"))
                }
                enforceVersionGate(m, payloadVersionOf(p))
                Triple(m, p, parseBackup(p).getOrElse { throw it })
            } else {
                val text = file.readText(Charsets.UTF_8)
                enforceVersionGate(null, payloadVersionOf(text))
                Triple(null, text, parseBackup(text).getOrElse { throw it })
            }

            // 未来版本门禁复核：附件落盘与写库之前整份拒绝，本机数据不动。
            enforceVersionGate(manifest, parsed.version)

            // P1-9：覆盖导入会换 AI 服务地址，恢复报告里必须再提醒一次
            if (mode == RestoreMode.REPLACE) {
                warnings += aiBaseUrlChangeWarnings(
                    runCatching { db.aiConfigDao().getAll() }.getOrDefault(emptyList()), parsed
                )
            }

            // 阶段 2：附件先以唯一新文件名落盘，不覆盖旧文件。
            val remap = mutableMapOf<String, String>()
            manifest?.attachments?.forEach { a ->
                val staged = File(staging, a.relativePath)
                val bytes = runCatching { staged.readBytes() }.getOrElse {
                    warnings += sNow("附件读取失败，该图降级为无图：") + (a.sourcePath)
                    return@forEach
                }
                if (bytes.size.toLong() != a.sizeBytes || BackupManifest.sha256(bytes) != a.sha256) {
                    warnings += sNow("附件校验失败，该图降级为无图：") + (a.sourcePath)
                    return@forEach
                }
                val dir = File(context.filesDir, targetDir(a.domain)).apply { mkdirs() }
                val safe = File(a.sourcePath).name.replace(Regex("[^A-Za-z0-9._-]"), "_")
                    .ifBlank { "attachment" }
                val target = File(dir, "qj_${UUID.randomUUID()}_$safe")
                runCatching { target.writeBytes(bytes) }.logFailure("备份归档").onFailure {
                    warnings += sNow("附件写入失败，该图降级为无图：") + (a.sourcePath)
                }.onSuccess {
                    installed += target
                    remap[a.sourcePath] = target.absolutePath
                }
            }
            warnings += manifest?.warnings.orEmpty()

            // A3：zip 包以 remap 为准，未打包/损坏/缺失的引用清空；
            // 旧 JSON 同机恢复时文件还在的保留，文件已不在的同样清空降级。
            val parsed2 = if (manifest != null) {
                parsed.withRestoredImages(remap)
            } else {
                // P1-9：旧 JSON 只保留白名单图片目录内且文件还在的引用，
                // 沙箱任意文件路径（数据库/备份包等）一律清空降级
                parsed.withOnlyExistingAllowedImages(PhotoDirs.allowedImageRoots(context))
            }

            // 阶段 3：Room 事务内落库。失败时新附件无人引用，直接删除。
            val sideEffects = try {
                db.withTransaction {
                    if (mode == RestoreMode.REPLACE) manager.restoreInto(db, parsed2)
                    else mergeInto(db, parsed2)
                }
            } catch (e: Exception) {
                installed.forEach { it.delete() }
                throw e
            }

            // 阶段 4：事务外副作用逐项报告，不再静默吞错。
            warnings += manager.applySideEffects(sideEffects)
            // 跨库部分失败：主库事务已提交、AI 库是独立事务，没有共同
            // 回滚。AI 恢复失败必须明示「部分完成」并保留旧附件供重试，
            // 不能把整单说成成功，也不能假装主库没恢复。
            var partialFailure = false
            val aiRestored = if (mode == RestoreMode.REPLACE) {
                val result = runCatching { manager.restoreAiData(parsed2, aiDb) }
                    .logFailure("备份归档")
                result.onSuccess { aiWarnings -> warnings += aiWarnings }
                result.onFailure { e ->
                    partialFailure = true
                    warnings += sNow("部分完成：业务数据已恢复，AI 对话与记忆未恢复（") +
                        (e.message ?: sNow("未知原因")) +
                        sNow("）。重试前请先导出当前数据保底，再重新导入同一备份包。")
                }
                result.isSuccess
            } else {
                false
            }
            if (mode == RestoreMode.MERGE) {
                warnings += sNow("合并模式不覆盖档案、训练、自律、品牌/食物组与 AI 数据，识别任务只补本机没有的")
            }
            if (manifest != null && !partialFailure) {
                val removed = deleteUnreferencedOldAttachments(
                    manifest,
                    installedPaths = installed.map { it.absolutePath }.toSet(),
                    restoreStartedAtMs = restoreStartedAtMs
                )
                warnings += sNow("已清理 ") + (removed) + sNow(" 个不再被任何记录引用的旧附件文件")
            } else if (manifest != null && partialFailure) {
                warnings += sNow("部分失败状态下保留旧附件文件，未做清理")
            }

            RestoreReport(
                // 合并模式不恢复 AI 是既定语义，摘要不许误报 AI 恢复失败。
                summary = manager.restoreSummary(
                    parsed2, aiRestored || mode == RestoreMode.MERGE
                ),
                mode = mode,
                attachmentsInstalled = installed.size,
                warnings = warnings,
                aiRestored = aiRestored,
                partialFailure = partialFailure
            )
        } finally {
            staging.deleteRecursively()
        }
    }

    /**
     * 合并导入：只补「本机还没有」的核心记录，按稳定业务键去重。
     * 训练 / 自律 / 档案 / AI 等没有稳定业务键的域刻意跳过，避免误合。
     */
    internal suspend fun mergeInto(target: AppDatabase, p: ParsedBackup): RestoreSideEffects {
        val weightKeys = target.weightLogDao().findAll().map { it.date.toString() }.toSet()
        p.weights.filterNot { it.date.toString() in weightKeys }
            .forEach { target.weightLogDao().save(it) }

        val foodKeys = target.foodLogDao().findAll().map { foodKey(it.date.toString(), it.mealType, it.foodName, it.grams) }.toSet()
        val newFoodLogs = p.foodLogs.filterNot {
            foodKey(it.date.toString(), it.mealType, it.foodName, it.grams) in foodKeys
        }
        if (newFoodLogs.isNotEmpty()) target.foodLogDao().insertAll(newFoodLogs)

        val waterKeys = target.waterLogDao().findAll()
            .map { "${it.date}|${it.ml}|${it.createdAt}|${it.note}" }.toSet()
        p.waters.filterNot { "${it.date}|${it.ml}|${it.createdAt}|${it.note}" in waterKeys }
            .forEach { target.waterLogDao().insert(it) }

        val diaryKeys = target.diaryDao().findAll().map { it.date.toString() }.toSet()
        p.diaries.filterNot { it.date.toString() in diaryKeys }
            .forEach { target.diaryDao().save(it) }

        val measureKeys = target.bodyMeasureDao().findAll().map { it.date.toString() }.toSet()
        p.bodyMeasures.filterNot { it.date.toString() in measureKeys }
            .forEach { target.bodyMeasureDao().save(it) }

        val photoKeys = target.progressPhotoDao().findAll()
            .map { "${it.date}|${it.note}|${it.createdAt}" }.toSet()
        p.photos.filterNot { "${it.date}|${it.note}|${it.createdAt}" in photoKeys }
            .forEach { target.progressPhotoDao().insert(it) }

        val exerciseKeys = target.exerciseLogDao().findAll()
            .map { "${it.date}|${it.type}|${it.minutes}|${it.kcal}|${it.steps}" }.toSet()
        p.exercises.filterNot {
            "${it.date}|${it.type}|${it.minutes}|${it.kcal}|${it.steps}" in exerciseKeys
        }.forEach { target.exerciseLogDao().insert(it) }

        val fastingKeys = target.fastingLogDao().findAll().map { it.date.toString() }.toSet()
        p.fastings.filterNot { it.date.toString() in fastingKeys }
            .forEach { target.fastingLogDao().save(it) }

        val foodNames = target.userFoodDao().findAll().map { it.name }.toSet()
        val newFoods = p.foods.filterNot { it.name in foodNames }
        if (newFoods.isNotEmpty()) target.userFoodDao().insertAll(newFoods)

        val favoriteNames = target.foodFavoriteDao().allNames().toSet()
        p.favorites.filterNot { it in favoriteNames }
            .forEach { target.foodFavoriteDao().add(com.qingji.app.data.local.entity.FoodFavorite(it)) }

        val usageKeys = target.usageStatDao().findAll().map { "${it.date}|${it.type}" }.toSet()
        p.usage.filterNot { "${it.date}|${it.type}" in usageKeys }
            .forEach { target.usageStatDao().insertIfAbsent(it) }

        // v11 合并：识别任务按 UUID 补不存在的，已存在不覆盖本机状态；
        // 恢复归一化同覆盖口径，排队任务不自动执行。
        if (p.version >= RecognitionBackup.VERSION && p.hasRecognition) {
            val restored = RecognitionBackup.normalizedForRestore(
                p.recognition, System.currentTimeMillis()
            )
            val insertedTaskIds = mutableSetOf<String>()
            restored.tasks.forEach { task ->
                if (target.recognitionDao().insertTaskIgnore(task) != -1L) {
                    insertedTaskIds += task.id
                }
            }
            val newCandidates = restored.candidates.filter { it.taskId in insertedTaskIds }
            if (newCandidates.isNotEmpty()) {
                target.recognitionDao().insertCandidatesIgnore(newCandidates)
            }
        }

        // v12 合并：周期按开始日/日期补不存在的，已存在不覆盖本机记录。
        if (p.version >= CycleBackup.VERSION && p.hasCycle) {
            p.cycle.periods.forEach { target.cycleDao().insertPeriodIgnore(it.copy(id = 0)) }
            p.cycle.dayLogs.forEach { target.cycleDao().insertDayLogIgnore(it) }
        }

        target.dailyHealthSummaryDao().clearAll()
        return RestoreSideEffects(null)
    }

    /**
     * QJ-NEXT-A 遗留修复：V2 恢复成功后清理旧附件。
     * 只删「不在任何 DB 引用里、也不是头像、且位于本 App 三个图片目录内」的文件；
     * 任何拿不准的情况都保留，宁可多留一张图也不误删用户数据。
     */
    private suspend fun deleteUnreferencedOldAttachments(
        manifest: BackupManifest,
        installedPaths: Set<String>,
        restoreStartedAtMs: Long
    ): Int {
        val referenced = mutableSetOf<String>()
        db.progressPhotoDao().findAll().forEach { referenced += it.path }
        db.foodLogDao().findAll().forEach {
            it.imagePath?.let { p -> referenced += p }
            it.stickerPath?.let { p -> referenced += p }
        }
        db.diaryDao().findAll().forEach { d ->
            d.imagePaths.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                .forEach { referenced += it }
        }
        db.userFoodGroupDao().backupGroups().forEach { referenced += it.coverUri }
        db.recognitionDao().allTasks().forEach { task ->
            com.qingji.app.data.recognition.RecognitionImagePaths
                .decode(task.imagePathsJson)
                .forEach { ref ->
                    if (ref.archivePath.isNotBlank()) referenced += ref.archivePath
                    if (ref.uploadPath.isNotBlank()) referenced += ref.uploadPath
                }
        }
        aiDb.aiChatDao().conversations().forEach { c ->
            aiDb.aiChatDao().messages(c.id).forEach { m ->
                if (m.imagePath.isNotEmpty()) referenced += m.imagePath
            }
        }
        runCatching { SettingsStore.observe(context).first().avatarPath }
            .getOrDefault("")
            .takeIf { it.isNotEmpty() }?.let { referenced += it }
        // 自定义人格图在 persona_images，引用不在 DB 里：读不到就
        // 整目录跳过清理，宁可留孤儿也不误删人格图。
        val personaRefs = runCatching {
            com.qingji.app.data.prefs.PersonaPrefs.observe(context).first()
                .customs.mapNotNull { it.imagePath.takeIf { p -> p.isNotBlank() } }
        }.getOrNull()
        personaRefs?.let { referenced += it }

        val roots = PhotoDirs.allowedImageRoots(context)
        val referencedCanonical = referenced
            .mapNotNull { runCatching { File(it).canonicalPath }.getOrNull() }
            .toSet()
        val installedCanonical = installedPaths
            .mapNotNull { runCatching { File(it).canonicalPath }.getOrNull() }
            .toSet()

        // 候选 = manifest 旧路径（同机恢复）+ 本机图片目录全扫
        // （跨设备恢复时本机旧图不在 manifest 里）。cache 目录是
        // 临时文件不扫；persona 目录仅在引用读成功时才扫。
        val candidatePaths = linkedSetOf<String>()
        manifest.attachments.forEach { a ->
            if (a.sourcePath.isNotBlank()) candidatePaths += a.sourcePath
        }
        roots.forEach { root ->
            if (root.absolutePath.startsWith(context.cacheDir.absolutePath)) return@forEach
            if (root.name == PhotoDirs.PERSONA_DIR && personaRefs == null) return@forEach
            runCatching {
                root.walkTopDown().filter { it.isFile }.forEach { candidatePaths += it.absolutePath }
            }
        }
        val candidates = candidatePaths
            .filter { PhotoDirs.isAllowedImagePath(it, roots) }
            .mapNotNull { path ->
                val file = File(path)
                if (!file.exists()) null else OrphanImageCleanup.Candidate(
                    path = runCatching { file.canonicalPath }.getOrDefault(path),
                    lastModifiedMs = file.lastModified()
                )
            }
        var removed = 0
        OrphanImageCleanup.selectOrphans(
            candidates = candidates,
            referencedPaths = referencedCanonical,
            installedPaths = installedCanonical,
            restoreStartedAtMs = restoreStartedAtMs
        ).forEach { path ->
            if (runCatching { File(path).delete() }.getOrDefault(false)) removed++
        }
        return removed
    }

    private fun foodKey(date: String, meal: String, name: String, grams: Double): String =
        "$date|$meal|$name|$grams"

    // ============================================================
    // ZIP 解包与安全校验
    // ============================================================

    private fun isZip(file: File): Boolean = file.inputStream().use { input ->
        val head = ByteArray(2)
        val read = input.read(head)
        read == 2 && head[0] == 0x50.toByte() && head[1] == 0x4b.toByte()
    }

    private fun copyUriToTemp(uri: Uri): File {
        val file = File(context.cacheDir, "backup_input_${UUID.randomUUID()}.tmp")
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException(sNow("打不开这个文件"))
        FileOutputStream(file).use { out ->
            val buffer = ByteArray(8192)
            var total = 0L
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                total += n
                if (total > BackupManifestSpec.MAX_TOTAL_BYTES) {
                    throw IllegalStateException(sNow("文件超过 ") + (BackupManifestSpec.MAX_TOTAL_BYTES / 1024 / 1024) + sNow("MB 上限"))
                }
                out.write(buffer, 0, n)
            }
        }.also { input.close() }
        return file
    }

    /** 解包到 staging，带 Zip Slip / 条目数 / 单文件大小 / 总大小 / 重复路径五重防护。 */
    private fun unpack(file: File, staging: File): Unpacked {
        var manifest: BackupManifest? = null
        var payload: String? = null
        val seen = mutableSetOf<String>()
        var total = 0L
        ZipInputStream(file.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val rawName = entry.name
                require(!rawName.startsWith("/") && !rawName.contains("\\")) { sNow("备份包含非法路径：") + (rawName) }
                val segments = rawName.split("/")
                require(segments.none { it == ".." }) { sNow("备份包含路径穿越：") + (rawName) }
                require(seen.add(rawName)) { sNow("备份包有重复条目：") + (rawName) }
                require(seen.size <= BackupManifestSpec.MAX_ENTRIES) { sNow("备份包条目过多") }
                val target = File(staging, rawName)
                val canonical = target.canonicalPath
                val root = staging.canonicalPath + File.separator
                require(canonical.startsWith(root)) { sNow("备份包含路径穿越：") + (rawName) }
                if (entry.isDirectory) {
                    target.mkdirs()
                    zip.closeEntry()
                    continue
                }
                target.parentFile?.mkdirs()
                var fileBytes = 0L
                FileOutputStream(target).use { out ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val n = zip.read(buffer)
                        if (n < 0) break
                        fileBytes += n
                        total += n
                        require(fileBytes <= BackupManifestSpec.MAX_SINGLE_BYTES) { sNow("单个附件超过 50MB") }
                        require(total <= BackupManifestSpec.MAX_TOTAL_BYTES) { sNow("备份包解压后超过 500MB") }
                        out.write(buffer, 0, n)
                    }
                }
                when (rawName) {
                    BackupManifestSpec.MANIFEST_FILE -> manifest =
                        BackupManifest.fromJson(JSONObject(target.readText(Charsets.UTF_8)))
                    BackupManifestSpec.PAYLOAD_FILE -> payload = target.readText(Charsets.UTF_8)
                }
                zip.closeEntry()
            }
        }
        // 高于本机的 format 不在这里泛报「不支持」：放行到版本门禁，
        // 给「先升级 App 再导入」的明确提示；缺失/过旧格式才在这里拒绝。
        require((manifest?.formatVersion ?: 0) >= BackupManifestSpec.FORMAT_VERSION) {
            sNow("不支持的备份格式版本")
        }
        return Unpacked(manifest, payload)
    }

    private fun targetDir(domain: String): String = when (domain) {
        "progress" -> PhotoDirs.PROGRESS_DIR
        "food_group" -> PhotoDirs.FOOD_GROUP_DIR
        "food_log", "diary", "ai_message" -> PhotoDirs.IMAGES_DIR
        "food_sticker" -> PhotoDirs.STICKERS_DIR
        "recognition_task" -> PhotoDirs.RECOGNITION_DIR
        else -> PhotoDirs.IMAGES_DIR
    }
}
