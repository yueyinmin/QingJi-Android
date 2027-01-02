package com.qingji.app.data.remote.ai

import com.qingji.app.data.local.entity.AiConfig
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** v1.6.0 多协议原生 Provider：判定、请求映射、SSE 解析、错误分类。 */
class NativeProvidersTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        AiRateLimitGuard.clearForTest()
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    // ---------- 协议判定 ----------

    @Test
    fun protocol_officialHostsAndProviderNames() {
        assertEquals(
            AiProtocol.ANTHROPIC,
            AiProtocolResolver.infer("custom", "https://api.anthropic.com")
        )
        assertEquals(
            AiProtocol.GEMINI,
            AiProtocolResolver.infer("custom", "https://generativelanguage.googleapis.com/v1beta")
        )
        assertEquals(
            AiProtocol.ANTHROPIC,
            AiProtocolResolver.infer("anthropic", "https://proxy.example.com")
        )
        assertEquals(
            AiProtocol.ANTHROPIC,
            AiProtocolResolver.infer("claude", "")
        )
        assertEquals(
            AiProtocol.GEMINI,
            AiProtocolResolver.infer("gemini", "https://proxy.example.com")
        )
    }

    @Test
    fun protocol_aggregatorStaysOpenAiCompatible() {
        // 聚合站模型名叫 claude/gemini 也不误判原生协议
        assertEquals(
            AiProtocol.OPENAI_COMPATIBLE,
            AiProtocolResolver.infer("custom", "https://openrouter.ai/api/v1")
        )
        assertEquals(
            AiProtocol.OPENAI_COMPATIBLE,
            AiProtocolResolver.infer("siliconflow", "https://api.siliconflow.cn/v1")
        )
        assertEquals(
            AiProtocol.OPENAI_COMPATIBLE,
            AiProtocolResolver.infer("openai", "https://api.openai.com/v1")
        )
    }

    @Test
    fun factory_createsByProtocol() {
        assertTrue(
            AiProviderFactory.create(AiConfig(provider = "anthropic")) is AnthropicProvider
        )
        assertTrue(
            AiProviderFactory.create(AiConfig(provider = "gemini")) is GeminiProvider
        )
        assertTrue(
            AiProviderFactory.create(AiConfig(provider = "deepseek")) is OpenAiCompatibleProvider
        )
    }

    // ---------- Anthropic 映射 ----------

    private fun anthropicConfig() = AiConfig(
        provider = "anthropic",
        baseUrl = server.url("/").toString().trimEnd('/'),
        textModel = "claude-test",
        visionModel = "claude-test",
        enabled = true
    )

    @Test
    fun anthropic_endpointVariants() {
        assertEquals(
            "https://api.anthropic.com/v1/messages",
            AnthropicProvider.endpoint(AiConfig(baseUrl = "https://api.anthropic.com"))
        )
        assertEquals(
            "https://api.anthropic.com/v1/messages",
            AnthropicProvider.endpoint(AiConfig(baseUrl = "https://api.anthropic.com/v1/"))
        )
        assertEquals(
            "https://x.example/v1/messages",
            AnthropicProvider.endpoint(AiConfig(baseUrl = "https://x.example/v1/messages"))
        )
    }

    @Test
    fun anthropic_body_systemImageToolsAndToolResultMerge() {
        val request = AiRequest(
            config = anthropicConfig(),
            key = "k",
            messages = listOf(
                AiMessage.system("你是助手"),
                AiMessage.userImage("这是什么", "aGVsbG8=", "image/png"),
                AiMessage.assistantToolCalls(listOf(AiToolCall("toolu_1", "get_today", """{"d":"2027-01-02"}"""))),
                AiMessage.toolResult("toolu_1", "热量 100"),
                AiMessage.toolResult("toolu_2", "饮水 200")
            ),
            tools = listOf(AiToolDefinition("get_today", "查今日", """{"type":"object","properties":{}}""")),
            maxTokens = 1024
        )
        val body = JSONObject(AnthropicProvider.buildBodyJson(request, "claude-test", stream = false))
        assertEquals("你是助手", body.getString("system"))
        assertEquals(1024, body.getInt("max_tokens"))
        val messages = body.getJSONArray("messages")
        // user(图) / assistant(tool_use) / user(两个 tool_result 合并)
        assertEquals(3, messages.length())
        val imageBlock = messages.getJSONObject(0).getJSONArray("content").getJSONObject(1)
        assertEquals("image", imageBlock.getString("type"))
        assertEquals("image/png", imageBlock.getJSONObject("source").getString("media_type"))
        assertEquals("aGVsbG8=", imageBlock.getJSONObject("source").getString("data"))
        val toolUse = messages.getJSONObject(1).getJSONArray("content").getJSONObject(0)
        assertEquals("tool_use", toolUse.getString("type"))
        assertEquals("2027-01-02", toolUse.getJSONObject("input").getString("d"))
        val results = messages.getJSONObject(2).getJSONArray("content")
        assertEquals(2, results.length())
        assertEquals("toolu_1", results.getJSONObject(0).getString("tool_use_id"))
        assertEquals(
            "get_today",
            body.getJSONArray("tools").getJSONObject(0).getString("name")
        )
    }

    @Test
    fun anthropic_parseResponse_textToolUseUsage() {
        val raw = """
            {"id":"msg_1","type":"message","role":"assistant","model":"claude-test",
             "content":[{"type":"text","text":"查好了"},
                        {"type":"tool_use","id":"toolu_9","name":"get_today","input":{"d":"x"}}],
             "stop_reason":"tool_use","usage":{"input_tokens":10,"output_tokens":5}}
        """.trimIndent()
        val response = AnthropicProvider.parseAnthropicResponse(raw, "claude-test")
        assertEquals("查好了", response.content)
        assertEquals("tool_calls", response.finishReason)
        assertEquals(1, response.toolCalls.size)
        assertEquals("toolu_9", response.toolCalls[0].id)
        assertEquals(15, response.usage?.totalTokens)
    }

    @Test
    fun anthropic_sseParser_textToolAndCompleted() {
        val parser = AnthropicSseParser("claude-test")
        val events = mutableListOf<AiStreamEvent>()
        listOf(
            "event: message_start",
            """data: {"type":"message_start","message":{"usage":{"input_tokens":7,"output_tokens":1}}}""",
            "event: content_block_start",
            """data: {"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}""",
            "event: content_block_delta",
            """data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"你好"}}""",
            "event: content_block_stop",
            """data: {"type":"content_block_stop","index":0}""",
            "event: content_block_start",
            """data: {"type":"content_block_start","index":1,"content_block":{"type":"tool_use","id":"toolu_1","name":"get_today"}}""",
            "event: content_block_delta",
            """data: {"type":"content_block_delta","index":1,"delta":{"type":"input_json_delta","partial_json":"{\"d\":"}}""",
            "event: content_block_delta",
            """data: {"type":"content_block_delta","index":1,"delta":{"type":"input_json_delta","partial_json":"\"x\"}"}}""",
            "event: content_block_stop",
            """data: {"type":"content_block_stop","index":1}""",
            "event: message_delta",
            """data: {"type":"message_delta","delta":{"stop_reason":"tool_use"},"usage":{"output_tokens":9}}""",
            "event: message_stop",
            """data: {"type":"message_stop"}"""
        ).forEach { events += parser.feed(it) }
        events += parser.finish()
        assertEquals(AiStreamEvent.TextDelta("你好"), events[0])
        assertEquals(AiStreamEvent.ToolCallStarted("toolu_1", "get_today"), events[1])
        assertEquals(AiStreamEvent.ToolArgumentsDelta("toolu_1", """{"d":"""), events[2])
        assertEquals(AiStreamEvent.ToolArgumentsDelta("toolu_1", """"x"}"""), events[3])
        assertEquals(AiStreamEvent.ToolCallCompleted("toolu_1"), events[4])
        val completed = events[5] as AiStreamEvent.Completed
        assertEquals("tool_calls", completed.finishReason)
        assertEquals(7, completed.usage?.promptTokens)
        assertEquals(9, completed.usage?.completionTokens)
    }

    @Test
    fun anthropic_generate_sendsNativeHeaders() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"type":"message","model":"claude-test","content":[{"type":"text","text":"好"}],""" +
                    """"stop_reason":"end_turn","usage":{"input_tokens":3,"output_tokens":1}}"""
            )
        )
        val response = AnthropicProvider().generate(
            AiRequest(anthropicConfig(), "secret", listOf(AiMessage.user("hi")))
        )
        assertEquals("好", response.content)
        val recorded = server.takeRequest()
        assertEquals("/v1/messages", recorded.path)
        assertEquals("secret", recorded.getHeader("x-api-key"))
        assertEquals("2023-06-01", recorded.getHeader("anthropic-version"))
    }

    // ---------- Gemini 映射 ----------

    private fun geminiConfig() = AiConfig(
        provider = "gemini",
        baseUrl = server.url("/v1beta").toString().trimEnd('/'),
        textModel = "gemini-test",
        visionModel = "gemini-test",
        enabled = true
    )

    @Test
    fun gemini_endpointVariants() {
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent",
            GeminiProvider.endpoint(
                AiConfig(baseUrl = "https://generativelanguage.googleapis.com/v1beta"),
                "gemini-2.5-flash", stream = false
            )
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:streamGenerateContent?alt=sse",
            GeminiProvider.endpoint(
                AiConfig(baseUrl = "https://generativelanguage.googleapis.com/v1beta"),
                "models/gemini-2.5-flash", stream = true
            )
        )
    }

    @Test
    fun gemini_body_systemImageToolsAndSchemaSanitize() {
        val request = AiRequest(
            config = geminiConfig(),
            key = "k",
            messages = listOf(
                AiMessage.system("你是助手"),
                AiMessage.userImage("这是什么", "aGVsbG8=", "image/png"),
                AiMessage.assistantToolCalls(
                    listOf(AiToolCall("gemini:get_today:0", "get_today", """{"d":"x"}"""))
                ),
                AiMessage.toolResult("gemini:get_today:0", "热量 100")
            ),
            tools = listOf(
                AiToolDefinition(
                    "get_today", "查今日",
                    """{"type":"object","additionalProperties":false,"properties":{"d":{"type":"string"}}}"""
                )
            ),
            forceJsonObject = true
        )
        val body = JSONObject(GeminiProvider.buildBodyJson(request, stream = false))
        assertEquals(
            "你是助手",
            body.getJSONObject("systemInstruction").getJSONArray("parts")
                .getJSONObject(0).getString("text")
        )
        val contents = body.getJSONArray("contents")
        assertEquals(3, contents.length())
        val inline = contents.getJSONObject(0).getJSONArray("parts").getJSONObject(1)
        assertEquals("image/png", inline.getJSONObject("inlineData").getString("mimeType"))
        val functionCall = contents.getJSONObject(1).getJSONArray("parts")
            .getJSONObject(0).getJSONObject("functionCall")
        assertEquals("get_today", functionCall.getString("name"))
        val functionResponse = contents.getJSONObject(2).getJSONArray("parts")
            .getJSONObject(0).getJSONObject("functionResponse")
        assertEquals("get_today", functionResponse.getString("name"))
        assertEquals(
            "热量 100",
            functionResponse.getJSONObject("response").getString("result")
        )
        val params = body.getJSONArray("tools").getJSONObject(0)
            .getJSONArray("functionDeclarations").getJSONObject(0)
            .getJSONObject("parameters")
        assertTrue(!params.has("additionalProperties"))
        // 带工具不强开 JSON 模式
        assertTrue(!body.getJSONObject("generationConfig").has("responseMimeType"))
    }

    @Test
    fun gemini_parseResponse_textFunctionCallUsage() {
        val raw = """
            {"candidates":[{"content":{"role":"model","parts":[
              {"text":"查好了"},
              {"functionCall":{"name":"get_today","args":{"d":"x"}}}]},
              "finishReason":"STOP"}],
             "usageMetadata":{"promptTokenCount":10,"candidatesTokenCount":5,"totalTokenCount":15},
             "modelVersion":"gemini-test"}
        """.trimIndent()
        val response = GeminiProvider.parseGeminiResponse(raw, "gemini-test")
        assertEquals("查好了", response.content)
        assertEquals("tool_calls", response.finishReason)
        assertEquals("gemini:get_today:0", response.toolCalls[0].id)
        assertEquals(15, response.usage?.totalTokens)
    }

    @Test
    fun gemini_sseParser_textFunctionCallCompleted() {
        val parser = GeminiSseParser("gemini-test")
        val events = mutableListOf<AiStreamEvent>()
        listOf(
            """data: {"candidates":[{"content":{"parts":[{"text":"你"}]}}]}""",
            """data: {"candidates":[{"content":{"parts":[{"thought":true,"text":"思考"},{"text":"好"}]}}]}""",
            """data: {"candidates":[{"content":{"parts":[{"functionCall":{"name":"get_today","args":{"d":"x"}}}]},"finishReason":"STOP"}],""" +
                """"usageMetadata":{"promptTokenCount":4,"candidatesTokenCount":6,"totalTokenCount":10}}"""
        ).forEach { events += parser.feed(it) }
        events += parser.finish()
        assertEquals(AiStreamEvent.TextDelta("你"), events[0])
        assertEquals(AiStreamEvent.TextDelta("好"), events[1])
        assertEquals(AiStreamEvent.ToolCallStarted("gemini:get_today:0", "get_today"), events[2])
        assertTrue(events[3] is AiStreamEvent.ToolArgumentsDelta)
        assertEquals(AiStreamEvent.ToolCallCompleted("gemini:get_today:0"), events[4])
        val completed = events[5] as AiStreamEvent.Completed
        assertEquals("tool_calls", completed.finishReason)
        assertEquals(10, completed.usage?.totalTokens)
    }

    @Test
    fun gemini_stream_sendsNativeEndpointAndKeyHeader() = runTest {
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .setBody(
                    "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"好\"}]}," +
                        "\"finishReason\":\"STOP\"}]}\n\n"
                )
        )
        val events = GeminiProvider().stream(
            AiRequest(geminiConfig(), "secret", listOf(AiMessage.user("hi")))
        ).toList()
        assertEquals(AiStreamEvent.TextDelta("好"), events[0])
        assertTrue(events[1] is AiStreamEvent.Completed)
        val recorded = server.takeRequest()
        assertEquals(
            "/v1beta/models/gemini-test:streamGenerateContent?alt=sse",
            recorded.path
        )
        assertEquals("secret", recorded.getHeader("x-goog-api-key"))
    }

    // ---------- 错误分类 ----------

    @Test
    fun nativeErrorMapping_byStatusAndType() {
        assertTrue(
            mapNativeHttpError(
                401, """{"type":"error","error":{"type":"authentication_error","message":"x"}}""",
                "claude-test"
            ) is AiError.InvalidApiKey
        )
        assertTrue(
            mapNativeHttpError(
                404, """{"error":{"code":404,"message":"not found","status":"NOT_FOUND"}}""",
                "gemini-test"
            ) is AiError.ModelNotFound
        )
        assertTrue(
            mapNativeHttpError(429, """{"error":{"status":"RESOURCE_EXHAUSTED"}}""", "m", 30)
                is AiError.RateLimited
        )
        assertTrue(
            mapNativeHttpError(529, """{"error":{"type":"overloaded_error"}}""", "m")
                is AiError.ProviderOverloaded
        )
        assertTrue(
            mapNativeHttpError(
                400, """{"error":{"type":"invalid_request_error","message":"credit balance too low"}}""",
                "m"
            ) is AiError.InsufficientBalance
        )
        assertTrue(
            mapNativeHttpError(503, """{"error":{"status":"UNAVAILABLE"}}""", "m")
                is AiError.ModelUnavailable
        )
        // 用户提示不带服务商原文
        val configError = mapNativeHttpError(
            400, """{"error":{"message":"secret upstream detail"}}""", "m"
        )
        assertTrue(configError.message.orEmpty().contains("secret").not())
    }
}
