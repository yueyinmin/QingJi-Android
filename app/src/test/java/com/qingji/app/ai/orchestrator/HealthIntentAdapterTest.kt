package com.qingji.app.ai.orchestrator

import com.qingji.app.domain.ai.AiPromptLayers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 审计 P1-3 回归：适配层曾把 `kind.name`（QUERY/ANALYSIS/ACTION/CLARIFY）
 * 直接塞进 `AiIntent.type`，而 `AiPromptLayers.intent()` 只认旧名
 * （DATA_QUERY/DATA_ANALYSIS/ACTION_CREATE/CLARIFICATION），
 * 除 CHAT 外全部落入 else 通用句，分层提示词的意图层实际失效。
 */
class HealthIntentAdapterTest {

    /** kind → (映射后的 type, 该 type 在提示词意图层应命中的专属文案) */
    private val expected = mapOf(
        IntentKind.CHAT to ("CHAT" to "普通聊天"),
        IntentKind.QUERY to ("DATA_QUERY" to "查询指定业务域数据"),
        IntentKind.ANALYSIS to ("DATA_ANALYSIS" to "多模块分析"),
        IntentKind.ACTION to ("ACTION_CREATE" to "新增业务记录"),
        IntentKind.CLARIFY to ("CLARIFICATION" to "信息不足")
    )

    @Test
    fun `每种 kind 都映射到提示词层认得的旧名且不落入 else`() {
        // 覆盖全集：将来新增 kind 时这里先红，提醒补映射与断言
        assertEquals(IntentKind.values().toSet(), expected.keys)

        val elseText = AiPromptLayers.intent("NO_SUCH_TYPE")
        for ((kind, pair) in expected) {
            val (expectedType, expectedPrompt) = pair
            val aiIntent = HealthIntent(
                domains = emptySet(),
                kind = kind,
                tools = emptySet(),
                requiresProposal = false
            ).toAiIntent()

            assertEquals("$kind 应映射为 $expectedType", expectedType, aiIntent.type)
            val prompt = AiPromptLayers.intent(aiIntent.type)
            assertNotEquals("$kind 不应落入意图层 else 通用句", elseText, prompt)
            assertTrue("$kind 的意图文案应含「$expectedPrompt」，实际：$prompt", prompt.contains(expectedPrompt))
        }
    }
}
