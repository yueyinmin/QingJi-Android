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

    /**
     * 给 UI 的一行动态（头像下状态，mulin 2026-12-19 定：像 Muse 一样显示当前在做什么）。
     * 文案只由真实事件驱动：没执行工具就不会出现「查记录中」，
     * 工具名只映射成用户能懂的记录类别，不暴露内部工具名。
     * Completed 返回空，由调用方在收尾时清掉状态行。
     */
    fun uiLabel(): String = when (this) {
        RequestReceived, is Planned -> sNow("思考中…")
        is ToolStarted -> sNow(toolStatusLabel(name))
        // 工具查完回到模型下一轮：如实回到思考，不假装还在查
        is ToolCompleted -> sNow("思考中…")
        Streaming -> sNow("生成中…")
        Analyzing -> sNow("整理中…")
        is WaitingConfirmation -> sNow("等你确认")
        is Completed -> ""
        is Failed -> sNow("出错了：") + (reason)
        Cancelled -> sNow("已取消")
    }

    private fun toolStatusLabel(toolName: String): String = when (toolName) {
        "get_today_summary", "get_daily_health_summary" -> "查今日记录中…"
        "get_daily_nutrition", "get_nutrition_summary" -> "查饮食记录中…"
        "get_weight_trend", "get_body_metrics" -> "查体重记录中…"
        "get_water_summary" -> "查饮水记录中…"
        "get_training_history", "get_training_load", "get_training_plan",
        "analyze_training", "get_strength_estimates", "get_exercise_library" -> "查训练记录中…"
        "get_sleep_summary" -> "查睡眠记录中…"
        "get_steps_summary", "get_distance_summary", "get_energy_expenditure",
        "get_heart_rate_summary", "get_external_health_data" -> "查健康数据中…"
        "get_health_goals", "get_health_profile", "get_health_report" -> "查健康档案中…"
        "suggest_plan_change" -> "整理建议中…"
        else -> "查记录中…"
    }
}
