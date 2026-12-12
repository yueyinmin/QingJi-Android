package com.qingji.app.data.local

import com.qingji.app.data.local.ai.AiDatabase
import java.io.File

/**
 * A2 图片生命周期：删图前引用检查。
 * 同一张图可能被饮食记录、聊天消息、待确认提案共同引用
 * （AI 管家发图生成的记录与消息共用 chat_images 文件）。
 * 任一引用还在就不删；查询失败（判断不了）也不删，宁留孤儿不误删。
 */
object ImageLifecycle {
    suspend fun deleteIfUnreferenced(path: String?, db: AppDatabase, aiDb: AiDatabase) {
        if (path.isNullOrBlank()) return
        val referenced = runCatching {
            db.foodLogDao().countByImagePath(path) > 0 ||
                aiDb.aiChatDao().countMessagesByImagePath(path) > 0 ||
                aiDb.aiChatDao().countPendingProposalsByImagePath(path) > 0
        }.getOrDefault(true)
        if (!referenced) runCatching { File(path).takeIf { it.exists() }?.delete() }
    }
}
