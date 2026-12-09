package com.qingji.app.ai.nudge

import java.time.LocalDate

/**
 * QJ-NEXT-C：低风险主动提醒的确定性规则层。
 *
 * 铁律：规则只产出候选，不写任何业务数据；采纳建议仍走 Proposal → 用户确认 → Executor。
 * AI 只在候选生成后负责把 title/body 讲成人话，不能自己决定「要不要提醒」。
 */
data class NudgeFacts(
    val date: LocalDate,
    /** 当日营养目标进度，null = 当天还没有记录（不是 0） */
    val nutritionProgress: Double? = null,
    val waterReminderEnabled: Boolean = false,
    val waterProgress: Double? = null,
    val planSessions: Int = 0,
    val actualSessions: Int = 0,
    val consecutiveMissingDays: Int = 0,
    val healthConnectPermissionRevoked: Boolean = false
)

data class NudgeCandidate(
    val ruleId: String,
    val date: LocalDate,
    val entityId: String,
    val title: String,
    val body: String
) {
    /** 稳定去重键：同规则同日同实体只提醒一次。 */
    val dedupeKey: String get() = "$ruleId|$date|$entityId"
}

object LowRiskNudgeRules {

    const val NUTRITION_PROGRESS_THRESHOLD = 0.8
    const val STREAK_BREAK_DAYS = 3
    const val DEFAULT_COOLDOWN_DAYS = 1L

    private val RULES = listOf(
        "NUTRITION_PROGRESS", "WATER_REMINDER", "PLAN_VS_ACTUAL",
        "RECORD_STREAK_BREAK", "HC_PERMISSION_REVOKED"
    )

    fun evaluate(
        facts: NudgeFacts,
        lastShown: Map<String, LocalDate> = emptyMap(),
        cooldownDays: Long = DEFAULT_COOLDOWN_DAYS
    ): List<NudgeCandidate> {
        val candidates = mutableListOf<NudgeCandidate>()

        facts.nutritionProgress?.let { progress ->
            if (progress < NUTRITION_PROGRESS_THRESHOLD) {
                candidates += NudgeCandidate(
                    "NUTRITION_PROGRESS", facts.date, facts.date.toString(),
                    "今天热量还没到目标", "当前完成 ${(progress * 100).toInt()}%，要不要看看晚餐安排？"
                )
            }
        }
        if (facts.waterReminderEnabled && facts.waterProgress != null && facts.waterProgress < 1.0) {
            candidates += NudgeCandidate(
                "WATER_REMINDER", facts.date, facts.date.toString(),
                "该喝水了", "今天的饮水目标还差一点。"
            )
        }
        if (facts.planSessions > 0 && facts.actualSessions < facts.planSessions) {
            candidates += NudgeCandidate(
                "PLAN_VS_ACTUAL", facts.date, facts.date.toString(),
                "训练计划还没完成", "计划 ${facts.planSessions} 次，已完成 ${facts.actualSessions} 次。"
            )
        }
        if (facts.consecutiveMissingDays >= STREAK_BREAK_DAYS) {
            candidates += NudgeCandidate(
                "RECORD_STREAK_BREAK", facts.date, facts.date.toString(),
                "记录中断了", "已经 ${facts.consecutiveMissingDays} 天没有记录，要继续吗？"
            )
        }
        if (facts.healthConnectPermissionRevoked) {
            candidates += NudgeCandidate(
                "HC_PERMISSION_REVOKED", facts.date, "health_connect",
                "健康数据同步停了", "权限被撤销后需要重新授权才能继续同步。"
            )
        }

        return candidates.filter { c ->
            c.ruleId in RULES && lastShown[c.dedupeKey]?.let { shown ->
                java.time.temporal.ChronoUnit.DAYS.between(shown, facts.date) >= cooldownDays
            } ?: true
        }
    }
}
