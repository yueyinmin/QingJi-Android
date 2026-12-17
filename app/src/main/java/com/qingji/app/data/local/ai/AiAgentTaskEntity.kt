package com.qingji.app.data.local.ai

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

/**
 * QJ-HEALTH-AGENT-V6.0 · Agent 任务表（放在独立的 AI 库，v5 新增）。
 *
 * 为什么需要它：现在「一次提问」在代码里只是一个 `job: Job?`。
 * 进程被杀、断网、模型超时之后，用户消息已经落库，assistant 气泡永远 pending，
 * 重启后既不会恢复也不会终结 —— 用户看到的是永远转圈。
 *
 * 本表只记录**编排层**的状态，不存业务数据，也不影响主业务库（qingji.db）。
 *
 * `userMessageId` 唯一：同一条用户消息只允许一个任务，重试复用同一行，
 * 保证「重复发送不会产生两条并行任务」。
 */
@Entity(
    tableName = "ai_agent_task",
    indices = [
        Index(value = ["userMessageId"], unique = true),
        Index("conversationId"),
        Index("status")
    ]
)
data class AiAgentTaskEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    /** 幂等键：等于用户消息 id */
    val userMessageId: String,
    val question: String,
    /** RUNNING / COMPLETED / FAILED / CANCELLED */
    val status: String,
    /** 逗号分隔的域，例：WEIGHT,TRAINING */
    @ColumnInfo(defaultValue = "") val domains: String = "",
    @ColumnInfo(defaultValue = "0") val toolsPlanned: Int = 0,
    @ColumnInfo(defaultValue = "0") val toolsExecuted: Int = 0,
    /** 最后一个真实事件的可读摘要，用于崩溃后告诉用户「上次停在哪」 */
    @ColumnInfo(defaultValue = "") val lastStep: String = "",
    @ColumnInfo(defaultValue = "") val proposalId: String = "",
    @ColumnInfo(defaultValue = "") val errorCode: String = "",
    /** V6.1：问题哈希（SHA-256 前 16 位），用于去重/排查，不保存原文 */
    @ColumnInfo(defaultValue = "") val questionHash: String = "",
    /** V6.1：问题字数，便于判断「是不是长文粘贴」，不含内容 */
    @ColumnInfo(defaultValue = "0") val questionLength: Int = 0,
    val createdAt: Long,
    val updatedAt: Long
)

/**
 * V6.1 · 任务 ↔ 提案 关联表。
 *
 * 为什么不能只靠 `AiAgentTaskEntity.proposalId`：
 * 一个任务可能先后生成多张卡（先饮食卡，用户改口后又出饮水卡），
 * 单字段只能记住最后一张，前面那些确认了也回不到任务。
 */
@Entity(
    tableName = "ai_agent_task_proposal",
    indices = [
        Index(value = ["taskId", "proposalId"], unique = true),
        Index("proposalId"),
        Index("taskId")
    ]
)
data class AiAgentTaskProposalEntity(
    @PrimaryKey val id: String,
    val taskId: String,
    val proposalId: String,
    val conversationId: String,
    val userMessageId: String,
    val createdAt: Long,
    val updatedAt: Long
)

@Dao
interface AiAgentTaskProposalDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(link: AiAgentTaskProposalEntity): Long

    @Query("SELECT * FROM ai_agent_task_proposal WHERE taskId = :taskId ORDER BY createdAt ASC")
    suspend fun byTask(taskId: String): List<AiAgentTaskProposalEntity>

    @Query("SELECT * FROM ai_agent_task_proposal WHERE proposalId = :proposalId ORDER BY createdAt ASC")
    suspend fun byProposal(proposalId: String): List<AiAgentTaskProposalEntity>

    @Query("DELETE FROM ai_agent_task_proposal WHERE taskId = :taskId")
    suspend fun deleteByTask(taskId: String)

    @Query("DELETE FROM ai_agent_task_proposal WHERE createdAt < :before")
    suspend fun prune(before: Long): Int

    @Query("DELETE FROM ai_agent_task_proposal WHERE conversationId = :conversationId")
    suspend fun clearConversation(conversationId: String): Int

    @Query("DELETE FROM ai_agent_task_proposal")
    suspend fun clearAll(): Int
}

object AgentTaskStatus {
    /** V6.1：已创建但还没开始跑（用于恢复/排队语义）。 */
    const val CREATED = "CREATED"
    const val RUNNING = "RUNNING"
    /** 已生成提案，等用户确认；此时任务不该被当成已完成。 */
    const val WAITING_CONFIRMATION = "WAITING_CONFIRMATION"
    const val COMPLETED = "COMPLETED"
    const val CANCELLED = "CANCELLED"
    const val FAILED = "FAILED"
    /** 进程被杀，启动时收尾；不自动重放。 */
    const val INTERRUPTED = "INTERRUPTED"

    /** 进程被杀后可能残留的状态，启动时需要收尾。 */
    val UNFINISHED = listOf(RUNNING, CREATED)
}

@Dao
interface AiAgentTaskDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(task: AiAgentTaskEntity)

    @Query("SELECT * FROM ai_agent_task WHERE id = :id")
    suspend fun find(id: String): AiAgentTaskEntity?

    @Query("SELECT * FROM ai_agent_task WHERE userMessageId = :userMessageId LIMIT 1")
    suspend fun findByUserMessage(userMessageId: String): AiAgentTaskEntity?

    @Query("SELECT * FROM ai_agent_task WHERE conversationId = :conversationId ORDER BY createdAt DESC LIMIT :limit")
    suspend fun recent(conversationId: String, limit: Int = 20): List<AiAgentTaskEntity>

    /** 启动收尾：把所有还挂在 RUNNING 的任务标成指定状态。 */
    @Query("UPDATE ai_agent_task SET status = :toStatus, errorCode = :code, updatedAt = :now WHERE status = :fromStatus")
    suspend fun sweepStatus(fromStatus: String, toStatus: String, code: String, now: Long): Int

    @Query("DELETE FROM ai_agent_task WHERE updatedAt < :before")
    suspend fun prune(before: Long): Int

    @Query("DELETE FROM ai_agent_task WHERE conversationId = :conversationId")
    suspend fun clearConversation(conversationId: String): Int

    @Query("DELETE FROM ai_agent_task")
    suspend fun clearAll(): Int

    // ---------- QJ-DEEP-AUDIT-REPAIR-V1 · DAO 层原子状态转换 ----------
    // 终态集合写成常量字符串，Room 的 @Query 只接受编译期常量。

    /**
     * 非终态才把任务收尾成 [toStatus]。返回影响行数：1 = 抢到状态转换，0 = 任务不存在或已终态。
     * 终态：COMPLETED / FAILED / CANCELLED / INTERRUPTED；WAITING_CONFIRMATION 视为非终态，
     * 因为用户拒绝/执行失败提案时仍要回写任务。
     */
    @Query(
        """
        UPDATE ai_agent_task
        SET status = :toStatus, errorCode = :code, updatedAt = :now
        WHERE id = :taskId
          AND status NOT IN ('COMPLETED','FAILED','CANCELLED','INTERRUPTED')
        """
    )
    suspend fun finishIfNonTerminal(
        taskId: String,
        toStatus: String,
        code: String,
        now: Long
    ): Int

    /**
     * CAS 整行更新：仅当库中当前状态仍等于 [expectedStatus] 时写入，返回影响行数。
     * 用于 onEvent 的"读-算-写"链路：写回时发现状态已被并发改动就放弃本次事件，
     * 迟到事件不会覆盖新状态（0 行受影响）。
     */
    @Query(
        """
        UPDATE ai_agent_task
        SET status = :status,
            toolsExecuted = :toolsExecuted,
            lastStep = :lastStep,
            proposalId = :proposalId,
            errorCode = :errorCode,
            updatedAt = :updatedAt
        WHERE id = :id AND status = :expectedStatus
        """
    )
    suspend fun updateIfStatus(
        id: String,
        expectedStatus: String,
        status: String,
        toolsExecuted: Int,
        lastStep: String,
        proposalId: String,
        errorCode: String,
        updatedAt: Long
    ): Int

    /** 仅在 RUNNING 时推进进度与工具计数，终态/等待确认的迟到事件不会写入。 */
    @Query(
        """
        UPDATE ai_agent_task
        SET toolsExecuted = toolsExecuted + 1,
            lastStep = :step,
            updatedAt = :now
        WHERE id = :taskId AND status = 'RUNNING'
        """
    )
    suspend fun incrementToolCallCountIfRunning(taskId: String, step: String, now: Long): Int

    /** RUNNING 状态下更新最后一步（不增工具计数），供普通事件使用。 */
    @Query(
        """
        UPDATE ai_agent_task
        SET lastStep = :step, updatedAt = :now
        WHERE id = :taskId AND status = 'RUNNING'
        """
    )
    suspend fun updateProgressIfRunning(taskId: String, step: String, now: Long): Int

    /**
     * 同一用户消息并发 start 的原子占位：靠 userMessageId 唯一索引 + INSERT OR IGNORE，
     * 返回 1 表示本调用创建了任务，0 表示别人已先创建（调用方回读现有行）。
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(task: AiAgentTaskEntity): Long
}
