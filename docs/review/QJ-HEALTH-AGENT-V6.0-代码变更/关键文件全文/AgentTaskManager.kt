package com.qingji.app.ai.task

import com.qingji.app.ai.event.AgentEvent
import com.qingji.app.ai.orchestrator.HealthIntent
import com.qingji.app.data.local.ai.AgentTaskStatus
import com.qingji.app.data.local.ai.AiAgentTaskDao
import com.qingji.app.data.local.ai.AiAgentTaskEntity
import java.util.UUID

/**
 * QJ-HEALTH-AGENT-V6.0 · Agent 任务生命周期。
 *
 * 只做三件事：开始、记录真实步骤、结束。不做业务写入、不动提案。
 *
 * 幂等：同一个 `userMessageId` 只会有一行（表上有唯一索引，这里先查再写）。
 * 崩溃恢复：`recoverInterrupted()` 在启动时把残留的 RUNNING 标成 FAILED/INTERRUPTED，
 * 避免「永远转圈」；不做自动重放，重放会把一次请求的费用翻倍，必须由用户点重试。
 */
class AgentTaskManager(
    private val dao: AiAgentTaskDao,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {

    suspend fun start(
        conversationId: String,
        userMessageId: String,
        question: String,
        intent: HealthIntent
    ): AiAgentTaskEntity {
        val now = clock()
        val existing = dao.findByUserMessage(userMessageId)
        val task = AiAgentTaskEntity(
            id = existing?.id ?: UUID.randomUUID().toString(),
            conversationId = conversationId,
            userMessageId = userMessageId,
            question = question.take(500),
            status = AgentTaskStatus.RUNNING,
            domains = intent.domains.joinToString(",") { it.name },
            toolsPlanned = intent.tools.size,
            toolsExecuted = 0,
            lastStep = "已收到",
            createdAt = existing?.createdAt ?: now,
            updatedAt = now
        )
        dao.upsert(task)
        return task
    }

    /**
     * 用**真实事件**推进任务状态，返回更新后的任务。
     * UI 文案由调用方从 [AgentEvent.uiLabel] 取，这里只负责落库。
     */
    suspend fun onEvent(task: AiAgentTaskEntity, event: AgentEvent): AiAgentTaskEntity {
        val label = event.uiLabel()
        val now = clock()
        val executed = if (event is AgentEvent.ToolCompleted) task.toolsExecuted + 1 else task.toolsExecuted
        val proposalId = if (event is AgentEvent.WaitingConfirmation) event.proposalId else task.proposalId
        val updated = task.copy(
            toolsExecuted = executed,
            lastStep = (label.ifBlank { event.javaClass.simpleName }).take(120),
            proposalId = proposalId,
            updatedAt = now
        )
        dao.upsert(updated)
        return updated
    }

    suspend fun finish(
        task: AiAgentTaskEntity,
        status: String,
        errorCode: String = ""
    ) {
        dao.upsert(
            task.copy(
                status = status,
                errorCode = errorCode.take(120),
                updatedAt = clock()
            )
        )
    }

    /**
     * 启动收尾。返回被收尾的任务数。
     *
     * 注意：这里**不会**自动重跑，只是把状态改成可解释的失败，
     * 让 UI 能显示「上次没跑完」并提供重试按钮。
     */
    suspend fun recoverInterrupted(): Int =
        dao.sweepStatus(
            fromStatus = AgentTaskStatus.RUNNING,
            toStatus = AgentTaskStatus.FAILED,
            code = "INTERRUPTED",
            now = clock()
        )

    suspend fun lastUnfinished(conversationId: String): AiAgentTaskEntity? =
        dao.recent(conversationId, 10).firstOrNull { it.status == AgentTaskStatus.RUNNING }

    /** 保留 7 天，避免任务表无限增长。 */
    suspend fun prune(days: Int = 7): Int {
        val before = clock() - days * 24L * 60 * 60 * 1000
        return dao.prune(before)
    }
}
