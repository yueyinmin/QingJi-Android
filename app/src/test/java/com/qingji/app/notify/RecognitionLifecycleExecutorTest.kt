package com.qingji.app.notify

import android.app.Application
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qingji.app.domain.AiDailyLimit
import com.qingji.app.ai.model.ModelCapabilityStore
import com.qingji.app.ai.model.ModelGateway
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.local.entity.AiConfig
import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.data.local.entity.RecognitionCandidateEntity
import com.qingji.app.data.local.entity.RecognitionTaskEntity
import com.qingji.app.data.local.entity.RecognitionTaskStatus
import com.qingji.app.data.prefs.SettingsKeys
import com.qingji.app.data.prefs.SettingsStore
import com.qingji.app.data.recognition.RecognitionSettingsJson
import com.qingji.app.data.recognition.RecognitionTaskRepository
import com.qingji.app.data.remote.ai.AiProvider
import com.qingji.app.data.remote.ai.AiProviderCapabilities
import com.qingji.app.data.remote.ai.AiRequest
import com.qingji.app.data.remote.ai.AiResponse
import com.qingji.app.data.remote.ai.ConnectionResult
import com.qingji.app.data.remote.ai.OpenAiCompatibleProvider
import com.qingji.app.data.repository.QingJiRepository
import com.qingji.app.domain.RecognitionRequestBuilder
import com.qingji.app.ui.viewmodel.RecognitionTaskViewModel
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * QJ-MODEL-GATEWAY-RELEASE-READINESS-V4 · P1 生产生命周期真实调用链。
 *
 * 走生产实际链路：Room 任务表 → RecognitionExecutor（单例独立 scope）→
 * QingJiRepository → ModelGateway → OpenAiCompatibleProvider → 真 OkHttp/MockWebServer。
 * 证明：
 * - 页面退出 / ViewModel 销毁不取消独立业务任务，可重新观察同一任务且不重复请求；
 * - 用户主动取消只取消目标任务：真实 OkHttp Call 取消、不切换备用、不写候选/餐食、不计额度；
 * - 迟到成功响应不覆写 CANCELLED、不写候选/额度；
 * - 两个任务并发时取消一个不影响另一个。
 */
@RunWith(RobolectricTestRunner::class)
class RecognitionLifecycleExecutorTest {

    private lateinit var app: Application
    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var server: MockWebServer
    private lateinit var store: ModelCapabilityStore
    private val date: LocalDate = LocalDate.parse("2026-12-17")
    private val canceledUrls = CopyOnWriteArrayList<String>()
    private val defaultFactory: (Context) -> QingJiRepository = { QingJiRepository(it) }

    @Before
    fun setUp() {
        ModelGateway.resetSharedHealthForTest(); AiDailyLimit.resetHttpForTest()
        context = ApplicationProvider.getApplicationContext()
        app = context as Application
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries().build()
        server = MockWebServer().apply { start() }
        store = ModelCapabilityStore(context)
        (1..3).forEach { store.clear(it) }
        canceledUrls.clear()
    }

    @After
    fun tearDown() {
        RecognitionExecutor.repositoryFactory = defaultFactory
        server.shutdown()
        db.close()
    }

    private fun config(id: Int = 1) = AiConfig(
        id = id,
        displayName = "svc-$id",
        provider = "custom",
        baseUrl = server.url("/v1").toString().trimEnd('/'),
        textModel = "text-model-$id",
        visionModel = "vision-model-$id",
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
        """{"meal_type":"lunch","items":[{"name":"米饭","grams":150,"kcal":174,"protein_g":4,"carb_g":39,"fat_g":1,"confidence":0.9}],"advice":"","meal_note":"","need_clarify":false}"""

    private fun httpClient(): OkHttpClient = OkHttpClient.Builder()
        .retryOnConnectionFailure(false)
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .eventListener(object : EventListener() {
            override fun canceled(call: Call) {
                canceledUrls.add(call.request().url.toString())
            }
        })
        .build()

    private fun repo(
        provider: AiProvider = OpenAiCompatibleProvider(clientFactory = { httpClient() })
    ) = QingJiRepository(
        context = context,
        dbOverride = db,
        aiProvider = provider,
        modelGateway = ModelGateway(store),
        apiKeyReader = { id -> "test-key-$id" }
    )

    private fun saveConfig(config: AiConfig = config()) = runBlocking {
        db.aiConfigDao().save(config)
        SettingsStore.set(context, SettingsKeys.AI_ACTIVE_PROVIDER_ID, config.id)
    }

    private fun newTextTask(requestId: String, input: String = "午饭吃了米饭"): RecognitionTaskEntity = runBlocking {
        RecognitionTaskRepository(db).createTask(
            RecognitionTaskRepository.NewTask(
                requestId = requestId,
                kind = "TEXT",
                mealType = "lunch",
                mealDate = date,
                source = "text",
                textInput = input,
                inputSummary = input.take(30),
                settingsJson = RecognitionSettingsJson.encode(
                    RecognitionRequestBuilder.RecognitionSettings()
                )
            )
        )
    }

    private fun repoForTest(provider: AiProvider = OpenAiCompatibleProvider(clientFactory = { httpClient() })) = repo(provider)

    private fun count(table: String): Int =
        db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM `$table`").use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }

    private fun candidates(taskId: String): List<RecognitionCandidateEntity> = runBlocking {
        RecognitionTaskRepository(db).candidates(taskId)
    }

    private suspend fun awaitTask(
        taskId: String,
        status: String,
        timeoutMs: Long = 10_000
    ): RecognitionTaskEntity = withTimeout(timeoutMs) {
        val tasks = RecognitionTaskRepository(db)
        while (true) {
            val t = tasks.taskById(taskId)
            if (t != null && t.executionStatus == status) return@withTimeout t
            delay(20)
        }
        @Suppress("UNREACHABLE_CODE")
        error("unreachable")
    }

    private suspend fun awaitRequests(count: Int, timeoutMs: Long = 8_000) {
        withTimeout(timeoutMs) {
            while (server.requestCount < count) delay(20)
        }
    }

    @Test
    fun `页面退出与ViewModel销毁不取消独立任务且可重新观察同一任务不重复请求`() = runBlocking {
        saveConfig()
        val testRepo = repoForTest()
        RecognitionExecutor.repositoryFactory = { testRepo }
        // 首次请求延迟一点，模拟任务仍在执行时页面退出并重新进入观察
        server.enqueue(MockResponse().setHeadersDelay(400, TimeUnit.MILLISECONDS).setBody(okBody()))

        val task = newTextTask("req-page-exit")

        // 模拟页面作用域持有 ViewModel，提交后页面退出（scope 取消 + ViewModelStore 清理）
        val pageStore = ViewModelStore()
        val vm = ViewModelProvider(
            pageStore,
            RecognitionTaskViewModel.Factory(app, task.id)
        )[RecognitionTaskViewModel::class.java]
        assertNotNull(vm)

        RecognitionExecutor.submit(app, task.id)
        awaitRequests(1)

        // 页面退出：ViewModel 销毁（onCleared）不应取消 RecognitionExecutor 的独立任务
        pageStore.clear()
        // 页面重新进入：重新提交/观察同一任务
        RecognitionExecutor.submit(app, task.id)

        val observed = withTimeout(10_000) {
            testRepo.recognitionTasks.observeTask(task.id)
                .first { it?.executionStatus == RecognitionTaskStatus.SUCCEEDED }
        }
        assertNotNull(observed)
        assertEquals(task.id, observed!!.id)
        assertEquals("页面退出后任务应继续执行完成且只发一次模型请求", 1, server.requestCount)
        assertEquals("完成后候选应写入", 1, candidates(task.id).size)
        assertEquals("成功识别计一次 AI 额度", 1, count("usage_stat"))
        assertEquals("不直接写正式餐食", 0, count("food_log"))

        // 页面再次进入/重复提交已终态任务不得重新请求或重复建候选
        RecognitionExecutor.submit(app, task.id)
        delay(300)
        assertEquals("已终态任务重复提交不得重放请求", 1, server.requestCount)
        assertEquals(1, candidates(task.id).size)
        assertEquals(1, count("usage_stat"))
    }

    @Test
    fun `用户主动取消只取消目标任务并终止真实OkHttp且后续任务继续执行`() = runBlocking {
        saveConfig()
        val testRepo = repoForTest()
        RecognitionExecutor.repositoryFactory = { testRepo }
        server.enqueue(MockResponse().setHeadersDelay(5, TimeUnit.SECONDS).setBody(okBody()))
        server.enqueue(MockResponse().setBody(okBody()))

        val taskA = newTextTask("req-cancel-a", "午饭吃了米饭")
        val initialGeneration = taskA.generation
        val taskB = newTextTask("req-cancel-b", "晚饭吃了面条")

        RecognitionExecutor.submit(app, taskA.id)
        awaitRequests(1)
        RecognitionExecutor.submit(app, taskB.id)
        delay(100)
        // 单队列：B 等待 A；取消 A 只影响 A 的协程与 HTTP
        RecognitionExecutor.cancel(app, taskA.id)

        val cancelledA = awaitTask(taskA.id, RecognitionTaskStatus.CANCELLED)
        assertEquals("取消代次 +1 使在途结果失效", initialGeneration + 1, cancelledA.generation)
        assertEquals("取消任务不写候选", 0, candidates(taskA.id).size)

        val succeededB = awaitTask(taskB.id, RecognitionTaskStatus.SUCCEEDED)
        assertEquals(RecognitionTaskStatus.SUCCEEDED, succeededB.executionStatus)
        assertTrue("后续任务应正常完成并写候选", candidates(taskB.id).isNotEmpty())

        assertTrue(
            "取消必须终止真实 OkHttp Call：$canceledUrls",
            canceledUrls.any { it.contains(server.hostName) && it.contains(server.port.toString()) }
        )
        assertEquals("只发出 A、B 两次请求，不切换/不重发", 2, server.requestCount)
        assertEquals("仅 B 成功计一次额度", 1, count("usage_stat"))
        assertEquals("不写正式餐食", 0, count("food_log"))

        // 迟到/旧代次结果不能覆盖 CANCELLED，也不能插入候选
        val lateWrite = testRepo.recognitionTasks.completeWithCandidates(
            taskId = taskA.id,
            generation = initialGeneration,
            advice = "late",
            needClarify = false,
            payloads = emptyList()
        )
        assertFalse("旧代次迟到结果必须被 CAS 拒绝", lateWrite)
        assertEquals(RecognitionTaskStatus.CANCELLED, testRepo.recognitionTasks.taskById(taskA.id)!!.executionStatus)
        assertEquals(0, candidates(taskA.id).size)
        assertEquals(1, count("usage_stat"))
    }

    @Test
    fun `取消后迟到成功响应不写候选不覆写CANCELLED且不计额度`() = runBlocking {
        saveConfig()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        // 模拟网络层在取消后仍迟到返回（如系统调度延迟），验证业务层取消闸门
        val lateProvider = object : AiProvider {
            override suspend fun generate(request: AiRequest): AiResponse {
                started.complete(Unit)
                withContext(NonCancellable) { release.await() }
                return AiResponse(
                    content = recognitionContent(),
                    model = "model-1",
                    finishReason = "stop",
                    actualModel = "model-1",
                    contentLength = recognitionContent().length
                )
            }

            override suspend fun testConnection(config: AiConfig, key: String) =
                ConnectionResult(false, "unused", AiProviderCapabilities.NONE)

            override fun capabilities(config: AiConfig) = AiProviderCapabilities.NONE
        }
        val testRepo = repoForTest(lateProvider)
        RecognitionExecutor.repositoryFactory = { testRepo }

        val task = newTextTask("req-late-response")
        RecognitionExecutor.submit(app, task.id)
        withTimeout(5_000) { started.await() }
        RecognitionExecutor.cancel(app, task.id)
        awaitTask(task.id, RecognitionTaskStatus.CANCELLED)

        // 取消后网络响应才迟到返回
        release.complete(Unit)
        delay(400)

        assertEquals(
            "迟到响应不得覆写 CANCELLED",
            RecognitionTaskStatus.CANCELLED,
            testRepo.recognitionTasks.taskById(task.id)!!.executionStatus
        )
        assertEquals("迟到响应不得写候选", 0, candidates(task.id).size)
        assertEquals("取消后不得计 AI 额度", 0, count("usage_stat"))
        assertEquals("取消后不得写 FoodLog", 0, count("food_log"))
    }

    @Test
    fun `两个并发识别请求取消其中一个不影响另一个`() = runBlocking {
        saveConfig()
        val testRepo = repoForTest()
        // 服务端按请求到达顺序：第一条延迟挂起，第二条立即成功
        server.enqueue(MockResponse().setHeadersDelay(5, TimeUnit.SECONDS).setBody(okBody()))
        server.enqueue(MockResponse().setBody(okBody()))

        val slow = async(Dispatchers.Default) {
            testRepo.recognizeText("午饭吃了米饭", date)
        }
        awaitRequests(1)
        val fast = async(Dispatchers.Default) {
            testRepo.recognizeText("晚饭吃了面条", date)
        }
        val fastResult = withTimeout(8_000) { fast.await() }
        assertTrue("另一个请求应成功：${fastResult.exceptionOrNull()?.message}", fastResult.isSuccess)

        slow.cancel()
        val outcome = runCatching { slow.await() }
        assertTrue(outcome.exceptionOrNull() is CancellationException)
        delay(300)

        assertTrue(
            "取消一个请求应终止其真实 HTTP Call：$canceledUrls",
            canceledUrls.any { it.contains(server.hostName) && it.contains(server.port.toString()) }
        )
        assertEquals("只有成功的那个请求计一次额度", 1, count("usage_stat"))
        assertEquals("取消的请求不得写任务/候选/餐食", 0, count("recognition_task"))
        assertEquals(0, count("recognition_candidate"))
        assertEquals(0, count("food_log"))
    }
}
