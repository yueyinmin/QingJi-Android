package com.qingji.app.ai.task

import com.qingji.app.ai.event.AgentEvent
import com.qingji.app.data.local.ai.AgentTaskStatus

/**
 * QJ-NEXT-C：任务细粒度阶段状态机（纯函数，不落库）。
 *
 * 既有 AgentTaskStatus 不变；这里只把 RUNNING 拆成用户能看懂的阶段，
 * 并拒绝非法流转，避免「已取消的任务被迟到事件改成完成」。
 */
enum class AgentTaskPhase {
    QUEUED,
    IDENTIFYING_INTENT,
    FETCHING_CONTEXT,
    CALLING_MODEL,
    VALIDATING_OUTPUT,
    PREPARING_PROPOSAL,
    AWAITING_CONFIRMATION,
    COMPLETED,
    FAILED,
    CANCELLED,
    INTERRUPTED
}

object AgentTaskStateMachine {

    val TERMINAL = setOf(
        AgentTaskPhase.COMPLETED,
        AgentTaskPhase.FAILED,
        AgentTaskPhase.CANCELLED,
        AgentTaskPhase.INTERRUPTED
    )

    private val ALLOWED: Map<AgentTaskPhase, Set<AgentTaskPhase>> = mapOf(
        AgentTaskPhase.QUEUED to setOf(
            AgentTaskPhase.IDENTIFYING_INTENT, AgentTaskPhase.CANCELLED,
            AgentTaskPhase.FAILED, AgentTaskPhase.INTERRUPTED
        ),
        AgentTaskPhase.IDENTIFYING_INTENT to setOf(
            AgentTaskPhase.FETCHING_CONTEXT, AgentTaskPhase.CALLING_MODEL,
            AgentTaskPhase.CANCELLED, AgentTaskPhase.FAILED, AgentTaskPhase.INTERRUPTED
        ),
        AgentTaskPhase.FETCHING_CONTEXT to setOf(
            AgentTaskPhase.CALLING_MODEL, AgentTaskPhase.COMPLETED,
            AgentTaskPhase.CANCELLED, AgentTaskPhase.FAILED, AgentTaskPhase.INTERRUPTED
        ),
        AgentTaskPhase.CALLING_MODEL to setOf(
            AgentTaskPhase.VALIDATING_OUTPUT, AgentTaskPhase.CANCELLED,
            AgentTaskPhase.FAILED, AgentTaskPhase.INTERRUPTED
        ),
        AgentTaskPhase.VALIDATING_OUTPUT to setOf(
            AgentTaskPhase.PREPARING_PROPOSAL, AgentTaskPhase.COMPLETED,
            AgentTaskPhase.CANCELLED, AgentTaskPhase.FAILED, AgentTaskPhase.INTERRUPTED
        ),
        AgentTaskPhase.PREPARING_PROPOSAL to setOf(
            AgentTaskPhase.AWAITING_CONFIRMATION, AgentTaskPhase.COMPLETED,
            AgentTaskPhase.CANCELLED, AgentTaskPhase.FAILED, AgentTaskPhase.INTERRUPTED
        ),
        AgentTaskPhase.AWAITING_CONFIRMATION to setOf(
            AgentTaskPhase.COMPLETED, AgentTaskPhase.CANCELLED,
            AgentTaskPhase.FAILED, AgentTaskPhase.INTERRUPTED
        )
    )

    fun isTerminal(phase: AgentTaskPhase): Boolean = phase in TERMINAL

    fun canTransition(from: AgentTaskPhase, to: AgentTaskPhase): Boolean =
        !isTerminal(from) && (to in ALLOWED[from].orEmpty() || to == from)

    fun phaseOf(event: AgentEvent): AgentTaskPhase? = when (event) {
        AgentEvent.RequestReceived -> AgentTaskPhase.IDENTIFYING_INTENT
        is AgentEvent.Planned -> AgentTaskPhase.FETCHING_CONTEXT
        is AgentEvent.ToolStarted, is AgentEvent.ToolCompleted -> AgentTaskPhase.FETCHING_CONTEXT
        AgentEvent.Streaming -> AgentTaskPhase.CALLING_MODEL
        AgentEvent.Analyzing -> AgentTaskPhase.VALIDATING_OUTPUT
        is AgentEvent.WaitingConfirmation -> AgentTaskPhase.AWAITING_CONFIRMATION
        is AgentEvent.Completed -> AgentTaskPhase.COMPLETED
        is AgentEvent.Failed -> AgentTaskPhase.FAILED
        AgentEvent.Cancelled -> AgentTaskPhase.CANCELLED
    }

    /** 从落库状态还原阶段，便于事件幂等与终态保护。 */
    fun phaseForStatus(status: String): AgentTaskPhase = when (status) {
        AgentTaskStatus.WAITING_CONFIRMATION -> AgentTaskPhase.AWAITING_CONFIRMATION
        AgentTaskStatus.COMPLETED -> AgentTaskPhase.COMPLETED
        AgentTaskStatus.FAILED -> AgentTaskPhase.FAILED
        AgentTaskStatus.CANCELLED -> AgentTaskPhase.CANCELLED
        AgentTaskStatus.INTERRUPTED -> AgentTaskPhase.INTERRUPTED
        AgentTaskStatus.RUNNING -> AgentTaskPhase.FETCHING_CONTEXT
        else -> AgentTaskPhase.QUEUED
    }

    /** 落库状态不变：中间阶段都归 RUNNING。 */
    fun dbStatus(phase: AgentTaskPhase): String = when (phase) {
        AgentTaskPhase.AWAITING_CONFIRMATION -> AgentTaskStatus.WAITING_CONFIRMATION
        AgentTaskPhase.COMPLETED -> AgentTaskStatus.COMPLETED
        AgentTaskPhase.FAILED -> AgentTaskStatus.FAILED
        AgentTaskPhase.CANCELLED -> AgentTaskStatus.CANCELLED
        AgentTaskPhase.INTERRUPTED -> AgentTaskStatus.INTERRUPTED
        else -> AgentTaskStatus.RUNNING
    }

    /** 迟到事件门禁：taskId 必须等于当前活跃任务，否则一律丢弃。 */
    fun shouldAccept(eventTaskId: String, activeTaskId: String?): Boolean =
        activeTaskId != null && eventTaskId == activeTaskId
}
