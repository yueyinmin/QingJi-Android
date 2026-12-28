package com.qingji.app.data.remote.ai

import com.qingji.app.data.local.entity.AiConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * 流式 response_format：默认带 json_object、400/422 按 (baseUrl,model)
 * 降级记忆、仅真发成功记 SUPPORTED、EOF 无 DONE 且无 finish 抛中断。
 */
class OpenAiStreamFallbackTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        OpenAiCompatibleProvider.resetResponseFormatMemoryForTest()
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
        OpenAiCompatibleProvider.resetResponseFormatMemoryForTest()
    }

    private fun config() = AiConfig(
        provider = "custom",
        baseUrl = server.url("/v1").toString(),
        textModel = "text-model",
        visionModel = "vision-model",
        timeoutSec = 120,
        enabled = true
    )

    private fun jsonRequest() = AiRequest(
        config = config(),
        key = "secret-key",
        messages = listOf(AiMessage.user("识别这餐")),
        forceJsonObject = true,
        disableThinking = true
    )

    private fun sseDone(content: String = "{\\\"items\\\":[]}") = """
        data: {"choices":[{"delta":{"content":"$content"},"finish_reason":null}]}

        data: {"choices":[{"delta":{},"finish_reason":"stop"}]}

        data: [DONE]

    """.trimIndent()

    private fun key() =
        OpenAiCompatibleProvider.responseFormatKey(config(), "text-model")

    @Test
    fun stream_forceJson_sendsResponseFormatAndRecordsSupported() = runTest {
        server.enqueue(
            MockResponse().setHeader("Content-Type", "text/event-stream")
                .setBody(sseDone())
        )
        val events = OpenAiCompatibleProvider().stream(jsonRequest()).toList()
        assertTrue(events.any { it is AiStreamEvent.Completed })
        val body = JSONObject(server.takeRequest(2, TimeUnit.SECONDS)!!.body.readUtf8())
        assertEquals(
            "json_object",
            body.getJSONObject("response_format").getString("type")
        )
        assertEquals(
            OpenAiCompatibleProvider.ResponseFormatSupport.SUPPORTED,
            OpenAiCompatibleProvider.responseFormatSupport(key())
        )
    }

    @Test
    fun stream_422ResponseFormat_downgradesAndRemembersUnsupported() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(422)
                .setBody("""{"error":{"message":"response_format not supported"}}""")
        )
        server.enqueue(
            MockResponse().setHeader("Content-Type", "text/event-stream")
                .setBody(sseDone())
        )
        val events = OpenAiCompatibleProvider().stream(jsonRequest()).toList()
        assertTrue(events.any { it is AiStreamEvent.Completed })
        val first = JSONObject(server.takeRequest(2, TimeUnit.SECONDS)!!.body.readUtf8())
        val second = JSONObject(server.takeRequest(2, TimeUnit.SECONDS)!!.body.readUtf8())
        assertTrue(first.has("response_format"))
        assertFalse(second.has("response_format"))
        assertEquals(
            OpenAiCompatibleProvider.ResponseFormatSupport.UNSUPPORTED,
            OpenAiCompatibleProvider.responseFormatSupport(key())
        )

        // 下一次直接不带，不再先吃一个 422
        server.enqueue(
            MockResponse().setHeader("Content-Type", "text/event-stream")
                .setBody(sseDone())
        )
        OpenAiCompatibleProvider().stream(jsonRequest()).toList()
        val third = JSONObject(server.takeRequest(2, TimeUnit.SECONDS)!!.body.readUtf8())
        assertFalse(third.has("response_format"))
    }

    @Test
    fun stream_activeCancel_doesNotFailWithStreamInterrupted() {
        // 服务端迟迟不回，收集方主动取消：不得收到 Failed(StreamInterrupted)。
        server.enqueue(
            MockResponse().setHeader("Content-Type", "text/event-stream")
                .setHeadersDelay(10, TimeUnit.SECONDS)
                .setBody(sseDone())
        )
        val events = java.util.Collections.synchronizedList(mutableListOf<AiStreamEvent>())
        runBlocking<Unit> {
            val job = launch(Dispatchers.Default) {
                OpenAiCompatibleProvider().stream(jsonRequest()).collect { events += it }
            }
            server.takeRequest(5, TimeUnit.SECONDS)
            job.cancel()
            withTimeout(10_000) { job.join() }
        }
        assertFalse(
            events.filterIsInstance<AiStreamEvent.Failed>()
                .any { it.error is AiError.StreamInterrupted }
        )
        assertTrue(events.filterIsInstance<AiStreamEvent.Failed>().isEmpty())
    }

    @Test
    fun stream_eofWithoutDoneOrFinish_isStreamInterrupted() = runTest {
        server.enqueue(
            MockResponse().setHeader("Content-Type", "text/event-stream")
                .setBody(
                    "data: {\"choices\":[{\"delta\":{\"content\":\"半截\"}," +
                        "\"finish_reason\":null}]}\n\n"
                )
        )
        val events = OpenAiCompatibleProvider().stream(jsonRequest()).toList()
        assertFalse(events.any { it is AiStreamEvent.Completed })
        val failed = events.filterIsInstance<AiStreamEvent.Failed>()
        assertEquals(1, failed.size)
        assertTrue(failed[0].error is AiError.StreamInterrupted)
        // 没真发成功，不记 SUPPORTED
        assertEquals(
            OpenAiCompatibleProvider.ResponseFormatSupport.UNKNOWN,
            OpenAiCompatibleProvider.responseFormatSupport(key())
        )
    }

    @Test
    fun stream_eofWithFinishWithoutDone_completes() = runTest {
        server.enqueue(
            MockResponse().setHeader("Content-Type", "text/event-stream")
                .setBody(
                    "data: {\"choices\":[{\"delta\":{\"content\":\"好\"}," +
                        "\"finish_reason\":\"stop\"}]}\n\n"
                )
        )
        val events = OpenAiCompatibleProvider().stream(jsonRequest()).toList()
        assertTrue(events.any { it is AiStreamEvent.Completed })
    }

    @Test
    fun streamClient_callTimeout180s() {
        val client = OpenAiCompatibleProvider.streamClient(
            OpenAiCompatibleProvider.defaultClient(config())
        )
        assertEquals(180_000, client.callTimeoutMillis)
    }

    @Test
    fun downgradeField_pureLogic() {
        // 错误点名 stream_options 先丢它，不误伤 response_format
        assertEquals(
            "stream_options",
            OpenAiCompatibleProvider.downgradeField(
                400, "unknown field stream_options",
                includeFormat = true, includeUsage = true,
                attempt = 0, modelNotExist = false
            )
        )
        // 通用字段错误两个可选字段一次全丢、只重发一趟，不再逐个试
        assertEquals(
            setOf("response_format", "stream_options"),
            OpenAiCompatibleProvider.downgradeFields(
                422, "unknown field",
                includeFormat = true, includeUsage = true,
                attempt = 0, modelNotExist = false
            )
        )
        // 已降级重发过一趟就不再降级（与截断重试共享预算）
        assertEquals(
            null,
            OpenAiCompatibleProvider.downgradeField(
                400, "unknown parameter",
                includeFormat = false, includeUsage = true,
                attempt = 1, modelNotExist = false
            )
        )
        // 模型不存在不降级；非 400/422 不降级
        assertEquals(
            null,
            OpenAiCompatibleProvider.downgradeField(
                400, "model does not exist",
                includeFormat = true, includeUsage = true,
                attempt = 0, modelNotExist = true
            )
        )
        assertEquals(
            null,
            OpenAiCompatibleProvider.downgradeField(
                500, "boom",
                includeFormat = true, includeUsage = true,
                attempt = 0, modelNotExist = false
            )
        )
        // 带工具不带 response_format
        assertFalse(
            OpenAiCompatibleProvider.shouldIncludeResponseFormat(
                forceJsonObject = true, hasTools = true,
                support = OpenAiCompatibleProvider.ResponseFormatSupport.UNKNOWN
            )
        )
    }
}
