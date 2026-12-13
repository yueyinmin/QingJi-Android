package com.qingji.app.ai.orchestrator

import com.qingji.app.domain.ai.AiDomain
import com.qingji.app.domain.ai.AiIntent

/**
 * QJ-HEALTH-AGENT-V6.1 · 统一意图 → 提示词层 DTO。
 *
 * 方向只有一个：`HealthIntent` 是权威，`AiIntent` 只是给 ContextBuilder / AiPromptLayers
 * 用的展示型 DTO。反方向不再允许（旧 `AiIntentRouter` 只在待确认卡与自定义动作的历史特例里保留）。
 */
fun HealthIntent.toAiIntent(): AiIntent = AiIntent(
    type = kind.toAiIntentType(),
    domains = domains.mapNotNull { it.toAiDomain() }.toSet(),
    needsDailyFacts = needsDailyFacts,
    allowedTools = tools,
    requiresProposal = requiresProposal
)

/**
 * 类型名映射：`IntentKind`（新轨）与 `AiPromptLayers.intent()` 认的旧名不是一套词。
 * 直接塞 `kind.name` 时除 CHAT 外全部落入提示词意图层的 else 通用句，意图层失效
 * （审计 P1-3）。穷举 when：将来新增 kind 编译期就会报错，不会再静默掉进 else。
 */
private fun IntentKind.toAiIntentType(): String = when (this) {
    IntentKind.CHAT -> "CHAT"
    IntentKind.QUERY -> "DATA_QUERY"
    IntentKind.ANALYSIS -> "DATA_ANALYSIS"
    IntentKind.ACTION -> "ACTION_CREATE"
    IntentKind.CLARIFY -> "CLARIFICATION"
}

private fun HealthDomain.toAiDomain(): AiDomain? = when (this) {
    HealthDomain.CHAT -> AiDomain.CHAT
    HealthDomain.FOOD_LOG -> AiDomain.FOOD_LOG
    HealthDomain.NUTRITION_TARGET -> AiDomain.NUTRITION_TARGET
    HealthDomain.FOOD_LIBRARY -> AiDomain.FOOD_LIBRARY
    HealthDomain.TRAINING -> AiDomain.TRAINING
    HealthDomain.TRAINING_PLAN -> AiDomain.TRAINING_PLAN
    HealthDomain.SLEEP -> AiDomain.SLEEP
    HealthDomain.WATER -> AiDomain.WATER
    HealthDomain.WEIGHT -> AiDomain.WEIGHT
    HealthDomain.BODY -> AiDomain.BODY
    HealthDomain.STEPS -> AiDomain.STEPS
    HealthDomain.DISTANCE -> AiDomain.DISTANCE
    HealthDomain.HEART_RATE -> AiDomain.HEART_RATE
    HealthDomain.ENERGY -> AiDomain.ENERGY
    HealthDomain.HEALTH_DATA -> AiDomain.HEALTH_DATA
    HealthDomain.GOAL -> AiDomain.GOAL
    HealthDomain.PENDING_PROPOSAL -> AiDomain.CURRENT_PENDING_PROPOSAL
    // 报告与记忆没有独立提示词层，归到聊天层即可
    HealthDomain.REPORT, HealthDomain.MEMORY -> null
}

/**
 * 追问文案。**由本地代码生成**，不消耗一次模型调用，
 * 也保证「模糊问题先澄清」不是一句模型自由发挥的话。
 */
object HealthClarification {

    fun message(intent: HealthIntent): String {
        val domains = intent.domains.filter { it != HealthDomain.CHAT }
        if (domains.isEmpty()) {
            return "我先确认一下再查数据，避免给你一堆无关数字。\n\n" +
                "你主要想了解哪一块？\n" +
                "1. 睡眠（入睡、时长、规律性）\n" +
                "2. 训练与恢复（练了什么、强度、疲劳）\n" +
                "3. 饮食与热量（吃了多少、蛋白质够不够）\n" +
                "4. 体重与身体数据（体重、体脂、围度）\n\n" +
                "回一个数字或直接说一句就行。"
        }
        return "你想记录/修改哪一项？可以说具体一点，例如「午餐吃了牛肉面」「今天走了 8000 步」「把目标体重改成 65 公斤」。"
    }
}
