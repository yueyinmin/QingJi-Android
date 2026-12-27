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
import com.qingji.app.data.prefs.SettingsKeys
import com.qingji.app.data.prefs.SettingsStore
import com.qingji.app.data.remote.AiException
import com.qingji.app.data.remote.ai.AiError
import com.qingji.app.data.remote.ai.AiProvider
import com.qingji.app.data.remote.ai.OpenAiCompatibleProvider
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * QJ-MODEL-GATEWAY-RELEASE-READINESS-V4 · P0 多图 UNKNOWN 首次探测与备用路由。
 *
 * 真 MockWebServer + 真 OkHttp + 真 Room + 真 ModelCapabilityStore：
 * - 多图能力 UNKNOWN 的候选收到可靠结构化「不支持多图」时才记 UNSUPPORTED 并切备用；
 * - 普通 400 / 格式错误 / 体积超限 / 数量限制 / 鉴权失败均不得误判为多图能力不足；
 * - 备用候选 UNKNOWN 允许受控验证，明确 UNSUPPORTED 直接排除；
 * - 切换期间图片完整且顺序一致、不重复计额度、取消不继续备用。
 */
@RunWith(RobolectricTestRunner::class)
class MultiImageProbeFallbackTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var serverA: MockWebServer
    private lateinit var serverB: MockWebServer
    private lateinit var store: ModelCapabilityStore
    private val date: LocalDate = LocalDate.parse("2026-12-17")
    private val canceledUrls = CopyOnWriteArrayList<String>()

    @Before
    fun setUp() {
        ModelGateway.resetSharedHealthForTest(); AiDailyLimit.resetHttpForTest()
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries().build()
        serverA = MockWebServer().apply { start() }
        serverB = MockWebServer().apply { start() }
        store = ModelCapabilityStore(context)
        (1..3).forEach { store.clear(it) }
        canceledUrls.clear()
    }

    @After
    fun tearDown() {
        serverA.shutdown(); serverB.shutdown(); db.close()
    }

    private fun config(id: Int, server: MockWebServer, model: String = "model-$id") = AiConfig(
        id = id,
        displayName = "svc-$id",
        provider = "custom",
        baseUrl = server.url("/v1").toString().trimEnd('/'),
        textModel = model,
        visionModel = "vision-$model",
        enabled = true,
        dailyLimit = 100,
        timeoutSec = 30
    )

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

    private fun saveConfigs(vararg configs: AiConfig) = runBlocking {
        configs.forEach { db.aiConfigDao().save(it) }
        SettingsStore.set(context, SettingsKeys.AI_ACTIVE_PROVIDER_ID, configs.first().id)
    }

    private fun repo(
        provider: AiProvider = OpenAiCompatibleProvider(),
        gateway: ModelGateway = ModelGateway(store)
    ) = QingJiRepository(
        context = context,
        dbOverride = db,
        aiProvider = provider,
        modelGateway = gateway,
        apiKeyReader = { id -> "test-key-$id" }
    )

    private fun imageTokens(body: String): List<String> {
        val root = JSONObject(body)
        val messages = root.getJSONArray("messages")
        val tokens = mutableListOf<String>()
        for (i in 0 until messages.length()) {
            val msg = messages.getJSONObject(i)
            if (msg.optString("role") != "user") continue
            val content = msg.optJSONArray("content") ?: continue
            for (j in 0 until content.length()) {
                val part = content.getJSONObject(j)
                if (part.optString("type") == "image_url") {
                    val url = part.getJSONObject("image_url").getString("url")
                    tokens.add(url.substringAfterLast("base64,"))
                }
            }
        }
        return tokens
    }

    private fun count(table: String): Int =
        db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM `$table`").use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }

    private fun assertNoBusinessWrites() {
        assertEquals("不应创建识别任务", 0, count("recognition_task"))
        assertEquals("不应写入候选", 0, count("recognition_candidate"))
        assertEquals("不应写入 FoodLog", 0, count("food_log"))
        assertEquals("失败/取消不应计 AI 额度", 0, count("usage_stat"))
    }

    private fun structuredError(code: String, message: String) =
        """{"error":{"code":"$code","type":"invalid_request_error","message":"$message"}}"""

    private fun waitUntil(timeoutMs: Long = 8_000, condition: () -> Boolean) = runBlocking {
        withTimeout(timeoutMs) {
            while (!condition()) delay(20)
        }
    }

    @Test
    fun `UNKNOWN多图候选结构化不支持时切换备用并成功且图片完整顺序一致只计一次额度`() = runBlocking {
        saveConfigs(config(1, serverA), config(2, serverB))
        serverA.enqueue(MockResponse().setResponseCode(400).setBody(
            structuredError("multi_image_not_supported", "multiple images are not supported")
        ))
        serverB.enqueue(MockResponse().setBody(okBody()))
        val imgs = listOf("IMG_FIRST", "IMG_SECOND", "IMG_THIRD")

        val result = repo().recognizeImages(imgs, date)

        assertTrue("多图首个 UNKNOWN 候选失败后应切到备用成功：${result.exceptionOrNull()?.message}", result.isSuccess)
        assertEquals(1, serverA.requestCount)
        assertEquals(1, serverB.requestCount)
        val bodyA = serverA.takeRequest().body!!.readUtf8()
        val bodyB = serverB.takeRequest().body!!.readUtf8()
        assertEquals("首选请求图片完整且顺序一致", imgs, imageTokens(bodyA))
        assertEquals("切换备用后图片完整且顺序一致", imgs, imageTokens(bodyB))

        // 首个候选被证实不支持多图才记 UNSUPPORTED；备用成功后才记 SUPPORTED
        val capsA = store.load(config(1, serverA))
        assertNotNull(capsA)
        assertEquals(CapabilityState.UNSUPPORTED, capsA!!.stateOf(ModelRequirement.MULTI_IMAGE_INPUT))
        val capsB = store.load(config(2, serverB))
        assertNotNull(capsB)
        assertEquals(CapabilityState.SUPPORTED, capsB!!.stateOf(ModelRequirement.MULTI_IMAGE_INPUT))

        assertEquals("一次成功识别只计一次 AI 额度", 1, count("usage_stat"))
        assertEquals("识别结果只落候选数据层不直接写正式餐食", 0, count("food_log"))
    }

    @Test
    fun `普通HTTP400不得误判为多图能力不足也不切换`() = runBlocking {
        saveConfigs(config(1, serverA), config(2, serverB))
        serverA.enqueue(MockResponse().setResponseCode(400).setBody(
            """{"error":{"type":"invalid_request_error","param":"temperature","message":"temperature must be <= 2"}}"""
        ))
        serverB.enqueue(MockResponse().setBody(okBody()))

        val result = repo().recognizeImages(listOf("IMG_A", "IMG_B"), date)

        assertTrue(result.isFailure)
        val err = (result.exceptionOrNull() as AiException).aiError
        assertTrue("普通 400 应保持 Configuration：$err", err is AiError.Configuration)
        assertEquals("普通 400 不自动重试", 1, serverA.requestCount)
        assertEquals("普通 400 不得切换备用", 0, serverB.requestCount)
        assertNull("普通 400 不得写多图能力 UNSUPPORTED", store.load(config(1, serverA)))
        assertNoBusinessWrites()
    }

    @Test
    fun `图片格式错误分类为ImageFormatInvalid不得误判多图能力不足`() = runBlocking {
        saveConfigs(config(1, serverA), config(2, serverB))
        serverA.enqueue(MockResponse().setResponseCode(400).setBody(
            structuredError("invalid_image_format", "unsupported image format")
        ))
        serverB.enqueue(MockResponse().setBody(okBody()))

        val result = repo().recognizeImages(listOf("BAD_ONE", "BAD_TWO"), date)

        assertTrue(result.isFailure)
        val err = (result.exceptionOrNull() as AiException).aiError
        assertTrue("格式错误应映射 ImageFormatInvalid：$err", err is AiError.ImageFormatInvalid)
        assertEquals(1, serverA.requestCount)
        assertEquals(0, serverB.requestCount)
        assertNull(store.load(config(1, serverA)))
        assertNoBusinessWrites()
    }

    @Test
    fun `图片体积超限不得误判多图能力不足`() = runBlocking {
        saveConfigs(config(1, serverA), config(2, serverB))
        serverA.enqueue(MockResponse().setResponseCode(413).setBody("""{"error":"payload too large"}"""))
        serverB.enqueue(MockResponse().setBody(okBody()))

        val result = repo().recognizeImages(listOf("BIG_A", "BIG_B"), date)

        assertTrue(result.isFailure)
        val err = (result.exceptionOrNull() as AiException).aiError
        assertTrue("413 应映射 ImageTooLarge：$err", err is AiError.ImageTooLarge)
        assertEquals(1, serverA.requestCount)
        assertEquals(0, serverB.requestCount)
        assertNull(store.load(config(1, serverA)))
        assertNoBusinessWrites()

        // 400 + 明确体积超限结构化码也应归 ImageTooLarge，而不是多图能力不足
        serverA.enqueue(MockResponse().setResponseCode(400).setBody(
            structuredError("image_too_large", "image too large")
        ))
        val second = repo().recognizeImages(listOf("BIG_A", "BIG_B"), date)
        val secondErr = (second.exceptionOrNull() as AiException).aiError
        assertTrue("400 体积超限也应映射 ImageTooLarge：$secondErr", secondErr is AiError.ImageTooLarge)
        assertEquals(2, serverA.requestCount)
        assertEquals(0, serverB.requestCount)
        assertNull(store.load(config(1, serverA)))
        assertNoBusinessWrites()
    }

    @Test
    fun `图片数量超出模型限制单独分类不记多图UNSUPPORTED`() = runBlocking {
        saveConfigs(config(1, serverA), config(2, serverB))
        serverA.enqueue(MockResponse().setResponseCode(400).setBody(
            structuredError("too_many_images", "too many images, maximum number of images is 2")
        ))
        serverB.enqueue(MockResponse().setBody(okBody()))

        val result = repo().recognizeImages(listOf("A", "B", "C"), date)

        assertTrue(result.isFailure)
        val err = (result.exceptionOrNull() as AiException).aiError
        assertTrue("数量超限应映射 ImageCountExceeded：$err", err is AiError.ImageCountExceeded)
        assertEquals(1, serverA.requestCount)
        assertEquals(0, serverB.requestCount)
        assertNull("数量超限不得记成多图能力 UNSUPPORTED", store.load(config(1, serverA)))
        assertNoBusinessWrites()
    }

    @Test
    fun `多图请求鉴权失败不切换`() = runBlocking {
        saveConfigs(config(1, serverA), config(2, serverB))
        serverA.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"invalid key"}"""))
        serverB.enqueue(MockResponse().setBody(okBody()))

        val result = repo().recognizeImages(listOf("A", "B"), date)

        val err = (result.exceptionOrNull() as AiException).aiError
        assertTrue(err is AiError.InvalidApiKey)
        assertEquals(1, serverA.requestCount)
        assertEquals(0, serverB.requestCount)
        assertNull(store.load(config(1, serverA)))
        assertNoBusinessWrites()
    }

    @Test
    fun `备用候选明确UNSUPPORTED在路由阶段被排除`() = runBlocking {
        saveConfigs(config(1, serverA), config(2, serverB))
        store.save(
            config(2, serverB),
            ModelCapabilities(
                text = true, streaming = true, jsonOutput = true, imageInput = true, verifiedAt = 1L,
                states = mapOf(
                    ModelRequirement.IMAGE_INPUT to CapabilityState.SUPPORTED,
                    ModelRequirement.JSON_OUTPUT to CapabilityState.SUPPORTED,
                    ModelRequirement.MULTI_IMAGE_INPUT to CapabilityState.UNSUPPORTED
                )
            )
        )
        serverA.enqueue(MockResponse().setResponseCode(400).setBody(
            structuredError("multi_image_not_supported", "multiple images are not supported")
        ))
        serverB.enqueue(MockResponse().setBody(okBody()))

        val result = repo().recognizeImages(listOf("A", "B"), date)

        assertTrue(result.isFailure)
        val err = (result.exceptionOrNull() as AiException).aiError
        assertTrue("只剩不支持多图的候选应报能力不足：$err", err is AiError.CapabilityMissing)
        assertTrue("错误应明确说明多图：${err?.message}", err?.message.orEmpty().contains("多图"))
        assertEquals(1, serverA.requestCount)
        assertEquals("明确 UNSUPPORTED 的备用候选不得被请求", 0, serverB.requestCount)
        assertNoBusinessWrites()
    }

    @Test
    fun `备用候选UNKNOWN允许受控验证并成功`() = runBlocking {
        saveConfigs(config(1, serverA), config(2, serverB))
        // 配置2 仅有单图/JSON 已验证记录，多图仍 UNKNOWN
        store.save(
            config(2, serverB),
            ModelCapabilities(
                text = true, streaming = true, jsonOutput = true, imageInput = true, verifiedAt = 1L,
                states = mapOf(
                    ModelRequirement.IMAGE_INPUT to CapabilityState.SUPPORTED,
                    ModelRequirement.JSON_OUTPUT to CapabilityState.SUPPORTED
                )
            )
        )
        serverA.enqueue(MockResponse().setResponseCode(400).setBody(
            structuredError("multi_image_not_supported", "multiple images are not supported")
        ))
        serverB.enqueue(MockResponse().setBody(okBody()))

        val result = repo().recognizeImages(listOf("A", "B"), date)

        assertTrue("UNKNOWN 备用候选应允许一次受控验证：${result.exceptionOrNull()?.message}", result.isSuccess)
        assertEquals(1, serverB.requestCount)
        val capsB = store.load(config(2, serverB))
        assertEquals(CapabilityState.SUPPORTED, capsB!!.stateOf(ModelRequirement.MULTI_IMAGE_INPUT))
        assertEquals(1, count("usage_stat"))
    }

    @Test
    fun `全部候选都不支持多图返回明确错误且不降级单图`() = runBlocking {
        saveConfigs(config(1, serverA), config(2, serverB))
        repeat(2) {
            serverA.enqueue(MockResponse().setResponseCode(400).setBody(
                structuredError("multi_image_not_supported", "multiple images are not supported")
            ))
            serverB.enqueue(MockResponse().setResponseCode(400).setBody(
                structuredError("multiple_images_not_supported", "multi-image not supported")
            ))
        }
        serverA.enqueue(MockResponse().setBody(okBody()))
        serverB.enqueue(MockResponse().setBody(okBody()))

        val result = repo().recognizeImages(listOf("A", "B"), date)

        assertTrue(result.isFailure)
        val err = (result.exceptionOrNull() as AiException).aiError
        assertTrue("全部不支持多图应返回明确能力不足：$err", err is AiError.CapabilityMissing)
        assertTrue(err?.message.orEmpty().contains("多图"))
        assertEquals("首个候选只发一次多图请求不得重试", 1, serverA.requestCount)
        assertEquals("备用候选只发一次多图请求", 1, serverB.requestCount)
        // 不得静默拆成两次单图请求或只发第一张
        val bodyA = serverA.takeRequest().body!!.readUtf8()
        val bodyB = serverB.takeRequest().body!!.readUtf8()
        assertEquals(listOf("A", "B"), imageTokens(bodyA))
        assertEquals(listOf("A", "B"), imageTokens(bodyB))
        assertNoBusinessWrites()
    }

    @Test
    fun `多图切换过程中取消不再继续备用且终止真实HTTP`() = runBlocking {
        val cancelListener = object : EventListener() {
            override fun canceled(call: Call) {
                canceledUrls.add(call.request().url.toString())
            }
        }
        val client = OkHttpClient.Builder()
            .retryOnConnectionFailure(false)
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .eventListener(cancelListener)
            .build()
        saveConfigs(config(1, serverA), config(2, serverB))
        serverA.enqueue(MockResponse().setResponseCode(400).setBody(
            structuredError("multi_image_not_supported", "multiple images are not supported")
        ))
        serverB.enqueue(
            MockResponse().setHeadersDelay(5, TimeUnit.SECONDS).setBody(okBody())
        )

        val deferred = async(Dispatchers.Default) {
            repo(provider = OpenAiCompatibleProvider(clientFactory = { client }))
                .recognizeImages(listOf("A", "B"), date)
        }
        // 已切到备用并发出真实请求
        waitUntil { serverB.requestCount >= 1 }
        deferred.cancel()
        val outcome = runCatching { deferred.await() }
        assertTrue("应抛出取消而不是业务结果：${outcome.exceptionOrNull()}", outcome.exceptionOrNull() is CancellationException)

        delay(300)
        assertTrue("备用请求的真实 OkHttp Call 应被取消：$canceledUrls",
            canceledUrls.any { it.contains(serverB.hostName) && it.contains(serverB.port.toString()) })
        assertEquals("首个候选只尝试一次", 1, serverA.requestCount)
        assertEquals("取消后不再继续其他候选", 1, serverB.requestCount)
        assertFalse("取消不得把备用记成支持", store.load(config(2, serverB))?.stateOf(ModelRequirement.MULTI_IMAGE_INPUT) == CapabilityState.SUPPORTED)
        assertNoBusinessWrites()
    }
}
