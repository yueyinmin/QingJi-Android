package com.qingji.app.ai.agent

import com.qingji.app.ai.AiTool
import com.qingji.app.ai.ToolExecutor
import com.qingji.app.ai.ToolRegistry
import com.qingji.app.ai.event.AgentEvent
import com.qingji.app.data.local.entity.AiConfig
import com.qingji.app.data.remote.ai.AiProvider
import com.qingji.app.data.remote.ai.AiProviderCapabilities
import com.qingji.app.data.remote.ai.AiRequest
import com.qingji.app.data.remote.ai.AiResponse
import com.qingji.app.data.remote.ai.AiToolCall
import com.qingji.app.data.remote.ai.ConnectionResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * QJ-HEALTH-AGENT-V6.0 · 真实执行事件回归。
 *
 * 锁的是「进度不能编」：状态行必须由真实工具执行产生，
 * 没执行过工具就不能出现「正在读取…」。
 */
class QingJiAgentEventTest {

    private val config = AiConfig(
        provider = "test",
        baseUrl = "https://example.invalid/v1",
        textModel = "test-model",
        enabled = true
    )

    private fun readTool(name: String) = object : AiTool {
        override val name = name
        override val description = "$name 测试"
        override val parametersJson = "{}"
        override val readOnly = true
        override suspend fun execute(argumentsJson: String) =
            """{"tool":"$name","source":"FACT","data":{"ok":true}}"""
    }

    private class QueueProvider(private val responses: List<AiResponse>) : AiProvider {
        private var index = 0
        override suspend fun generate(request: AiRequest): AiResponse {
            val response = responses[index.coerceAtMost(responses.lastIndex)]
            index++
            return response
        }

        override suspend fun testConnection(
            config: AiConfig,
            key: String
        ): ConnectionResult = ConnectionResult(true, "ok", capabilities(config))

        override fun capabilities(config: AiConfig): AiProviderCapabilities =
            AiProviderCapabilities(chat = true, toolCalling = true, imageInput = false)
    }

    private val finalAnswer = """{"answer":"今天走了 8000 步。","conclusions":[]}"""

    @Test
    fun `工具执行会按真实顺序发出事件`() = runTest {
        val events = mutableListOf<AgentEvent>()
        val registry = ToolRegistry().apply { register(readTool("get_today_summary")) }
        val provider = QueueProvider(
            listOf(
                AiResponse(
                    content = "",
                    usage = null,
                    toolCalls = listOf(AiToolCall("call_1", "get_today_summary", """{"date":"2026-12-07"}"""))
                ),
                AiResponse(content = finalAnswer, usage = null, toolCalls = emptyList())
            )
        )
        val agent = QingJiAgent(
            provider = provider,
            registry = registry,
            executor = ToolExecutor(registry),
            onEvent = { events.add(it) }
        )

        val result = agent.run(
            AgentRequest(config = config, key = "k", question = "今天走了多少步", date = LocalDate.parse("2026-12-07"))
        )

        assertEquals("今天走了 8000 步。", result.answer)
        assertTrue(events.first() is AgentEvent.Planned)
        val started = events.filterIsInstance<AgentEvent.ToolStarted>()
        val completed = events.filterIsInstance<AgentEvent.ToolCompleted>()
        assertEquals(1, started.size)
        assertEquals("get_today_summary", started.first().name)
        assertEquals(1, completed.size)
        assertTrue(completed.first().ok)
        assertEquals("查今日记录中…", started.first().uiLabel()) // 头像下动态：按真实工具映射，不暴露工具名
        assertEquals("思考中…", completed.first().uiLabel()) // 查完回到模型下一轮，如实回思考
        assertTrue(events.last() is AgentEvent.Completed)
    }

    @Test
    fun `头像下动态文案按真实事件映射`() {
        assertEquals("思考中…", AgentEvent.RequestReceived.uiLabel())
        assertEquals("思考中…", AgentEvent.Planned(emptyList(), emptyList()).uiLabel())
        assertEquals("查训练记录中…", AgentEvent.ToolStarted("get_training_history", "c").uiLabel())
        assertEquals("查记录中…", AgentEvent.ToolStarted("unknown_tool", "c").uiLabel())
        assertEquals("生成中…", AgentEvent.Streaming.uiLabel())
        assertEquals("等你确认", AgentEvent.WaitingConfirmation("p1").uiLabel())
        assertEquals("", AgentEvent.Completed(1, 0).uiLabel())
    }

    @Test
    fun `没有工具调用时不会凭空发出工具事件`() = runTest {
        val events = mutableListOf<AgentEvent>()
        val registry = ToolRegistry().apply { register(readTool("get_today_summary")) }
        val agent = QingJiAgent(
            provider = QueueProvider(listOf(AiResponse(content = finalAnswer, usage = null, toolCalls = emptyList()))),
            registry = registry,
            executor = ToolExecutor(registry),
            onEvent = { events.add(it) }
        )

        agent.run(AgentRequest(config = config, key = "k", question = "你好", date = LocalDate.parse("2026-12-07")))

        assertTrue(events.filterIsInstance<AgentEvent.ToolStarted>().isEmpty())
        assertTrue(events.filterIsInstance<AgentEvent.ToolCompleted>().isEmpty())
        assertTrue(events.last() is AgentEvent.Completed)
    }

    @Test
    fun `工具失败也会如实发出失败事件`() = runTest {
        val events = mutableListOf<AgentEvent>()
        val failing = object : AiTool {
            override val name = "get_body_metrics"
            override val description = "失败工具"
            override val parametersJson = "{}"
            override val readOnly = true
            override suspend fun execute(argumentsJson: String): String = throw IllegalStateException("读库失败")
        }
        val registry = ToolRegistry().apply { register(failing) }
        val provider = QueueProvider(
            listOf(
                AiResponse(content = "", toolCalls = listOf(AiToolCall("c1", "get_body_metrics", "{}"))),
                AiResponse(content = finalAnswer)
            )
        )
        val agent = QingJiAgent(provider, registry, ToolExecutor(registry), onEvent = { events.add(it) })

        agent.run(AgentRequest(config = config, key = "k", question = "我体重多少", date = LocalDate.parse("2026-12-07")))

        val completed = events.filterIsInstance<AgentEvent.ToolCompleted>().single()
        assertEquals(false, completed.ok)
        assertEquals("思考中…", completed.uiLabel()) // 工具失败不单独播报，状态如实回到思考，最终结果里说明
    }
}
