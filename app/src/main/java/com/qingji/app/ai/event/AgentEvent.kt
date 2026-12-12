package com.qingji.app.ai.event

import com.qingji.app.ui.i18n.sNow

/**
 * QJ-HEALTH-AGENT-V6.0 · Agent 执行事件（真实事件，不是文案）。
 *
 * 现状问题：UI 有 `stageLabel` 展示位，但生产者只在发送时写死一句
 * 「已收到，正在理解需求」，之后再不更新 —— 等于假进度。
 *
 * 这里定义的事件必须由**真实执行过程**发出：
 * - 工具事件来自 `ToolExecutor` 的实际返回；
 * - 完成/失败来自真实结果；
 * - 模型不能生成这些事件（事件由宿主产生，与模型输出分离）。
 */
sealed interface AgentEvent {
    /** 收到请求（已落库用户消息） */
    data object RequestReceived : AgentEvent

    /** 意图/上下文规划完成 */
    data class Planned(val domains: List<String>, val tools: List<String>) : AgentEvent

    /** 某个工具开始执行 */
    data class ToolStarted(val name: String, val callId: String) : AgentEvent

    /** 某个工具执行结束（不论成败） */
    data class ToolCompleted(
        val name: String,
        val callId: String,
        val ok: Boolean,
        val durationMs: Long,
        val errorCode: String? = null
    ) : AgentEvent

    /** 模型开始输出可见文本（只发一次） */
    data object Streaming : AgentEvent

    /** 正在整理结论 */
    data object Analyzing : AgentEvent

    /** 生成了需要用户确认的提案 */
    data class WaitingConfirmation(val proposalId: String) : AgentEvent

    /** 正常结束 */
    data class Completed(val rounds: Int, val toolCount: Int) : AgentEvent

    /** 失败结束（带可读原因） */
    data class Failed(val reason: String) : AgentEvent

    /** 用户取消 */
    data object Cancelled : AgentEvent

    /** 给 UI 的一行摘要。空字符串表示不需要更新状态行。 */
    fun uiLabel(): String = when (this) {
        RequestReceived -> sNow("已收到，正在理解需求")
        is Planned -> if (tools.isEmpty()) sNow("正在整理回答") else sNow("需要查 ") + (tools.size) + sNow(" 项数据")
        is ToolStarted -> sNow("正在读取：") + (ToolNames.cn(name))
        is ToolCompleted -> if (ok) "" else sNow("读取") + (ToolNames.cn(name)) + sNow("失败，正在换方式")
        Streaming -> ""
        Analyzing -> sNow("正在整理结论")
        is WaitingConfirmation -> sNow("已生成待确认卡片")
        is Completed -> ""
        is Failed -> sNow("出错了：") + (reason)
        Cancelled -> sNow("已取消")
    }
}

/** 工具名 → 中文动作。放在这里而不是 UI，保证同一套文案只有一份。 */
private object ToolNames {
    fun cn(name: String): String = when (name) {
        "get_today_summary" -> sNow("今日饮食与饮水")
        "get_daily_nutrition" -> sNow("每日营养明细")
        "get_training_history" -> sNow("训练记录")
        "get_training_plan" -> sNow("训练计划")
        "analyze_training" -> sNow("训练分析")
        "suggest_plan_change" -> sNow("计划调整建议")
        "get_body_metrics" -> sNow("体重与身体数据")
        "get_health_report" -> sNow("健康报告")
        "get_exercise_library" -> sNow("动作库")
        "get_sleep_summary" -> sNow("睡眠记录")
        "get_water_summary" -> sNow("饮水记录")
        "get_health_profile" -> sNow("健康画像")
        else -> name
    }
}
