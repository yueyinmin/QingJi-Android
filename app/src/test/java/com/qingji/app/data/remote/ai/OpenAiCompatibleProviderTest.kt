package com.qingji.app.data.remote.ai

import com.qingji.app.data.remote.ai.VisionCapabilityStatus

import com.qingji.app.data.local.entity.AiConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class OpenAiCompatibleProviderTest {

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

    private fun config(timeoutSec: Int = 5) = AiConfig(
        provider = "custom",
        baseUrl = server.url("/v1").toString(),
        textModel = "text-model",
        visionModel = "vision-model",
        timeoutSec = timeoutSec,
        enabled = true
    )

    private fun successBody(content: String = "你好，这是 AI 回复") = """
        {
          "choices": [
            {"message": {"role": "assistant", "content": "$content"}}
          ],
          "usage": {"prompt_tokens": 12, "completion_tokens": 8, "total_tokens": 20}
        }
    """.trimIndent()

    private fun simpleRequest(cfg: AiConfig = config()) = AiRequest(
        config = cfg,
        key = "secret-key",
        messages = listOf(
            AiMessage.system("只回答事实"),
            AiMessage.user("你好")
        )
    )

    @Test
    fun generate_plainText_sendsExpectedRequestAndParsesUsage() = runTest {
        server.enqueue(MockResponse().setBody(successBody()))

        val response = OpenAiCompatibleProvider().generate(simpleRequest())

        assertEquals("你好，这是 AI 回复", response.content)
        assertEquals("text-model", response.model)
        assertEquals(12, response.usage?.promptTokens)
        assertEquals(8, response.usage?.completionTokens)
        assertEquals(20, response.usage?.totalTokens)

        val recorded = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("/v1/chat/completions", recorded.path)
        assertEquals("Bearer secret-key", recorded.getHeader("Authorization"))
        val body = JSONObject(recorded.body.readUtf8())
        assertEquals("text-model", body.getString("model"))
        assertEquals(0.2, body.getDouble("temperature"), 0.0)
        assertFalse(body.has("response_format"))
        val messages = body.getJSONArray("messages")
        assertEquals("system", messages.getJSONObject(0).getString("role"))
        assertEquals("只回答事实", messages.getJSONObject(0).getString("content"))
    }

    @Test
    fun generate_imageMessage_usesVisionModelAndImageUrlPart() = runTest {
        server.enqueue(MockResponse().setBody(successBody("识别完成")))

        val request = AiRequest(
            config = config(),
            key = "secret-key",
            messages = listOf(AiMessage.userImage("识别这份食物", "QUJD", "image/png"))
        )
        val response = OpenAiCompatibleProvider().generate(request)

        assertEquals("识别完成", response.content)
        assertEquals("vision-model", response.model)

        val body = JSONObject(server.takeRequest(2, TimeUnit.SECONDS)!!.body.readUtf8())
        assertEquals("vision-model", body.getString("model"))
        val parts = body.getJSONArray("messages").getJSONObject(0).getJSONArray("content")
        assertEquals("text", parts.getJSONObject(0).getString("type"))
        assertEquals("image_url", parts.getJSONObject(1).getString("type"))
        assertEquals(
            "data:image/png;base64,QUJD",
            parts.getJSONObject(1).getJSONObject("image_url").getString("url")
        )
    }

    @Test
    fun generate_responseFormatFallback_retriesOnceWithoutField() = runTest {
        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error":"response_format unsupported"}"""))
        server.enqueue(MockResponse().setBody(successBody()))

        var reportedModel = ""
        val provider = OpenAiCompatibleProvider(onResponseFormatFallback = { reportedModel = it })
        val request = simpleRequest().copy(forceJsonObject = true)

        val response = provider.generate(request)

        assertEquals("你好，这是 AI 回复", response.content)
        assertEquals("text-model", reportedModel)
        assertEquals(2, server.requestCount)

        val first = JSONObject(server.takeRequest(2, TimeUnit.SECONDS)!!.body.readUtf8())
        val second = JSONObject(server.takeRequest(2, TimeUnit.SECONDS)!!.body.readUtf8())
        assertTrue(first.has("response_format"))
        assertFalse(second.has("response_format"))
    }

    @Test
    fun generate_responseFormatUnsupported_rememberedAcrossCalls() = runTest {
        // 首次 400 降级后记住：第二次识别直接不带 response_format，不再串行双请求。
        server.enqueue(MockResponse().setResponseCode(400).setBody("{\"error\":\"response_format unsupported\"}"))
        server.enqueue(MockResponse().setBody(successBody()))
        server.enqueue(MockResponse().setBody(successBody()))

        val provider = OpenAiCompatibleProvider()
        val request = simpleRequest().copy(forceJsonObject = true)
        provider.generate(request)
        provider.generate(request)

        assertEquals(3, server.requestCount)
        server.takeRequest(2, TimeUnit.SECONDS)
        server.takeRequest(2, TimeUnit.SECONDS)
        val third = JSONObject(server.takeRequest(2, TimeUnit.SECONDS)!!.body.readUtf8())
        assertFalse(third.has("response_format"))
    }

    @Test
    fun defaultClient_sharedAcrossCallsForConnectionReuse() {
        val cfg = config()
        assertTrue(
            OpenAiCompatibleProvider.defaultClient(cfg) ===
                OpenAiCompatibleProvider.defaultClient(cfg)
        )
    }

    @Test
    fun generate_401_throwsInvalidApiKey() = runTest {
        server.enqueue(MockResponse().setResponseCode(401).setBody("unauthorized"))

        try {
            OpenAiCompatibleProvider().generate(simpleRequest())
            fail("Expected AiError.InvalidApiKey")
        } catch (e: AiError.InvalidApiKey) {
            assertEquals("INVALID_API_KEY", e.code)
            assertFalse(e.retryable)
        }
    }

    @Test
    fun generate_429_throwsRateLimitedWithRetryAfter() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(429)
                .setHeader("Retry-After", "7")
                .setBody("""{"error":"slow down"}""")
        )

        try {
            OpenAiCompatibleProvider().generate(simpleRequest())
            fail("Expected AiError.RateLimited")
        } catch (e: AiError.RateLimited) {
            assertEquals(7L, e.retryAfterSec)
            assertTrue(e.retryable)
        }
    }

    @Test
    fun generate_404_throwsModelNotFound() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(404)
                .setBody("""{"error":{"code":"model_not_found","message":"model not found"}}""")
        )
        try {
            OpenAiCompatibleProvider().generate(simpleRequest())
            fail("Expected AiError.ModelNotFound")
        } catch (e: AiError.ModelNotFound) {
            assertEquals("MODEL_NOT_FOUND", e.code)
            assertEquals("text-model", e.model)
            assertTrue("可换备用候选", e.retryable)
            assertTrue(e.message.orEmpty().contains("可能填错"))
        }
    }

    @Test
    fun stream_429_failedRateLimitedWithRetryAfter() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(429)
                .setHeader("Retry-After", "9")
                .setBody("""{"error":{"code":"1302","message":"rate limit"}}""")
        )
        val events = OpenAiCompatibleProvider().stream(simpleRequest()).toList()
        val failed = events.filterIsInstance<AiStreamEvent.Failed>().single()
        val error = failed.error
        assertTrue("流式 429 应映射 RateLimited：$error", error is AiError.RateLimited)
        assertEquals(9L, (error as AiError.RateLimited).retryAfterSec)
    }

    @Test
    fun stream_sseErrorEvent_classifiedLikeHttp() = runTest {
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .setBody(
                    "data: {\"error\":{\"code\":\"429\",\"message\":\"too many requests\"}}\n\n"
                )
        )
        val events = OpenAiCompatibleProvider().stream(simpleRequest()).toList()
        val failed = events.filterIsInstance<AiStreamEvent.Failed>().single()
        assertTrue(
            "SSE error 429 应映射 RateLimited：${failed.error}",
            failed.error is AiError.RateLimited
        )
    }

    @Test
    fun generate_5xx_throwsModelUnavailable() = runTest {
        server.enqueue(MockResponse().setResponseCode(503).setBody("service unavailable"))

        try {
            OpenAiCompatibleProvider().generate(simpleRequest())
            fail("Expected AiError.ModelUnavailable")
        } catch (e: AiError.ModelUnavailable) {
            assertEquals("MODEL_UNAVAILABLE", e.code)
            assertTrue(e.retryable)
        }
    }

    @Test
    fun generate_timeout_throwsTimeout() = runTest {
        server.enqueue(
            MockResponse()
                .setBody(successBody())
                .setBodyDelay(800, TimeUnit.MILLISECONDS)
        )
        val fastClient = OkHttpClient.Builder()
            .readTimeout(200, TimeUnit.MILLISECONDS)
            .build()
        val provider = OpenAiCompatibleProvider(clientFactory = { fastClient })

        try {
            provider.generate(simpleRequest())
            fail("Expected AiError.Timeout")
        } catch (e: AiError.Timeout) {
            assertEquals("TIMEOUT", e.code)
            assertTrue(e.retryable)
        }
    }

    @Test
    fun generate_plainTextResponse_isAllowedWhenJsonNotForced() = runTest {
        server.enqueue(MockResponse().setBody("这是一段普通分析回复"))

        val response = OpenAiCompatibleProvider().generate(simpleRequest())

        assertEquals("这是一段普通分析回复", response.content)
        assertNull(response.usage)
    }

    @Test
    fun generate_invalidJson_throwsInvalidResponse() = runTest {
        server.enqueue(MockResponse().setBody("{not-json"))

        try {
            OpenAiCompatibleProvider().generate(simpleRequest().copy(forceJsonObject = true))
            fail("Expected AiError.InvalidResponse")
        } catch (e: AiError.InvalidResponse) {
            assertEquals("INVALID_RESPONSE", e.code)
            assertFalse(e.retryable)
        }
    }

    @Test
    fun generate_disconnect_throwsNetworkError() = runTest {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))

        try {
            OpenAiCompatibleProvider().generate(simpleRequest())
            fail("Expected AiError.Network")
        } catch (e: AiError.Network) {
            assertEquals("NETWORK", e.code)
            assertTrue(e.retryable)
        }
    }

    @Test
    fun generate_cancellation_stopsRequest() = runBlocking {
        server.enqueue(
            MockResponse()
                .setBody(successBody())
                .setBodyDelay(1500, TimeUnit.MILLISECONDS)
        )
        val provider = OpenAiCompatibleProvider()

        val job = launch(Dispatchers.Default) {
            provider.generate(simpleRequest())
        }
        delay(100)
        job.cancelAndJoin()

        assertTrue(job.isCancelled)
    }

    @Test
    fun testConnection_success_doesNotDeclareVisionWithoutVisionTest() = runTest {
        server.enqueue(MockResponse().setBody(successBody("ok")))
        val provider = OpenAiCompatibleProvider()
        val cfg = config()

        val result = provider.testConnection(cfg, "secret-key")

        assertTrue(result.success)
        assertTrue(result.capabilities.chat)
        assertFalse(result.capabilities.imageInput)
        assertEquals(VisionCapabilityStatus.NOT_TESTED, result.capabilities.imageInputStatus)
        assertTrue(result.capabilities.streaming)
        assertTrue(result.capabilities.toolCalling)
        assertTrue(result.capabilities.streamingToolCalling)
        assertTrue(provider.capabilities(cfg).chat)
    }

    @Test
    fun testConnection_failure_returnsNoneCapabilities() = runTest {
        server.enqueue(MockResponse().setResponseCode(403).setBody("forbidden"))
        val provider = OpenAiCompatibleProvider()
        val cfg = config()

        val result = provider.testConnection(cfg, "bad-key")

        assertFalse(result.success)
        assertFalse(result.capabilities.chat)
        assertFalse(provider.capabilities(cfg).chat)
    }

    @Test
    fun generate_missingBaseUrl_throwsConfigurationError() = runTest {
        val cfg = config().copy(baseUrl = "")
        try {
            OpenAiCompatibleProvider().generate(simpleRequest(cfg))
            fail("Expected AiError.Configuration")
        } catch (e: AiError.Configuration) {
            assertEquals("CONFIGURATION", e.code)
        }
    }

    @Test
    fun stream_textEmitsTextDeltasAndCompleted() = runTest {
        val sse = """
            data: {"choices":[{"delta":{"content":"你"},"finish_reason":null}]}

            data: {"choices":[{"delta":{"content":"好"},"finish_reason":null}]}

            data: {"choices":[{"delta":{},"finish_reason":"stop"}],"usage":null}

            data: {"choices":[],"usage":{"prompt_tokens":10,"completion_tokens":2,"total_tokens":12}}

            data: [DONE]

        """.trimIndent()
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .setBody(sse)
        )

        val events = OpenAiCompatibleProvider().stream(simpleRequest()).toList()

        assertEquals(
            listOf("你", "好"),
            events.filterIsInstance<AiStreamEvent.TextDelta>().map { it.text }
        )
        val completed = events.filterIsInstance<AiStreamEvent.Completed>()
        assertEquals(1, completed.size)
        assertEquals(12, completed[0].usage?.totalTokens)
        // P1-2：finish_reason 透传，不再在流式侧丢掉
        assertEquals("stop", completed[0].finishReason)

        val body = JSONObject(server.takeRequest(2, TimeUnit.SECONDS)!!.body.readUtf8())
        assertTrue(body.getBoolean("stream"))
        // 不带 include_usage，流式末尾就没有 usage 块，token 永远记不上
        assertTrue(body.getJSONObject("stream_options").getBoolean("include_usage"))
    }

    @Test
    fun stream_providerRejectsStreamOptions_retriesWithoutIt() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(400)
                .setBody("""{"error":{"message":"unknown field stream_options"}}""")
        )
        val sse = """
            data: {"choices":[{"delta":{"content":"降级成功"},"finish_reason":"stop"}]}

            data: [DONE]

        """.trimIndent()
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .setBody(sse)
        )

        val events = OpenAiCompatibleProvider().stream(simpleRequest()).toList()

        assertEquals(
            listOf("降级成功"),
            events.filterIsInstance<AiStreamEvent.TextDelta>().map { it.text }
        )
        assertTrue(events.any { it is AiStreamEvent.Completed })
        val first = JSONObject(server.takeRequest(2, TimeUnit.SECONDS)!!.body.readUtf8())
        val second = JSONObject(server.takeRequest(2, TimeUnit.SECONDS)!!.body.readUtf8())
        assertTrue(first.has("stream_options"))
        assertFalse(second.has("stream_options"))
    }

    @Test
    fun downgradeFields_bothMentioned_dropsBothAtOnce() {
        val dropping = OpenAiCompatibleProvider.downgradeFields(
            code = 422,
            errorBody = "unsupported response_format and stream_options",
            includeFormat = true,
            includeUsage = true,
            attempt = 0,
            modelNotExist = false
        )
        assertEquals(setOf("response_format", "stream_options"), dropping)
        // 只降级重发一次：第二趟不再降级
        assertTrue(
            OpenAiCompatibleProvider.downgradeFields(
                422, "unsupported response_format", true, true, 1, false
            ).isEmpty()
        )
    }

    @Test
    fun stream_bothFieldsRejected_oneResendWithoutBoth() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(400)
                .setBody(
                    """{"error":{"message":"unknown field response_format stream_options"}}"""
                )
        )
        val sse = """
            data: {"choices":[{"delta":{"content":"降级成功"},"finish_reason":"stop"}]}

            data: [DONE]

        """.trimIndent()
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .setBody(sse)
        )
        val events = OpenAiCompatibleProvider().stream(
            simpleRequest().copy(forceJsonObject = true, maxHttpAttempts = 2)
        ).toList()
        assertEquals(
            listOf("降级成功"),
            events.filterIsInstance<AiStreamEvent.TextDelta>().map { it.text }
        )
        // 只重发一趟，第二趟两个字段都不带
        assertEquals(2, server.requestCount)
        val first = JSONObject(server.takeRequest(2, TimeUnit.SECONDS)!!.body.readUtf8())
        val second = JSONObject(server.takeRequest(2, TimeUnit.SECONDS)!!.body.readUtf8())
        assertTrue(first.has("response_format") && first.has("stream_options"))
        assertFalse(second.has("response_format"))
        assertFalse(second.has("stream_options"))
    }

    @Test
    fun stream_httpBudgetExhausted_noDowngradeResend() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(400)
                .setBody(
                    """{"error":{"message":"unknown field response_format stream_options"}}"""
                )
        )
        // 共享预算只剩 1 趟（截断重试预留口径）：不再降级重发，
        // 错误以 Failed 事件交付
        val events = OpenAiCompatibleProvider().stream(
            simpleRequest().copy(forceJsonObject = true, maxHttpAttempts = 1)
        ).toList()
        assertTrue(events.any { it is AiStreamEvent.Failed })
        assertEquals(1, server.requestCount)
    }

    @Test
    fun generate_inputOutputTokenFields_parseAndSumTotal() = runTest {
        // Anthropic 风格网关：input_tokens/output_tokens 且不给 total
        server.enqueue(
            MockResponse().setBody(
                """{"choices":[{"message":{"role":"assistant","content":"好"}}],
                    "usage":{"input_tokens":30,"output_tokens":7}}"""
            )
        )

        val response = OpenAiCompatibleProvider().generate(simpleRequest())

        assertEquals(30, response.usage?.promptTokens)
        assertEquals(7, response.usage?.completionTokens)
        assertEquals(37, response.usage?.totalTokens)
    }

    @Test
    fun stream_toolCall_emitsStartArgumentsAndComplete() = runTest {
        val sse = """
            data: {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call_1","type":"function","function":{"name":"get_today_summary","arguments":"{\"date\""}}]},"finish_reason":null}]}

            data: {"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":":\"2026-11-25\"}"}}]},"finish_reason":"tool_calls"}]}

            data: [DONE]

        """.trimIndent()
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .setBody(sse)
        )

        val events = OpenAiCompatibleProvider().stream(simpleRequest()).toList()

        val started = events.filterIsInstance<AiStreamEvent.ToolCallStarted>()
        val deltas = events.filterIsInstance<AiStreamEvent.ToolArgumentsDelta>()
        val completed = events.filterIsInstance<AiStreamEvent.ToolCallCompleted>()
        assertEquals(1, started.size)
        assertEquals("call_1", started[0].callId)
        assertEquals("get_today_summary", started[0].name)
        assertEquals("{\"date\":\"2026-11-25\"}", deltas.joinToString("") { it.fragment })
        assertEquals(1, completed.size)
        assertEquals("call_1", completed[0].callId)
    }

    @Test
    fun stream_vendorVariant_messageAndNoSpace_isAccepted() = runTest {
        val sse = """
            : ping

            data:{"choices":[{"message":{"content":"变体回复"},"finish_reason":"stop"}]}

            data: [DONE]

        """.trimIndent()
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .setBody(sse)
        )

        val events = OpenAiCompatibleProvider().stream(simpleRequest()).toList()

        assertEquals(
            listOf("变体回复"),
            events.filterIsInstance<AiStreamEvent.TextDelta>().map { it.text }
        )
        assertTrue(events.any { it is AiStreamEvent.Completed })
    }

    @Test
    fun stream_errorEvent_emitsStructuredFailure() = runTest {
        val sse = """
            data: {"error":{"message":"model not found"}}

        """.trimIndent()
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .setBody(sse)
        )

        val events = OpenAiCompatibleProvider().stream(simpleRequest()).toList()
        val failed = events.filterIsInstance<AiStreamEvent.Failed>()

        assertEquals(1, failed.size)
        // v1.5.9：流内 error 与 HTTP 同步分类，model not found 归
        // ModelNotFound 以便网关切备用，不再一律 InvalidResponse
        assertTrue(failed[0].error is AiError.ModelNotFound)
        assertTrue(failed[0].error.message?.contains("可能填错") == true)
    }

    @Test
    fun stream_httpError_emitsFailedEvent() = runTest {
        server.enqueue(MockResponse().setResponseCode(401).setBody("unauthorized"))

        val events = OpenAiCompatibleProvider().stream(simpleRequest()).toList()

        val failed = events.filterIsInstance<AiStreamEvent.Failed>()
        assertEquals(1, failed.size)
        assertTrue(failed[0].error is AiError.InvalidApiKey)
    }

    @Test
    fun generate_withTools_sendsSchemaAndParsesToolCalls() = runTest {
        val toolResponse = """
            {
              "choices":[{"message":{"content":"","tool_calls":[
                {"id":"call_1","type":"function","function":{"name":"get_today_summary","arguments":"{\"date\":\"2026-11-25\"}"}}
              ]},"finish_reason":"tool_calls"}],
              "usage":{"prompt_tokens":20,"completion_tokens":5,"total_tokens":25}
            }
        """.trimIndent()
        server.enqueue(MockResponse().setBody(toolResponse))
        val tool = AiToolDefinition(
            name = "get_today_summary",
            description = "读取今日摘要",
            parametersJson = """{"type":"object","properties":{"date":{"type":"string"}},"required":["date"]}"""
        )
        val request = simpleRequest().copy(tools = listOf(tool), toolChoice = AiToolChoice.Required)

        val response = OpenAiCompatibleProvider().generate(request)

        assertEquals(1, response.toolCalls.size)
        assertEquals("call_1", response.toolCalls[0].id)
        assertEquals("get_today_summary", response.toolCalls[0].name)
        assertEquals("{\"date\":\"2026-11-25\"}", response.toolCalls[0].arguments)
        assertEquals("tool_calls", response.finishReason)
        assertEquals(20, response.usage?.promptTokens)

        val body = JSONObject(server.takeRequest(2, TimeUnit.SECONDS)!!.body.readUtf8())
        val sentTool = body.getJSONArray("tools").getJSONObject(0)
        assertEquals("function", sentTool.getString("type"))
        assertEquals(tool.name, sentTool.getJSONObject("function").getString("name"))
        assertEquals("required", body.getString("tool_choice"))
    }

    @Test
    fun generate_toolResultMessages_keepCallIdMapping() = runTest {
        server.enqueue(MockResponse().setBody(successBody()))
        val request = simpleRequest().copy(
            messages = listOf(
                AiMessage.assistantToolCalls(
                    listOf(AiToolCall("call_1", "get_today_summary", "{\"date\":\"2026-11-25\"}"))
                ),
                AiMessage.toolResult("call_1", "今日摄入 1800 千卡")
            )
        )

        OpenAiCompatibleProvider().generate(request)

        val messages = JSONObject(server.takeRequest(2, TimeUnit.SECONDS)!!.body.readUtf8())
            .getJSONArray("messages")
        assertEquals("assistant", messages.getJSONObject(0).getString("role"))
        assertEquals(
            "get_today_summary",
            messages.getJSONObject(0).getJSONArray("tool_calls").getJSONObject(0)
                .getJSONObject("function").getString("name")
        )
        assertEquals("tool", messages.getJSONObject(1).getString("role"))
        assertEquals("call_1", messages.getJSONObject(1).getString("tool_call_id"))
    }
    @Test
    fun testVisionConnection_sendsImageWithVisionModel() = runTest {
        server.enqueue(MockResponse().setBody(successBody("{\"items\":[{\"name\":\"牛肉面\"}]}")))
        val provider = OpenAiCompatibleProvider()
        val cfg = config()

        val result = provider.testVisionConnection(cfg, "secret-key", "QUJD", "image/jpeg")

        assertTrue(result.success)
        assertEquals(VisionCapabilityStatus.SUPPORTED, result.capabilities.imageInputStatus)
        val request = server.takeRequest()
        val body = request.body.readUtf8()
        assertTrue(body.contains("\"model\":\"vision-model\""))
        assertTrue(body.contains("data:image/jpeg;base64,QUJD"))
    }


    @Test
    fun truncationRetry_doublesAndCaps() {
        assertEquals(8192, OpenAiCompatibleProvider.truncationRetryMaxTokens(4096))
        assertEquals(4096, OpenAiCompatibleProvider.truncationRetryMaxTokens(null))
        assertEquals(8192, OpenAiCompatibleProvider.truncationRetryMaxTokens(8192))
    }

    @Test
    fun generate_disableThinking_glmSendsThinkingDisabled() = runTest {
        server.enqueue(MockResponse().setBody(successBody()))
        val cfg = config().copy(textModel = "glm-4.6")
        OpenAiCompatibleProvider().generate(
            simpleRequest(cfg).copy(maxTokens = 4096, disableThinking = true)
        )
        val body = server.takeRequest().body.readUtf8()
        assertTrue(body.contains("\"thinking\":{\"type\":\"disabled\"}"))
        assertTrue(body.contains("\"max_tokens\":4096"))
    }

    @Test
    fun generate_disableThinking_deepseekKimiDoubaoSendThinkingDisabled() = runTest {
        // 此前只覆盖 GLM/Qwen：DeepSeek/Kimi/豆包文字识别思考全程开启，
        // 是用户反馈「文字识别三分钟」的主因之一。
        for (model in listOf(
            "deepseek-chat", "moonshot/kimi-k2.6", "doubao-seed-1-6-251015"
        )) {
            server.enqueue(MockResponse().setBody(successBody()))
            val cfg = config().copy(textModel = model)
            OpenAiCompatibleProvider().generate(
                simpleRequest(cfg).copy(maxTokens = 2048, disableThinking = true)
            )
            val body = server.takeRequest().body.readUtf8()
            assertTrue(model, body.contains("\"thinking\":{\"type\":\"disabled\"}"))
        }
    }

    @Test
    fun generate_disableThinking_thinkingOnlyModelsSendNoThinkingParam() = runTest {
        // 思考不可关的型号发 disabled 可能整请求被拒，必须不发。
        for (model in listOf("kimi-k3", "deepseek-reasoner", "kimi-k2-thinking")) {
            server.enqueue(MockResponse().setBody(successBody()))
            val cfg = config().copy(textModel = model)
            OpenAiCompatibleProvider().generate(
                simpleRequest(cfg).copy(maxTokens = 2048, disableThinking = true)
            )
            val body = server.takeRequest().body.readUtf8()
            assertFalse(model, body.contains("\"thinking\""))
        }
    }

    @Test
    fun generate_recognitionThinkingParams_perVendor() = runTest {
        // MiniMax M3.1-Flash：思考不能关，快速识别 reasoning_effort=low，不传 thinking
        server.enqueue(MockResponse().setBody(successBody()))
        val minimax = config().copy(
            provider = "minimax", textModel = "MiniMax-M3.1-Flash",
            visionModel = "MiniMax-M3.1-Flash"
        )
        OpenAiCompatibleProvider().generate(
            simpleRequest(minimax).copy(disableThinking = true)
        )
        var body = JSONObject(server.takeRequest().body.readUtf8())
        assertEquals("MiniMax-M3.1-Flash", body.getString("model"))
        assertEquals("low", body.getString("reasoning_effort"))
        assertFalse(body.has("thinking"))

        // 硅基流动 GLM：快速识别 enable_thinking=false，不传智谱原生的 thinking/reasoning_effort
        server.enqueue(MockResponse().setBody(successBody()))
        val silicon = config().copy(
            provider = "siliconflow", textModel = "zai-org/GLM-5.3-Flash",
            visionModel = "zai-org/GLM-5.3-Flash"
        )
        OpenAiCompatibleProvider().generate(
            simpleRequest(silicon).copy(disableThinking = true)
        )
        body = JSONObject(server.takeRequest().body.readUtf8())
        assertEquals("zai-org/GLM-5.3-Flash", body.getString("model"))
        assertEquals(false, body.getBoolean("enable_thinking"))
        assertFalse(body.has("thinking"))
        assertFalse(body.has("reasoning_effort"))

        // 硅基流动深度识别：开思考 + budget 上限
        server.enqueue(MockResponse().setBody(successBody()))
        OpenAiCompatibleProvider().generate(
            simpleRequest(silicon).copy(disableThinking = true, deepRecognition = true)
        )
        body = JSONObject(server.takeRequest().body.readUtf8())
        assertEquals(true, body.getBoolean("enable_thinking"))
        assertEquals(4096, body.getInt("thinking_budget"))

        // Kimi K3：reasoning_effort=low，不传 thinking（传了会被拒）
        server.enqueue(MockResponse().setBody(successBody()))
        val kimi = config().copy(provider = "kimi", textModel = "kimi-k3", visionModel = "kimi-k3")
        OpenAiCompatibleProvider().generate(simpleRequest(kimi).copy(disableThinking = true))
        body = JSONObject(server.takeRequest().body.readUtf8())
        assertEquals("low", body.getString("reasoning_effort"))
        assertFalse(body.has("thinking"))

        // 通义千问：enable_thinking=false
        server.enqueue(MockResponse().setBody(successBody()))
        val qwen = config().copy(provider = "qwen", textModel = "qwen-plus", visionModel = "qwen3-vl-plus")
        OpenAiCompatibleProvider().generate(simpleRequest(qwen).copy(disableThinking = true))
        body = JSONObject(server.takeRequest().body.readUtf8())
        assertEquals(false, body.getBoolean("enable_thinking"))

        // 未知厂商未知模型：不传任何思考参数，防 400
        server.enqueue(MockResponse().setBody(successBody()))
        OpenAiCompatibleProvider().generate(simpleRequest().copy(disableThinking = true))
        body = JSONObject(server.takeRequest().body.readUtf8())
        assertFalse(body.has("thinking"))
        assertFalse(body.has("enable_thinking"))
        assertFalse(body.has("reasoning_effort"))
    }

    @Test
    fun nonStreamClient_capsTotalCallTimeAndConnect() {
        val cfg = config(timeoutSec = 30)
        val client = OpenAiCompatibleProvider.nonStreamClient(
            OpenAiCompatibleProvider.defaultClient(cfg), cfg
        )
        // 旧默认 30 秒对思考型模型太短，有效超时下限 90 秒
        assertEquals(90_000, client.callTimeoutMillis)
        assertEquals(10_000, client.connectTimeoutMillis)
        assertEquals(90_000, client.readTimeoutMillis)
    }

    @Test
    fun generate_glm53FlashRecognition_sendsLowReasoningEffort() = runTest {
        // 官方：glm-5.3-flash 强制思考、reasoning_effort 默认 max。
        // 此前识别不发 effort，简单一餐也按最深思考，非流式长时间无字节
        // 被断开报「连不上」。识别类（disableThinking）必须发 low。
        for (model in listOf("glm-5.3-flash", "glm-5.3-flashx", "zhipu/glm-5.3-flash", "glm-5.3", "glm-5.4")) {
            server.enqueue(MockResponse().setBody(successBody()))
            val cfg = config().copy(textModel = model)
            OpenAiCompatibleProvider().generate(
                simpleRequest(cfg).copy(maxTokens = 2048, disableThinking = true)
            )
            val body = JSONObject(server.takeRequest().body.readUtf8())
            assertEquals(model, "enabled", body.getJSONObject("thinking").getString("type"))
            assertEquals(model, "low", body.getString("reasoning_effort"))
            assertFalse(model, body.getJSONObject("thinking").has("clear_thinking"))
        }
    }

    @Test
    fun generate_glm53FlashChat_keepsDefaultReasoningDepth() = runTest {
        // 聊天（disableThinking=false）不降档：不发 reasoning_effort，
        // 保持官方默认 max 深度，避免识别优化误伤管家回答质量。
        server.enqueue(MockResponse().setBody(successBody()))
        val cfg = config().copy(textModel = "glm-5.3-flash")
        OpenAiCompatibleProvider().generate(simpleRequest(cfg))
        val body = JSONObject(server.takeRequest().body.readUtf8())
        assertEquals("enabled", body.getJSONObject("thinking").getString("type"))
        assertFalse(body.has("reasoning_effort"))
    }

    @Test
    fun generate_disconnect_messageNamesServerDrop() = runTest {
        // 此前所有 IOException 都只显示「连不上，请检查网络」，
        // 服务端中途断开与真没网无法区分。
        // OkHttp retryOnConnectionFailure 会自动重连一次，只排一个断连
        // 响应时第二趟可能拿到默认响应导致测试竞态；排两个确保真断。
        repeat(2) {
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        }
        try {
            OpenAiCompatibleProvider().generate(simpleRequest())
            fail("Expected AiError.Network")
        } catch (e: AiError.Network) {
            assertTrue(
                e.message.orEmpty(),
                listOf("中途断开", "连接异常", "连接被拒绝", "域名解析", "TLS")
                    .any { e.message.orEmpty().contains(it) }
            )
        }
    }

    @Test
    fun fastFailureRetry_onlyWhenAttemptWasFast() {
        // 慢断连（17 秒量级）重试只会翻倍等待；真快失败才重试。
        assertTrue(AiTokenBudget.shouldRetryFastFailure(800))
        assertTrue(AiTokenBudget.shouldRetryFastFailure(4_999))
        assertFalse(AiTokenBudget.shouldRetryFastFailure(5_000))
        assertFalse(AiTokenBudget.shouldRetryFastFailure(17_000))
    }

    @Test
    fun generate_disableThinking_unknownModelSendsNoThinkingParam() = runTest {
        server.enqueue(MockResponse().setBody(successBody()))
        OpenAiCompatibleProvider().generate(
            simpleRequest().copy(maxTokens = 4096, disableThinking = true)
        )
        val body = server.takeRequest().body.readUtf8()
        assertFalse(body.contains("thinking"))
    }

    @Test
    fun generate_recognition_usesStreamingAndCollectsContent() = runTest {
        // 识别走流式收集：reasoning delta 喂连接不断，正文拼回整包，
        // usage/finish 透传；请求体必须带 stream=true。
        val sse = """
            data: {"choices":[{"delta":{"reasoning_content":"想一想"},"finish_reason":null}]}

            data: {"choices":[{"delta":{"content":"{\"items\":[]}"},"finish_reason":null}]}

            data: {"choices":[{"delta":{},"finish_reason":"stop"}],"usage":{"prompt_tokens":10,"completion_tokens":20,"total_tokens":30}}

            data: [DONE]

        """.trimIndent()
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .setBody(sse)
        )
        val response = OpenAiCompatibleProvider().generate(
            simpleRequest().copy(maxTokens = 4096, disableThinking = true)
        )
        assertEquals("{\"items\":[]}", response.content)
        assertEquals("stop", response.finishReason)
        assertEquals(20, response.usage?.completionTokens)
        val body = JSONObject(server.takeRequest().body.readUtf8())
        assertTrue(body.getBoolean("stream"))
    }

    @Test
    fun stream_lengthFinishReason_isPassedThrough() = runTest {
        // P1-2：思考耗尽预算时上游以 finish_reason=length 收尾，
        // Completed 必须原样透传，上层才能翻倍重试而不是吞掉截断。
        val sse = """
            data: {"choices":[{"delta":{"content":"半截"},"finish_reason":null}]}

            data: {"choices":[{"delta":{},"finish_reason":"length"}]}

            data: [DONE]

        """.trimIndent()
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .setBody(sse)
        )

        val events = OpenAiCompatibleProvider().stream(
            simpleRequest().copy(maxTokens = 4096, disableThinking = true)
        ).toList()

        val completed = events.filterIsInstance<AiStreamEvent.Completed>()
        assertEquals(1, completed.size)
        assertEquals("length", completed[0].finishReason)

        val body = JSONObject(server.takeRequest(2, TimeUnit.SECONDS)!!.body.readUtf8())
        assertEquals(4096, body.getInt("max_tokens"))
    }

    @Test
    fun aiTokenBudget_retryDoublesCapsAndGlm4v() {
        assertEquals(4096, AiTokenBudget.DEFAULT_MAX_TOKENS)
        assertEquals(8192, AiTokenBudget.truncationRetryMaxTokens(4096, "glm-5.3-flash"))
        assertEquals(8192, AiTokenBudget.truncationRetryMaxTokens(8192, "glm-5.3-flash"))
        assertEquals(1024, AiTokenBudget.truncationRetryMaxTokens(4096, "glm-4v-flash"))
        assertTrue(AiTokenBudget.TRUNCATION_ERROR_MESSAGE.contains("截断"))
        assertTrue(AiTokenBudget.TRUNCATION_ERROR_MESSAGE.contains("Token 上限"))
    }

    @Test
    fun textRecognitionMaxTokens_shortInputCappedLongMenuFull() {
        assertEquals(2048, AiTokenBudget.textRecognitionMaxTokens(20))
        assertEquals(2048, AiTokenBudget.textRecognitionMaxTokens(120))
        assertEquals(3072, AiTokenBudget.textRecognitionMaxTokens(200))
        assertEquals(4096, AiTokenBudget.textRecognitionMaxTokens(800))
    }

    @Test
    fun cappedMaxTokens_glm4vHardCap1024() {
        val provider = OpenAiCompatibleProvider()
        assertEquals(1024, provider.cappedMaxTokens("glm-4v-flash", 8192))
        assertEquals(4096, provider.cappedMaxTokens("glm-4.6", 4096))
    }
    @Test
    fun streamError_429AndModelNotOpenAndKeyDistinguished() {
        val provider = OpenAiCompatibleProvider()
        // 智谱 429 流式：中文限流文案/1302 都归 RateLimited，不误报 Key
        assertTrue(
            provider.classifyStreamError("1302", "调用太频繁，请稍后再试", "glm-5.3-flash")
                is AiError.RateLimited
        )
        assertTrue(
            provider.classifyStreamError("", "请求过于频繁", "glm-5.3-flash")
                is AiError.RateLimited
        )
        // 豆包模型未开通：归 ModelNotFound，提示核对开通状态
        val notOpen = provider.classifyStreamError(
            "ModelNotOpen", "model_not_found account_id=1234567890", "doubao-seed-2-2-turbo-261215"
        )
        assertTrue(notOpen is AiError.ModelNotFound)
        // 服务端原文带账号标识，进 message 前已脱敏
        assertFalse(notOpen.message.orEmpty().contains("1234567890"))
        // 三类文案互不混淆
        assertTrue(AiError.RateLimited(30).message.orEmpty().contains("限流"))
        assertTrue(AiError.RateLimited(30).message.orEmpty().contains("30"))
        assertTrue(AiError.InvalidApiKey().message.orEmpty().contains("配对"))
    }
    @Test
    fun rateLimitedMessageKeepsStatusCodeAndRetryAfter() {
        val e = AiError.RateLimited(
            retryAfterSec = 42, httpStatus = 429, providerCode = "1302"
        )
        val msg = e.message.orEmpty()
        assertTrue(msg.contains("HTTP 429"))
        assertTrue(msg.contains("1302"))
        assertTrue(msg.contains("42"))
        // 额度耗尽明示查额度，不说稍后再试
        val quota = AiError.InsufficientBalance(providerCode = "1113", httpStatus = 429)
        assertTrue(quota.message.orEmpty().contains("智谱账号余额不足或没有资源包"))
        assertTrue(quota.message.orEmpty().contains("智谱控制台"))
        assertTrue(quota.message.orEmpty().contains("1113"))
        assertFalse(quota.retryable)
    }

    @Test
    fun quotaExhaustedNotMisreportedAsRateLimit() {
        val provider = OpenAiCompatibleProvider()
        assertTrue(provider.isQuotaExhausted("1113", "余额不足"))
        assertTrue(provider.isQuotaExhausted("", "insufficient_quota"))
        assertFalse(provider.isQuotaExhausted("1302", "调用太频繁"))
        assertEquals(
            "1302",
            provider.extractProviderCode("{\"error\":{\"code\":\"1302\",\"message\":\"x\"}}")
        )
        val streamQuota = provider.classifyStreamError("1113", "余额不足", "glm-5.3-flash")
        assertTrue(streamQuota is AiError.InsufficientBalance)
    }

    @Test
    fun rateLimitGuardBlocksRepeatWithinCooldown() {
        val now = 1_000_000L
        assertEquals(0L, AiRateLimitGuard.remainingSec("https://x/v1", "glm-5.3-flash", now))
        AiRateLimitGuard.mark("https://x/v1/", "GLM-5.3-Flash", 90, now)
        assertEquals(90L, AiRateLimitGuard.remainingSec("https://x/v1", "glm-5.3-flash", now))
        assertEquals(
            30L,
            AiRateLimitGuard.remainingSec("https://x/v1", "glm-5.3-flash", now + 60_000)
        )
        assertEquals(
            0L,
            AiRateLimitGuard.remainingSec("https://x/v1", "glm-5.3-flash", now + 91_000)
        )
        // 其它模型不受影响（备用候选可走）
        assertEquals(0L, AiRateLimitGuard.remainingSec("https://x/v1", "other", now))
        AiRateLimitGuard.clearForTest()
    }

    @Test
    fun testConnection429CooldownBlocksSecondClickWithoutHttp() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(429)
                .setHeader("Retry-After", "120")
                .setBody("{\"error\":{\"code\":\"1302\",\"message\":\"调用太频繁\"}}")
        )
        val provider = OpenAiCompatibleProvider()
        val first = provider.testConnection(config(), "key")
        assertFalse(first.success)
        assertTrue(first.message.contains("HTTP 429"))
        assertTrue(first.message.contains("1302"))
        assertTrue(first.message.contains("120"))
        // 冷却期内连点：不真发第二次请求，提示剩余时间
        val second = provider.testConnection(config(), "key")
        assertFalse(second.success)
        assertTrue(second.message.contains("不重复发送"))
        assertTrue(second.message.contains("秒后再试"))
        assertEquals(1, server.requestCount)
    }
}
