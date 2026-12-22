package com.qingji.app.ai.proposal

/**
 * 提案状态的纯函数规则。UI 与单测共用同一套口径，
 * 保证「PENDING 才能确认/忽略」「终态不再操作」不会被界面各自实现。
 */
object ProposalUiRules {

    fun canDecide(status: String): Boolean = status == ProposalStatus.PENDING

    fun isDeciding(status: String): Boolean = status == ProposalStatus.EXECUTING

    fun isTerminal(status: String): Boolean = when (status) {
        ProposalStatus.EXECUTED,
        ProposalStatus.REJECTED,
        ProposalStatus.IGNORED,
        ProposalStatus.STALE,
        ProposalStatus.FAILED,
        ProposalStatus.EXPIRED,
        ProposalStatus.UNDONE -> true

        else -> false
    }

    fun label(status: String): String = when (status) {
        ProposalStatus.PENDING -> "待确认"
        ProposalStatus.EXECUTING -> "执行中"
        ProposalStatus.EXECUTED -> "已执行"
        ProposalStatus.REJECTED -> "已拒绝"
        ProposalStatus.IGNORED -> "已忽略"
        ProposalStatus.STALE -> "已失效"
        ProposalStatus.FAILED -> "执行失败"
        ProposalStatus.EXPIRED -> "已过期"
        ProposalStatus.UNDONE -> "已撤销"
        else -> "未知状态"
    }

    /** 忽略只改展示状态，不进主库执行台账；确认才走 ProposalManager.confirm。 */
    fun ignoreStatus(): String = ProposalStatus.IGNORED
}
