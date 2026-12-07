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
    val createdAt: Long,
    val updatedAt: Long
)

object AgentTaskStatus {
    const val RUNNING = "RUNNING"
    const val COMPLETED = "COMPLETED"
    const val FAILED = "FAILED"
    const val CANCELLED = "CANCELLED"

    /** 进程被杀后可能残留的状态，启动时需要收尾。 */
    val UNFINISHED = listOf(RUNNING)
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
}
