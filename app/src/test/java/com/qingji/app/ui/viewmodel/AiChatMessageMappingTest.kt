package com.qingji.app.ui.viewmodel

import com.qingji.app.data.ai.PersistedChatMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 基线第三步拆分回归：映射/纯函数从 AiChatViewModel 抽出后行为不变。 */
class AiChatMessageMappingTest {

    @Test
    fun `persisted user message maps to ui`() {
        val ui = PersistedChatMessage(
            id = "m1", conversationId = "c1", sequence = 1,
            role = "user", text = "中午吃了牛肉面", clientMessageId = "k1"
        ).toChatMessageUi()
        assertEquals(ChatRole.USER, ui.role)
        assertEquals("中午吃了牛肉面", ui.text)
        assertEquals("k1", ui.clientMessageId)
    }

    @Test
    fun `record intent only matches explicit prefix`() {
        assertEquals("牛肉面", recordIntentTextOf("记一笔：牛肉面"))
        assertNull(recordIntentTextOf("我今天吃了牛肉面"))
    }

    @Test
    fun `auto client message id is stable per context`() {
        assertEquals(autoClientMessageIdFor("首页"), autoClientMessageIdFor("首页"))
        assertTrue(autoClientMessageIdFor("首页").startsWith("auto-"))
    }

    @Test
    fun `compact history drops current question duplicate`() {
        val msgs = listOf(
            ChatMessageUi(id = "welcome", role = ChatRole.ASSISTANT, text = "你好"),
            ChatMessageUi(id = "u1", role = ChatRole.USER, text = "昨天吃了什么"),
            ChatMessageUi(id = "a1", role = ChatRole.ASSISTANT, text = "牛肉面"),
            ChatMessageUi(id = "u2", role = ChatRole.USER, text = "今天呢")
        )
        val result = compactChatHistory(msgs, "今天呢")
        assertTrue(result.recent.none { it.text == "今天呢" })
        assertTrue(result.recent.any { it.text == "牛肉面" })
    }
}
