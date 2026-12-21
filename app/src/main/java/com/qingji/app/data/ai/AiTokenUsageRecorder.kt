package com.qingji.app.data.ai

import android.content.Context
import com.qingji.app.data.local.ai.AiChatDao
import com.qingji.app.data.local.ai.AiDatabase
import com.qingji.app.data.local.ai.AiTokenUsageEntity
import com.qingji.app.data.remote.ai.TokenUsage
import com.qingji.app.util.AppErrorLog
import java.util.UUID
import kotlinx.coroutines.CancellationException

/**
 * 非对话调用（食物识别 / 文字识别 / 修正 / 分析）的 Token 用量落库。
 *
 * 此前只有 AI 管家对话经 RoomAiChatStore 写 ai_token_usage，识别类调用
 * 解析出的 usage 只进计时日志就被丢掉，「我的」页 token 一直是空的。
 * 服务商没返回 usage（三个字段全空）就不写行，不写 0 冒充真实消耗；
 * 写失败只进可导出日志（不记 Key 与请求内容），不影响识别结果本身。
 */
object AiTokenUsageRecorder {

    suspend fun record(
        context: Context,
        usage: TokenUsage?,
        providerId: Int,
        modelId: String,
        taskType: String
    ) {
        if (usage == null) return
        record(AiDatabase.get(context).aiChatDao(), usage, providerId, modelId, taskType)
    }

    suspend fun record(
        dao: AiChatDao,
        usage: TokenUsage?,
        providerId: Int,
        modelId: String,
        taskType: String
    ) {
        if (usage == null) return
        // 只有 total、没有输入/输出拆分的服务商：total 记进输出会歪曲拆分，
        // 宁可不写这一行（界面口径是输入+输出），也不造拆分数据。
        if (usage.promptTokens == null && usage.completionTokens == null) return
        try {
            dao.insertTokenUsage(
                AiTokenUsageEntity(
                    id = UUID.randomUUID().toString(),
                    conversationId = "",
                    providerId = providerId.takeIf { it != 0 }?.toString().orEmpty(),
                    modelId = modelId,
                    inputTokens = usage.promptTokens,
                    outputTokens = usage.completionTokens,
                    taskType = taskType,
                    requestedAt = System.currentTimeMillis()
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppErrorLog.record(
                "AI用量记录",
                "taskType=" + taskType + " model=" + modelId + " 记录失败",
                e
            )
        }
    }
}
