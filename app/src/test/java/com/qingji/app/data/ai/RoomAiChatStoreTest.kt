package com.qingji.app.data.ai

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qingji.app.ai.agent.AgentConclusion
import com.qingji.app.ai.agent.AgentResult
import com.qingji.app.ai.agent.AgentToolExecution
import com.qingji.app.ai.agent.TrustLabel
import com.qingji.app.data.local.ai.AiDatabase
import com.qingji.app.data.remote.ai.TokenUsage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RoomAiChatStoreTest {

    @Test
    fun conversationAndMessagesSurviveStoreRecreation() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(app, AiDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val store = RoomAiChatStore(db)
            val conversation = store.createConversation("首页")
            store.appendUserMessage("u1", conversation.id, "我今天吃得怎么样？")
            store.appendAssistantMessage(
                id = "a1",
                conversationId = conversation.id,
                result = AgentResult(
                    answer = "今天热量稳定。",
                    conclusions = listOf(AgentConclusion("约 1800 kcal", TrustLabel.FACT, "今天")),
                    rounds = 1,
                    toolExecutions = listOf(
                        AgentToolExecution("c1", "get_today_summary", "{}", true)
                    ),
                    warnings = listOf("数据来自本地记录")
                )
            )

            val recreated = RoomAiChatStore(db)
            val conversations = recreated.conversationsOnce()
            val messages = recreated.messagesOnce(conversation.id)

            assertEquals(1, conversations.size)
            assertEquals("我今天吃得怎么样？", conversations[0].title)
            assertEquals(2, messages.size)
            assertEquals("user", messages[0].role)
            assertEquals("assistant", messages[1].role)
            assertEquals("今天热量稳定。", messages[1].text)
            assertEquals(TrustLabel.FACT, messages[1].conclusions[0].trust)
            assertEquals("get_today_summary", messages[1].tools[0].name)
            assertTrue(messages[1].warnings.contains("数据来自本地记录"))
        } finally {
            db.close()
        }
    }

    @Test
    fun renameAndClearAllWorkOnAiDatabase() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(app, AiDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val store = RoomAiChatStore(db)
            val conversation = store.createConversation("首页")
            store.appendUserMessage("u1", conversation.id, "问题一")

            store.renameConversation(conversation.id, "手动改名")
            assertEquals("手动改名", store.conversationsOnce().single().title)
            assertEquals(1, store.countMessages(conversation.id))

            db.aiChatDao().clearAll()
            assertTrue(store.conversationsOnce().isEmpty())
            assertEquals(0, store.countMessages(conversation.id))
        } finally {
            db.close()
        }
    }

    // ---------- 阶段 L：Token 用量落库 ----------

    @Test
    fun `有用量时写一行 没用量时不写假数据`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(app, AiDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val store = RoomAiChatStore(db)
            val conversation = store.createConversation("首页")

            store.appendAssistantMessage(
                id = "a1",
                conversationId = conversation.id,
                result = AgentResult(
                    answer = "有用量",
                    conclusions = emptyList(),
                    rounds = 1,
                    toolExecutions = emptyList(),
                    usage = TokenUsage(promptTokens = 120, completionTokens = 40, totalTokens = 160),
                    providerId = 3,
                    modelId = "deepseek-chat",
                    taskType = "daily_analysis"
                )
            )
            assertEquals(1, db.aiChatDao().countAllTokenUsage())

            // 验收要求：一条用量要能回答「哪个服务商、哪个模型、什么任务」
            val row = db.aiChatDao().tokenUsageOf(conversation.id).single()
            assertEquals("3", row.providerId)
            assertEquals("deepseek-chat", row.modelId)
            assertEquals("daily_analysis", row.taskType)
            assertEquals(120, row.inputTokens)
            assertEquals(40, row.outputTokens)
            assertTrue(row.requestedAt > 0)

            store.appendAssistantMessage(
                id = "a2",
                conversationId = conversation.id,
                result = AgentResult(
                    answer = "没用量",
                    conclusions = emptyList(),
                    rounds = 1,
                    toolExecutions = emptyList(),
                    usage = null
                )
            )
            // 上游没给 usage 就不插行，统计页宁可显示「没有数据」
            assertEquals(1, db.aiChatDao().countAllTokenUsage())

            // 非对话调用（识别）经记录器落同一张表，累计聚合两行一起算
            AiTokenUsageRecorder.record(
                dao = db.aiChatDao(),
                usage = TokenUsage(promptTokens = 80, completionTokens = 10, totalTokens = 90),
                providerId = 3,
                modelId = "glm-5.3-flash",
                taskType = "recognition"
            )
            // 只有 total 没拆分的不写行，不造输入/输出拆分
            AiTokenUsageRecorder.record(
                dao = db.aiChatDao(),
                usage = TokenUsage(promptTokens = null, completionTokens = null, totalTokens = 50),
                providerId = 3,
                modelId = "glm-5.3-flash",
                taskType = "recognition"
            )
            val totals = db.aiChatDao().observeTokenUsageTotals().first()
            assertEquals(2, totals.records)
            assertEquals(200L, totals.inputTokens)
            assertEquals(50L, totals.outputTokens)
            assertEquals(250L, totals.totalTokens)
            assertTrue(totals.hasData)
        } finally {
            db.close()
        }
    }
}
