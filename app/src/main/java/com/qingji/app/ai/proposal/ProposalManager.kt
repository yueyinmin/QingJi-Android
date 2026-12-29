package com.qingji.app.ai.proposal

import androidx.room.withTransaction
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.local.ImageLifecycle
import com.qingji.app.data.local.ai.AiDatabase
import com.qingji.app.data.local.ai.AiProposalEntity
import com.qingji.app.data.local.entity.AiOperationLogEntity
import com.qingji.app.data.local.entity.AiProposalExecutionEntity
import java.security.MessageDigest
import kotlinx.coroutines.flow.Flow

object ProposalStatus {
    const val PENDING = "PENDING_CONFIRMATION"
    const val EXECUTING = "EXECUTING"
    const val EXECUTED = "EXECUTED"
    const val REJECTED = "REJECTED"
    /** 阶段 D：用户忽略提案。只改展示状态，不写主库执行台账、不碰训练计划。 */
    const val IGNORED = "IGNORED"
    const val STALE = "STALE"
    const val FAILED = "FAILED"
    const val EXPIRED = "EXPIRED"
    /** 已入账后用户在卡上撤销：记录已删，提案终态不可再确认。 */
    const val UNDONE = "UNDONE"
}

sealed class ProposalResult(val status: String) {
    data class Done(val value: String, val executionId: Long? = null) : ProposalResult(value)
    data class Error(val value: String, val reason: String) : ProposalResult(value)
}

/**
 * 提案状态机。主库 ai_proposal_execution 是唯一权威；AI 库只展示。
 *
 * 阶段 E 纪律：写工具不注册进 ToolRegistry，本类只由显式用户确认入口调用。
 */
class ProposalManager(
    private val mainDb: AppDatabase,
    private val aiDb: AiDatabase,
    private val executors: List<ProposalExecutor>,
    private val clock: () -> Long = { System.currentTimeMillis() },
    /** P1-9：提案图片删除的白名单根目录；生产传 PhotoDirs.allowedImageRoots，空 = 不删任何文件。 */
    private val imageRoots: List<java.io.File> = emptyList()
) {
    private val executionDao get() = mainDb.aiProposalDao()
    private val displayDao get() = aiDb.aiChatDao()

    /** 同一提案固定一个幂等键；重复确认不会重复执行。 */
    fun idempotencyKey(proposal: AiProposalEntity): String {
        val raw = listOf(
            proposal.id,
            proposal.proposalType,
            proposal.targetTable,
            proposal.targetRecordId,
            proposal.baseVersion.toString(),
            proposal.afterJson
        ).joinToString("|")
        val bytes = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    suspend fun createProposal(
        id: String,
        proposalType: String,
        title: String,
        reason: String,
        beforeJson: String,
        afterJson: String,
        targetTable: String,
        targetRecordId: String,
        baseVersion: Long,
        ttlMs: Long = DEFAULT_TTL_MS
    ): AiProposalEntity {
        val now = clock()
        val entity = AiProposalEntity(
            id = id,
            proposalType = proposalType,
            title = title,
            reason = reason,
            beforeJson = beforeJson,
            afterJson = afterJson,
            targetTable = targetTable,
            targetRecordId = targetRecordId,
            baseVersion = baseVersion.toInt(),
            status = ProposalStatus.PENDING,
            expiresAt = if (ttlMs > 0) now + ttlMs else 0L,
            createdAt = now,
            updatedAt = now
        )
        // P1-6：INSERT IGNORE，同 id 重发返回既有提案（保留其 EXECUTED 等终态），
        // 不再 REPLACE 把已执行提案打回 PENDING 后被幂等键挡住。
        val rowId = displayDao.insertProposal(entity)
        if (rowId == -1L) {
            return displayDao.proposal(id) ?: entity
        }
        return entity
    }

    /** V3.2：只允许修改 PENDING 提案；修改后幂等键随 afterJson 变化，确认时仍做版本校验。 */
    suspend fun updatePending(proposalId: String, title: String, afterJson: String): ProposalResult {
        val proposal = displayDao.proposal(proposalId)
            ?: return ProposalResult.Error(ProposalStatus.FAILED, "提案不存在")
        if (proposal.status != ProposalStatus.PENDING) return existingResult(proposal)
        runCatching { org.json.JSONObject(afterJson) }
            .onFailure { return ProposalResult.Error(ProposalStatus.FAILED, "数据格式不正确") }
        val changed = displayDao.updatePendingProposal(proposalId, title, afterJson, clock())
        if (changed == 0) return ProposalResult.Error(ProposalStatus.STALE, "提案状态已变化")
        return ProposalResult.Done(ProposalStatus.PENDING)
    }

    /** A2：提案终结后清理其图片（仍被消息/记录/其他待确认提案引用则保留）。 */
    private suspend fun cleanupProposalImage(proposal: AiProposalEntity) {
        val path = runCatching {
            org.json.JSONObject(proposal.afterJson).optString("imagePath")
        }.getOrNull()
        ImageLifecycle.deleteIfUnreferenced(imageRoots, path, mainDb, aiDb)
    }

    suspend fun reject(proposalId: String): ProposalResult {
        val proposal = displayDao.proposal(proposalId)
            ?: return ProposalResult.Error(ProposalStatus.FAILED, "提案不存在")
        // P1-6 状态守卫：仅 PENDING 可 reject；已 EXECUTED 等终态不可改，
        // 返回既有状态。DAO 层 CAS 防与 confirm 并发时互相覆盖。
        if (proposal.status != ProposalStatus.PENDING) return existingResult(proposal)
        val changed = displayDao.updateProposalStatusIfPending(
            proposalId, ProposalStatus.REJECTED, clock()
        )
        if (changed == 0) {
            val current = displayDao.proposal(proposalId) ?: proposal
            return existingResult(current)
        }
        cleanupProposalImage(proposal)
        return ProposalResult.Done(ProposalStatus.REJECTED)
    }

    /**
     * 阶段 D：用户忽略提案。仅把展示状态改成 IGNORED：
     * 不调用执行器、不写主库执行台账、不改训练计划、不写审计（没有正式写入就不该有审计）。
     */
    suspend fun ignore(proposalId: String): ProposalResult {
        val proposal = displayDao.proposal(proposalId)
            ?: return ProposalResult.Error(ProposalStatus.FAILED, "提案不存在")
        if (proposal.status != ProposalStatus.PENDING) return existingResult(proposal)
        val changed = displayDao.updateProposalStatusIfPending(
            proposalId, ProposalStatus.IGNORED, clock()
        )
        if (changed == 0) {
            val current = displayDao.proposal(proposalId) ?: proposal
            return existingResult(current)
        }
        cleanupProposalImage(proposal)
        return ProposalResult.Done(ProposalStatus.IGNORED)
    }

    /** 已入账提案撤销：仅 EXECUTED 可转 UNDONE（记录删除由调用方先做）。 */
    suspend fun markUndone(proposalId: String): Boolean {
        val proposal = displayDao.proposal(proposalId) ?: return false
        if (proposal.status != ProposalStatus.EXECUTED) return false
        displayDao.updateProposalStatus(proposalId, ProposalStatus.UNDONE, clock())
        return true
    }

    /** 会话页恢复时加载展示状态；主库权威状态仍由 reconcile/confirm 维护。 */
    suspend fun allProposals(): List<AiProposalEntity> = displayDao.allProposals()

    /** 提案状态流：落卡即时出现在当前会话，退出重进才刷新是旧手动重读的毛病。 */
    fun observeProposals(): Flow<List<AiProposalEntity>> = displayDao.observeProposals()

    /** 用户确认入口。成功/失败/STALE 都由主库记录决定。 */
    suspend fun confirm(proposalId: String): ProposalResult {
        val proposal = displayDao.proposal(proposalId)
            ?: return ProposalResult.Error(ProposalStatus.FAILED, "提案不存在")

        val now = clock()
        // P1-6 状态守卫：仅 PENDING 可 confirm；REJECTED/EXECUTED 等终态直接返回既有状态。
        if (proposal.status != ProposalStatus.PENDING) {
            return existingResult(proposal)
        }
        if (proposal.expiresAt > 0 && now > proposal.expiresAt) {
            // CAS 过期：与并发 confirm/reject 只有一个能赢
            val changed = displayDao.updateProposalStatusIfPending(
                proposalId, ProposalStatus.EXPIRED, now
            )
            if (changed == 0) {
                return existingResult(displayDao.proposal(proposalId) ?: proposal)
            }
            cleanupProposalImage(proposal)
            return ProposalResult.Done(ProposalStatus.EXPIRED)
        }

        // 原子 CAS：PENDING -> EXECUTING。旧链路执行期间展示状态仍是
        // PENDING，并发 reject/edit 能成功、随后被 EXECUTED 覆盖；
        // 连点确认也靠台账幂等键兜底。现在先 CAS 占位，只有一个
        // confirm 能进入执行，其余直接返回既有状态。
        val claimed = displayDao.updateProposalStatusIfPending(
            proposalId, ProposalStatus.EXECUTING, now
        )
        if (claimed == 0) {
            return existingResult(displayDao.proposal(proposalId) ?: proposal)
        }

        val key = idempotencyKey(proposal)
        executionDao.findByIdempotencyKey(key)?.let { return resultOf(it) }

        val executor = executors.firstOrNull { proposal.proposalType in it.supportedTypes }
            ?: return failWithoutExecution(proposal, key, "NO_EXECUTOR", "提案类型未注册执行器")

        if (!executor.targetExists(proposal) || !versionMatches(proposal, executor)) {
            return markStale(proposal, key, "版本不匹配或目标不存在")
        }

        val createdAt = clock()
        val record = AiProposalExecutionEntity(
            proposalId = proposal.id,
            proposalType = proposal.proposalType,
            targetTable = proposal.targetTable,
            targetRecordId = proposal.targetRecordId,
            baseVersion = proposal.baseVersion.toLong(),
            status = ProposalStatus.EXECUTING,
            idempotencyKey = key,
            createdAt = createdAt,
            updatedAt = createdAt
        )
        val executionId = try {
            executionDao.insertExecution(record)
        } catch (e: Exception) {
            val existing = executionDao.findByIdempotencyKey(key)
            if (existing != null) {
                displayDao.updateProposalStatus(proposalId, existing.status, clock())
                return resultOf(existing)
            }
            displayDao.updateProposalStatus(proposalId, ProposalStatus.FAILED, clock())
            throw e
        }

        val ok = try {
            mainDb.withTransaction {
                val success = executor.execute(proposal)
                if (!success) throw VersionConflict()
                val finishedAt = clock()
                executionDao.markFinished(executionId, ProposalStatus.EXECUTED, finishedAt, finishedAt)
                executionDao.insertOperationLog(
                    AiOperationLogEntity(
                        proposalId = proposal.id,
                        action = proposal.proposalType,
                        result = ProposalStatus.EXECUTED,
                        detailsJson = proposal.afterJson,
                        idempotencyKey = key,
                        executedAt = finishedAt
                    )
                )
                true
            }
        } catch (_: VersionConflict) {
            false
        } catch (e: Exception) {
            // 事务已回滚；FAILED 必须写在事务外，否则会一起被回滚掉。
            executionDao.updateStatus(
                id = executionId,
                status = ProposalStatus.FAILED,
                errorCode = "EXECUTION_FAILED",
                errorMessage = e.message?.take(200).orEmpty(),
                updatedAt = clock()
            )
            displayDao.updateProposalStatus(proposalId, ProposalStatus.FAILED, clock())
            com.qingji.app.util.AppErrorLog.record("AI提案执行", e.message, e)
            return ProposalResult.Error(ProposalStatus.FAILED, com.qingji.app.util.UserErrorMessage.generic(e, "执行失败，原记录没有改动。刷新后再试"))
        }

        if (!ok) {
            executionDao.updateStatus(
                id = executionId,
                status = ProposalStatus.STALE,
                errorCode = "VERSION_CONFLICT",
                errorMessage = "确认时数据已变化",
                updatedAt = clock()
            )
            displayDao.updateProposalStatus(proposalId, ProposalStatus.STALE, clock())
            return ProposalResult.Done(ProposalStatus.STALE)
        }

        displayDao.updateProposalStatus(proposalId, ProposalStatus.EXECUTED, clock())
        return ProposalResult.Done(ProposalStatus.EXECUTED, executionId)
    }

    /** 启动扫描：超时的 EXECUTING 不能永久卡住。 */
    suspend fun recoverExecuting(maxAgeMs: Long = DEFAULT_EXECUTING_MAX_AGE_MS) {
        // CAS 占位后、台账插入前崩溃：展示 EXECUTING 但无台账记录，
        // 超时后标 FAILED 让用户能重新生成，不永久卡在执行中。
        val displayCutoff = clock() - maxAgeMs
        displayDao.allProposals()
            .filter {
                it.status == ProposalStatus.EXECUTING && it.updatedAt < displayCutoff
            }
            .forEach { proposal ->
                if (executionDao.latestByProposal(proposal.id) == null) {
                    displayDao.updateProposalStatus(
                        proposal.id, ProposalStatus.FAILED, clock()
                    )
                }
            }
        val cutoff = clock() - maxAgeMs
        executionDao.findStaleExecuting(ProposalStatus.EXECUTING, cutoff, 100).forEach { record ->
            val proposal = displayDao.proposal(record.proposalId)
            val executor = executors.firstOrNull { record.proposalType in it.supportedTypes }
            val changed = if (proposal != null && executor != null) {
                executor.alreadyExecuted(proposal)
            } else {
                false
            }
            val status = if (changed) ProposalStatus.EXECUTED else ProposalStatus.FAILED
            val code = if (changed) "" else "RECOVERY_FAILED"
            executionDao.updateStatus(record.id, status, code, "", clock())
            if (proposal != null) displayDao.updateProposalStatus(proposal.id, status, clock())
        }
    }

    /** 主库权威 → AI 库展示单向对账；PENDING 提案做过期与版本预检。 */
    suspend fun reconcile() {
        displayDao.allProposals().forEach { proposal ->
            executionDao.latestByProposal(proposal.id)?.let { record ->
                if (record.status != proposal.status) {
                    displayDao.updateProposalStatus(proposal.id, record.status, clock())
                }
                return@forEach
            }
            if (proposal.status != ProposalStatus.PENDING) return@forEach
            val now = clock()
            if (proposal.expiresAt > 0 && now > proposal.expiresAt) {
                displayDao.updateProposalStatus(proposal.id, ProposalStatus.EXPIRED, now)
                return@forEach
            }
            val executor = executors.firstOrNull { proposal.proposalType in it.supportedTypes }
                ?: return@forEach
            if (!executor.targetExists(proposal) || !versionMatches(proposal, executor)) {
                displayDao.updateProposalStatus(proposal.id, ProposalStatus.STALE, now)
            }
        }
    }

    /**
     * 新建类提案的 baseVersion=0，目标此时还不存在，执行器返回 null 属于正常；
     * 更新类提案仍必须严格匹配当前版本。
     */
    private suspend fun versionMatches(
        proposal: AiProposalEntity,
        executor: ProposalExecutor
    ): Boolean {
        val current = executor.currentVersion(proposal) ?: return proposal.baseVersion == 0
        return current == proposal.baseVersion.toLong()
    }

    private suspend fun existingResult(proposal: AiProposalEntity): ProposalResult {
        val key = idempotencyKey(proposal)
        executionDao.findByIdempotencyKey(key)?.let { return resultOf(it) }
        return ProposalResult.Done(proposal.status)
    }

    private fun resultOf(record: AiProposalExecutionEntity): ProposalResult =
        ProposalResult.Done(record.status, record.id)

    private suspend fun failWithoutExecution(
        proposal: AiProposalEntity,
        key: String,
        code: String,
        reason: String
    ): ProposalResult {
        val now = clock()
        executionDao.insertExecution(
            AiProposalExecutionEntity(
                proposalId = proposal.id,
                proposalType = proposal.proposalType,
                targetTable = proposal.targetTable,
                targetRecordId = proposal.targetRecordId,
                baseVersion = proposal.baseVersion.toLong(),
                status = ProposalStatus.FAILED,
                idempotencyKey = key,
                errorCode = code,
                errorMessage = reason,
                createdAt = now,
                updatedAt = now
            )
        )
        displayDao.updateProposalStatus(proposal.id, ProposalStatus.FAILED, now)
        return ProposalResult.Error(ProposalStatus.FAILED, reason)
    }

    private suspend fun markStale(
        proposal: AiProposalEntity,
        key: String,
        reason: String
    ): ProposalResult {
        val now = clock()
        val existing = executionDao.findByIdempotencyKey(key)
        if (existing == null) {
            executionDao.insertExecution(
                AiProposalExecutionEntity(
                    proposalId = proposal.id,
                    proposalType = proposal.proposalType,
                    targetTable = proposal.targetTable,
                    targetRecordId = proposal.targetRecordId,
                    baseVersion = proposal.baseVersion.toLong(),
                    status = ProposalStatus.STALE,
                    idempotencyKey = key,
                    errorCode = "VERSION_CONFLICT",
                    errorMessage = reason,
                    createdAt = now,
                    updatedAt = now
                )
            )
        }
        displayDao.updateProposalStatus(proposal.id, ProposalStatus.STALE, now)
        return ProposalResult.Done(ProposalStatus.STALE)
    }

    private class VersionConflict : RuntimeException("CAS version conflict")

    companion object {
        const val DEFAULT_TTL_MS = 24L * 60 * 60 * 1000
        const val DEFAULT_EXECUTING_MAX_AGE_MS = 10L * 60 * 1000
    }
}
