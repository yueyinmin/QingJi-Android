package com.qingji.app.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qingji.app.domain.AiDailyLimit
import com.qingji.app.ai.model.ModelGateway
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.local.entity.AiConfig
import com.qingji.app.data.remote.ai.AiProvider
import com.qingji.app.data.remote.ai.AiProviderCapabilities
import com.qingji.app.data.remote.ai.AiRequest
import com.qingji.app.data.remote.ai.AiResponse
import com.qingji.app.data.remote.ai.ConnectionResult
import com.qingji.app.data.remote.ai.OpenAiCompatibleProvider
import com.qingji.app.ui.viewmodel.RecognitionRequestGuard
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * QJ-MODEL-GATEWAY-VERIFICATION-V3 · Gate C 真实并发取消
 *
 * 真 MockWebServer + 真 OkHttp + 真 Room + 真 ModelGateway：
 * - 取消必须终止实际 HTTP Call（OkHttp EventListener.canceled 证据）；
 * - 取消后不切换备用模型、不继续截断重试、不写任务/候选/FoodLog、不计 AI 额度。
 */
@RunWith(RobolectricTestRunner::class)
class RecognitionCancellationRoomTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var serverA: MockWebServer
    private lateinit var serverB: MockWebServer
    private lateinit var serverC: MockWebServer
    private val canceledUrls = CopyOnWriteArrayList<String>()
    private val date: LocalDate = LocalDate.parse("2026-12-17")

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .retryOnConnectionFailure(false)
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .eventListener(object : EventListener() {
                override fun canceled(call: Call) {
                    canceledUrls.add(call.request().url.toString())
                }
            })
            .build()
    }

    private fun provider() = OpenAiCompatibleProvider(clientFactory = { httpClient })

    @Before
    fun setUp() {
        ModelGateway.resetSharedHealthForTest(); AiDailyLimit.resetHttpForTest()
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries().build()
        serverA = MockWebServer().apply { start() }
        serverB = MockWebServer().apply { start() }
        serverC = MockWebServer().apply { start() }
        canceledUrls.clear()
    }

    @After
    fun tearDown() {
        serverA.shutdown(); serverB.shutdown(); serverC.shutdown(); db.close()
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

    private fun repo(
        apiProvider: AiProvider = provider(),
        gateway: ModelGateway = ModelGateway()
    ) = QingJiRepository(
        context = context,
        dbOverride = db,
        aiProvider = apiProvider,
        modelGateway = gateway,
        apiKeyReader = { id -> "test-key-$id" }
    )

    private fun saveConfigs(vararg configs: AiConfig) = runBlocking {
        configs.forEach { db.aiConfigDao().save(it) }
    }

    private suspend fun awaitRequests(server: MockWebServer, count: Int) {
        withTimeout(8_000) {
            while (server.requestCount < count) delay(20)
        }
    }

    private fun count(table: String): Int =
        db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM `$table`").use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }

    private fun assertNoBusinessWrites() {
        assertEquals("不应创建识别任务", 0, count("recognition_task"))
        assertEquals("不应写入候选", 0, count("recognition_candidate"))
        assertEquals("不应写入 FoodLog", 0, count("food_log"))
        assertEquals("取消/失败不应计 AI 额度", 0, count("usage_stat"))
    }

    private fun wasCanceled(server: MockWebServer): Boolean =
        canceledUrls.any { it.contains(server.hostName) && it.contains(server.port.toString()) }

    @Test
    fun `场景A 主请求取消终止真实HTTP不切换备用且无迟到写入`() = runBlocking {
        saveConfigs(config(1, serverA), config(2, serverB))
        serverA.enqueue(MockResponse().setHeadersDelay(5, TimeUnit.SECONDS).setBody(okBody()))
        serverB.enqueue(MockResponse().setBody(okBody()))

        val deferred = async(Dispatchers.Default) {
            repo().recognizeText("中午吃了米饭", date)
        }
        awaitRequests(serverA, 1)
        deferred.cancel()
        val outcome = runCatching { deferred.await() }
        assertTrue("任务应处于取消状态", deferred.isCancelled)
        assertTrue("应抛出取消而非业务结果：${outcome.exceptionOrNull()}", outcome.exceptionOrNull() is CancellationException)

        delay(300)
        assertTrue("主请求的实际 HTTP Call 应被取消：$canceledUrls", wasCanceled(serverA))
        assertEquals("取消后不得切换备用模型", 0, serverB.requestCount)
        assertNoBusinessWrites()
    }

    @Test
    fun `场景B 截断重试期间取消不再发第三次请求`() = runBlocking {
        saveConfigs(config(1, serverA))
        // 第一次立即返回截断；第二次延迟挂起；若发出第三次则失败
        serverA.enqueue(MockResponse().setBody(okBody("{\"items\":[", finishReason = "length")))
        serverA.enqueue(MockResponse().setHeadersDelay(5, TimeUnit.SECONDS).setBody(okBody()))
        serverA.enqueue(MockResponse().setBody(okBody()))

        val deferred = async(Dispatchers.Default) {
            repo().recognizeText("中午吃了米饭", date)
        }
        awaitRequests(serverA, 2)
        deferred.cancel()
        val outcome = runCatching { deferred.await() }
        assertTrue(outcome.exceptionOrNull() is CancellationException)

        delay(300)
        assertTrue("截断重试的实际 HTTP Call 应被取消：$canceledUrls", wasCanceled(serverA))
        assertEquals("取消后不应再发下一次请求", 2, serverA.requestCount)
        assertNoBusinessWrites()
    }

    @Test
    fun `场景B2 截断后重试发出前已取消则不发起第二次请求`() = runBlocking {
        saveConfigs(config(1, serverA))
        serverA.enqueue(MockResponse().setBody(okBody("{\"items\":[", finishReason = "length")))
        serverA.enqueue(MockResponse().setBody(okBody()))
        val delegate = provider()
        // 第一次真实 HTTP 返回截断后立刻取消当前协程（模拟用户恰好在重试前退出）
        val cancelAfterFirst = object : AiProvider {
            var calls = 0
            override suspend fun generate(request: AiRequest): AiResponse {
                calls++
                val response = delegate.generate(request)
                if (calls == 1) currentCoroutineContext()[Job]?.cancel()
                return response
            }
            override suspend fun testConnection(config: AiConfig, key: String) =
                delegate.testConnection(config, key)
            override fun capabilities(config: AiConfig) = delegate.capabilities(config)
        }

        val result = runBlocking {
            val job = async(Dispatchers.Default) {
                repo(apiProvider = cancelAfterFirst).recognizeText("中午吃了米饭", date)
            }
            runCatching { job.await() }
        }
        assertTrue("应因取消抛出 CancellationException", result.exceptionOrNull() is CancellationException)
        delay(200)
        assertEquals("重试前已取消不得再发第二次请求", 1, serverA.requestCount)
        assertNoBusinessWrites()
    }

    @Test
    fun `场景C 备用模型请求期间取消不再尝试第三个模型`() = runBlocking {
        saveConfigs(config(1, serverA), config(2, serverB), config(3, serverC))
        // 首选：两个 503（快失败重试一次）→ 切备用 B
        repeat(2) { serverA.enqueue(MockResponse().setResponseCode(503).setBody("""{"error":"unavailable"}""")) }
        serverB.enqueue(MockResponse().setHeadersDelay(5, TimeUnit.SECONDS).setBody(okBody()))
        serverC.enqueue(MockResponse().setBody(okBody()))

        val deferred = async(Dispatchers.Default) {
            repo().recognizeText("中午吃了米饭", date)
        }
        awaitRequests(serverB, 1)
        deferred.cancel()
        val outcome = runCatching { deferred.await() }
        assertTrue(outcome.exceptionOrNull() is CancellationException)

        delay(300)
        assertEquals("首选失败重试次数应有限", 2, serverA.requestCount)
        assertTrue("备用请求的实际 HTTP Call 应被取消：$canceledUrls", wasCanceled(serverB))
        assertEquals("取消后不得继续尝试第三个模型", 0, serverC.requestCount)
        assertNoBusinessWrites()
    }

    @Test
    fun `场景D 页面作用域退出取消进行中识别且不产生无主任务`() = runBlocking {
        saveConfigs(config(1, serverA), config(2, serverB))
        serverA.enqueue(MockResponse().setHeadersDelay(5, TimeUnit.SECONDS).setBody(okBody()))
        serverB.enqueue(MockResponse().setBody(okBody()))

        // 模拟页面持有的 scope + RecognitionRequestGuard（页面退出 → guard.cancel → Job.cancel）
        val pageScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val guard = RecognitionRequestGuard()
        assertTrue(guard.begin())
        val job = pageScope.launch {
            repo().recognizeImages(listOf("AAAA"), date)
        }
        guard.attach(job)
        awaitRequests(serverA, 1)

        guard.cancel()
        withTimeout(3_000) { job.join() }
        assertTrue("页面退出应取消进行中 Job", job.isCancelled)
        assertFalse("守卫应复位允许下次进入", guard.busy.value)

        delay(300)
        assertTrue("页面退出时实际 HTTP Call 应被取消：$canceledUrls", wasCanceled(serverA))
        assertEquals("页面退出后不得切换备用模型", 0, serverB.requestCount)
        assertNoBusinessWrites()
        pageScope.cancel()
    }
}
