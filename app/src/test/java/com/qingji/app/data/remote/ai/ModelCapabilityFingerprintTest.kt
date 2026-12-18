package com.qingji.app.data.remote.ai

import com.qingji.app.data.local.entity.AiConfig
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * QJ-DEEP-AUDIT-REPAIR-V1 · 批次 A Gate 1
 *
 * 模型能力缓存的配置指纹与 UNKNOWN ≠ UNSUPPORTED 语义。
 * 用 MockWebServer 提供真实 HTTP 响应，不依赖外网、不伪造模型返回。
 */
class ModelCapabilityFingerprintTest {

    private lateinit var server: MockWebServer
    private lateinit var baseUrl: String

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        baseUrl = server.url("/v1").toString().trimEnd('/')
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun enqueueOk() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("""{"choices":[{"message":{"role":"assistant","content":"ok"},"finish_reason":"stop"}]}""")
        )
    }

    private fun config(
        id: Int = 1,
        url: String = baseUrl,
        text: String = "model-a",
        vision: String = "vision-a",
        speech: String = ""
    ) = AiConfig(
        id = id,
        baseUrl = url,
        textModel = text,
        visionModel = vision,
        speechModel = speech,
        provider = "custom",
        enabled = true
    )

    private fun okProvider() = OpenAiCompatibleProvider(
        clientFactory = { OkHttpClient.Builder().build() }
    )

    private fun cacheOf(p: OpenAiCompatibleProvider): Map<*, *> =
        OpenAiCompatibleProvider::class.java
            .getDeclaredField("capabilityCache").apply { isAccessible = true }
            .get(p) as Map<*, *>

    @Test
    fun `未验证配置的 vision 能力是 NOT_TESTED 而不是 UNSUPPORTED`() {
        val p = OpenAiCompatibleProvider()
        val caps = p.capabilities(config(vision = ""))
        assertEquals(VisionCapabilityStatus.NOT_TESTED, caps.imageInputStatus)
        assertEquals(0L, caps.verifiedAt)
    }

    @Test
    fun `文本模型变化后旧能力验证结果失效`() = runBlocking {
        val p = okProvider()
        enqueueOk(); p.testConnection(config(text = "model-a"), "key")
        enqueueOk(); p.testConnection(config(text = "model-b"), "key")
        assertEquals(2, cacheOf(p).size)
    }

    @Test
    fun `Base URL 规范化后等价不产生两条缓存`() = runBlocking {
        val p = okProvider()
        // 只让 host 大小写不同并补尾斜杠：规范化后应视为同一配置
        val hostUpper = baseUrl.replace("localhost", "LOCALHOST") + "/"
        enqueueOk(); p.testConnection(config(url = baseUrl), "key")
        enqueueOk(); p.testConnection(config(url = hostUpper), "key")
        assertEquals(1, cacheOf(p).size)
    }

    @Test
    fun `configId 不同即使 URL 与模型相同也各自缓存`() = runBlocking {
        val p = okProvider()
        enqueueOk(); p.testConnection(config(id = 1), "key")
        enqueueOk(); p.testConnection(config(id = 2), "key")
        assertEquals(2, cacheOf(p).size)
    }

    @Test
    fun `speechModel 变化会让能力缓存失效`() = runBlocking {
        val p = okProvider()
        enqueueOk(); p.testConnection(config(speech = "asr-1"), "key")
        enqueueOk(); p.testConnection(config(speech = "asr-2"), "key")
        assertEquals(2, cacheOf(p).size)
    }

    @Test
    fun `缓存标识不含 API Key`() = runBlocking {
        val p = okProvider()
        enqueueOk(); p.testConnection(config(), "super-secret-key-value")
        val keys = cacheOf(p).keys.joinToString(" ") { it.toString() }
        assertFalse(keys.contains("super-secret"))
        assertTrue(keys.contains("localhost") || keys.contains("127.0.0.1"))
    }

    @Test
    fun `临时网络失败不会把 vision 能力永久标为不支持`() = runBlocking {
        val unreachable = "http://127.0.0.1:1/v1"
        val p = OpenAiCompatibleProvider(
            clientFactory = { OkHttpClient.Builder().build() }
        )
        val result = p.testConnection(config(url = unreachable), "key")
        assertFalse(result.success)
        val caps = p.capabilities(config(url = unreachable))
        assertNotEquals(VisionCapabilityStatus.UNSUPPORTED, caps.imageInputStatus)
        assertEquals(0L, caps.verifiedAt)
    }
}
