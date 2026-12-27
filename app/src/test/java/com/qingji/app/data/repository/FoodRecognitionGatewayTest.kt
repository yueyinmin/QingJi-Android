package com.qingji.app.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qingji.app.domain.AiDailyLimit
import com.qingji.app.ai.model.ModelCapabilityStore
import com.qingji.app.ai.model.ModelGateway
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.local.entity.AiConfig
import com.qingji.app.data.remote.ai.OpenAiCompatibleProvider
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * QJ-MODEL-GATEWAY-INTEGRATION-V2 · Gate B/C
 *
 * 真实 MockWebServer HTTP + 真 Room 内存库 + 真 ModelGateway：
 * 验证食物识别实际经过网关、请求模型名与网关选择一致、多图不丢图、候选切换有限。
 * 不 mock ModelGateway、不 mock AiProvider。
 */
@RunWith(RobolectricTestRunner::class)
class FoodRecognitionGatewayTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var serverA: MockWebServer
    private lateinit var serverB: MockWebServer

    @Before
    fun setUp() {
        ModelGateway.resetSharedHealthForTest(); AiDailyLimit.resetHttpForTest()
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries().build()
        serverA = MockWebServer().apply { start() }
        serverB = MockWebServer().apply { start() }
    }

    @After
    fun tearDown() {
        serverA.shutdown(); serverB.shutdown(); db.close()
    }

    private fun okBody(content: String = "识别完成") =
        org.json.JSONObject().apply {
            put("choices", org.json.JSONArray().put(
                org.json.JSONObject().apply {
                    put("message", org.json.JSONObject().put("role", "assistant").put("content", content))
                    put("finish_reason", "stop")
                }
            ))
        }.toString()

    private fun recognitionContent() = """{"meal_type":"lunch","items":[{"name":"米饭","grams":150,"kcal":174,"protein_g":4,"carb_g":39,"fat_g":1,"confidence":0.9}],"advice":"","need_clarify":false}"""

    private fun config(id: Int, server: MockWebServer, model: String) = AiConfig(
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

    private var injectedKey: (Int) -> String = { id -> "test-key-$id" }
    private fun repo(gateway: ModelGateway = ModelGateway()) = QingJiRepository(
        context = context,
        dbOverride = db,
        aiProvider = OpenAiCompatibleProvider(),
        modelGateway = gateway,
        apiKeyReader = injectedKey
    )

    private fun saveConfigs(vararg configs: AiConfig) = runBlocking {
        configs.forEach { c -> db.aiConfigDao().save(c) }
        // active id 未设置时 getActiveAiConfig 回退到第一条现存配置
    }

    @Test
    fun `文字识别用网关候选的模型名发真实请求`() = runBlocking {
        saveConfigs(config(1, serverA, "model-a"))
        repeat(3) { serverA.enqueue(MockResponse().setResponseCode(200).setBody(okBody(recognitionContent()))) }
        val r = repo().recognizeText("中午吃了米饭", java.time.LocalDate.now())
        assertTrue("识别应成功（serverA请求数=${serverA.requestCount}），实际=${r.exceptionOrNull()?.message}", r.isSuccess)
        val request = serverA.takeRequest()
        assertNotNull(request.body)
        val body = request.body!!.readUtf8()
        assertTrue("请求体应带网关选中的模型名 model-a：$body", body.contains("model-a"))
    }

    @Test
    fun `多图识别一次请求包含全部图片且用网关模型`() = runBlocking {
        saveConfigs(config(1, serverA, "model-a"))
        repeat(3) { serverA.enqueue(MockResponse().setResponseCode(200).setBody(okBody(recognitionContent()))) }
        val imgs = listOf("AAAA", "BBBB", "CCCC")
        val r = repo().recognizeImages(imgs, java.time.LocalDate.now())
        assertTrue(r.isSuccess)
        assertEquals(1, serverA.requestCount)
        val body = serverA.takeRequest().body!!.readUtf8()
        assertTrue(body.contains("vision-model-a"))
        imgs.forEach { assertTrue("多图请求应包含 $it", body.contains(it)) }
    }

    @Test
    fun `首选模型临时失败时切换到备用模型且请求数有限`() = runBlocking {
        saveConfigs(config(1, serverA, "model-a"), config(2, serverB, "model-b"))
        // 首选服务：服务端 5xx（可切换错误），不用 DISCONNECT 避免本地 OkHttp 长重试卡死
        val fail503 = MockResponse().setResponseCode(503).setBody("""{"error":"temporarily unavailable"}""")
        serverA.enqueue(fail503)
        serverA.enqueue(fail503)
        // 备用服务成功
        repeat(3) { serverB.enqueue(MockResponse().setResponseCode(200).setBody(okBody(recognitionContent()))) }
        val r = repo().recognizeText("中午吃了米饭", java.time.LocalDate.now())
        assertTrue("备用模型应成功：${r.exceptionOrNull()?.message}", r.isSuccess)
        assertTrue("首选服务请求数应有限（2 次内）：${serverA.requestCount}", serverA.requestCount in 1..2)
        assertEquals(1, serverB.requestCount)
        val body = serverB.takeRequest().body!!.readUtf8()
        assertTrue(body.contains("model-b"))
    }

    @Test
    fun `纯文字任务不会要求视觉能力也不传图`() = runBlocking {
        saveConfigs(config(1, serverA, "model-a"))
        repeat(3) { serverA.enqueue(MockResponse().setResponseCode(200).setBody(okBody(recognitionContent()))) }
        repo().recognizeText("米饭一碗", java.time.LocalDate.now())
        val body = serverA.takeRequest().body!!.readUtf8()
        assertFalse(body.contains("image_url"))
        assertTrue(body.contains("model-a"))
    }

    @Test
    fun `重新拆解经网关选模型并用文字能力`() = runBlocking {
        saveConfigs(config(1, serverA, "model-a"))
        val patchBody = """{"patches":[]}"""
        repeat(2) { serverA.enqueue(MockResponse().setResponseCode(200).setBody(okBody(patchBody))) }
        val item = com.qingji.app.domain.RefineRequestItem(
            clientId = "c1", name = "米饭", grams = 150.0
        )
        val r = repo().refineFoodRecognition(
            correctionText = "少油", currentItems = listOf(item), baseRevision = 1
        )
        assertTrue("重新拆解应成功：${r.exceptionOrNull()?.message}", r.isSuccess)
        val body = serverA.takeRequest().body!!.readUtf8()
        assertTrue("重新拆解是文字任务，应使用 textModel：model-a", body.contains("model-a"))
        assertFalse(body.contains("image_url"))
    }

    @Test
    fun `API Key 不出现在请求体之外也不进失败文案`() = runBlocking {
        val secret = "sk-super-secret-12345"
        saveConfigs(config(1, serverA, "model-a"))
        injectedKey = { secret }
        serverA.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"invalid api key $secret"}"""))
        val r = repo().recognizeText("米饭", java.time.LocalDate.now())
        assertTrue(r.isFailure)
        assertFalse("错误文案不应泄露 Key：${r.exceptionOrNull()?.message}", r.exceptionOrNull()?.message.orEmpty().contains(secret))
    }
}
