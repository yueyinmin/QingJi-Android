package com.qingji.app.ai.task

import com.qingji.app.ai.event.AgentEvent
import com.qingji.app.ai.orchestrator.HealthIntent
import com.qingji.app.data.local.ai.AgentTaskStatus
import com.qingji.app.data.local.ai.AiAgentTaskDao
import com.qingji.app.data.local.ai.AiAgentTaskEntity
import com.qingji.app.data.local.ai.AiAgentTaskProposalDao
import com.qingji.app.data.local.ai.AiAgentTaskProposalEntity
import java.security.MessageDigest
import java.util.UUID

/**
 * QJ-HEALTH-AGENT-V6.1 · Agent 任务生命周期。
 *
 * 只做三件事：开始、记录真实步骤、结束。不做业务写入。
 *
 * V6.1 变化：
 * 1. **任务不再保存用户原话**，只存 SHA-256 前 16 位与字数（隐私，工单 12.3）；
 * 2. **任务与提案有真实关联表**，一个任务可以对应多张卡（工单 8.3）；
 * 3. 有提案时任务进 `WAITING_CONFIRMATION`，提案状态变化能回写任务（工单 8.3/8.4）；
 * 4. 崩溃恢复统一标 `INTERRUPTED`，不自动重放。
 */
class AgentTaskManager(
    private val dao: AiAgentTaskDao,
    private val linkDao: AiAgentTaskProposalDao? = null,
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
        if (existing != null && !isTerminal(existing.status)) return existing
        val task = AiAgentTaskEntity(
            id = existing?.id ?: UUID.randomUUID().toString(),
            conversationId = conversationId,
            userMessageId = userMessageId,
            // 不存明文：只留可对账的哈希与长度
            question = "",
            questionHash = hashOf(question),
            questionLength = question.length,
            status = AgentTaskStatus.RUNNING,
            domains = intent.domains.joinToString(",") { it.name },
            toolsPlanned = intent.tools.size,
            toolsExecuted = 0,
            lastStep = "已收到",
            createdAt = existing?.createdAt ?: now,
            updatedAt = now
        )
        // V1：唯一索引 + INSERT OR IGNORE，同消息并发 start 只有一个能插入；
        // 抢输的一方回读已存在任务，不再各自 upsert 出两条或两个状态。
        val inserted = runCatching { dao.insertIfAbsent(task) }.getOrNull()
        if (inserted == null) {
            // 旧 FakeDao（未实现原子插入）沿用 upsert，保持历史单测行为
            dao.upsert(task)
            return task
        }
        if (inserted > 0L) return task
        return dao.findByUserMessage(userMessageId) ?: task
    }

    /**
     * 用**真实事件**推进任务状态，返回更新后的任务。
     * UI 文案由调用方从 [AgentEvent.uiLabel] 取，这里只负责落库。
     */
    suspend fun onEvent(task: AiAgentTaskEntity, event: AgentEvent): AiAgentTaskEntity {
        // QJ-NEXT-C 遗留接线：终态任务拒绝后续事件，阶段流转统一走状态机。
        val currentPhase = AgentTaskStateMachine.phaseForStatus(task.status)
        if (AgentTaskStateMachine.isTerminal(currentPhase)) return task
        val eventPhase = AgentTaskStateMachine.phaseOf(event) ?: return task
        val nextPhase = if (AgentTaskStateMachine.canTransition(currentPhase, eventPhase)) {
            eventPhase
        } else currentPhase

        val label = event.uiLabel()
        val now = clock()
        val executed = if (event is AgentEvent.ToolCompleted) task.toolsExecuted + 1 else task.toolsExecuted
        val proposalId = if (event is AgentEvent.WaitingConfirmation) event.proposalId else task.proposalId
        val status = AgentTaskStateMachine.dbStatus(nextPhase)
        val updated = task.copy(
            toolsExecuted = executed,
            lastStep = (label.ifBlank { event.javaClass.simpleName }).take(120),
            proposalId = proposalId,
            status = status,
            updatedAt = now
        )
        // V1：CAS 写回——仅当库中状态仍是本次读取时的 currentPhase 对应状态才生效。
        // 并发下若已被 finish/cancel/另一事件改掉，这里返回 0，回读库中最新任务，
        // 迟到事件不会覆盖终态；FakeDao 未实现 CAS 时回退到 upsert（保持现有单测行为）。
        val expectedStatus = AgentTaskStateMachine.dbStatus(currentPhase)
        val written = runCatching {
            dao.updateIfStatus(
                id = task.id,
                expectedStatus = expectedStatus,
                status = status,
                toolsExecuted = executed,
                lastStep = updated.lastStep,
                proposalId = proposalId,
                errorCode = task.errorCode,
                updatedAt = now
            )
        }.getOrNull()
        if (written == null) {
            // 旧 FakeDao（未实现 CAS）沿用原 upsert 行为，保证历史单测与调用方兼容
            dao.upsert(updated)
            return updated
        }
        if (written == 0) return dao.find(task.id) ?: task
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

    // ---------- V6.1：按 taskId 操作（不再依赖 ViewModel 的「当前任务」） ----------

    suspend fun byId(taskId: String): AiAgentTaskEntity? = dao.find(taskId)

    /**
     * 用真实事件推进**指定**任务。
     *
     * 与 [onEvent] 的区别：任务由 taskId 定位，而不是调用方手里那份可能已经过期的实体。
     * 找不到就直接返回 null —— 迟到的旧请求事件不写库、不改 UI，这是并发串任务的根治点。
     */
    suspend fun onEventById(taskId: String, event: AgentEvent): AiAgentTaskEntity? {
        val task = dao.find(taskId) ?: return null
        return onEvent(task, event)
    }

    /**
     * 按 taskId 收尾，带终态保护。
     *
     * 终态（CANCELLED / FAILED / COMPLETED）不允许被后来的 COMPLETED 覆盖：
     * 取消 A 之后 A 的 finally 一定还会跑一次，若不挡住就会把「已取消」改成「已完成」。
     */
    suspend fun finishById(
        taskId: String,
        status: String,
        errorCode: String = ""
    ): Boolean {
        // V1：读-判-upsert 改为 DAO 一条条件 UPDATE（WHERE id + 非终态），
        // 影响行数 0 即任务不存在或已被并发收尾，绝不覆盖已写终态。
        val changed = runCatching {
            dao.finishIfNonTerminal(taskId, status, errorCode.take(120), clock())
        }.getOrNull()
        if (changed == null) {
            // 旧 FakeDao（未实现原子收尾）保留原读-判-upsert 行为
            val task = dao.find(taskId) ?: return false
            if (isTerminal(task.status)) return false
            dao.upsert(task.copy(status = status, errorCode = errorCode.take(120), updatedAt = clock()))
            return true
        }
        return changed == 1
    }

    private fun isTerminal(status: String): Boolean =
        status == AgentTaskStatus.CANCELLED ||
            status == AgentTaskStatus.FAILED ||
            status == AgentTaskStatus.COMPLETED

    // ---------- V6.1：任务 ↔ 提案 ----------

    /** 建立关联。重复插入由唯一索引挡住，不会产生两行。 */
    suspend fun linkProposal(
        taskId: String,
        proposalId: String,
        conversationId: String,
        userMessageId: String
    ): Boolean {
        val dao = linkDao ?: return false
        if (taskId.isBlank() || proposalId.isBlank()) return false
        val now = clock()
        return runCatching {
            dao.insert(
                AiAgentTaskProposalEntity(
                    id = "$taskId|$proposalId",
                    taskId = taskId,
                    proposalId = proposalId,
                    conversationId = conversationId,
                    userMessageId = userMessageId,
                    createdAt = now,
                    updatedAt = now
                )
            )
        }.isSuccess
    }

    /**
     * 提案状态变化 → 回写任务。
     *
     * 这是双库一致性的唯一桥：AI 库的任务表不认识主库的 ai_proposal_execution，
     * 但提案状态一旦变化（用户确认/拒绝/执行失败/过期），任务不能一直挂在「等待确认」。
     */
    suspend fun onProposalStatus(proposalId: String, proposalStatus: String): Int {
        val dao = linkDao ?: return 0
        val links = runCatching { dao.byProposal(proposalId) }.getOrDefault(emptyList())
        if (links.isEmpty()) return 0
        val (status, code) = mapProposalStatus(proposalStatus)
        var changed = 0
        links.forEach { link ->
            val task = findTask(link.taskId) ?: return@forEach
            if (isTerminal(task.status)) return@forEach
            updateTask(task, status, code)
            changed++
        }
        return changed
    }

    /** 任务当前关联的提案 id（最近一张）。 */
    suspend fun latestProposalId(taskId: String): String? =
        linkDao?.byTask(taskId)?.lastOrNull()?.proposalId ?: dao.find(taskId)?.proposalId

    /** 有提案时进等待确认，而不是标完成。 */
    suspend fun markWaitingConfirmation(taskId: String, proposalId: String = ""): Boolean {
        val task = dao.find(taskId) ?: return false
        if (isTerminal(task.status)) return false
        dao.upsert(
            task.copy(
                status = AgentTaskStatus.WAITING_CONFIRMATION,
                proposalId = proposalId.ifBlank { task.proposalId },
                lastStep = "等待用户确认",
                updatedAt = clock()
            )
        )
        return true
    }

    /**
     * 启动收尾。返回被收尾的任务数。
     *
     * 只改状态，不自动重跑：重放会把一次请求的费用翻倍，必须由用户点重试。
     */
    suspend fun recoverInterrupted(): Int {
        val now = clock()
        val running = dao.sweepStatus(
            fromStatus = AgentTaskStatus.RUNNING,
            toStatus = AgentTaskStatus.INTERRUPTED,
            code = "INTERRUPTED",
            now = now
        )
        val created = dao.sweepStatus(
            fromStatus = AgentTaskStatus.CREATED,
            toStatus = AgentTaskStatus.INTERRUPTED,
            code = "INTERRUPTED",
            now = now
        )
        return running + created
    }

    /** 仍在跑的任务（UI 转圈判定用）。已中断的任务不算，避免「一直转圈」。 */
    suspend fun lastUnfinished(conversationId: String): AiAgentTaskEntity? =
        dao.recent(conversationId, 20).firstOrNull { it.status == AgentTaskStatus.RUNNING }

    /** 上次被杀掉、可提示「重试」的任务；不自动重放。 */
    suspend fun lastInterrupted(conversationId: String): AiAgentTaskEntity? =
        dao.recent(conversationId, 20).firstOrNull { it.status == AgentTaskStatus.INTERRUPTED }

    /** 等用户确认的任务（切回会话时恢复卡片状态用）。 */
    suspend fun lastWaitingConfirmation(conversationId: String): AiAgentTaskEntity? =
        dao.recent(conversationId, 20).firstOrNull { it.status == AgentTaskStatus.WAITING_CONFIRMATION }

    /** 保留 7 天，避免任务表无限增长；关联行同时清理。 */
    suspend fun prune(days: Int = 7): Int {
        val before = clock() - days * 24L * 60 * 60 * 1000
        linkDao?.prune(before)
        return dao.prune(before)
    }

    /** 用户主动清空全部任务历史。 */
    suspend fun clearAll(): Int {
        val removed = dao.clearAll()
        linkDao?.clearAll()
        return removed
    }

    /** 用户主动清理某个会话的任务（工单 12.4）。 */
    suspend fun clearForConversation(conversationId: String): Int {
        val removed = dao.clearConversation(conversationId)
        linkDao?.clearConversation(conversationId)
        return removed
    }

    private fun hashOf(text: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }.take(16)
    }

    private fun mapProposalStatus(proposalStatus: String): Pair<String, String> = when (proposalStatus) {
        "PENDING_CONFIRMATION" -> AgentTaskStatus.WAITING_CONFIRMATION to ""
        "EXECUTED" -> AgentTaskStatus.COMPLETED to ""
        "REJECTED", "IGNORED" -> AgentTaskStatus.COMPLETED to "PROPOSAL_REJECTED"
        "STALE" -> AgentTaskStatus.FAILED to "PROPOSAL_STALE"
        "EXPIRED" -> AgentTaskStatus.FAILED to "PROPOSAL_EXPIRED"
        "FAILED" -> AgentTaskStatus.FAILED to "PROPOSAL_EXECUTION_FAILED"
        else -> AgentTaskStatus.WAITING_CONFIRMATION to ""
    }

    // 兼容无 linkDao 环境（单测只传任务 dao）
    private suspend fun findTask(taskId: String) = dao.find(taskId)

    private suspend fun updateTask(task: AiAgentTaskEntity, status: String, code: String) {
        dao.upsert(task.copy(status = status, errorCode = code, updatedAt = clock()))
    }
}
