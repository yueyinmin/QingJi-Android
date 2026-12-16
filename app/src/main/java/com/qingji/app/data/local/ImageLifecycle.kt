package com.qingji.app.data.local

import android.content.Context
import com.qingji.app.data.local.ai.AiDatabase
import java.io.File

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
                db.recognitionDao().countTasksByImagePath(path) > 0 ||
                aiDb.aiChatDao().countMessagesByImagePath(path) > 0 ||
                aiDb.aiChatDao().countPendingProposalsByImagePath(path) > 0
        }.getOrDefault(true)
        if (!referenced) runCatching { File(path).takeIf { it.exists() }?.delete() }
    }
}
