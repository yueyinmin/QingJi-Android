package com.qingji.app.data.local

import android.content.Context
import com.qingji.app.data.local.ai.AiDatabase
import java.io.File
import kotlinx.coroutines.flow.first

/**
 * A2 图片生命周期：删图前引用检查。
 * 同一张图可能被饮食记录、聊天消息、待确认提案共同引用
 * （AI 管家发图生成的记录与消息共用 chat_images 文件）。
 * 任一引用还在就不删；查询失败（判断不了）也不删，宁留孤儿不误删。
 *
 * P1-9：删除前先过 [PhotoDirs] canonical 白名单。图片路径可能来自
 * 无签名的备份文件，白名单外的路径（数据库 / 备份包等沙箱文件）
 * 绝不删除，哪怕它在库里被当作「图片」引用着。
 */
object ImageLifecycle {
    suspend fun deleteIfUnreferenced(
        context: Context,
        path: String?,
        db: AppDatabase,
        aiDb: AiDatabase
    ) = deleteIfUnreferenced(PhotoDirs.allowedImageRoots(context), path, db, aiDb)

    suspend fun deleteIfUnreferenced(
        allowedRoots: List<File>,
        path: String?,
        db: AppDatabase,
        aiDb: AiDatabase
    ) {
        if (path.isNullOrBlank()) return
        if (!PhotoDirs.isAllowedImagePath(path, allowedRoots)) return
        val referenced = runCatching {
            db.foodLogDao().countByImagePath(path) > 0 ||
                db.foodLogDao().countByStickerPath(path) > 0 ||
                db.recognitionDao().countTasksByImagePath(path) > 0 ||
                aiDb.aiChatDao().countMessagesByImagePath(path) > 0 ||
                aiDb.aiChatDao().countPendingProposalsByImagePath(path) > 0
        }.getOrDefault(true)
        if (!referenced) runCatching { File(path).takeIf { it.exists() }?.delete() }
    }

    data class ReconcileResult(
        val orphanFilesDeleted: Int = 0,
        val staleUploadPathsCleared: Int = 0,
        val failures: Int = 0
    )

    /**
     * 阶段 4 启动对账（补充条款 5）：文件系统与 Room 无共同事务，
     * 崩溃可能留下孤儿上传图或失效 uploadPath。
     * - 终结任务（全部处理/放弃/取消）的上传图删除并同步清 uploadPath；
     * - 上传图文件已不存在的任务清掉失效 uploadPath，留档图不动；
     * - recognition 目录内无任何引用且超过 1 小时的文件才删
     *   （1 小时保护正在提交、任务行还没落库的上传图）；
     * - 引用扫描覆盖 food_log / recognition_task / 日记 / 进度 /
     *   食物组封面 / AI 消息 / 待确认提案 JSON / 头像；
     * - 任一扫描失败整轮放弃删除并记日志，绝不静默删归属不明文件。
     */
    suspend fun reconcileRecognitionImages(
        context: Context,
        db: AppDatabase,
        aiDb: AiDatabase,
        now: Long = System.currentTimeMillis()
    ): ReconcileResult {
        var failures = 0
        var staleCleared = 0
        val tasks = runCatching { db.recognitionDao().allTasks() }.getOrElse { e ->
            com.qingji.app.util.AppErrorLog.record("图片对账", "读取识别任务失败，本轮不清理", e)
            return ReconcileResult(failures = 1)
        }
        // 终结任务上传图清理 + 失效 uploadPath 清理
        for (task in tasks) {
            val refs = com.qingji.app.data.recognition.RecognitionImagePaths
                .decode(task.imagePathsJson)
            if (refs.none { it.uploadPath.isNotBlank() }) continue
            val terminal = task.executionStatus ==
                com.qingji.app.data.local.entity.RecognitionTaskStatus.CANCELLED ||
                task.reviewStatus in setOf(
                    com.qingji.app.data.local.entity.RecognitionReviewStatus.COMPLETED,
                    com.qingji.app.data.local.entity.RecognitionReviewStatus.DISMISSED
                )
            var changed = false
            val newRefs = refs.map { ref ->
                if (ref.uploadPath.isBlank()) return@map ref
                val file = File(ref.uploadPath)
                when {
                    terminal -> {
                        if (file.exists() && !runCatching { file.delete() }.getOrDefault(false)) {
                            failures++
                            com.qingji.app.util.AppErrorLog.record(
                                "图片对账", "终结任务上传图删除失败 taskId=${task.id}", null
                            )
                            ref
                        } else {
                            changed = true
                            ref.copy(uploadPath = "")
                        }
                    }
                    !file.exists() -> {
                        changed = true
                        staleCleared++
                        ref.copy(uploadPath = "")
                    }
                    else -> ref
                }
            }
            if (changed) {
                runCatching {
                    db.recognitionDao().updateImagePaths(
                        task.id,
                        com.qingji.app.data.recognition.RecognitionImagePaths.encode(newRefs),
                        now
                    )
                }.onFailure { e ->
                    failures++
                    com.qingji.app.util.AppErrorLog.record(
                        "图片对账", "清失效 uploadPath 失败 taskId=${task.id}", e
                    )
                }
            }
        }

        // 孤儿文件扫描：引用集合拿不全就整轮不删
        val referenced = runCatching {
            val set = mutableSetOf<String>()
            fun add(path: String?) {
                if (!path.isNullOrBlank()) {
                    runCatching { File(path).canonicalPath }.getOrNull()?.let { set += it }
                }
            }
            db.foodLogDao().findAll().forEach { add(it.imagePath); add(it.stickerPath) }
            db.recognitionDao().allTasks().forEach { task ->
                com.qingji.app.data.recognition.RecognitionImagePaths
                    .decode(task.imagePathsJson)
                    .forEach { add(it.archivePath); add(it.uploadPath) }
            }
            db.diaryDao().findAll().forEach { d ->
                d.imagePaths.split(",").forEach { add(it.trim()) }
            }
            db.progressPhotoDao().findAll().forEach { add(it.path) }
            db.userFoodGroupDao().backupGroups().forEach { add(it.coverUri) }
            aiDb.aiChatDao().conversations().forEach { c ->
                aiDb.aiChatDao().messages(c.id).forEach { add(it.imagePath) }
            }
            // 提案图片路径埋在 afterJson 里：把含路径的 JSON 原文留作包含判断
            val proposalJson = aiDb.aiChatDao().allProposals()
                .joinToString("\n") { it.afterJson + it.beforeJson }
            set to proposalJson
        }.getOrElse { e ->
            com.qingji.app.util.AppErrorLog.record("图片对账", "引用扫描失败，本轮不删孤儿文件", e)
            return ReconcileResult(staleUploadPathsCleared = staleCleared, failures = failures + 1)
        }
        val (referencedPaths, proposalJson) = referenced
        val avatar = runCatching {
            com.qingji.app.data.prefs.SettingsStore.observe(context).first().avatarPath
        }.getOrDefault("")
        if (avatar.isNotBlank()) {
            runCatching { File(avatar).canonicalPath }.getOrNull()
                ?.let { referencedPaths += it }
        }

        var deleted = 0
        val root = File(context.filesDir, PhotoDirs.RECOGNITION_DIR)
        if (root.exists()) {
            root.walkTopDown().filter { it.isFile }.forEach { file ->
                val canonical = runCatching { file.canonicalPath }.getOrNull()
                    ?: return@forEach
                if (canonical in referencedPaths) return@forEach
                if (proposalJson.contains(file.absolutePath) ||
                    proposalJson.contains(canonical)
                ) return@forEach
                if (now - file.lastModified() < 60L * 60 * 1000) return@forEach
                if (runCatching { file.delete() }.getOrDefault(false)) {
                    deleted++
                } else {
                    failures++
                    com.qingji.app.util.AppErrorLog.record(
                        "图片对账", "孤儿文件删除失败：${file.name}", null
                    )
                }
            }
            // 空任务目录顺手清掉（非空 walk 不会删）
            root.walkBottomUp().filter { it.isDirectory && it != root }
                .forEach { dir -> runCatching { dir.delete() } }
        }
        return ReconcileResult(deleted, staleCleared, failures)
    }
}
