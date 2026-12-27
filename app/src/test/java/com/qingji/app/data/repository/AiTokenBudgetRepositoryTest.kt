package com.qingji.app.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qingji.app.domain.AiDailyLimit
import com.qingji.app.ai.model.ModelGateway
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.local.entity.AiConfig
import com.qingji.app.data.remote.ai.AiError
import com.qingji.app.data.remote.ai.AiProvider
import com.qingji.app.data.remote.ai.AiProviderCapabilities
import com.qingji.app.data.remote.ai.AiRequest
import com.qingji.app.data.remote.ai.AiResponse
import com.qingji.app.data.remote.ai.ConnectionResult
import com.qingji.app.domain.RefineRequestItem
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

/**
 * P1-2：refineMeal / refineFoodRecognition / analyze 与识别、聊天同预算口径。
 * 此前三条路径不设 maxTokens/disableThinking 且不查 finish_reason，
 * 思考模型耗尽预算时截断 JSON/半截分析被当成功返回。
 * 假 Provider 排队返回 length → 正常，断言请求预算与翻倍重试。
 */
@RunWith(RobolectricTestRunner::class)
class AiTokenBudgetRepositoryTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private val date: LocalDate = LocalDate.parse("2026-12-13")

    private class QueueProvider(
        private val responses: List<AiResponse>
    ) : AiProvider {
        val requests = mutableListOf<AiRequest>()
        private var index = 0

        override suspend fun generate(request: AiRequest): AiResponse {
            requests.add(request)
            val response = responses[index.coerceAtMost(responses.lastIndex)]
            index++
            return response
        }

        override suspend fun testConnection(config: AiConfig, key: String): ConnectionResult =
            ConnectionResult(true, "ok", capabilities(config))

        override fun capabilities(config: AiConfig): AiProviderCapabilities =
            AiProviderCapabilities(chat = true, imageInput = false)
    }

    @Before
    fun setUp() = runBlocking {
        ModelGateway.resetSharedHealthForTest(); AiDailyLimit.resetHttpForTest()
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries().build()
        db.aiConfigDao().save(
            AiConfig(
                id = 1, enabled = true, dailyLimit = 100,
                baseUrl = "https://example.invalid/v1", textModel = "glm-5.3-flash"
            )
        )
        QingJiRepository(context, dbOverride = db).setActiveAiConfig(1)
    }

    @After
    fun tearDown() { db.close() }

    private fun repo(provider: QueueProvider) =
        QingJiRepository(context, dbOverride = db, aiProvider = provider, apiKeyReader = { "test-key" })

    private class ThrowingProvider(
        private val error: AiError
    ) : AiProvider {
        val requests = mutableListOf<AiRequest>()
        override suspend fun generate(request: AiRequest): AiResponse {
            requests.add(request)
            throw error
        }
        override suspend fun testConnection(config: AiConfig, key: String): ConnectionResult =
            ConnectionResult(true, "ok", capabilities(config))
        override fun capabilities(config: AiConfig): AiProviderCapabilities =
            AiProviderCapabilities(chat = true, imageInput = false)
    }

    private fun repo(provider: ThrowingProvider) =
        QingJiRepository(context, dbOverride = db, aiProvider = provider, apiKeyReader = { "test-key" })

    @Test
    fun `analyze带预算且length翻倍重试`() = runBlocking {
        val provider = QueueProvider(
            listOf(
                AiResponse("半截分析", finishReason = "length"),
                AiResponse("完整分析", finishReason = "stop")
            )
        )

        val result = repo(provider).analyze("今日摄入 1800 千卡", date)

        assertTrue(result.isSuccess)
        assertEquals("完整分析", result.getOrThrow())
        assertEquals(2, provider.requests.size)
        assertEquals(4096, provider.requests[0].maxTokens)
        assertTrue(provider.requests[0].disableThinking)
        assertEquals(8192, provider.requests[1].maxTokens)
    }

    @Test
    fun `analyze连续截断返回可行动错误`() = runBlocking {
        val provider = QueueProvider(
            listOf(
                AiResponse("半截", finishReason = "length"),
                AiResponse("还是半截", finishReason = "length")
            )
        )

        val result = repo(provider).analyze("今日摄入 1800 千卡", date)

        assertTrue(result.isFailure)
        val message = result.exceptionOrNull()?.message.orEmpty()
        assertTrue(message.contains("截断"))
        assertTrue(message.contains("Token 上限"))
        assertEquals(2, provider.requests.size)
    }

    @Test
    fun `refineFoodRecognition带预算且length翻倍重试`() = runBlocking {
        val patch = """{"patchId":"p1","baseRevision":0,"needClarify":false,""" +
            """"clarification":"","patches":[]}"""
        val provider = QueueProvider(
            listOf(
                AiResponse("{\"patchId\":", finishReason = "length"),
                AiResponse(patch, finishReason = "stop")
            )
        )

        val result = repo(provider).refineFoodRecognition(
            correctionText = "只喝了半杯",
            currentItems = listOf(RefineRequestItem("c1", "牛奶", 250.0)),
            baseRevision = 0,
            date = date
        )

        assertTrue(result.isSuccess)
        assertEquals(2, provider.requests.size)
        // 1 条补丁按条目数收紧到 2048，截断翻倍到 4096 兜底。
        assertEquals(2048, provider.requests[0].maxTokens)
        assertTrue(provider.requests[0].disableThinking)
        assertEquals(4096, provider.requests[1].maxTokens)
    }

    @Test
    fun `refineMeal不再漏传预算且length翻倍重试`() = runBlocking {
        val provider = QueueProvider(
            listOf(
                AiResponse("{\"items\":[", finishReason = "length"),
                AiResponse("{\"items\":[", finishReason = "length")
            )
        )

        val result = repo(provider).refineMeal("牛肉面一碗", "少油", date)

        // 两次都截断：失败且文案含截断，而不是把半截 JSON 当识别结果
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message?.contains("截断") == true)
        assertEquals(2, provider.requests.size)
        // 短描述与文字识别同口径封顶 2048，截断翻倍到 4096 兜底。
        assertEquals(2048, provider.requests[0].maxTokens)
        assertTrue(provider.requests[0].disableThinking)
        assertEquals(4096, provider.requests[1].maxTokens)
    }

    @Test
    fun `文字识别短输入预算封顶2048且关思考`() = runBlocking {
        val json = """{"meal_type":"lunch","items":[{"name":"米饭","grams":150,"kcal":174,""" +
            """"protein_g":4,"carb_g":39,"fat_g":1,"confidence":0.9,""" +
            """"nutrition_source":"estimate"}],"advice":"","need_clarify":false}"""
        val provider = QueueProvider(listOf(AiResponse(json, finishReason = "stop")))

        val result = repo(provider).recognizeText("中午吃了米饭", date)

        assertTrue(result.isSuccess)
        assertEquals(1, provider.requests.size)
        assertEquals(2048, provider.requests[0].maxTokens)
        assertTrue(provider.requests[0].disableThinking)
    }

    @Test
    fun `文字识别超时不自动重试避免等待翻倍`() = runBlocking {
        val provider = ThrowingProvider(AiError.Timeout())

        val result = repo(provider).recognizeText("中午吃了米饭", date)

        assertTrue(result.isFailure)
        assertEquals(1, provider.requests.size)
    }

    @Test
    fun `文字识别限流不立刻重试`() = runBlocking {
        val provider = ThrowingProvider(AiError.RateLimited(30))

        val result = repo(provider).recognizeText("中午吃了米饭", date)

        assertTrue(result.isFailure)
        assertEquals(1, provider.requests.size)
    }

    @Test
    fun `文字识别断连仍重试一次`() = runBlocking {
        val provider = ThrowingProvider(AiError.Network())

        val result = repo(provider).recognizeText("中午吃了米饭", date)

        assertTrue(result.isFailure)
        assertEquals(2, provider.requests.size)
    }
}
