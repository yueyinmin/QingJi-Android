package com.qingji.app.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qingji.app.domain.AiDailyLimit
import com.qingji.app.ai.model.ModelGateway
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.local.entity.AiConfig
import com.qingji.app.data.remote.ai.OpenAiCompatibleProvider
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * QJ-MODEL-GATEWAY-VERIFICATION-V3 · Gate B 真实 HTTP 多图请求边界
 *
 * 断言实际请求体：图片数量、顺序、vision 模型、备用切换后图片集合完整；
 * 同时补 V2 未覆盖的 refineMeal / recognizeImage 真实 HTTP 模型名断言。
 */
@RunWith(RobolectricTestRunner::class)
class FoodRecognitionMultiImageTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var serverA: MockWebServer
    private lateinit var serverB: MockWebServer
    private val date: LocalDate = LocalDate.parse("2026-12-17")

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

    private fun okBody(content: String = recognitionContent(), finishReason: String = "stop") =
        JSONObject().apply {
            put("choices", org.json.JSONArray().put(
                JSONObject().apply {
                    put("message", JSONObject().put("role", "assistant").put("content", content))
                    put("finish_reason", finishReason)
                }
            ))
        }.toString()

    private fun recognitionContent() =
        """{"meal_type":"lunch","items":[{"name":"米饭","grams":150,"kcal":174,"protein_g":4,"carb_g":39,"fat_g":1,"confidence":0.9}],"advice":"","need_clarify":false}"""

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

    private fun repo() = QingJiRepository(
        context = context,
        dbOverride = db,
        aiProvider = OpenAiCompatibleProvider(),
        modelGateway = ModelGateway(),
        apiKeyReader = { id -> "test-key-$id" }
    )

    private fun saveConfigs(vararg configs: AiConfig) = runBlocking {
        configs.forEach { db.aiConfigDao().save(it) }
    }

    private fun imageDataUrls(body: String): List<String> {
        val root = JSONObject(body)
        val messages = root.getJSONArray("messages")
        val urls = mutableListOf<String>()
        for (i in 0 until messages.length()) {
            val msg = messages.getJSONObject(i)
            if (msg.optString("role") != "user") continue
            val content = msg.optJSONArray("content") ?: continue
            for (j in 0 until content.length()) {
                val part = content.getJSONObject(j)
                if (part.optString("type") == "image_url") {
                    urls.add(part.getJSONObject("image_url").getString("url"))
                }
            }
        }
        return urls
    }

    private fun imageTokens(body: String): List<String> =
        imageDataUrls(body).map { it.substringAfterLast("base64,") }

    @Test
    fun `两张图片一次请求完整发送且顺序与输入一致`() = runBlocking {
        saveConfigs(config(1, serverA, "model-a"))
        repeat(2) { serverA.enqueue(MockResponse().setBody(okBody())) }
        val imgs = listOf("BASE64_ONE", "BASE64_TWO")
        val result = repo().recognizeImages(imgs, date)
        assertTrue("两图识别应成功：${result.exceptionOrNull()?.message}", result.isSuccess)
        assertEquals(1, serverA.requestCount)
        val body = serverA.takeRequest().body!!.readUtf8()
        assertTrue(body.contains("vision-model-a"))
        assertEquals(imgs, imageTokens(body))
    }

    @Test
    fun `三张图片一次请求完整发送且顺序与输入一致`() = runBlocking {
        saveConfigs(config(1, serverA, "model-a"))
        repeat(2) { serverA.enqueue(MockResponse().setBody(okBody())) }
        val imgs = listOf("IMG_FIRST", "IMG_SECOND", "IMG_THIRD")
        val result = repo().recognizeImages(imgs, date)
        assertTrue("三图识别应成功：${result.exceptionOrNull()?.message}", result.isSuccess)
        assertEquals(1, serverA.requestCount)
        val body = serverA.takeRequest().body!!.readUtf8()
        assertTrue(body.contains("vision-model-a"))
        assertEquals(imgs, imageTokens(body))
    }

    @Test
    fun `多图备用模型切换后所有图片保持完整且顺序一致`() = runBlocking {
        saveConfigs(config(1, serverA, "model-a"), config(2, serverB, "model-b"))
        repeat(2) {
            serverA.enqueue(MockResponse().setResponseCode(503).setBody("""{"error":"unavailable"}"""))
        }
        serverB.enqueue(MockResponse().setBody(okBody()))
        val imgs = listOf("FIRST_IMG", "SECOND_IMG", "THIRD_IMG")

        val result = repo().recognizeImages(imgs, date)
        assertTrue("切备用后应成功：${result.exceptionOrNull()?.message}", result.isSuccess)
        assertEquals(2, serverA.requestCount)
        assertEquals(1, serverB.requestCount)
        val body = serverB.takeRequest().body!!.readUtf8()
        assertTrue(body.contains("vision-model-b"))
        assertEquals("切换候选后不得丢图或改顺序", imgs, imageTokens(body))
    }

    @Test
    fun `单图识别走视觉模型且只带一张图片`() = runBlocking {
        saveConfigs(config(1, serverA, "model-a"))
        repeat(2) { serverA.enqueue(MockResponse().setBody(okBody())) }
        val result = repo().recognizeImage("ONLY_IMAGE", date)
        assertTrue("单图识别应成功：${result.exceptionOrNull()?.message}", result.isSuccess)
        assertEquals(1, serverA.requestCount)
        val body = serverA.takeRequest().body!!.readUtf8()
        assertTrue(body.contains("vision-model-a"))
        assertEquals(listOf("ONLY_IMAGE"), imageTokens(body))
    }

    @Test
    fun `重新拆解refineMeal经网关使用文字模型且真实HTTP成功`() = runBlocking {
        saveConfigs(config(1, serverA, "model-a"))
        repeat(2) {
            serverA.enqueue(MockResponse().setBody(okBody(recognitionContent())))
        }
        val result = repo().refineMeal("牛肉面一碗", "少油", date)
        assertTrue("refineMeal 应成功：${result.exceptionOrNull()?.message}", result.isSuccess)
        val body = serverA.takeRequest().body!!.readUtf8()
        assertTrue("重新拆解应用文字模型：$body", body.contains("model-a"))
        assertFalse("重新拆解不应带图片", body.contains("image_url"))
    }
}
