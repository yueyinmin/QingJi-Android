package com.qingji.app.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qingji.app.domain.AiDailyLimit
import com.qingji.app.ai.model.CapabilityState
import com.qingji.app.ai.model.ModelCapabilities
import com.qingji.app.ai.model.ModelCapabilityStore
import com.qingji.app.ai.model.ModelGateway
import com.qingji.app.ai.model.ModelRequirement
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.local.entity.AiConfig
import com.qingji.app.data.remote.AiException
import com.qingji.app.data.remote.ai.AiError
import com.qingji.app.data.remote.ai.AiProvider
import com.qingji.app.data.remote.ai.AiRequest
import com.qingji.app.data.remote.ai.AiResponse
import com.qingji.app.data.remote.ai.OpenAiCompatibleProvider
import java.net.SocketTimeoutException
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlin.reflect.KClass
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * QJ-MODEL-GATEWAY-VERIFICATION-V3 · Gate C 结构化错误分类
 *
 * 真 HTTP（MockWebServer）+ 真 Provider + 真 Room：
 * 每种错误验证「错误类型 / 是否切换候选 / 是否重试 / 是否写能力状态 / 是否计额度」。
 */
@RunWith(RobolectricTestRunner::class)
class RecognitionErrorClassificationTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var serverA: MockWebServer
    private lateinit var serverB: MockWebServer
    private lateinit var store: ModelCapabilityStore
    private val date: LocalDate = LocalDate.parse("2026-12-17")

    @Before
    fun setUp() {
        ModelGateway.resetSharedHealthForTest(); AiDailyLimit.resetHttpForTest()
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries().build()
        serverA = MockWebServer().apply { start() }
        serverB = MockWebServer().apply { start() }
        store = ModelCapabilityStore(context)
        store.clear(1); store.clear(2); store.clear(3)
    }

    @After
    fun tearDown() {
        serverA.shutdown(); serverB.shutdown(); db.close()
    }

    private fun config(id: Int, server: MockWebServer, model: String = "model-$id") = AiConfig(
        id = id,
        displayName = "svc-$id",
        provider = "custom",
        baseUrl = server.url("/v1").toString(),
        textModel = model,
        visionModel = "vision-$model",
        enabled = true,
        dailyLimit = 100,
        timeoutSec = 30
    )

    private fun configUrl(id: Int, url: String) = AiConfig(
        id = id,
        displayName = "svc-$id",
        provider = "custom",
        baseUrl = url,
        textModel = "model-$id",
        visionModel = "vision-model-$id",
        enabled = true,
        dailyLimit = 100,
        timeoutSec = 30
    )

    private fun okBody(content: String = recognitionContent(), finishReason: String = "stop") =
        org.json.JSONObject().apply {
            put("choices", org.json.JSONArray().put(
                org.json.JSONObject().apply {
                    put("message", org.json.JSONObject().put("role", "assistant").put("content", content))
                    put("finish_reason", finishReason)
                }
            ))
        }.toString()

    private fun recognitionContent() =
        """{"meal_type":"lunch","items":[{"name":"米饭","grams":150,"kcal":174,"protein_g":4,"carb_g":39,"fat_g":1,"confidence":0.9}],"advice":"","need_clarify":false}"""

    private fun saveConfigs(vararg configs: AiConfig) = runBlocking {
        configs.forEach { db.aiConfigDao().save(it) }
    }

    private fun repo(
        apiProvider: AiProvider = OpenAiCompatibleProvider(),
        apiKeyReader: (Int) -> String = { id -> "test-key-$id" }
    ) = QingJiRepository(
        context = context,
        dbOverride = db,
        aiProvider = apiProvider,
        modelGateway = ModelGateway(store),
        apiKeyReader = apiKeyReader
    )

    private class CountingProvider(private val delegate: AiProvider) : AiProvider {
        var calls = 0
        override suspend fun generate(request: AiRequest): AiResponse {
            calls++
            return delegate.generate(request)
        }
        override suspend fun testConnection(config: AiConfig, key: String) =
            delegate.testConnection(config, key)
        override fun capabilities(config: AiConfig) = delegate.capabilities(config)
    }

    private fun assertFailure(result: Result<*>, expected: KClass<out AiError>): AiError {
        assertTrue("应失败，实际=$result", result.isFailure)
        val e = result.exceptionOrNull()
        assertTrue("应保留 legacy AiException 兼容：$e", e is AiException)
        val ai = (e as AiException).aiError
        assertNotNull("新网关链路必须携带结构化 aiError", ai)
        assertTrue(
            "期望 ${expected.simpleName}，实际 ${ai!!::class.simpleName}(${ai.message})",
            expected.isInstance(ai)
        )
        return ai
    }

    private fun count(table: String): Int =
        db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM `$table`").use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }

    private fun assertNoBusinessWrites() {
        assertEquals(0, count("usage_stat"))
        assertEquals(0, count("recognition_task"))
        assertEquals(0, count("recognition_candidate"))
        assertEquals(0, count("food_log"))
    }

    @Test
    fun `HTTP401映射InvalidApiKey不切换不重试不写能力不扣额度`() = runBlocking {
        saveConfigs(config(1, serverA), config(2, serverB))
        serverA.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"invalid key"}"""))
        serverB.enqueue(MockResponse().setBody(okBody()))

        val result = repo().recognizeText("米饭", date)
        val error = assertFailure(result, AiError.InvalidApiKey::class)
        assertEquals(false, error.retryable)
        assertEquals(1, serverA.requestCount)
        assertEquals("401 不应切换备用", 0, serverB.requestCount)
        assertEquals("失败不得写能力状态", null, store.load(config(1, serverA)))
        assertNoBusinessWrites()
    }

    @Test
    fun `HTTP403映射InvalidApiKey不切换`() = runBlocking {
        saveConfigs(config(1, serverA), config(2, serverB))
        serverA.enqueue(MockResponse().setResponseCode(403).setBody("""{"error":"forbidden"}"""))
        serverB.enqueue(MockResponse().setBody(okBody()))

        val result = repo().recognizeText("米饭", date)
        // 403 是 Key 无权限/配对问题（v1.5.9 真机日志三类区分），
        // 归 InvalidApiKey 而非笼统 Configuration；仍不切换备用。
        assertFailure(result, AiError.InvalidApiKey::class)
        assertEquals(1, serverA.requestCount)
        assertEquals(0, serverB.requestCount)
        assertNoBusinessWrites()
    }

    @Test
    fun `HTTP404切备用成功并明示首选可能填错`() = runBlocking {
        saveConfigs(config(1, serverA), config(2, serverB))
        serverA.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":"model not found"}"""))
        serverB.enqueue(MockResponse().setBody(okBody()))

        val result = repo().recognizeText("米饭", date)
        assertTrue("404 应切备用成功：${result.exceptionOrNull()?.message}", result.isSuccess)
        assertEquals(1, serverA.requestCount)
        assertEquals("备用应被调用一次", 1, serverB.requestCount)
        val advice = result.getOrThrow().advice
        assertTrue("候选卡须明示首选可能填错：$advice", advice.contains("首选模型可能填错"))
        assertTrue("须明示最终备用模型：$advice", advice.contains("model-2"))
    }

    @Test
    fun `HTTP404无备用映射ModelNotFound`() = runBlocking {
        saveConfigs(config(1, serverA))
        serverA.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":"model not found"}"""))

        val result = repo().recognizeText("米饭", date)
        val error = assertFailure(result, AiError.ModelNotFound::class)
        assertEquals("model-1", (error as AiError.ModelNotFound).model)
        assertEquals(1, serverA.requestCount)
        assertNoBusinessWrites()
    }

    @Test
    fun `硅基流动400code20012归类模型不存在并切备用`() = runBlocking {
        saveConfigs(config(1, serverA), config(2, serverB))
        serverA.enqueue(
            MockResponse().setResponseCode(400)
                .setBody("""{"code":20012,"message":"Model does not exist. Please check it carefully.","data":null}""")
        )
        serverB.enqueue(MockResponse().setBody(okBody()))

        val result = repo().recognizeText("米饭", date)
        assertTrue("20012 应切备用成功：${result.exceptionOrNull()?.message}", result.isSuccess)
        assertEquals(1, serverA.requestCount)
        assertEquals(1, serverB.requestCount)
        assertTrue(
            "候选卡须明示首选可能填错：${result.getOrThrow().advice}",
            result.getOrThrow().advice.contains("首选模型可能填错")
        )
    }

    @Test
    fun `HTTP408映射Timeout传输层限一次重试且允许切换备用`() = runBlocking {
        saveConfigs(config(1, serverA))
        // OkHttp 对 408 会内部重试一次（有界）；每次重试都要有响应，避免 MockWebServer 空队列阻塞
        serverA.enqueue(MockResponse().setResponseCode(408).setBody("""{"error":"timeout"}"""))
        serverA.enqueue(MockResponse().setResponseCode(408).setBody("""{"error":"timeout"}"""))
        val single = repo().recognizeText("米饭", date)
        val error = assertFailure(single, AiError.Timeout::class)
        assertEquals(true, error.retryable)
        assertEquals("408 最多一次传输层重试，不得无限重发", 2, serverA.requestCount)
        assertNoBusinessWrites()

        // 加备用后 408 切换到备用并成功
        saveConfigs(config(2, serverB))
        serverA.enqueue(MockResponse().setResponseCode(408).setBody("""{"error":"timeout"}"""))
        serverA.enqueue(MockResponse().setResponseCode(408).setBody("""{"error":"timeout"}"""))
        serverB.enqueue(MockResponse().setBody(okBody()))
        val switched = repo().recognizeText("米饭", date)
        assertTrue("408 应允许切换备用：${switched.exceptionOrNull()?.message}", switched.isSuccess)
        assertEquals(1, serverB.requestCount)
    }

    @Test
    fun `HTTP429映射RateLimited不立即重试且允许切换备用`() = runBlocking {
        saveConfigs(config(1, serverA))
        serverA.enqueue(
            MockResponse().setResponseCode(429).setHeader("Retry-After", "7")
                .setBody("""{"error":"rate limited"}""")
        )
        val single = repo().recognizeText("米饭", date)
        val error = assertFailure(single, AiError.RateLimited::class)
        assertEquals(7L, (error as AiError.RateLimited).retryAfterSec)
        assertEquals("限流不在同一候选内立刻重试", 1, serverA.requestCount)
        assertNoBusinessWrites()

        saveConfigs(config(2, serverB))
        serverA.enqueue(MockResponse().setResponseCode(429).setBody("""{"error":"rate limited"}"""))
        serverB.enqueue(MockResponse().setBody(okBody()))
        val switched = repo().recognizeText("米饭", date)
        assertTrue("429 应允许切换备用：${switched.exceptionOrNull()?.message}", switched.isSuccess)
        assertEquals(1, serverB.requestCount)
    }

    @Test
    fun `HTTP5xx映射ModelUnavailable快失败重试一次且允许切换备用`() = runBlocking {
        saveConfigs(config(1, serverA))
        repeat(2) { serverA.enqueue(MockResponse().setResponseCode(503).setBody("""{"error":"unavailable"}""")) }
        val single = repo().recognizeText("米饭", date)
        val error = assertFailure(single, AiError.ModelUnavailable::class)
        assertEquals(true, error.retryable)
        assertEquals("5xx 快失败在同一候选内重试一次", 2, serverA.requestCount)
        assertNoBusinessWrites()

        // 备用成功：首选 2 次 503 后切到备用
        saveConfigs(config(2, serverB))
        serverA.enqueue(MockResponse().setResponseCode(500).setBody("""{"error":"boom"}"""))
        serverA.enqueue(MockResponse().setResponseCode(500).setBody("""{"error":"boom"}"""))
        serverB.enqueue(MockResponse().setBody(okBody()))
        val switched = repo().recognizeText("米饭", date)
        assertTrue("5xx 应允许切换备用：${switched.exceptionOrNull()?.message}", switched.isSuccess)
        assertEquals(1, serverB.requestCount)
    }

    @Test
    fun `HTTP402映射InsufficientBalance不切换`() = runBlocking {
        saveConfigs(config(1, serverA), config(2, serverB))
        serverA.enqueue(MockResponse().setResponseCode(402).setBody("""{"error":"no balance"}"""))
        serverB.enqueue(MockResponse().setBody(okBody()))

        val result = repo().recognizeText("米饭", date)
        assertFailure(result, AiError.InsufficientBalance::class)
        assertEquals(1, serverA.requestCount)
        assertEquals(0, serverB.requestCount)
        assertNoBusinessWrites()
    }

    @Test
    fun `网络连接失败映射Network快失败重试一次且允许切换备用`() = runBlocking {
        val client = OkHttpClient.Builder()
            .retryOnConnectionFailure(false)
            .connectTimeout(300, TimeUnit.MILLISECONDS)
            .readTimeout(300, TimeUnit.MILLISECONDS)
            .build()
        val counting = CountingProvider(OpenAiCompatibleProvider(clientFactory = { client }))
        saveConfigs(configUrl(1, "http://127.0.0.1:1/v1"))
        val single = repo(counting).recognizeText("米饭", date)
        assertFailure(single, AiError.Network::class)
        assertEquals("网络快失败在同一候选内重试一次", 2, counting.calls)
        assertNoBusinessWrites()

        saveConfigs(config(2, serverB))
        serverB.enqueue(MockResponse().setBody(okBody()))
        val switched = repo(OpenAiCompatibleProvider(clientFactory = { client }))
            .recognizeText("米饭", date)
        assertTrue("网络失败应允许切换备用：${switched.exceptionOrNull()?.message}", switched.isSuccess)
        assertEquals(1, serverB.requestCount)
    }

    @Test
    fun `连接超时异常映射Timeout且不自动重试`() = runBlocking {
        val timeoutClient = OkHttpClient.Builder()
            .retryOnConnectionFailure(false)
            .addInterceptor { throw SocketTimeoutException("connect timed out") }
            .build()
        val counting = CountingProvider(OpenAiCompatibleProvider(clientFactory = { timeoutClient }))
        saveConfigs(configUrl(1, "http://127.0.0.1:1/v1"))

        val result = repo(counting).recognizeText("米饭", date)
        assertFailure(result, AiError.Timeout::class)
        assertEquals("连接超时不立即重发", 1, counting.calls)
        assertNoBusinessWrites()
    }

    @Test
    fun `读取超时映射Timeout且不自动重试`() = runBlocking {
        val readTimeoutClient = OkHttpClient.Builder()
            .retryOnConnectionFailure(false)
            .readTimeout(150, TimeUnit.MILLISECONDS)
            .build()
        saveConfigs(config(1, serverA))
        serverA.enqueue(MockResponse().setHeadersDelay(2, TimeUnit.SECONDS).setBody(okBody()))

        val result = repo(OpenAiCompatibleProvider(clientFactory = { readTimeoutClient }))
            .recognizeText("米饭", date)
        assertFailure(result, AiError.Timeout::class)
        assertEquals("读取超时不立即重发", 1, serverA.requestCount)
        assertNoBusinessWrites()
    }

    @Test
    fun `JSON格式错误不重试不切换候选`() = runBlocking {
        saveConfigs(config(1, serverA), config(2, serverB))
        serverA.enqueue(MockResponse().setBody("{not-json"))
        serverB.enqueue(MockResponse().setBody(okBody()))

        val result = repo().recognizeText("米饭", date)
        assertFailure(result, AiError.InvalidResponse::class)
        assertEquals("JSON 格式错误不重试", 1, serverA.requestCount)
        assertEquals("JSON 格式错误不切换", 0, serverB.requestCount)
        assertEquals(null, store.load(config(1, serverA)))
        assertNoBusinessWrites()
    }

    @Test
    fun `解析器失败映射InvalidResponse不重试不切换`() = runBlocking {
        saveConfigs(config(1, serverA), config(2, serverB))
        serverA.enqueue(MockResponse().setBody(okBody("不是JSON")))
        serverB.enqueue(MockResponse().setBody(okBody()))

        val result = repo().recognizeText("米饭", date)
        assertFailure(result, AiError.InvalidResponse::class)
        assertEquals("解析失败不重试", 1, serverA.requestCount)
        assertEquals("解析失败不切换", 0, serverB.requestCount)
        assertNoBusinessWrites()
    }

    @Test
    fun `HTTP413图片过大映射ImageTooLarge不切换不重试`() = runBlocking {
        saveConfigs(config(1, serverA), config(2, serverB))
        serverA.enqueue(MockResponse().setResponseCode(413).setBody("""{"error":"payload too large"}"""))
        serverB.enqueue(MockResponse().setBody(okBody()))

        val result = repo().recognizeImages(listOf("AAAA"), date)
        val error = assertFailure(result, AiError.ImageTooLarge::class)
        assertEquals(false, error.retryable)
        assertEquals(1, serverA.requestCount)
        assertEquals(0, serverB.requestCount)
        assertNoBusinessWrites()
    }

    @Test
    fun `图片数量超过上限明确失败且不发请求`() = runBlocking {
        saveConfigs(config(1, serverA))
        serverA.enqueue(MockResponse().setBody(okBody()))

        val result = repo().recognizeImages(listOf("A", "B", "C", "D"), date)
        assertTrue(result.isFailure)
        val msg = result.exceptionOrNull()?.message.orEmpty()
        assertTrue("应明确提示数量上限：$msg", msg.contains("最多识别 3 张"))
        assertEquals("超限不得发出请求", 0, serverA.requestCount)
        assertNoBusinessWrites()
    }

    @Test
    fun `无多图候选明确提示能力不足不静默降级单图`() = runBlocking {
        saveConfigs(config(1, serverA))
        store.save(
            config(1, serverA),
            ModelCapabilities(
                text = true, streaming = true, jsonOutput = true, imageInput = true, verifiedAt = 1L,
                states = mapOf(
                    ModelRequirement.IMAGE_INPUT to CapabilityState.SUPPORTED,
                    ModelRequirement.JSON_OUTPUT to CapabilityState.SUPPORTED,
                    ModelRequirement.MULTI_IMAGE_INPUT to CapabilityState.UNSUPPORTED
                )
            )
        )
        serverA.enqueue(MockResponse().setBody(okBody()))

        val multi = repo().recognizeImages(listOf("A", "B"), date)
        val error = assertFailure(multi, AiError.CapabilityMissing::class)
        assertTrue("提示应包含多图输入：${error.message}", error.message.orEmpty().contains("多图输入"))
        assertEquals("无多图候选不得发单图降级请求", 0, serverA.requestCount)
        assertNoBusinessWrites()

        // 同一配置执行单图任务仍允许（单图只要求 IMAGE_INPUT）
        val single = repo().recognizeImages(listOf("A"), date)
        assertTrue("单图任务不应被多图能力缺失影响：${single.exceptionOrNull()?.message}", single.isSuccess)
        assertEquals(1, serverA.requestCount)
    }

    @Test
    fun `API Key缺失路由阶段明确失败不发请求`() = runBlocking {
        saveConfigs(config(1, serverA))
        serverA.enqueue(MockResponse().setBody(okBody()))

        val result = repo(apiKeyReader = { "" }).recognizeText("米饭", date)
        val error = assertFailure(result, AiError.Configuration::class)
        assertTrue("提示应包含 API Key：${error.message}", error.message.orEmpty().contains("API Key"))
        assertEquals(0, serverA.requestCount)
        assertNoBusinessWrites()
    }

    @Test
    fun `单日额度已满明确失败不发请求不重复计数`() = runBlocking {
        saveConfigs(config(1, serverA).copy(dailyLimit = 1))
        db.usageStatDao().increment(AiDailyLimit.callDate(), "ai")
        serverA.enqueue(MockResponse().setBody(okBody()))

        val result = repo().recognizeText("米饭", date)
        val error = assertFailure(result, AiError.QuotaExceeded::class)
        assertTrue("提示应说明上限：${error.message}", error.message.orEmpty().contains("上限"))
        assertEquals(0, serverA.requestCount)
        assertEquals("额度不应重复增加", 1, count("usage_stat"))
    }
}
