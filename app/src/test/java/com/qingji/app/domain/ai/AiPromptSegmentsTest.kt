package com.qingji.app.domain.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.6.0 提示词分段目录：顺序与 ContextBuilder 实际组装一致
 * （system 内：核心→意图→人格→复盘→业务域→输出契约；
 * user 级块：世界书→长期记忆→历史摘要），可改标记与注入位置正确，
 * 静态段字数引用 AiPromptLayers 常量。
 */
class AiPromptSegmentsTest {

    @Test
    fun `顺序与实际组装一致`() {
        assertEquals(
            listOf(
                "core", "intent", "persona", "review", "domain",
                "output", "world_book", "memory", "history_summary"
            ),
            AiPromptSegments.segments.map { it.id }
        )
    }

    @Test
    fun `注入位置系统级在前用户级在后`() {
        val levels = AiPromptSegments.segments.map { it.level }
        val firstUser = levels.indexOf(AiPromptSegments.InjectionLevel.USER_CONTEXT)
        assertTrue(firstUser > 0)
        assertTrue(
            levels.take(firstUser)
                .all { it == AiPromptSegments.InjectionLevel.SYSTEM }
        )
        assertTrue(
            levels.drop(firstUser)
                .all { it == AiPromptSegments.InjectionLevel.USER_CONTEXT }
        )
        // 世界书/记忆/摘要绝不在 system
        listOf("world_book", "memory", "history_summary").forEach { id ->
            val segment = AiPromptSegments.segments.first { it.id == id }
            assertEquals(AiPromptSegments.InjectionLevel.USER_CONTEXT, segment.level)
        }
    }

    @Test
    fun `可改标记只有人格世界书记忆`() {
        val editable = AiPromptSegments.segments.filter { it.userEditable }.map { it.id }
        assertEquals(listOf("persona", "world_book", "memory"), editable)
        // 核心硬规则与输出契约不可改
        assertFalse(AiPromptSegments.segments.first { it.id == "core" }.userEditable)
        assertFalse(AiPromptSegments.segments.first { it.id == "output" }.userEditable)
    }

    @Test
    fun `静态段字数引用常量动态段标动态`() {
        val byId = AiPromptSegments.segments.associateBy { it.id }
        assertEquals(AiPromptLayers.CORE_SYSTEM.length, byId.getValue("core").staticChars)
        assertEquals(AiPromptLayers.REVIEW_RULE.length, byId.getValue("review").staticChars)
        assertEquals(AiPromptLayers.OUTPUT_SCHEMA.length, byId.getValue("output").staticChars)
        listOf("intent", "persona", "domain", "world_book", "memory", "history_summary")
            .forEach { id -> assertTrue(byId.getValue(id).isDynamic) }
    }
}
