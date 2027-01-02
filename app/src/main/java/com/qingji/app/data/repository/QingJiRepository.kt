package com.qingji.app.data.repository

import com.qingji.app.domain.AppClock
import android.content.Context
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.local.FoodCatalogDatabase
import com.qingji.app.data.local.ImageLifecycle
import com.qingji.app.data.local.PhotoDirs
import com.qingji.app.data.local.SeedData
import com.qingji.app.data.local.entity.CatalogFood
import com.qingji.app.data.local.entity.FoodFavorite
import com.qingji.app.data.local.entity.UserFood
import com.qingji.app.data.local.entity.toFood
import com.qingji.app.data.local.entity.toUserFood
import com.qingji.app.data.local.dao.DailySummary
import com.qingji.app.data.local.dao.MealSummary
import com.qingji.app.data.local.entity.AiConfig
import com.qingji.app.data.local.entity.capabilities
import com.qingji.app.data.local.entity.BodyMeasure
import com.qingji.app.data.local.entity.Diary
import com.qingji.app.data.local.entity.ExerciseLog
import com.qingji.app.data.local.entity.Food
import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.data.local.entity.ProgressPhoto
import com.qingji.app.data.local.entity.UsageStat
import com.qingji.app.data.local.entity.UserProfile
import com.qingji.app.data.local.entity.WaterLog
import com.qingji.app.data.local.entity.WeightLog
import com.qingji.app.data.prefs.ApiKeyStore
import com.qingji.app.data.prefs.SettingsStore
import com.qingji.app.data.prefs.SettingsKeys
import com.qingji.app.data.remote.AiException
import com.qingji.app.data.remote.AiRecognitionResult
import com.qingji.app.data.remote.OpenFoodFactsClient
import com.qingji.app.data.local.entity.effectiveVisionModel
import com.qingji.app.ai.model.CapabilityState
import com.qingji.app.ai.model.ModelRequirement
import com.qingji.app.data.remote.ai.UnsupportedCapability
import com.qingji.app.data.remote.ai.AiContentPart
import com.qingji.app.data.remote.ai.AiError
import com.qingji.app.data.remote.ai.countsTowardGatewayCooldown
import com.qingji.app.data.remote.ai.AiMessage
import com.qingji.app.data.remote.ai.AiPrompts
import com.qingji.app.data.remote.ai.AiProvider
import com.qingji.app.data.remote.ai.AiRecognitionParser
import com.qingji.app.data.remote.ai.AiRequest
import com.qingji.app.data.remote.ai.AiResponse
import com.qingji.app.data.remote.ai.AiTokenBudget
import com.qingji.app.data.remote.ai.AiProviderFactory
import com.qingji.app.data.remote.ai.RecognitionTrace
import com.qingji.app.ui.i18n.sNow
import com.qingji.app.domain.AiResultRules
import com.qingji.app.domain.FoodRefinePatch
import com.qingji.app.domain.FoodRefinePatchParser
import com.qingji.app.domain.RefineRequestItem
import com.qingji.app.domain.NutritionCalculator
import com.qingji.app.domain.NutritionMatch
import com.qingji.app.domain.OmniFoodDetail
import com.qingji.app.domain.Per100g
import androidx.room.withTransaction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import kotlin.coroutines.cancellation.CancellationException

/**
 * ============================================================
 * 数据仓库：界面只跟它打交道，不直接碰数据库和网络
 * ------------------------------------------------------------
 * 好处：以后想换数据库、换 AI 服务商，只改这一个文件。
 * 所有返回 Flow 的方法都是「数据一变，界面自动跟着变」。
 * ============================================================
 */
class QingJiRepository(
    private val context: Context,
    /** 阶段B：可注入刷新钩子（生产走 WidgetRefresher，测试记录 Target）。 */
    private val refreshHook: (Context, Set<com.qingji.app.widget.WidgetTarget>) -> Unit =
        { c, targets -> com.qingji.app.widget.WidgetRefresher.refresh(c, targets) },
    /** V2.1阶段A4：独立数据库注入（仅测试用；生产 null 走进程单例）。 */
    private val dbOverride: com.qingji.app.data.local.AppDatabase? = null,
    /**
     * QJ-AI-HISTORY-DATE-V1：仅测试注入的文本分析执行器（生产 null 走 AiProvider）。
     * 用于在单测里捕获真正发给模型的 facts，验证历史日期数据未串到今天。
     */
    private val analyzeExecutor: (suspend (AiConfig, String, String) -> Result<String>)? = null,
    /** B01/v1.6.0：AI 服务提供者，生产按配置协议路由（OpenAI 兼容/Anthropic/Gemini 原生）。 */
    private val aiProvider: AiProvider = AiProviderFactory.routing(),
    /**
     * QJ-MODEL-GATEWAY-INTEGRATION-V2：食物识别统一路由网关（可注入供测试）。
     * 生产默认走带能力持久化的网关；测试可传无 store 的网关验证候选链。
     */
    private val modelGateway: com.qingji.app.ai.model.ModelGateway =
        com.qingji.app.ai.model.ModelGateway(
            store = com.qingji.app.ai.model.ModelCapabilityStore(context)
        ),
    /** V2 可测性：Key 读取可注入（生产走 Android Keystore）；测试注入假 Key 避免依赖 ROM keystore。 */
    private val apiKeyReader: (Int) -> String = { id -> ApiKeyStore.load(context, id).orEmpty() }
) {

    /** 用户自己的数据（可写） */
    private val db = dbOverride ?: AppDatabase.get(context)
    /** 标准食物库（只读，随 APK 预置） */
    private val catalog = FoodCatalogDatabase.get(context)
    /**
     * QJ-GOV-2026-04 / P2-03：网络客户端延迟初始化。
     * 本地只读场景（读档案/体重/历史）不再构造 OkHttp 客户端，
     * 首次真正调用 AI 或条码查询时才创建。数据库/标准库仍是进程单例，不重复创建。
     */
    private val foodApi: OpenFoodFactsClient by lazy { OpenFoodFactsClient() }

    private val catalogDao = catalog.catalogDao()
    private val omniDao = catalog.omniFoodDao()
    private val brandDao = catalog.brandCatalogDao()
    private val takeawayDao = catalog.takeawayDao()
    private val userFoodDao = db.userFoodDao()
    private val userFoodGroupDao = db.userFoodGroupDao()
    private val userBrandDao = db.userBrandDao()
    private val favoriteDao = db.foodFavoriteDao()

    /** 标准库 id 从 100001 起，用户库 id 从 1 起，用这个数字区分来源，永不撞号。 */
    companion object {
        const val CATALOG_ID_START = 100001L

        /**
         * 进程单例（v1.5.9 P2 Repository 收口）：Repository 本身无状态
         * （DB/目录库本就是进程单例、贴纸作用域在 companion），
         * UI 层不再各自 new；只持有 applicationContext，不漏 Activity。
         * 测试注入（dbOverride 等）仍走构造器，不经此入口。
         */
        @Volatile private var instance: QingJiRepository? = null
        fun getInstance(context: Context): QingJiRepository =
            instance ?: synchronized(this) {
                instance ?: QingJiRepository(context.applicationContext).also { instance = it }
            }

        /** 单次逻辑识别真实 HTTP 总尝试上限（降级+截断+快失败共享）。 */
        const val MAX_RECOGNITION_HTTP_ATTEMPTS = 2

        /**
         * v1.5.7 贴纸后台生成作用域：进程级共享，Repository 实例随界面创建销毁，
         * 抠图不能跟着实例一起被取消。SupervisorJob 保证单张失败不拖垮其他贴纸。
         */
        private val stickerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** 正在生成贴纸的记录 id，防同一条记录重复调度（确认全部+单条确认竞态）。 */
        private val stickerInFlight = mutableSetOf<Long>()

        /**
         * 贴纸生成串行门：一图多道菜确认全部时多条记录同时调度，
         * 并发请求 GMS 下载/分割会互相拖超时，生成必须串行。
         * 但普通 Mutex 是 FIFO：覆盖安装后详情打开一次性排队 20 组
         * 历史重抠，新拍餐食被堵在队尾几分钟、叠加负载还引发
         * ML/U2 超时（2026-12-28 真机日志）。改为优先级门：
         * 新餐/用户触发优先，详情历史重抠排队尾；同级 FIFO。
         */
        private class StickerTurn(val priority: Boolean) {
            val granted = kotlinx.coroutines.CompletableDeferred<Unit>()
            var handedOff = false
        }
        private val stickerTurnQueue = mutableListOf<StickerTurn>()
        private var stickerTurnRunning = false

        private suspend fun acquireStickerTurn(priority: Boolean) {
            val turn = StickerTurn(priority)
            synchronized(stickerTurnQueue) {
                if (!stickerTurnRunning && stickerTurnQueue.isEmpty()) {
                    stickerTurnRunning = true
                    turn.handedOff = true
                    return
                }
                stickerTurnQueue.add(turn)
            }
            try {
                turn.granted.await()
            } catch (e: CancellationException) {
                // 排队中被取消：摘出队列；若恰好已被交接（running
                // 归我），必须转交下一个，免得门永久卡死。
                val mustHandOff = synchronized(stickerTurnQueue) {
                    if (stickerTurnQueue.remove(turn)) {
                        false
                    } else {
                        turn.handedOff
                    }
                }
                if (mustHandOff) releaseStickerTurn()
                throw e
            }
        }

        private fun releaseStickerTurn() {
            synchronized(stickerTurnQueue) {
                val next = stickerTurnQueue.firstOrNull { it.priority }
                    ?: stickerTurnQueue.firstOrNull()
                if (next == null) {
                    stickerTurnRunning = false
                } else {
                    stickerTurnQueue.remove(next)
                    next.handedOff = true
                    next.granted.complete(Unit)
                }
            }
        }

        /**
         * 详情历史重抠在途上限（排队+生成中）：打开含多条旧记录的
         * 页面不再一次性堆 20 组。超限本次不入队、也不记已试，
         * 下次打开详情再排；新餐不受此限且走优先队。
         */
        private const val DETAIL_RESPLIT_MAX_PENDING = 4
        private var detailResplitPending = 0

        /** 详情按需重抠已试过的同图组（imagePath|logIds），防反复打开详情循环重抠。 */
        private val stickerResplitAttempted = mutableSetOf<String>()

        /**
         * 同图攒批：确认全部时同图多道菜逐条落库、逐条调度，旧代码每条
         * 都进串行队列重复整组判定。按 imagePath 攒 300ms 再整组跑一次，
         * logId 去重、forceResplit 取或。
         */
        private class StickerBatch(
            val logIds: MutableSet<Long> = mutableSetOf(),
            var forceResplit: Boolean = false,
            var started: Boolean = false,
            var job: kotlinx.coroutines.Job? = null,
            // 批次里只要混入一次新餐/用户触发就不是纯详情重抠，
            // 合并不能把新餐降级到队尾。
            var detailOnly: Boolean = true
        )
        private val stickerBatches = mutableMapOf<String, StickerBatch>()
        private const val STICKER_BATCH_DEBOUNCE_MS = 300L
        /** 搜索 / 默认列表一次最多返回多少条（界面一屏也就用得掉这些） */
        const val SEARCH_LIMIT = 50
        /** 默认列表里给「自己录的食物」预留的条数，剩下的位置交给标准库补 */
        const val DEFAULT_CUSTOM_LIMIT = 15
    }

    // ---------- 个人档案 ----------
    fun observeProfile(): Flow<UserProfile?> = db.userProfileDao().observe()
    /** 阶段B：档案字段差异 → 刷新目标（纯函数，可单测；不动 DB）。 */
    internal fun targetsForProfileChange(
        old: UserProfile?, new: UserProfile
    ): Set<com.qingji.app.widget.WidgetTarget> {
        val targets = mutableSetOf<com.qingji.app.widget.WidgetTarget>()
        if (old == null || old.dailyKcalGoal != new.dailyKcalGoal ||
            old.proteinGoalG != new.proteinGoalG ||
            old.carbGoalG != new.carbGoalG || old.fatGoalG != new.fatGoalG
        ) targets.add(com.qingji.app.widget.WidgetTarget.OVERVIEW)
        if (old == null || old.heightCm != new.heightCm || old.birthday != new.birthday ||
            old.gender != new.gender || old.targetWeight != new.targetWeight ||
            old.startWeight != new.startWeight || old.unit != new.unit
        ) targets.add(com.qingji.app.widget.WidgetTarget.BODY_DATA)
        // V2.1：单位变化同时影响体重闪记显示
        if (old != null && old.unit != new.unit) targets.add(com.qingji.app.widget.WidgetTarget.WEIGHT)
        return targets
    }

    suspend fun saveProfile(profile: UserProfile) {
        val old = db.userProfileDao().observe().firstOrNull()
        db.userProfileDao().save(profile)
        // 阶段B：按实际字段差异定向刷新，不一律 ALL。
        val targets = targetsForProfileChange(old, profile)
        if (targets.isNotEmpty()) refreshHook(context, targets)
    }

    /** V6.1：当前画像快照（提案生成与验证用，不走 Flow）。 */
    suspend fun currentProfile(): UserProfile? = db.userProfileDao().get()

    /**
     * V6.1：健康目标 CAS 更新。只改传入的字段，其余保持原值。
     * 返回 false = 版本冲突（用户在提案生成后手动改过目标），提案应标 STALE。
     */
    suspend fun casUpdateHealthGoals(
        targetWeightKg: Double? = null,
        waterGoalMl: Int? = null,
        dailyKcalGoal: Int? = null,
        proteinGoalG: Int? = null,
        carbGoalG: Int? = null,
        fatGoalG: Int? = null,
        baseVersion: Long
    ): Boolean = db.userProfileDao().casUpdateHealthGoals(
        targetWeight = targetWeightKg,
        waterGoalMl = waterGoalMl,
        kcal = dailyKcalGoal,
        protein = proteinGoalG,
        carb = carbGoalG,
        fat = fatGoalG,
        baseVersion = baseVersion,
        now = System.currentTimeMillis()
    ) == 1

    // ---------- AI 配置（多服务统一入口） ----------
    /** 观察全部服务配置（配置页列表用）。 */
    fun observeAiConfigs(): Flow<List<AiConfig>> = db.aiConfigDao().observeAll()
    suspend fun getAiConfigs(): List<AiConfig> = db.aiConfigDao().getAll()

    /**
     * 当前激活配置。统一入口：所有 AI 业务经这里取配置，绝不各自读固定 id。
     * 读取流程：Settings 里的激活 id → 命中则用它；id=0（老用户首次升级/未配置）
     * 则取现有第一条配置并把它的 id 写回 Settings（迁移），以后就固定了。
     */
    suspend fun getActiveAiConfig(): AiConfig? {
        val dao = db.aiConfigDao()
        val savedId = SettingsStore.observe(context).first().aiActiveProviderId
        if (savedId > 0) {
            val hit = dao.getById(savedId)
            if (hit != null) return hit
        }
        // 未设置或指向已删配置：回退到第一条现存配置并写回（删当前服务后自动选其它）
        val fallback = dao.getAll().firstOrNull()
        if (fallback != null) setActiveAiConfig(fallback.id)
        return fallback
    }

    /** 当前激活配置的 API Key（按该配置 id 从加密存储读）。 */
    suspend fun getActiveApiKey(): String =
        getActiveAiConfig()?.let { ApiKeyStore.load(context, it.id).orEmpty() }.orEmpty()

    /** 切换当前服务：只写激活 id，不碰任何配置行、不清 Key。 */
    suspend fun setActiveAiConfig(id: Int) {
        SettingsStore.set(context, SettingsKeys.AI_ACTIVE_PROVIDER_ID, id)
    }

    /**
     * 新增或更新服务。id=0 = 新增，分配 max(id)+1 保证唯一且稳定；
     * 编辑传入原 id 保留。改名/改地址都不动 id。
     */
    suspend fun saveAiConfig(config: AiConfig, key: String? = null): AiConfig {
        val id = if (config.id > 0) config.id else (db.aiConfigDao().maxId() ?: 0) + 1
        val saved = config.copy(id = id, updatedAt = System.currentTimeMillis())
        db.aiConfigDao().save(saved)
        // 传了 key 才覆盖该配置的 Key；null = 保持原 Key（编辑留空）
        // v1.6.0 渠道中心：同渠道填一次 Key 同步到其它模型配置，旧配置不迁移；
        // 自定义渠道只认同一 Base URL，不同站点不串 Key。Key 仍只进加密存储。
        if (key != null) {
            ApiKeyStore.save(context, id, key)
            if (key.isNotBlank()) {
                val targets = com.qingji.app.ai.model.AiChannelCenter
                    .keySyncTargetIds(saved, db.aiConfigDao().getAll())
                targets.forEach { ApiKeyStore.save(context, it, key) }
            }
        }
        // 首次保存（还没有激活服务）自动激活第一条，避免用户存完还要手动切
        if (getActiveAiConfig() == null) setActiveAiConfig(id)
        return saved
    }

    /** 删除服务：只删指定 id 的行与 Key；若删的是当前激活，自动切到其余第一条，没有则置 0。 */
    suspend fun deleteAiConfig(id: Int) {
        db.aiConfigDao().deleteById(id)
        ApiKeyStore.clear(context, id)
        // V4：删除配置后同步清理该配置全部能力缓存（含旧版 caps_id 与各指纹桶）
        com.qingji.app.ai.model.ModelCapabilityStore(context).clear(id)
        val active = SettingsStore.observe(context).first().aiActiveProviderId
        if (active == id) {
            val next = db.aiConfigDao().getAll().firstOrNull()?.id ?: 0
            setActiveAiConfig(next)
        }
    }

    suspend fun hasApiKey(id: Int): Boolean = ApiKeyStore.isSet(context, id)
    /** 按指定 id 读 Key（编辑某配置时「留空保持原 Key」用）。 */
    fun getApiKeyFor(id: Int): String = apiKeyReader(id)

    /**
     * 观察当前激活配置（随切换实时刷新）。
     * 与 getActiveAiConfig() 同样处理「active id 未设置（0）或指向已删配置」：
     * 回退到第一条现存配置，避免配置页显示「无当前服务」而实际 AI 调用在用第一条。
     * 注意 Flow 里不写 DataStore（getActiveAiConfig 会在首次调用时写回），这里只做只读回退。
     */
    fun observeAiConfig(): Flow<AiConfig?> =
        SettingsStore.observe(context).map { it.aiActiveProviderId }
            .flatMapLatest { id ->
                db.aiConfigDao().observeById(id).flatMapLatest { hit ->
                    if (hit != null) flowOf(hit)
                    else db.aiConfigDao().observeAll().map { it.firstOrNull() }
                }
            }
    suspend fun getAiConfig(): AiConfig? = getActiveAiConfig()

    /** 单候选执行结果：V3 起保留结构化 [AiError]，不再把类型压成消息字符串供网关判定。 */
    private sealed interface RecognitionAttempt {
        data class Success(val value: AiRecognitionResult) : RecognitionAttempt
        data class Failure(val error: AiError) : RecognitionAttempt
    }

    /**
     * B01：所有 AI 识别统一走 AiProvider。
     * V3：单候选内部执行器保留原有 2 次快失败重试与截断翻倍预算；
     * 失败返回携带结构化 [AiError] 的 [RecognitionAttempt.Failure]；
     * 用户取消直接抛出 CancellationException，由网关层透传、不切换候选。
     */
    private suspend fun recognizeWithOneProvider(
        config: AiConfig,
        key: String,
        systemPrompt: String,
        userMessage: AiMessage,
        temperature: Double,
        forceJsonObject: Boolean,
        requestId: String = "",
        // P1-2：默认就带预算，调用方漏传（如 refineMeal 曾漏传）也不再无上限。
        maxTokens: Int? = AiTokenBudget.DEFAULT_MAX_TOKENS,
        deepRecognition: Boolean = false
    ): RecognitionAttempt {
        var lastFailure: RecognitionAttempt.Failure? = null
        var currentMaxTokens = maxTokens
        // 共享重试预算：字段降级重发与截断/快失败重试合并计数，
        // 单次逻辑识别真实 HTTP 总尝试封顶 2，不再叠加连发 3–4 趟。
        var httpAttemptsUsed = 0
        for (attempt in 0 until 2) {
            if (httpAttemptsUsed >= MAX_RECOGNITION_HTTP_ATTEMPTS) break
            // 取消发生在重试/截断翻倍之间时，不再发起下一次请求
            currentCoroutineContext().ensureActive()
            val attemptStartMs = System.currentTimeMillis()
            try {
                val response = aiProvider.generate(
                    AiRequest(
                        config = config,
                        key = key,
                        messages = listOf(AiMessage.system(systemPrompt), userMessage),
                        temperature = temperature,
                        maxTokens = currentMaxTokens,
                        forceJsonObject = forceJsonObject,
                        disableThinking = true,
                        deepRecognition = deepRecognition,
                        onHttpAttempt = {
                            httpAttemptsUsed++
                            recordAiHttpAttempt()
                        },
                        maxHttpAttempts =
                            MAX_RECOGNITION_HTTP_ATTEMPTS - httpAttemptsUsed
                    )
                )
                // 识别类调用的 usage 此前只进计时日志就丢了，这里落库供
                // 「我的」页累计（截断重试的那一趟同样花了 token，一并记）
                com.qingji.app.data.ai.AiTokenUsageRecorder.record(
                    context = context,
                    usage = response.usage,
                    providerId = config.id,
                    modelId = response.actualModel ?: response.model.orEmpty(),
                    taskType = "recognition"
                )
                if (requestId.isNotBlank()) {
                    val detail = buildString {
                        append("model=").append(response.actualModel.orEmpty())
                        append(" contentLen=").append(response.contentLength)
                        append(" finish=").append(response.finishReason ?: "none")
                    }
                    com.qingji.app.data.remote.RecognitionPerf.stage(requestId, "network", detail)
                }
                if (response.finishReason == "length") {
                    // 截断多半是思考耗尽预算：自动以翻倍上限重试一次再报错
                    // （封顶 8192，glm-4v 钳 1024，与聊天/refine/analyze 同口径）。
                    if (attempt == 0 &&
                        httpAttemptsUsed < MAX_RECOGNITION_HTTP_ATTEMPTS
                    ) {
                        val model = if (userMessage.parts.any { it is AiContentPart.ImageBase64 }) {
                            config.effectiveVisionModel()
                        } else {
                            config.textModel
                        }
                        currentMaxTokens =
                            AiTokenBudget.truncationRetryMaxTokens(currentMaxTokens, model)
                        continue
                    }
                    throw AiTokenBudget.truncationError()
                }
                val parsed = try {
                    AiRecognitionParser.parse(response.content)
                } catch (e: org.json.JSONException) {
                    return RecognitionAttempt.Failure(
                        AiError.InvalidResponse("AI 返回的不是合法 JSON，无法自动拆条")
                    )
                }
                if (requestId.isNotBlank()) {
                    com.qingji.app.data.remote.RecognitionPerf.stage(requestId, "parse")
                }
                return RecognitionAttempt.Success(parsed)
            } catch (e: CancellationException) {
                throw e
            } catch (e: AiError) {
                val failure = RecognitionAttempt.Failure(e)
                lastFailure = failure
                // V3 错误表：只对快失败（网络断连/5xx）在同一候选内重试一次；
                // 超时/限流不立即重试（避免等待翻倍），JSON/配置/取消不重试。
                val fastFailure = e is AiError.Network || e is AiError.ModelUnavailable
                val elapsedMs = System.currentTimeMillis() - attemptStartMs
                if (attempt == 0 && fastFailure &&
                    httpAttemptsUsed < MAX_RECOGNITION_HTTP_ATTEMPTS &&
                    AiTokenBudget.shouldRetryFastFailure(elapsedMs)
                ) continue
                return failure
            } catch (e: AiException) {
                // 解析器旧异常（PARSE:...）转为结构化 InvalidResponse；V3 起 JSON 格式错误不重试
                return RecognitionAttempt.Failure(AiError.InvalidResponse(e.message.orEmpty()))
            } catch (e: Exception) {
                return RecognitionAttempt.Failure(AiError.Unknown(e.message?.take(120).orEmpty()))
            }
        }
        return lastFailure ?: RecognitionAttempt.Failure(AiError.Unknown("AI 结果解析失败，请重试"))
    }

    // ---------- QJ-MODEL-GATEWAY-INTEGRATION-V2：食物识别统一路由 ----------

    /**
     * 按任务能力从 ModelGateway 取候选链，逐候选执行食物识别。
     *
     * 约束（工单 V2）：
     * - 只替换"用哪个 config/key 发请求"，不改识别任务/候选卡/正式写入流程；
     * - 候选切换只发生在网络/超时/限流/模型不可用/模型不存在(404)等可切换错误，
     *   401/403/JSON 解析失败不切换（v1.5.9：404 切备用并明示首选可能填错）；
     * - 用户取消（CancellationException）立即透传，不切换；
     * - 单候选内部的截断重试与快速失败重试完全沿用 [recognizeWithOneProvider]。
     */
    private suspend fun recognizeViaGateway(
        date: java.time.LocalDate,
        requirements: Set<com.qingji.app.ai.model.ModelRequirement>,
        systemPrompt: String,
        userMessage: AiMessage,
        temperature: Double,
        forceJsonObject: Boolean,
        requestId: String = "",
        maxTokens: Int? = null,
        deepRecognition: Boolean = false,
        trace: RecognitionTrace? = null
    ): Result<AiRecognitionResult> {
        val configs = getAiConfigs().filter { it.id > 0 }
        if (configs.isEmpty()) {
            val detail = "还没配置 AI 服务，去 设置 → AI 服务配置 填一次"
            trace?.let { it.parseStatus = "CONFIGURATION"; emitRecognitionTrace(it) }
            return Result.failure(AiException(detail, AiError.Configuration(detail)))
        }
        val keys = configs.associate { it.id to getApiKeyFor(it.id) }
        val hasKey: (Int) -> Boolean = { !keys[it].isNullOrBlank() }
        val active = getAiConfig()
        // 当前激活配置优先，其余按配置顺序作为备用（与 AI 管家 routePlan 同口径）
        val ordered = listOfNotNull(active?.takeIf { a -> configs.any { it.id == a.id } }) +
            configs.filter { it.id != active?.id }
        val endpoints = modelGateway.endpoints(ordered, hasKey)
        val decision = modelGateway.route(endpoints, requirements, hasKey)
        val candidates = when (decision) {
            is com.qingji.app.ai.model.RouteDecision.Unavailable -> {
                val error = routeUnavailableError(decision)
                trace?.let { it.parseStatus = error.code; emitRecognitionTrace(it) }
                return Result.failure(AiException(error.message ?: error.code, error))
            }
            is com.qingji.app.ai.model.RouteDecision.Available -> decision.candidates
        }
        val configById = ordered.associateBy { it.id }

        var lastFailure: AiError? = null
        // v1.5.9：首选 404 后切备用成功时，候选卡 advice 明示，
        // 不静默烧备用额度；attempts/finalModel 进脱敏 Trace。
        var modelNotFoundNotice: String? = null
        for ((candidateIndex, endpoint) in candidates.withIndex()) {
            // 取消发生在候选切换间隙时不再请求下一个模型
            currentCoroutineContext().ensureActive()
            val config = configById[endpoint.configId] ?: continue
            val key = keys[config.id].orEmpty()
            // 额度闸门：逐候选在真正请求前检查，避免切换候选绕过单日上限
            if (todayAiCalls() >= config.dailyLimit) {
                // 额度是配置级全局闸门，不是模型能力问题：直接返回，不再换候选
                val msg = "今天的 AI 调用已达上限 ${config.dailyLimit} 次，手动搜索和拍照都还能用"
                trace?.let { it.parseStatus = "QUOTA_EXCEEDED"; emitRecognitionTrace(it) }
                return Result.failure(AiException(msg, AiError.QuotaExceeded(msg)))
            }
            val attemptStartMs = System.currentTimeMillis()
            when (val attempt = recognizeWithOneProvider(
                config = config,
                key = key,
                systemPrompt = systemPrompt,
                userMessage = userMessage,
                temperature = temperature,
                forceJsonObject = forceJsonObject,
                requestId = requestId,
                maxTokens = maxTokens,
                deepRecognition = deepRecognition
            )) {
                is RecognitionAttempt.Success -> {
                    // 取消发生在响应返回后、记账前：按取消处理，不计额度/不报成功
                    currentCoroutineContext().ensureActive()
                    modelGateway.reportSuccess(endpoint, requirements)
                    val finalModel = endpoint.modelFor(requirements)
                    trace?.let {
                        it.recordAttempt(
                            finalModel, "OK",
                            System.currentTimeMillis() - attemptStartMs
                        )
                        it.finalModel = finalModel
                        it.fallbackUsed = candidateIndex > 0
                        it.parseStatus = "ok"
                    }
                    val notice = modelNotFoundNotice
                    val value = if (notice == null) attempt.value else attempt.value.copy(
                        advice = listOf(attempt.value.advice.trim(), notice)
                            .filter { it.isNotBlank() }.joinToString("\n")
                    )
                    return Result.success(value)
                }
                is RecognitionAttempt.Failure -> {
                    val error = attempt.error
                    trace?.recordAttempt(
                        endpoint.modelFor(requirements), error.code,
                        System.currentTimeMillis() - attemptStartMs
                    )
                    if (error is AiError.ModelNotFound && candidateIndex == 0 &&
                        candidates.size > 1
                    ) {
                        modelNotFoundNotice =
                            sNow("首选模型可能填错了，已改用备用模型") +
                                " ${candidates[1].modelFor(requirements)}" +
                                sNow("识别，请去设置核对首选模型名")
                    }
                    // 参数兼容 400/422 等不推进冷却（降级成功本就走
                    // reportSuccess）；只认网络/超时/限流/5xx/鉴权。
                    if (error.countsTowardGatewayCooldown) {
                        modelGateway.reportFailure(endpoint.configId)
                    }
                    lastFailure = error
                    // V4：多图能力首次探测（UNKNOWN）返回可靠的结构化「不支持多图」错误时，
                    // 记录 UNSUPPORTED 并切换备用候选；普通 400/格式/体积/鉴权错误不在此列。
                    if (error is AiError.CapabilityUnsupported) {
                        val requirement = error.capability.toRequirement()
                        if (requirement in requirements) {
                            currentCoroutineContext().ensureActive()
                            val priorState = endpoint.capabilities.stateOf(requirement)
                            modelGateway.reportUnsupported(endpoint, requirement)
                            if (priorState == CapabilityState.UNKNOWN) continue
                            trace?.let { it.parseStatus = error.code; emitRecognitionTrace(it) }
                            return Result.failure(error.toLegacy())
                        }
                    }
                    // V3：按稳定 AiError 类型判断是否换候选，不再匹配异常消息关键字
                    if (!isSwitchableFailure(error)) {
                        trace?.let { it.parseStatus = error.code; emitRecognitionTrace(it) }
                        return Result.failure(error.toLegacy())
                    }
                }
            }
        }
        val failure = lastFailure ?: AiError.Configuration("没有可用模型满足本次识别要求")
        trace?.let {
            it.parseStatus = failure.code
            it.fallbackUsed = it.attempts.size > 1
            emitRecognitionTrace(it)
        }
        if (failure is AiError.CapabilityUnsupported &&
            failure.capability == UnsupportedCapability.MULTI_IMAGE_INPUT
        ) {
            val detail = "没有模型支持多图识别（多图输入），请更换支持多图的视觉模型：${failure.message.orEmpty()}"
            return Result.failure(AiException(detail, AiError.CapabilityMissing(detail)))
        }
        return Result.failure(failure.toLegacy())
    }

    /**
     * refineFoodRecognition 用：与 [recognizeViaGateway] 同样的网关候选链，
     * 但直接返回 AiResponse（补丁 JSON 由调用方解析）。
     */
    private suspend fun generateViaGateway(
        date: java.time.LocalDate,
        requirements: Set<com.qingji.app.ai.model.ModelRequirement>,
        request: AiRequest
    ): AiResponse {
        // v1.5.9：修正链同样记脱敏 Trace（只记长度/模型/错误码）
        val trace = RecognitionTrace(
            entry = "refine",
            inputSize = request.messages.sumOf { m ->
                m.parts.sumOf { part ->
                    when (part) {
                        is AiContentPart.Text -> part.text.length
                        is AiContentPart.ImageBase64 -> part.base64.length
                        else -> 0
                    }
                }
            }
        )
        val configs = getAiConfigs().filter { it.id > 0 }
        if (configs.isEmpty()) throw AiError.Configuration("还没配置 AI 服务，去 设置 → AI 服务配置 填一次")
        val keys = configs.associate { it.id to getApiKeyFor(it.id) }
        val hasKey: (Int) -> Boolean = { !keys[it].isNullOrBlank() }
        val active = getAiConfig()
        val ordered = listOfNotNull(active?.takeIf { a -> configs.any { it.id == a.id } }) +
            configs.filter { it.id != active?.id }
        val endpoints = modelGateway.endpoints(ordered, hasKey)
        val decision = modelGateway.route(endpoints, requirements, hasKey)
        val candidates = when (decision) {
            is com.qingji.app.ai.model.RouteDecision.Unavailable ->
                throw routeUnavailableError(decision)
            is com.qingji.app.ai.model.RouteDecision.Available -> decision.candidates
        }
        val configById = ordered.associateBy { it.id }
        var lastError: AiError? = null
        for ((candidateIndex, endpoint) in candidates.withIndex()) {
            currentCoroutineContext().ensureActive()
            val config = configById[endpoint.configId] ?: continue
            if (todayAiCalls() >= config.dailyLimit) {
                val msg = "今天的 AI 调用已达上限 ${config.dailyLimit} 次，手动修改仍然可用"
                throw AiError.QuotaExceeded(msg)
            }
            val attemptStartMs = System.currentTimeMillis()
            try {
                val response = generateWithTruncationRetry(
                    request.copy(config = config, key = keys[config.id].orEmpty())
                )
                currentCoroutineContext().ensureActive()
                modelGateway.reportSuccess(endpoint, requirements)
                trace.recordAttempt(
                    endpoint.modelFor(requirements), "OK",
                    System.currentTimeMillis() - attemptStartMs
                )
                trace.finalModel = endpoint.modelFor(requirements)
                trace.fallbackUsed = candidateIndex > 0
                trace.parseStatus = "ok"
                emitRecognitionTrace(trace)
                return response
            } catch (e: kotlinx.coroutines.CancellationException) {
                // 用户取消：立即终止，不切换候选
                throw e
            } catch (e: AiError) {
                trace.recordAttempt(
                    endpoint.modelFor(requirements), e.code,
                    System.currentTimeMillis() - attemptStartMs
                )
                if (e.countsTowardGatewayCooldown) {
                    modelGateway.reportFailure(endpoint.configId)
                }
                lastError = e
                // V3：结构化类型判断；不切换时原样抛出保留错误类型
                if (!isSwitchableFailure(e)) {
                    trace.parseStatus = e.code
                    trace.fallbackUsed = candidateIndex > 0
                    emitRecognitionTrace(trace)
                    throw e
                }
            } catch (e: Exception) {
                // 未预期异常不当作可切换、也不推进冷却，避免带着错误
                // 语义去试下一个模型或误锁正常模型
                throw AiError.Unknown(e.message?.take(120).orEmpty())
            }
        }
        val failure = lastError ?: AiError.Configuration("没有可用模型满足本次修正要求")
        trace.parseStatus = failure.code
        trace.fallbackUsed = trace.attempts.size > 1
        emitRecognitionTrace(trace)
        throw failure
    }

    /** 脱敏 Trace 落可导出日志，与「识别落卡四段」同 requestId 对照。 */
    private fun emitRecognitionTrace(trace: RecognitionTrace) {
        if (trace.markEmitted()) {
            com.qingji.app.util.AppErrorLog.record("识别Trace", trace.format())
        }
    }

    /**
     * 路由不可用时映射为稳定错误类型：
     * 缺 Key/没配置/全关闭 = 配置问题；能力不足/全部冷却 = 能力或可用性问题；临时不可用 = 服务不可用。
     */
    private fun routeUnavailableError(
        decision: com.qingji.app.ai.model.RouteDecision.Unavailable
    ): AiError = when (decision.reason) {
        com.qingji.app.ai.model.RouteUnavailable.NO_ENDPOINT,
        com.qingji.app.ai.model.RouteUnavailable.ALL_DISABLED,
        com.qingji.app.ai.model.RouteUnavailable.MISSING_KEY ->
            AiError.Configuration(decision.detail)
        com.qingji.app.ai.model.RouteUnavailable.TEMPORARILY_UNAVAILABLE ->
            AiError.ModelUnavailable(decision.detail)
        com.qingji.app.ai.model.RouteUnavailable.MISSING_CAPABILITY,
        com.qingji.app.ai.model.RouteUnavailable.ALL_COOLING_DOWN ->
            AiError.CapabilityMissing(decision.detail)
    }

    /**
     * V3：是否允许把这次失败切换到下一个候选模型。
     * 依据稳定 [AiError] 类型，不再解析异常消息关键字：
     * - 可切换：网络断连 / 超时(含 HTTP 408) / 限流 429 / 5xx 服务不可用 /
     *   流式中断 / 模型不存在 404（v1.5.9，切备用并明示首选可能填错）
     * - 不切换：401/403/400 配置与认证（同渠道重试无意义）、余额不足、
     *   JSON 解析失败、图片过大、取消、未知
     */
    private fun isSwitchableFailure(error: AiError): Boolean = when (error) {
        is AiError.Network,
        is AiError.Timeout,
        is AiError.RateLimited,
        is AiError.UsageWindowExceeded,
        is AiError.ProviderOverloaded,
        is AiError.ModelUnavailable,
        is AiError.ModelNotFound,
        is AiError.StreamInterrupted -> true
        is AiError.Configuration,
        is AiError.InvalidApiKey,
        is AiError.InsufficientBalance,
        is AiError.ImageTooLarge,
        is AiError.ImageCountExceeded,
        is AiError.ImageFormatInvalid,
        is AiError.CapabilityUnsupported,
        is AiError.CapabilityMissing,
        is AiError.QuotaExceeded,
        is AiError.InvalidResponse,
        is AiError.Cancelled,
        is AiError.Unknown,
        is AiError.ToolArgument,
        is AiError.PermissionDenied,
        is AiError.VersionConflict -> false
    }

    private fun UnsupportedCapability.toRequirement(): ModelRequirement = when (this) {
        UnsupportedCapability.IMAGE_INPUT -> ModelRequirement.IMAGE_INPUT
        UnsupportedCapability.MULTI_IMAGE_INPUT -> ModelRequirement.MULTI_IMAGE_INPUT
    }

    private fun AiError.toLegacy(): AiException =
        AiException(message ?: code, this)

    /**
     * P1-2：refine / analyze 与识别、聊天同预算口径——调用方带
     * maxTokens=4096 + disableThinking，这里识别 finish_reason=length
     * 并翻倍重试一次（封顶 8192，glm-4v 钳 1024）；重试仍截断抛
     * [AiTokenBudget.truncationError]，不把截断 JSON/半截分析当成功返回。
     */
    private suspend fun generateWithTruncationRetry(request: AiRequest): AiResponse {
        currentCoroutineContext().ensureActive()
        // 与识别同口径共享预算：降级重发已用掉 2 趟时不再截断重试。
        var httpAttemptsUsed = 0
        val budgeted = request.copy(
            onHttpAttempt = {
                httpAttemptsUsed++
                request.onHttpAttempt?.invoke()
            },
            maxHttpAttempts = MAX_RECOGNITION_HTTP_ATTEMPTS
        )
        val first = aiProvider.generate(budgeted)
        recordGenerateUsage(request, first)
        if (first.finishReason != "length") return first
        if (httpAttemptsUsed >= MAX_RECOGNITION_HTTP_ATTEMPTS) {
            throw AiTokenBudget.truncationError()
        }
        // 截断后准备重试前若已取消，不再发第二次请求
        currentCoroutineContext().ensureActive()
        val model = if (request.messages.any { message ->
                message.parts.any { it is AiContentPart.ImageBase64 }
            }
        ) {
            request.config.effectiveVisionModel()
        } else {
            request.config.textModel
        }
        val retry = aiProvider.generate(
            budgeted.copy(
                maxTokens = AiTokenBudget.truncationRetryMaxTokens(request.maxTokens, model),
                maxHttpAttempts = MAX_RECOGNITION_HTTP_ATTEMPTS - httpAttemptsUsed
            )
        )
        recordGenerateUsage(request, retry)
        if (retry.finishReason == "length") throw AiTokenBudget.truncationError()
        return retry
    }

    /** 修正/分析类非对话调用的 usage 落库（口径同识别，见 AiTokenUsageRecorder）。 */
    private suspend fun recordGenerateUsage(request: AiRequest, response: AiResponse) {
        com.qingji.app.data.ai.AiTokenUsageRecorder.record(
            context = context,
            usage = response.usage,
            providerId = request.config.id,
            modelId = response.actualModel ?: response.model.orEmpty(),
            taskType = "generate"
        )
    }

    // ---------- 首页当天数据 ----------
    fun observeDailySummary(date: LocalDate): Flow<DailySummary?> = db.foodLogDao().observeDailySummary(date)
    fun observeMealSummary(date: LocalDate): Flow<List<MealSummary>> = db.foodLogDao().observeMealSummary(date)
    fun observeFoodLogs(date: LocalDate): Flow<List<FoodLog>> = db.foodLogDao().observeByDate(date)

    /** 相机历史：已保存餐食照片（去重、最近 30 张），文件已不存在的过滤掉。 */
    suspend fun recentMealPhotoPaths(): List<String> =
        db.foodLogDao().recentImagePaths().filter { java.io.File(it).exists() }

    /**
     * 阶段 H：一段日期内的饮食记录，供综合健康报告统计「记录完整度 / 蛋白达标天数」。
     * 只读、不分餐次，聚合放在规则层做，SQL 里不堆统计。
     */
    fun observeFoodLogsRange(from: LocalDate, to: LocalDate): Flow<List<FoodLog>> =
        db.foodLogDao().observeRange(from, to)

    fun observeWaterMl(date: LocalDate): Flow<Int?> = db.waterLogDao().observeTodayMl(date)

    /** QJ-HEALTH-DATE-WATER-004：指定日期的逐笔饮水明细，按 createdAt 升序。 */
    fun observeWaterLogs(date: LocalDate): Flow<List<WaterLog>> = db.waterLogDao().observeByDate(date)

    // ---------- 体重 ----------
    fun observeWeightLogs(): Flow<List<WeightLog>> = db.weightLogDao().observeAll()

    /**
     * 有记录的日期集合（饮食或体重任一），连续天数与历史最长连续共用。
     * 按记录日期算不按录入时刻：补记补上断掉那天，连续就接回来；
     * 删光某天记录，那天就断。首页胶囊、成就统计都读这一份，不各算各的。
     */
    fun observeActiveDates(): Flow<Set<LocalDate>> = combine(
        db.foodLogDao().observeDistinctDates(),
        db.weightLogDao().observeAll()
    ) { foodDates, weightLogs ->
        buildSet {
            addAll(foodDates)
            weightLogs.forEach { add(it.date) }
        }
    }
    suspend fun latestWeight(): WeightLog? = db.weightLogDao().latest()

    /** AI 提案确认改每日热量后同步自定义标记，避免下次改资料被自动值冲掉。 */
    suspend fun syncCustomKcalGoal(kcal: Int) {
        com.qingji.app.data.prefs.SettingsStore.set(
            context, com.qingji.app.data.prefs.SettingsKeys.CUSTOM_KCAL_GOAL,
            kcal.coerceAtLeast(0)
        )
    }

    /**
     * Widget 专用当前有效体重（工单 A3）：排除未来日期回填/误录，同日多条取最新一条。
     * 既有 latest() 保持不变，避免影响首页/曲线页的历史语义。
     */
    suspend fun latestEffectiveWeight(today: LocalDate): WeightLog? =
        db.weightLogDao().latestEffective(today)

    suspend fun saveSleepRecord(record: com.qingji.app.data.local.entity.SleepRecordEntity) {
        db.sleepDao().insert(record)
        refreshHook(context, setOf(com.qingji.app.widget.WidgetTarget.BODY_DATA))
    }

    suspend fun saveWeight(log: WeightLog) {
        // 单条编辑校验：非法体重/体脂不写库（界面已拦，这里兜底）。
        if (!com.qingji.app.domain.RecordEditRules.isValidWeightKg(log.weightKg) ||
            !com.qingji.app.domain.RecordEditRules.isValidBodyFat(log.bodyFat)
        ) return
        db.weightLogDao().save(log)
        com.qingji.app.healthconnect.HealthConnectWriteBack.weight(context, log)
        db.usageStatDao().increment(log.date, "weight")
        // 阶段B：体重变化 → 体重闪记 + 身体数据
        refreshHook(context, setOf(com.qingji.app.widget.WidgetTarget.WEIGHT,
            com.qingji.app.widget.WidgetTarget.BODY_DATA))
    }

    /** 阶段B：单条体重删除（DAO 已有 deleteByDate）。删 0 行不刷新；成功刷 WEIGHT + BODY_DATA。 */
    suspend fun deleteWeight(date: java.time.LocalDate): Boolean {
        // DAO deleteByDate 返回 Unit，先查存在性才知道是否真的删到行（删除 0 行不刷新）。
        val exists = db.weightLogDao().findAll().any { it.date == date }
        if (!exists) return false
        db.weightLogDao().deleteByDate(date)
        refreshHook(context, setOf(com.qingji.app.widget.WidgetTarget.WEIGHT,
            com.qingji.app.widget.WidgetTarget.BODY_DATA))
        return true
    }

    /** 体重删除撤销：快照原样写回（同日期 REPLACE），走势/统计随 Flow 刷新。 */
    suspend fun restoreWeight(log: WeightLog) {
        db.weightLogDao().save(log)
        refreshHook(context, setOf(com.qingji.app.widget.WidgetTarget.WEIGHT,
            com.qingji.app.widget.WidgetTarget.BODY_DATA))
    }

    // ---------- 进展页：身体维度 / 进度照片 / 运动 / 饮水区间 ----------

    /** 全部围度记录（按日期倒序，最新的在最前）。 */
    fun observeBodyMeasures(): Flow<List<BodyMeasure>> = db.bodyMeasureDao().observeAll()

    suspend fun saveBodyMeasure(item: BodyMeasure) = db.bodyMeasureDao().save(item)

    fun observePhotos(): Flow<List<ProgressPhoto>> = db.progressPhotoDao().observeAll()

    suspend fun addPhoto(photo: ProgressPhoto) {
        db.progressPhotoDao().insert(photo)
    }

    suspend fun deletePhoto(id: Long) = db.progressPhotoDao().deleteById(id)

    /** 当天的运动记录（首页热量缺口用） */
    fun observeExerciseLogs(d: LocalDate): Flow<List<ExerciseLog>> =
        observeExerciseRange(d, d)

    fun observeExerciseRange(from: LocalDate, to: LocalDate): Flow<List<ExerciseLog>> =
        db.exerciseLogDao().observeRange(from, to)

    suspend fun addExercise(log: ExerciseLog) {
        // 统一训练体系：日志 + 账本镜像放在同一事务里，失败一起回滚，
        // 不会出现「有运动记录没账本」的半成品（工单 §8 保存原子性）。
        db.withTransaction {
            val newId = db.exerciseLogDao().insert(log)
            // P1-04：账本镜像与源记录同事务、异常同回滚。移除原 runCatching 吞异常的写法，
            // 镜像失败不再伪装成「运动记录保存成功但账本没有」。
            healthRepository().mirrorExerciseLog(log.copy(id = newId))
            db.usageStatDao().increment(log.date, "body")
        }
        // 阶段B：新增运动 → 今日剩余（运动补偿）。仅当日影响 OVERVIEW。
        if (log.date == com.qingji.app.domain.AppClock.today()) {
            refreshHook(context, setOf(com.qingji.app.widget.WidgetTarget.OVERVIEW))
        }
    }

    /** v1.3.7：按 id 取一条有氧记录，给确认页回填「修改」。 */
    suspend fun findExercise(id: Long): ExerciseLog? = db.exerciseLogDao().findById(id)

    /**
     * v1.3.7：修改一条有氧记录。账本镜像先删后重插，避免改了日期/类型后
     * 旧镜像残留（sourceId 虽然一样，但 sourceType 会随 type 变）。
     */
    suspend fun updateExercise(log: ExerciseLog) {
        // V2.1阶段A4：原日期必须在 update 前查（update 后查到的是新日期，会漏判"今天改历史"）。
        val oldDate = db.exerciseLogDao().findById(log.id)?.date
        db.withTransaction {
            db.exerciseLogDao().update(log)
            // P1-04：先删旧镜像再重建，同事务、异常同回滚（不再 runCatching）
            healthRepository().deleteExerciseLogMirror(log.id)
            healthRepository().mirrorExerciseLog(log)
        }
        // 原日期或新日期任一是今天都刷。
        if (oldDate == com.qingji.app.domain.AppClock.today() ||
            log.date == com.qingji.app.domain.AppClock.today()
        ) {
            refreshHook(context, setOf(com.qingji.app.widget.WidgetTarget.OVERVIEW))
        }
    }

    suspend fun deleteExercise(id: Long) {
        // P1-04：删源记录与删账本镜像放在同一事务，同时成功或同时回滚，
        // 杜绝「源没了但账本残留孤儿行导致消耗多计」。
        // 工单 A2：只有删除真的发生（影响行数 > 0）才刷新 OVERVIEW——
        // Widget 的「今日剩余」含运动补偿，删运动后必须与首页同口径即时更新。
        val deleted = db.withTransaction {
            // 删除前先取日期：历史日期的删除不影响今日剩余，避免无差别刷新。
            val logDate = db.exerciseLogDao().findById(id)?.date
            val n = db.exerciseLogDao().deleteByIdCount(id)
            if (n > 0) {
                healthRepository().deleteExerciseLogMirror(id)
                logDate == AppClock.today() || logDate == null
            } else false
        }
        if (deleted) {
            refreshHook(context, setOf(com.qingji.app.widget.WidgetTarget.OVERVIEW))
        }
    }

    /** 统一运动消耗账本（健康体系 V1.0）。懒加载避免和 AppDatabase 初始化抢顺序。 */
    private fun healthRepository(): HealthRepository =
        _healthRepository ?: HealthRepository(context, dbOverride = dbOverride).also { _healthRepository = it }
    private var _healthRepository: HealthRepository? = null

    /** 近一周饮水：取原始记录，界面里按天汇总。 */
    fun observeWaterRange(from: LocalDate, to: LocalDate): Flow<List<WaterLog>> =
        db.waterLogDao().observeRange(from, to)

    /** 近一周饮食：进展页的营养摄入模块用。 */
    fun observeFoodRange(from: LocalDate, to: LocalDate): Flow<List<FoodLog>> =
        db.foodLogDao().observeRange(from, to)

    // ---------- 运动库 ----------

    fun observeExercisePresets(): Flow<List<com.qingji.app.data.local.entity.ExercisePreset>> =
        db.exercisePresetDao().observeAll()

    suspend fun ensurePresetExercises() {
        if (db.exercisePresetDao().count() == 0) {
            db.exercisePresetDao().insertAll(SeedData.presetExercises)
        }
    }

    suspend fun setExerciseFavorite(id: Long, favorite: Boolean) =
        db.exercisePresetDao().setFavorite(id, favorite)

    /** QJ-UNIFIED-REPAIR-V1：只删用户自建运动预设，系统预设按 category 保护。 */
    suspend fun deleteCustomExercisePreset(id: Long): Result<Unit> = runCatching {
        require(db.exercisePresetDao().deleteCustomById(id) == 1) { "只能删除自建运动预设" }
    }

    /** v3.3.0：「最近」页签的数据源，界面里再去重、按这个顺序排。 */
    fun observeRecentExercises(limit: Int = 60) =
        db.exerciseLogDao().observeRecent(limit)

    // ---------- 食物库（v1.0.4：只读标准库 + 用户库，合并后给界面） ----------

    /**
     * 把两路数据拼成界面熟悉的 Food。
     * 收藏存在用户库的 food_favorite 表里、按名字记——标准库只读，写不进去，
     * 而且以后扩库 id 会变，名字才稳定。
     */
    private fun mergeFoods(
        preset: List<CatalogFood>,
        custom: List<UserFood>,
        favoriteNames: Set<String>
    ): List<Food> =
        preset.map { it.toFood(favorite = it.name in favoriteNames) } +
            custom.map { it.toFood(favorite = it.name in favoriteNames || it.favorite) }

    /** 食物库全量：标准 654 条 + 用户自建，按名字排序交给界面分组。 */
    fun observeAllFoods(): Flow<List<Food>> =
        combine(
            catalogDao.observeAll(),
            userFoodDao.observeAll(),
            favoriteDao.observeAll()
        ) { preset, custom, favs ->
            mergeFoods(preset, custom, favs.map { it.name }.toSet())
        }

    /** 「自定义」页签：只显示用户自己录的。 */
    fun observeUserFoods(): Flow<List<Food>> =
        combine(userFoodDao.observeAll(), favoriteDao.observeAll()) { custom, favs ->
            val names = favs.map { it.name }.toSet()
            custom.map { it.toFood(favorite = it.name in names || it.favorite) }
        }

    /**
     * v1.6 TASK-05 数据隔离：「标准库」页签只显示 food_catalog.db 的标准食物，
     * 绝不掺 user_food。收藏仍复用 food_favorite（按名字），不新建第二套。
     */
    fun observeCatalogFoods(): Flow<List<Food>> =
        combine(catalogDao.observeAll(), favoriteDao.observeAll()) { preset, favs ->
            val names = favs.map { it.name }.toSet()
            preset.map { it.toFood(favorite = it.name in names) }
        }

    /** 一次性取全量，给 AI 识别结果校正营养值、查重用。 */
    private suspend fun allFoodsOnce(): List<Food> =
        mergeFoods(catalogDao.findAll(), userFoodDao.findAll(), favoriteDao.allNames().toSet())

    /** 删除自定义食物；标准库只读，id >= 100001 的一律不删。 */
    suspend fun deleteFood(id: Long) {
        if (id >= CATALOG_ID_START) return
        // v1.6：删自定义食物前先清掉它在所有食物组里的关联，避免留孤立关联行。
        // 只删关联、不碰组本身，更不碰 food_log 历史快照。
        userFoodGroupDao.clearItemsOfFood(id)
        userFoodDao.deleteById(id)
    }

    suspend fun setFoodFavorite(id: Long, favorite: Boolean) {
        val name = if (id >= CATALOG_ID_START) {
            catalogDao.findById(id)?.name
        } else {
            userFoodDao.findById(id)?.name
        } ?: return
        if (favorite) favoriteDao.add(FoodFavorite(name)) else favoriteDao.remove(name)
        // 用户自建食物同时留一份在 user_food 里，备份导出时能带出去
        if (id < CATALOG_ID_START) userFoodDao.setFavorite(id, favorite)
    }

    /**
     * 把 AI 识别出来的食物存进用户库（source = user，绝不写只读标准库）。
     * 2026-11-18 修复：原来和标准库同名就直接静默跳过，但 AI 识别的餐名
     * 基本都来自标准库，导致「存进我的食物库」永远存不进去；
     * 现在改成允许与标准库同名（这是主人这一餐自己的折算值，跟标准库是两回事），
     * 只和自定义库自己重名的才去重。
     * @return true = 真的写进去了；false = 自定义库已有同名，跳过
     */
    suspend fun addUserFood(
        name: String,
        kcalPer100g: Double,
        protein: Double,
        carb: Double,
        fat: Double,
        defaultGrams: Double = 100.0
    ): Boolean {
        if (name.isBlank()) return false
        val trimmed = name.trim()
        if (userFoodDao.findByName(trimmed) != null) return false
        userFoodDao.insert(
            UserFood(
                name = trimmed,
                kcalPer100g = kcalPer100g,
                proteinPer100g = protein,
                carbPer100g = carb,
                fatPer100g = fat,
                source = "user",
                defaultGrams = defaultGrams,
                category = com.qingji.app.domain.FoodCategory.guess(trimmed)
            )
        )
        return true
    }

    /**
     * v1.5 阶段二：从「新增/编辑自定义食物」表单整条保存。
     * @param id 0 = 新增；>0 = 编辑已有自定义食物（标准库 id 一律拒绝）
     * @return 保存后的记录 id；名字为空返回 -1；编辑标准库返回 -2
     */
    suspend fun saveCustomFood(
        id: Long = 0,
        name: String,
        brand: String = "",
        kcalPerBasis: Double,
        protein: Double,
        carb: Double,
        fat: Double,
        fiber: Double? = null,
        sodiumMg: Double? = null,
        basis: String = com.qingji.app.domain.FoodNutritionCalculator.PER_100G,
        servingGrams: Double = 100.0,
        barcode: String? = null,
        category: String = "其他",
        note: String = ""
    ): Long {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return -1L
        if (id >= CATALOG_ID_START) return -2L
        val safeBasis = com.qingji.app.domain.FoodNutritionCalculator.normalizeBasis(basis)
        return if (id > 0) {
            val old = userFoodDao.findById(id) ?: return -1L
            val updated = old.copy(
                name = trimmed,
                brand = brand.trim(),
                kcalPer100g = kcalPerBasis.coerceAtLeast(0.0),
                proteinPer100g = protein.coerceAtLeast(0.0),
                carbPer100g = carb.coerceAtLeast(0.0),
                fatPer100g = fat.coerceAtLeast(0.0),
                fiberPer100g = fiber?.takeIf { it >= 0.0 },
                sodiumMgPer100g = sodiumMg?.takeIf { it >= 0.0 },
                defaultGrams = if (servingGrams > 0) servingGrams else old.defaultGrams,
                nutritionBasis = safeBasis,
                barcode = barcode?.trim()?.takeIf { it.isNotEmpty() },
                category = category,
                note = note.trim(),
                source = "user"
            )
            userFoodDao.update(updated)
            id
        } else {
            userFoodDao.insert(
                UserFood(
                    name = trimmed,
                    brand = brand.trim(),
                    kcalPer100g = kcalPerBasis.coerceAtLeast(0.0),
                    proteinPer100g = protein.coerceAtLeast(0.0),
                    carbPer100g = carb.coerceAtLeast(0.0),
                    fatPer100g = fat.coerceAtLeast(0.0),
                    fiberPer100g = fiber?.takeIf { it >= 0.0 },
                    sodiumMgPer100g = sodiumMg?.takeIf { it >= 0.0 },
                    defaultGrams = if (servingGrams > 0) servingGrams else 100.0,
                    nutritionBasis = safeBasis,
                    barcode = barcode?.trim()?.takeIf { it.isNotEmpty() },
                    category = category,
                    note = note.trim(),
                    source = "user"
                )
            )
        }
    }

    /** v1.5：按 id 取一条自定义食物（编辑页回填用），标准库 id 返回 null。 */
    suspend fun findCustomFood(id: Long): com.qingji.app.data.local.entity.Food? {
        if (id <= 0 || id >= CATALOG_ID_START) return null
        return userFoodDao.findById(id)?.toFood()
    }

    // ---------- v1.6 食物库整体重构：自定义食物组（多对多） ----------

    fun observeFoodGroups(): Flow<List<com.qingji.app.data.local.entity.UserFoodGroup>> =
        userFoodGroupDao.observeGroups()

    suspend fun allFoodGroups(): List<com.qingji.app.data.local.entity.UserFoodGroup> =
        userFoodGroupDao.allGroups()

    /** 新建食物组。重名返回 -1，界面提示「已有同名组」。 */
    suspend fun createFoodGroup(name: String, coverUri: String = ""): Long {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || userFoodGroupDao.allGroups().any { it.name == trimmed }) return -1L
        val order = userFoodGroupDao.allGroups().maxOfOrNull { it.sortOrder }?.plus(1) ?: 0
        return userFoodGroupDao.insertGroup(
            com.qingji.app.data.local.entity.UserFoodGroup(
                name = trimmed,
                coverUri = coverUri,
                sortOrder = order
            )
        )
    }

    suspend fun updateFoodGroup(group: com.qingji.app.data.local.entity.UserFoodGroup) =
        userFoodGroupDao.updateGroup(group.copy(updatedAt = System.currentTimeMillis()))

    /** 删组：DAO 事务里先清关联再删组，组内食物本身不动。 */
    suspend fun deleteFoodGroup(groupId: Long) = userFoodGroupDao.deleteGroupCascade(groupId)

    /** 组内食物 id 列表（界面据此从 observeUserFoods 里过滤出成员）。 */
    fun observeGroupFoodIds(groupId: Long): Flow<List<Long>> =
        userFoodGroupDao.observeFoodIdsInGroup(groupId)

    suspend fun groupFoodIds(groupId: Long): List<Long> =
        userFoodGroupDao.foodIdsInGroup(groupId)

    /** 每个组的成员数，界面显示「N 个食物」。 */
    fun observeGroupFoodCount(groupId: Long): Flow<Int> =
        userFoodGroupDao.observeGroupCount(groupId)

    /** 某个食物被加进了哪些组（食物卡片「已归入 N 组」）。 */
    fun observeGroupsOfFood(foodId: Long): Flow<List<Long>> =
        userFoodGroupDao.observeGroupsOfFood(foodId)

    /** 一次性查某食物所在的组（打开「加入组」弹窗时用）。 */
    suspend fun groupsOfFoodOnce(foodId: Long): List<Long> =
        userFoodGroupDao.observeGroupsOfFood(foodId).first()

    /** 把一个食物加入组；重复加入被 DAO 的 IGNORE 吞掉，不会报错。 */
    suspend fun addFoodToGroup(groupId: Long, foodId: Long) =
        userFoodGroupDao.insertItem(
            com.qingji.app.data.local.entity.UserFoodGroupItem(
                groupId = groupId,
                foodId = foodId
            )
        )

    suspend fun removeFoodFromGroup(groupId: Long, foodId: Long) =
        userFoodGroupDao.removeItem(groupId, foodId)

    // ---------- v1.5 阶段四：用户自建外卖品牌 + 品牌菜品 ----------

    fun observeUserBrands(): Flow<List<com.qingji.app.data.local.entity.UserBrand>> =
        userBrandDao.observeBrands()

    suspend fun allUserBrands(): List<com.qingji.app.data.local.entity.UserBrand> =
        userBrandDao.allBrands()

    suspend fun findUserBrand(id: Long): com.qingji.app.data.local.entity.UserBrand? =
        userBrandDao.brandById(id)

    /** 新建品牌。重名返回 -1，界面提示「已有同名品牌」。 */
    suspend fun createUserBrand(
        name: String,
        icon: String = "🏪",
        note: String = "",
        sourceLabel: String = ""
    ): Long {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || userBrandDao.brandByName(trimmed) != null) return -1L
        val order = userBrandDao.brandCount()
        return userBrandDao.insertBrand(
            com.qingji.app.data.local.entity.UserBrand(
                name = trimmed,
                icon = icon.ifBlank { "🏪" },
                note = note.trim(),
                sourceLabel = sourceLabel.trim(),
                sortOrder = order
            )
        )
    }

    suspend fun updateUserBrand(brand: com.qingji.app.data.local.entity.UserBrand) =
        userBrandDao.updateBrand(brand)

    /** 删品牌：DAO 事务里先清菜品再删品牌，杜绝孤立菜品；food_log 是快照不受影响。 */
    suspend fun deleteUserBrand(brandId: Long) = userBrandDao.deleteBrandCascading(brandId)

    fun observeBrandDishes(brandId: Long): Flow<List<com.qingji.app.data.local.entity.UserBrandDish>> =
        userBrandDao.observeDishes(brandId)

    suspend fun findBrandDish(id: Long): com.qingji.app.data.local.entity.UserBrandDish? =
        userBrandDao.dishById(id)

    /** 保存菜品：id<=0 新建，否则整行更新。营养基准非法时回落 PER_100G。 */
    suspend fun saveBrandDish(dish: com.qingji.app.data.local.entity.UserBrandDish): Long {
        val safeBasis = com.qingji.app.domain.FoodNutritionCalculator.normalizeBasis(dish.nutritionBasis)
        val safeSource = com.qingji.app.domain.FoodDataSource.normalize(dish.source)
        val fixed = dish.copy(
            name = dish.name.trim(),
            nutritionBasis = safeBasis,
            source = safeSource,
            servingGrams = if (fixedServingValid(dish.servingGrams)) dish.servingGrams else 100.0,
            kcal = dish.kcal.coerceAtLeast(0.0),
            protein = dish.protein.coerceAtLeast(0.0),
            fat = dish.fat.coerceAtLeast(0.0),
            carb = dish.carb.coerceAtLeast(0.0)
        )
        return if (dish.id <= 0) userBrandDao.insertDish(fixed.copy(id = 0))
        else { userBrandDao.updateDish(fixed); dish.id }
    }

    private fun fixedServingValid(v: Double) = v.isFinite() && v > 0.0

    suspend fun deleteBrandDish(id: Long) = userBrandDao.deleteDishById(id)

    suspend fun setBrandDishFavorite(id: Long, favorite: Boolean) =
        userBrandDao.setDishFavorite(id, favorite)

    /** 搜索页用：全局搜自建菜品。 */
    suspend fun searchUserBrandDishes(keyword: String): List<com.qingji.app.data.local.entity.UserBrandDish> =
        userBrandDao.searchDishes(keyword.trim())

    /**
     * v1.5 阶段四：全局搜索，一次覆盖标准食物/自定义/自建品牌/品牌菜品。
     * @param scope 搜索范围（全部/家庭厨房/外卖快餐/自定义）
     */
    suspend fun searchAllFoods(
        keyword: String,
        scope: com.qingji.app.domain.FoodSearchResult.Scope
    ): List<com.qingji.app.domain.FoodSearchResult> {
        val key = keyword.trim()
        if (key.isEmpty()) return emptyList()
        val out = mutableListOf<com.qingji.app.domain.FoodSearchResult>()

        // 标准 + 自定义食物（现有 searchFood 已支持中文/拼音/别名）
        if (scope == com.qingji.app.domain.FoodSearchResult.Scope.ALL ||
            scope == com.qingji.app.domain.FoodSearchResult.Scope.KITCHEN ||
            scope == com.qingji.app.domain.FoodSearchResult.Scope.CUSTOM
        ) {
            val foods = searchFood(key)
            foods.forEach { f ->
                val isCustom = f.id > 0 && f.id < CATALOG_ID_START
                val isTakeaway = f.brand.isNotBlank() || f.category == com.qingji.app.domain.FoodCategory.FAST_FOOD
                val include = when (scope) {
                    com.qingji.app.domain.FoodSearchResult.Scope.KITCHEN -> !isTakeaway
                    com.qingji.app.domain.FoodSearchResult.Scope.CUSTOM -> isCustom
                    else -> true
                }
                if (include) out.add(com.qingji.app.domain.FoodSearchResult.FoodItem(f))
            }
        }

        // 自建品牌 + 品牌菜品
        if (scope == com.qingji.app.domain.FoodSearchResult.Scope.ALL ||
            scope == com.qingji.app.domain.FoodSearchResult.Scope.TAKEAWAY
        ) {
            val lower = key.lowercase()
            val brands = userBrandDao.allBrands().filter { it.name.contains(key, true) || it.name.lowercase().contains(lower) }
            brands.forEach { b -> out.add(com.qingji.app.domain.FoodSearchResult.BrandItem(b)) }
            val brandNames = userBrandDao.allBrands().associateBy({ it.id }, { it.name })
            userBrandDao.searchDishes(key).forEach { d ->
                out.add(com.qingji.app.domain.FoodSearchResult.DishItem(d, brandNames[d.brandId] ?: ""))
            }
        }
        return out
    }

    /**
     * 自建菜品按实际食用量折算后写入饮食记录（快照式 food_log）。
     * 热量/三宏量走统一折算工具，同一基准，历史记录不受菜品后续编辑影响。
     * @return 写入的克数对应折算是否成功（份量非法时 ratio=0，仍写入 0 值记录）
     */
    suspend fun addBrandDishToMeal(
        dish: com.qingji.app.data.local.entity.UserBrandDish,
        grams: Double,
        mealType: String,
        dayOffset: Int = 0
    ) {
        val consumed = com.qingji.app.domain.FoodNutritionCalculator.compute(
            kcalPerBasis = dish.kcal,
            proteinPerBasis = dish.protein,
            carbPerBasis = dish.carb,
            fatPerBasis = dish.fat,
            basis = dish.nutritionBasis,
            servingGrams = dish.servingGrams,
            grams = grams
        )
        addFoodLog(
            com.qingji.app.data.local.entity.FoodLog(
                date = AppClock.today().minusDays(dayOffset.toLong()),
                mealType = mealType,
                foodName = dish.name,
                grams = grams,
                kcal = consumed.kcal,
                proteinG = consumed.proteinG,
                carbG = consumed.carbG,
                fatG = consumed.fatG,
                source = "manual"
            )
        )
    }

    /**
     * QJ-RECORD-INPUT-UNIFIED-V3：品牌菜品按「日期 + 时刻」写入。
     * 营养折算复用同一个 FoodNutritionCalculator，口径与按天数的版本一致。
     */
    suspend fun addBrandDishToMealAt(
        dish: com.qingji.app.data.local.entity.UserBrandDish,
        grams: Double,
        mealType: String,
        date: java.time.LocalDate,
        time: java.time.LocalTime
    ) {
        val consumed = com.qingji.app.domain.FoodNutritionCalculator.compute(
            kcalPerBasis = dish.kcal,
            proteinPerBasis = dish.protein,
            carbPerBasis = dish.carb,
            fatPerBasis = dish.fat,
            basis = dish.nutritionBasis,
            servingGrams = dish.servingGrams,
            grams = grams
        )
        addFoodLogAt(
            date = date,
            time = time,
            mealType = mealType,
            foodName = dish.name,
            grams = grams,
            kcal = consumed.kcal,
            proteinG = consumed.proteinG,
            carbG = consumed.carbG,
            fatG = consumed.fatG
        )
    }

    // ---------- 轻断食 ----------

    fun observeFastingRange(from: LocalDate, to: LocalDate): Flow<List<com.qingji.app.data.local.entity.FastingLog>> =
        db.fastingLogDao().observeRange(from, to)

    suspend fun saveFasting(log: com.qingji.app.data.local.entity.FastingLog) {
        // 单条编辑校验：计划/实际/进食窗口非法不写库。
        val rules = com.qingji.app.domain.RecordEditRules
        if (!rules.isValidFastingPlanHours(log.planHours) ||
            !rules.isValidFastingActualMinutes(log.actualMinutes) ||
            // 自由断食起止可跨午夜（结束分钟 < 开始分钟合法），只查范围；
            // 方案断食进食窗口须开始早于结束。
            log.eatStartMinute !in 0..1439 || log.eatEndMinute !in 0..1439 ||
            (!log.freeMode && !rules.isValidEatWindow(log.eatStartMinute, log.eatEndMinute))
        ) return
        db.fastingLogDao().save(log)
    }

    /** 单条断食删除（可撤销）：返回快照供撤销写回，无记录返回 null。 */
    suspend fun deleteFasting(
        date: LocalDate
    ): com.qingji.app.data.local.entity.FastingLog? {
        val before = runCatching { db.fastingLogDao().findByDate(date) }.getOrNull()
            ?: return null
        if (db.fastingLogDao().deleteByDate(date) <= 0) return null
        return before
    }

    /** 断食删除撤销：快照原样写回，连续天数/历史随 Flow 刷新。 */
    suspend fun restoreFasting(log: com.qingji.app.data.local.entity.FastingLog) {
        db.fastingLogDao().save(log)
    }

    // ---------- 使用统计 ----------
    /** 「我的」页八格 + 调用统计卡共用：数据一变自动刷新。 */
    fun observeUsageAll(): Flow<List<UsageStat>> = db.usageStatDao().observeAll()

    // ---------- 搜索 / 条数 ----------

    /**
     * 中文、英文名、别名、拼音首字母、拼音全拼一次搜完（标准库 + 用户库一起）。
     * 常吃置顶仍然交给 ViewModel 的 FoodRanking，这里只把精确命中排前面。
     */
    suspend fun searchFood(keyword: String): List<Food> {
        val key = keyword.trim()
        val favs = favoriteDao.allNames().toSet()

        // 空关键词 = 默认列表（还没输入时给用户先看点东西）。
        //
        // 以前是「标准库前 50 条 + 自定义全部」再 take(50)：标准库 654 条一上来
        // 就把 50 个名额占满，用户自己录的食物永远进不了第一屏，等于白录；
        // 而且 userFoodDao.findAll() 没有 LIMIT，自定义食物攒到上千条时会整表读进内存。
        //
        // 现在两路都带上限，顺序就是优先级：
        //   ① 自己录的（最近录的在前，最多 15 条）—— 用户自己建的，最该先看到；
        //   ② 标准库按名字补满剩下的名额（最多 35 条）。
        // 常吃置顶仍然交给 ViewModel 的 FoodRanking 在这 50 条里重排。
        if (key.isEmpty()) {
            val custom = userFoodDao.findTop(DEFAULT_CUSTOM_LIMIT)
            val preset = catalogDao.findTop(SEARCH_LIMIT - custom.size)
            val customFoods = custom.map { it.toFood(favorite = it.name in favs || it.favorite) }
            val presetFoods = preset.map { it.toFood(favorite = it.name in favs) }
            return (customFoods + presetFoods).take(SEARCH_LIMIT)
        }

        // 拼音字段全是小写，纯英文输入统一转小写，避免「MF」搜不到「mf」；
        // 中文字符不受 lowercase() 影响。
        val normalized = key.lowercase()
        return mergeFoods(catalogDao.search(normalized), userFoodDao.search(normalized), favs)
            .sortedWith(
                compareBy<Food>(
                    {
                        when {
                            it.name == normalized || it.nameEn.lowercase() == normalized -> 0
                            it.name.startsWith(normalized) ||
                                it.nameEn.lowercase().startsWith(normalized) -> 1
                            else -> 2
                        }
                    },
                    // 纯素清炒高值异常条目降权：同名正常条目排前面，
                    // 异常条目仍可搜到（搜索页标注数值待核对），不删不改值。
                    {
                        if (NutritionMatch.isSuspectLightEntry(
                                it.name,
                                Per100g(it.kcalPer100g, it.proteinPer100g, it.carbPer100g, it.fatPer100g)
                            ) || NutritionMatch.isSuspectLightEntry(
                                it.nameEn,
                                Per100g(it.kcalPer100g, it.proteinPer100g, it.carbPer100g, it.fatPer100g)
                            )
                        ) 1 else 0
                    },
                    { it.name }
                )
            )
            .take(SEARCH_LIMIT)
    }

    suspend fun foodCount(): Int = catalogDao.count() + userFoodDao.count()

    /**
     * OmniFood8K 一条食物的「细账」：组成明细 + 样本来源 + 异常提示。
     * v1.3.2 界面接入——主表早就搜得到这 166 条，这里把只读新表里的细账
     * 按中文名接出来，给搜索页的份量弹窗展示。
     *
     * 只有 OmniFood8K 来源的食物才有细账：别的来源直接返回 null，
     * 界面不显示这一块，行为和旧版完全一样。
     */
    suspend fun omniFoodDetail(food: Food): OmniFoodDetail? {
        if (food.sourceId != "OmniFood8K") return null
        val entity = omniDao.findByNameCn(food.name) ?: return null
        val nutrition = omniDao.nutritionFor(entity.foodId)
        val sampleId = nutrition?.sourceSampleId?.takeIf { it.isNotBlank() }
        val sample = sampleId?.let { omniDao.sampleById(it) }
        val composition = sample?.let { omniDao.compositionForSample(it.sampleId) } ?: emptyList()
        val issues = sample?.let { omniDao.issuesForSample(it.sampleId) } ?: emptyList()
        // 营养和明细都查不到时，弹一块空卡片没意义，直接当没有
        if (nutrition == null && composition.isEmpty()) return null
        return OmniFoodDetail(
            entity = entity,
            nutrition = nutrition,
            sample = sample,
            composition = composition,
            issueFlags = issues.map { it.issueFlags }
        )
    }

    /** 可订阅的总条数（标准库 + 用户自建），搜索页靠它区分「载入中 / 空 / 没搜到」。 */
    fun observeFoodCount(): Flow<Int> =
        combine(catalogDao.observeCount(), userFoodDao.observeCount()) { a, b -> a + b }

    // ==================== 品牌食物库（第六阶段 UI）====================
    // 用户拍板：外卖快餐 → 选品牌 → 用堂食菜当菜单（301 条真实老乡鸡菜，
    // 标注「堂食·溯源报告2.0」，可搜可收藏可看溯源）。外卖商品 8 张表全空，
    // 空态如实提示，绝不把堂食菜复制成外卖商品（红线 3/15）。

    /** 已启用品牌列表（数据库动态驱动，UI 不写死；换品牌只换菜单）。 */
    fun observeBrands(): Flow<List<com.qingji.app.data.local.entity.BrandEntity>> =
        brandDao.observeBrands()

    /** 某品牌堂食菜菜单（source_id = brandId）。收藏状态按名字绑定现有机制，不动用户数据。 */
    fun observeBrandMenu(brandId: String): Flow<List<com.qingji.app.data.local.entity.Food>> =
        combine(
            catalogDao.observeByBrand(brandId),
            favoriteDao.observeAll()
        ) { dishes, favs ->
            val names = favs.map { it.name }.toSet()
            dishes.map { it.toFood(favorite = it.name in names) }
        }

    /** 某品牌实际有菜的分类（无菜分类不展示）。 */
    suspend fun brandCategories(brandId: String): List<String> = catalogDao.categoriesForBrand(brandId)

    /** 品牌维度搜索：只搜当前品牌的堂食菜，中文/别名/拼音都能搜。 */
    suspend fun searchBrandMenu(brandId: String, keyword: String): List<com.qingji.app.data.local.entity.Food> {
        val key = keyword.trim()
        val favs = favoriteDao.allNames().toSet()
        val rows = if (key.isEmpty()) {
            catalogDao.byBrandAndCategory(brandId, "").take(100)
        } else {
            catalogDao.searchByBrand(brandId, key.lowercase())
        }
        return rows.map { it.toFood(favorite = it.name in favs) }
    }

    /** 一道堂食菜的溯源聚合；没查到 trace 返回 null，界面显示「暂无公开资料」。 */
    suspend fun brandDishDetail(food: com.qingji.app.data.local.entity.Food): com.qingji.app.domain.BrandDishDetail? {
        if (food.sourceId.isBlank()) return null
        val trace = brandDao.traceForDish(food.id.toString()) ?: return null
        return com.qingji.app.domain.BrandDishDetail(
            trace = trace,
            ingredients = brandDao.ingredientsForDish(food.id.toString()),
            processing = brandDao.processingForDish(food.id.toString())
        )
    }

    /** 外卖商品是否有真实数据（首期恒为 0 → UI 显示空态，不造假）。 */
    suspend fun takeawayProductCount(): Int = takeawayDao.productCount()

    /**
     * v1.0.4 起标准食物库随 APK 预置在 assets 里，Room 首次打开时自动拷出来，
     * 不用再逐条灌库，也不会碰到用户任何一条数据。
     *
     * 方法名保留是为了不改动 QingJiApp 和搜索页那个按钮；
     * 现在只做「确认标准库能打开、返回条数」，读失败返回 0，不让 App 崩。
     */
    suspend fun ensurePresetFoods(): Int = try {
        catalogDao.count()
    } catch (e: Exception) {
        com.qingji.app.util.AppErrorLog.record("QingJiRepository", "标准食物库读取失败", e)
        0
    }

    /**
     * 食物库去重（2026-12-26，标准库 1281 → 1249）的一次性收藏迁移。
     * 收藏按名字记：品牌改名后把旧名展开到全部新名，保持去重前
     * 「同名一起点亮」的可见行为（见 FoodCatalogDedup）。
     * 闸门在 qingji_catalog_meta，只跑一次；失败记可导出日志、下次启动重试，
     * 不拦启动。闸门在迁移成功后才写，避免失败被当成已完成。
     */
    suspend fun migrateCatalogDedupFavorites() {
        val prefs = context.getSharedPreferences("qingji_catalog_meta", Context.MODE_PRIVATE)
        if (prefs.getBoolean("catalog_dedup_20261226_favorites_done", false)) return
        val favorites = favoriteDao.allNames().toSet()
        if (favorites.isNotEmpty()) {
            val catalogNames = catalogDao.findAll().map { it.name }.toSet()
            val migrated = com.qingji.app.domain.FoodCatalogDedup
                .migrateFavoriteNames(favorites, catalogNames)
            (migrated - favorites).forEach { favoriteDao.add(FoodFavorite(it)) }
            (favorites - migrated).forEach { favoriteDao.remove(it) }
        }
        prefs.edit().putBoolean("catalog_dedup_20261226_favorites_done", true).commit()
    }

    /** 搜索历史：搜过一次记一笔，重复搜同一个词只刷新时间（keyword 上有唯一索引）。 */
    suspend fun rememberSearch(keyword: String) {
        val key = keyword.trim()
        if (key.isBlank()) return
        db.foodSearchHistoryDao().save(
            com.qingji.app.data.local.entity.FoodSearchHistory(keyword = key)
        )
    }

    /** 搜索页的「最近搜过」快捷词，直接返回词列表，界面不用认识数据库对象。 */
    fun observeSearchHistory(limit: Int = 8): Flow<List<String>> =
        db.foodSearchHistoryDao().observeRecent(limit).map { list -> list.map { it.keyword } }

    // ---------- 写入 ----------
    /** 记一条饮食。顺手把「今天用了几次某功能」+1，对应「我的」页八格统计。 */
    suspend fun addFoodLog(log: FoodLog) {
        val id = db.foodLogDao().insert(log)
        afterFoodLogInserted(log.copy(id = id))
    }

    /**
     * food_log 已落库后的副作用：自动饮水 / HC 写回 / source 计数 / 小组件。
     * 注意 usageStat 口径：这里计的是 log.source（image/text/voice/manual，
     * 「我的」页记录统计），不是 "ai" 调用次数——"ai" 在识别成功时已计
     * （recognizeText/recognizeImages），确认候选不得重复计。
     */
    private suspend fun afterFoodLogInserted(log: FoodLog) {
        // 饮料/汤自动计入饮水：食物库、AI 识别、手动记录都汇聚到这里，一处触发全覆盖。
        maybeAutoWaterForFood(log)
        com.qingji.app.healthconnect.HealthConnectWriteBack.food(context, log, log.id)
        db.usageStatDao().increment(log.date, log.source)
        // 首页数字变了，桌面小组件也要跟着变（不等系统 30 分钟周期刷新）
        com.qingji.app.widget.WidgetRefresher.refresh(context, setOf(com.qingji.app.widget.WidgetTarget.OVERVIEW))
        // v1.5.7：带图记录保存后后台生成饮食贴纸，不拖慢保存本身。
        // 候选确认（单条/全部）、手动带图、AI 提案确认都汇聚到这里，一处触发全覆盖。
        // 历史餐不补生成：只有新落库的记录走这里，老记录 stickerPath 保持 null。
        scheduleStickerGeneration(log)
        maybeAutoEndFastingOnEat(log)
    }

    /**
     * 轻断食中进食自动停止：自由断食判定见 FastingRules.onFoodLogged
     * （进食时刻落在断食段内即结束并保存，补记段前旧餐不中断）；
     * 方案断食把本段提前结束压到段尾。失败只记可导出日志，不拖垮记餐。
     */
    private suspend fun maybeAutoEndFastingOnEat(log: FoodLog) {
        runCatching {
            val settings = SettingsStore.observe(context).first()
            val start = settings.fastingFreeStart
            val now = System.currentTimeMillis()
            // 方案断食（16:8 等）：状态原本纯按时间窗口推导，记录进食
            // 没有任何结束入口，吃了还显示断食中（2026-12-27 mulin 反馈）。
            // 这餐落在当前断食段内就把本段提前结束压到段尾，下一段照常；
            // 补记段外旧餐、记未来餐不影响。与自由断食互不排斥，两边都结。
            if (settings.fastingEnabled) {
                val isFastingDay = AppClock.today().dayOfWeek.value in
                    settings.fastingDays.split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()
                val segment = if (isFastingDay) {
                    com.qingji.app.domain.FastingRules.planFastingSegment(
                        nowMillis = now,
                        eatStartMinute = settings.fastingEatStartMinute,
                        eatEndMinute = settings.fastingEatEndMinute,
                        zone = AppClock.zone
                    )
                } else null
                if (segment != null && log.createdAt in segment.first..now) {
                    SettingsStore.set(
                        context, SettingsKeys.FASTING_PLAN_ENDED_UNTIL, segment.last
                    )
                    com.qingji.app.notify.FastingService.sync(context)
                }
            }
            if (com.qingji.app.domain.FastingRules.onFoodLogged(start, now, log.createdAt) !=
                com.qingji.app.domain.FastingRules.EatDecision.AUTO_END
            ) return@runCatching
            val minutes = com.qingji.app.domain.FastingRules.freeElapsedMinutes(start, now)
            if (com.qingji.app.domain.FastingRules.freeEndIssue(minutes) == null) {
                val zone = java.time.ZoneId.systemDefault()
                val startTime = java.time.Instant.ofEpochMilli(start).atZone(zone).toLocalTime()
                val endTime = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalTime()
                saveFasting(
                    com.qingji.app.data.local.entity.FastingLog(
                        date = AppClock.today(),
                        planHours = com.qingji.app.domain.FastingRules.freePlanHours(minutes),
                        eatStartMinute = startTime.hour * 60 + startTime.minute,
                        eatEndMinute = endTime.hour * 60 + endTime.minute,
                        completed = true,
                        freeMode = true,
                        actualMinutes = minutes
                    )
                )
            }
            SettingsStore.set(context, SettingsKeys.FASTING_FREE_START, 0L)
            com.qingji.app.notify.FastingService.sync(context)
        }.onFailure { e ->
            if (e is kotlinx.coroutines.CancellationException) throw e
            com.qingji.app.util.AppErrorLog.record(
                "轻断食", "进食自动结束断食失败：${e.message}", e
            )
        }
    }

    /**
     * 后台生成饮食贴纸并回写 stickerPath。
     * - 没图：直接跳过；已有真抠图贴纸：跳过；
     * - 已有的是降级方图（sticker_sq_ 或旧版无标记方图）：允许重抠，
     *   旧代码见 stickerPath 非空就永不重试，方图永久留着
     *   （2026-12-25 mulin 新拍苹果仍方图白边）；
     * - 同一张原图多道菜：整组分件（bbox 裁切 → 连通域 → 整图共用回退），
     *   每道菜各自一张贴纸，不再复用兄弟记录的整图贴纸；
     *   分不开回退的共用贴纸带 _shared_ 标记，不反复重抠；
     * - 生成串行执行（优先级门），一图多道菜不并发请求 GMS 下载，
     *   新餐优先于详情历史重抠；
     * - 生成期间记录被删：回写 0 行，删掉刚生成的贴纸文件不留孤儿；
     * - 生成失败：stickerPath 保持原样，原因已由生成器记可导出日志。
     * [forceResplit] 详情页按需重抠旧共用贴纸时传 true。
     */
    /**
     * [detailResplit]=true 为详情打开的历史重抠：低优先 + 在途上限，
     * 超限返回 false（调用方不要记已试，下次打开详情再排）。
     * 其余（新餐落库、模型下载后重抠等用户触发）优先执行。
     */
    private fun scheduleStickerGeneration(
        log: FoodLog,
        forceResplit: Boolean = false,
        detailResplit: Boolean = false
    ): Boolean {
        val imagePath = log.imagePath?.takeIf { it.isNotBlank() } ?: return false
        if (log.id <= 0L) return false
        if (detailResplit) {
            synchronized(stickerTurnQueue) {
                if (detailResplitPending >= DETAIL_RESPLIT_MAX_PENDING) {
                    return false
                }
                detailResplitPending++
            }
        }
        synchronized(stickerBatches) {
            var batch = stickerBatches[imagePath]
            if (batch == null || batch.started) {
                // 已开跑的批次不取消（会误杀生成中任务），新记录另攒一批，
                // 串行锁保证先后，下一批整组复查时自然跳过已完成的。
                batch = StickerBatch()
                stickerBatches[imagePath] = batch
            }
            if (!batch.logIds.add(log.id) && !forceResplit) {
                if (detailResplit) {
                    synchronized(stickerTurnQueue) { detailResplitPending-- }
                }
                return true
            }
            batch.forceResplit = batch.forceResplit || forceResplit
            batch.detailOnly = batch.detailOnly && detailResplit
            batch.job?.cancel()
            val currentBatch = batch
            currentBatch.job = stickerScope.launch {
                try {
                    kotlinx.coroutines.delay(STICKER_BATCH_DEBOUNCE_MS)
                    val (logId, force) = synchronized(stickerBatches) {
                        currentBatch.started = true
                        if (stickerBatches[imagePath] === currentBatch) {
                            stickerBatches.remove(imagePath)
                        }
                        (currentBatch.logIds.minOrNull() ?: log.id) to
                            currentBatch.forceResplit
                    }
                    synchronized(stickerInFlight) {
                        if (!stickerInFlight.add(logId)) return@launch
                    }
                    try {
                        // 整组判定在 generateStickerFor 内按 imagePath 重读
                        // 同图记录，攒批只需带代表 logId + force 标记。
                        // 详情历史重抠低优先，新餐插到队首先跑。
                        acquireStickerTurn(priority = !currentBatch.detailOnly)
                        try {
                            generateStickerFor(logId, force)
                        } finally {
                            releaseStickerTurn()
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        com.qingji.app.util.AppErrorLog.record(
                            "饮食贴纸", "贴纸回写失败 logId=$logId：${e.message}", e
                        )
                    } finally {
                        synchronized(stickerInFlight) {
                            stickerInFlight.remove(logId)
                        }
                    }
                } finally {
                    if (detailResplit) {
                        synchronized(stickerTurnQueue) {
                            detailResplitPending--
                        }
                    }
                }
            }
        }
        return true
    }

    /**
     * 离线模型下载引导确认并下载成功后调用：对触发引导的那张图
     * 强制重抠，完整贴纸替换拍立得方图（工单 C 闭环）。
     */
    fun recutStickerAfterModelDownload(logId: Long) {
        stickerScope.launch {
            val log = runCatching { db.foodLogDao().findById(logId) }.getOrNull()
                ?: return@launch
            com.qingji.app.util.AppErrorLog.record(
                "离线抠图模型", "模型下载完成，自动重抠 logId=$logId", null
            )
            scheduleStickerGeneration(log, forceResplit = true)
        }
    }

    /**
     * 旧算法版本离线真抠图贴纸（后处理已升级，详情打开时重抠一次）。
     * 只认 U2NETP/OFFLINE_CUTOUT，不含 ML_KIT（2026-12-28 提速
     * +止血）：ML 路已摘掉碗沿回收三件套、只填内部洞，旧 ML
     * 贴纸本来就抠得干净，自动重抠只会白跑一遍还可能被颜色
     * 生长污染；离线路径的后处理升级才需要存量重抠。
     */
    private fun isOutdatedSticker(log: FoodLog): Boolean =
        com.qingji.app.data.sticker.StickerKindCodec.baseKind(log.stickerKind) in
            setOf("U2NETP", "OFFLINE_CUTOUT") &&
            log.stickerAlgoVer <
            com.qingji.app.data.sticker.StickerKindCodec.CURRENT_ALGO_VER &&
            !log.stickerPath.isNullOrBlank()

    /**
     * 详情页打开时按需重抠：旧记录一图多道菜共用同一张整图贴纸的，
     * 整组分件换成各自贴纸。不强制迁移、不扫全库，只处理正在看的这一餐；
     * 全组无贴纸的历史餐仍不补生成（原口径不变）；已标记 _shared_
     * （分不开回退过）的不再重试；同一组本进程只试一次，防打开详情循环重抠。
     */
    fun ensureStickersForDetail(logs: List<FoodLog>) {
        // 判定要解码贴纸像素（直边切口/稀疏/旧方图），移出主线程：
        // 详情打开在主线程调用，旧代码同步解码多张图会卡打开动画。
        stickerScope.launch { ensureStickersForDetailIo(logs) }
    }

    private fun ensureStickersForDetailIo(logs: List<FoodLog>) {
        val generator = com.qingji.app.data.sticker.FoodStickerGenerator
        logs.filter { !it.imagePath.isNullOrBlank() }
            .groupBy { it.imagePath!! }
            .values
            .filter { group ->
                group.size > 1 || group.any {
                    generator.isEdgeCutStickerFile(it.stickerPath) ||
                        generator.isSparseStickerFile(it.stickerPath) ||
                        isOutdatedSticker(it)
                }
            }
            .forEach { group ->
                val paths = group.map { it.stickerPath?.takeIf { p -> p.isNotBlank() } }
                if (paths.all { it == null }) return@forEach
                val present = paths.filterNotNull()
                val allDistinct = present.size == group.size &&
                    present.distinct().size == group.size
                val needsResplit = when {
                    // 贴纸文件丢了（清缓存/备份恢复缺附件）
                    present.any { !java.io.File(it).isFile } -> true
                    // 多道菜共用同一文件（旧整图贴纸）或有人没贴纸
                    present.distinct().size < present.size -> true
                    present.size < group.size -> true
                    // 已分件但有降级方图件，详情打开时给一次升级真抠图的机会
                    allDistinct && group.any { generator.isFallbackSquare(it.stickerKind, it.stickerPath) } -> true
                    // 旧版 bbox 切掉半道菜的直边切口贴纸，重抠走扩框自检
                    present.any { generator.isEdgeCutStickerFile(it) } -> true
                    // 旧版低门槛离线抠图的稀疏碎渣贴纸，重抠走质量门控
                    present.any { generator.isSparseStickerFile(it) } -> true
                    // 旧后处理贴纸边缘残缺（含浅色碗沿被吃），重抠走新后处理
                    group.any { isOutdatedSticker(it) } -> true
                    else -> false
                }
                if (!needsResplit) return@forEach
                if (present.isNotEmpty() && present.distinct().size == 1 &&
                    group.all { generator.isSharedFallbackFile(it.stickerKind, it.stickerPath) } &&
                    present.size == group.size
                ) {
                    return@forEach
                }
                val attemptKey = group.first().imagePath + "|" +
                    group.map { it.id }.sorted().joinToString(",")
                synchronized(stickerResplitAttempted) {
                    if (attemptKey in stickerResplitAttempted) return@forEach
                }
                // 低优先 + 在途上限：超限不入队也不记已试，下次
                // 打开详情再排，不一次性堆满队列堵新餐。
                val accepted = scheduleStickerGeneration(
                    group.first(), forceResplit = true, detailResplit = true
                )
                if (!accepted) return@forEach
                synchronized(stickerResplitAttempted) {
                    stickerResplitAttempted.add(attemptKey)
                }
                com.qingji.app.util.AppErrorLog.record(
                    "饮食贴纸",
                    "详情打开按需重抠同图 ${group.size} 道菜贴纸 logIds=${group.map { it.id }}",
                    null
                )
            }
    }

    /** 串行锁内执行：重读同图全部记录，再决定单道生成/整组分件/跳过。 */
    private suspend fun generateStickerFor(logId: Long, forceResplit: Boolean = false) {
        val generator = com.qingji.app.data.sticker.FoodStickerGenerator
        val fresh = runCatching { db.foodLogDao().findById(logId) }.getOrNull() ?: return
        val imagePath = fresh.imagePath?.takeIf { it.isNotBlank() } ?: return
        if (!java.io.File(imagePath).isFile) {
            com.qingji.app.util.AppErrorLog.record(
                "饮食贴纸", "贴纸生成跳过 logId=$logId：原图文件不在了", null
            )
            return
        }
        val siblings = runCatching { db.foodLogDao().findByImagePath(imagePath) }
            .getOrDefault(emptyList())
            .ifEmpty { listOf(fresh) }
            .sortedBy { it.id }

        if (siblings.size == 1) {
            val current = fresh.stickerPath?.takeIf { it.isNotBlank() }
            if (!forceResplit && current != null && java.io.File(current).isFile &&
                !generator.isFallbackSquare(fresh.stickerKind, current) &&
                !generator.isEdgeCutStickerFile(current) &&
                !generator.isSparseStickerFile(current)
            ) {
                return
            }
            val result = generator.generatePerDish(
                context, imagePath,
                listOf(
                    com.qingji.app.data.sticker.FoodStickerGenerator.DishInput(
                        key = logId,
                        region = com.qingji.app.data.sticker.NormalizedRegion
                            .decode(fresh.stickerRegion),
                        grams = fresh.grams
                    )
                )
            ).getOrNull()?.get(logId) ?: return
            val isSquare = result.kind ==
                com.qingji.app.data.sticker.FoodStickerGenerator.Kind.FALLBACK_SQUARE
            if (isSquare && !result.split && current != null &&
                generator.isFallbackSquare(fresh.stickerKind, current)
            ) {
                // 本来就有方图，这次还是整图方图：不换文件、不 churn，下次再试
                // （旧贴纸是碎渣/切口时不走这里，新拍立得直接替换）
                runCatching { result.file.delete() }
                com.qingji.app.util.AppErrorLog.record(
                    "饮食贴纸", "贴纸重抠仍降级方图 logId=$logId，保留旧方图待下次重试", null
                )
                com.qingji.app.data.sticker.OfflineCutoutPrompt.maybeRequest(
                    context, logId, imagePath, generator.mlKitMayRun(context)
                )
                return
            }
            val updated = runCatching {
                db.foodLogDao().updateSticker(logId, result.file.absolutePath, result.storedKind, result.algoVer)
            }.getOrDefault(0)
            if (updated == 0) {
                runCatching { result.file.delete() }
                return
            }
            if (current != null && current != result.file.absolutePath) {
                deleteStickerIfUnreferenced(current)
            }
            com.qingji.app.util.AppErrorLog.record(
                "饮食贴纸",
                "贴纸生成完成 logId=$logId kind=${result.kind} split=${result.split}",
                null
            )
            if (!isSquare) {
                sweepSquareStickers(excludeLogId = logId)
            } else {
                // 降级方图且 ML 不可用/模型未下：引导一键下载，下载完自动重抠
                com.qingji.app.data.sticker.OfflineCutoutPrompt.maybeRequest(
                    context, logId, imagePath, generator.mlKitMayRun(context)
                )
            }
            return
        }

        // 一图多道菜：整组分件
        val paths = siblings.map { it.stickerPath?.takeIf { p -> p.isNotBlank() } }
        val present = paths.filterNotNull()
        val allDistinctExisting = present.size == siblings.size &&
            present.distinct().size == siblings.size &&
            present.all { java.io.File(it).isFile } &&
            siblings.none { generator.isSharedFallbackFile(it.stickerKind, it.stickerPath) }
        if (allDistinctExisting && !forceResplit) return
        if (!forceResplit && present.size == siblings.size &&
            present.distinct().size == 1 &&
            siblings.all { generator.isSharedFallbackFile(it.stickerKind, it.stickerPath) }
        ) {
            // 已试过分不开、整组共用回退贴纸，新记录调度不重复整组重抠
            return
        }

        val results = generator.generatePerDish(
            context, imagePath,
            siblings.map { sibling ->
                com.qingji.app.data.sticker.FoodStickerGenerator.DishInput(
                    key = sibling.id,
                    region = com.qingji.app.data.sticker.NormalizedRegion
                        .decode(sibling.stickerRegion),
                    grams = sibling.grams
                )
            }
        ).getOrNull() ?: return

        if (allDistinctExisting && results.values.all { it.shared }) {
            // 本来已分件成功，这次重抠却分不开（如后来又加了一道同图记录）：
            // 保留已有的各自贴纸，不退化成整图共用
            results.values.map { it.file.absolutePath }.distinct()
                .forEach { deleteStickerIfUnreferenced(it) }
            com.qingji.app.util.AppErrorLog.record(
                "饮食贴纸",
                "同图 ${siblings.size} 道菜重抠分不开，保留已有分件贴纸 logIds=${siblings.map { it.id }}",
                null
            )
            return
        }

        val replacedOld = mutableListOf<String>()
        var anyNonSquare = false
        for (sibling in siblings) {
            val result = results[sibling.id] ?: continue
            if (result.kind !=
                com.qingji.app.data.sticker.FoodStickerGenerator.Kind.FALLBACK_SQUARE
            ) {
                anyNonSquare = true
            }
            val rows = runCatching {
                db.foodLogDao().updateSticker(sibling.id, result.file.absolutePath, result.storedKind, result.algoVer)
            }.getOrDefault(0)
            if (rows == 0) {
                // 记录已删：这份分件没人引用（共用回退可能还被兄弟引用，
                // deleteStickerIfUnreferenced 会数引用，不误删）
                deleteStickerIfUnreferenced(result.file.absolutePath)
                continue
            }
            val old = sibling.stickerPath?.takeIf { it.isNotBlank() }
            if (old != null && old != result.file.absolutePath) replacedOld += old
        }
        replacedOld.distinct().forEach { deleteStickerIfUnreferenced(it) }
        val splitCount = results.values.count { it.split }
        val sharedCount = results.values.count { it.shared }
        com.qingji.app.util.AppErrorLog.record(
            "饮食贴纸",
            "同图 ${siblings.size} 道菜贴纸分件完成 logIds=${siblings.map { it.id }} " +
                "split=$splitCount shared=$sharedCount " +
                "kinds=${results.values.map { it.kind }.distinct()}",
            null
        )
        if (anyNonSquare) {
            sweepSquareStickers(excludeLogId = logId)
        } else {
            com.qingji.app.data.sticker.OfflineCutoutPrompt.maybeRequest(
                context, logId, imagePath, generator.mlKitMayRun(context)
            )
        }
    }

    /**
     * 抠图成功后顺带扫最近记录里的旧方图重抠（每次最多 3 条，
     * 串行队列里逐个跑；重抠成功会再触发下一轮扫，逐步清完）。
     * 这样模型/离线抠图可用后，旧方图不用等用户逐条重记就自动变真抠图。
     */
    private suspend fun sweepSquareStickers(excludeLogId: Long) {
        val generator = com.qingji.app.data.sticker.FoodStickerGenerator
        val recent = runCatching { db.foodLogDao().recentWithSticker(20) }
            .getOrDefault(emptyList())
        val squares = recent.filter {
            it.id != excludeLogId &&
                generator.isFallbackSquare(it.stickerKind, it.stickerPath) &&
                !generator.isSplitFile(it.stickerKind, it.stickerPath)
        }.take(3)
        if (squares.isNotEmpty()) {
            com.qingji.app.util.AppErrorLog.record(
                "饮食贴纸",
                "扫到 ${squares.size} 条旧方图贴纸，排队重抠 logIds=${squares.map { it.id }}",
                null
            )
            squares.forEach { scheduleStickerGeneration(it) }
        }
    }

    /** 删贴纸文件（引用数为 0 才删；白名单外路径绝不删，防备份污染路径）。 */
    private suspend fun deleteStickerIfUnreferenced(stickerPath: String?) {
        if (stickerPath.isNullOrBlank()) return
        if (!PhotoDirs.isAllowedImagePath(context, stickerPath)) return
        val referenced = runCatching {
            db.foodLogDao().countByStickerPath(stickerPath) > 0
        }.getOrDefault(true)
        if (!referenced) {
            runCatching { java.io.File(stickerPath).takeIf { it.exists() }?.delete() }
                .onFailure { e ->
                    com.qingji.app.util.AppErrorLog.record(
                        "饮食贴纸", "贴纸文件删除失败：${e.message}", e
                    )
                }
        }
    }

    /** 识别占位链路阶段 0：持久化任务层（阶段 1 接首页占位与任务页）。 */
    val recognitionTasks: com.qingji.app.data.recognition.RecognitionTaskRepository by lazy {
        com.qingji.app.data.recognition.RecognitionTaskRepository(db)
    }

    /** 逐张确认候选：事务幂等写入 + 事务后副作用 + 名字纠错。 */
    suspend fun confirmRecognitionCandidate(
        candidateId: String
    ): com.qingji.app.data.recognition.RecognitionTaskRepository.ConfirmResult =
        recognitionTasks.confirmCandidate(candidateId) { log, payload ->
            afterFoodLogInserted(log)
            if (payload.aiName.trim().isNotEmpty() &&
                payload.aiName.trim() != payload.name.trim()
            ) {
                rememberAiNameCorrections(listOf(payload.aiName.trim() to payload.name.trim()))
            }
            rememberPortionCalibration(payload)
        }

    /** 确认全部待确认候选：同一事务，任一不过闸整批回滚。 */
    suspend fun confirmAllRecognitionCandidates(
        taskId: String
    ): com.qingji.app.data.recognition.RecognitionTaskRepository.ConfirmAllResult =
        recognitionTasks.confirmAllCandidates(taskId) { log, payload ->
            afterFoodLogInserted(log)
            if (payload.aiName.trim().isNotEmpty() &&
                payload.aiName.trim() != payload.name.trim()
            ) {
                rememberAiNameCorrections(listOf(payload.aiName.trim() to payload.name.trim()))
            }
            rememberPortionCalibration(payload)
        }

    suspend fun addFoodLogs(logs: List<FoodLog>) {
        logs.forEach { addFoodLog(it) }
    }

    /**
     * QJ-RECORD-INPUT-UNIFIED-V3 / 8.1：按「日期 + 具体时刻」写一条饮食记录。
     *
     * 与饮水 addWater(ml, date, time) 完全同构：不新增 time 字段、不改 DAO、
     * 不升数据库版本，只把 (date, time) 按 AppClock.zone 换算成 createdAt 毫秒。
     * · date 仍用于统计过滤（首页/详情按 date 查）；
     * · createdAt 只用于时间展示与同日排序（DAO 已按 createdAt ASC 排）。
     * 旧的两参/带 dayOffset 的调用点全部保持原样。
     */
    suspend fun addFoodLogAt(
        date: java.time.LocalDate,
        time: java.time.LocalTime,
        mealType: String,
        foodName: String,
        grams: Double,
        kcal: Double,
        proteinG: Double,
        carbG: Double,
        fatG: Double,
        source: String = "manual",
        imagePath: String? = null
    ) {
        val createdAt = java.time.LocalDateTime.of(date, time)
            .atZone(com.qingji.app.domain.AppClock.zone)
            .toInstant().toEpochMilli()
        addFoodLog(
            FoodLog(
                date = date,
                mealType = mealType,
                foodName = foodName,
                grams = grams,
                kcal = kcal,
                proteinG = proteinG,
                carbG = carbG,
                fatG = fatG,
                source = source,
                imagePath = imagePath,
                createdAt = createdAt
            )
        )
    }

    /**
     * 工单 A1：删除饮食记录后必须让 Widget 的今日总览即时反映新热量/营养。
     * 只有实际删除了行（影响行数 > 0）才触发 OVERVIEW 定向刷新；
     * id 不存在 / 删除失败 / 事务回滚时不发「数据已更新」的副作用。
     */
    /** 用户手动修正已识别饮食记录：保留原 id/日期/餐次，只更新可编辑字段。 */
    suspend fun updateFoodLog(log: FoodLog) {
        val before = runCatching { db.foodLogDao().findById(log.id) }.getOrNull()
        // v1.5.7：换了原图旧贴纸就失效（抠的是旧图），清掉并按新图重新生成；
        // 没换图时 stickerPath 原样保留，编辑克数/名称不动贴纸。
        val imageChanged = before != null && before.imagePath != log.imagePath
        val toSave = if (imageChanged) {
            // 区域指代的是旧图，一并清掉，新图贴纸重新分件
            log.copy(stickerPath = null, stickerRegion = null, stickerKind = null, stickerAlgoVer = 0)
        } else {
            log
        }
        db.foodLogDao().update(toSave)
        if (imageChanged) {
            deleteStickerIfUnreferenced(before?.stickerPath)
            scheduleStickerGeneration(toSave)
        }
        // 已记录后改克数也记校准样本（真机反馈改过多次没记：此前只有候选确认触发）。
        if (before != null && before.grams != log.grams &&
            (before.aiConfidence != null || before.source in setOf("image", "text", "voice", "ai"))) {
            rememberPortionSample(log.foodName, before.grams, before.grams, log.grams)
        }
        // 已有自动饮水才同步（改份量/改名后重算）；没有就不补建——
        // 用户可能手动删过那条饮水，编辑餐食不该把它复活。
        runCatching {
            val existing = db.waterLogDao().findByFoodLogId(log.id)
            if (existing != null) {
                val ml = drinkWaterMlFor(log)
                if (ml <= 0) {
                    db.waterLogDao().deleteByFoodLogId(log.id)
                } else {
                    db.waterLogDao().update(
                        existing.copy(date = log.date, ml = ml, note = log.foodName)
                    )
                }
            }
        }.onFailure {
            com.qingji.app.util.AppErrorLog.record("饮料汤自动饮水", "编辑餐食同步饮水失败", it)
        }
        refreshHook(context, setOf(com.qingji.app.widget.WidgetTarget.OVERVIEW))
    }

    /** 按食物库分类（内部匹配）或名称兜底，算这条餐食应自动计入的饮水毫升。 */
    private suspend fun drinkWaterMlFor(log: FoodLog): Int {
        val catalog = runCatching { catalogDao.findByName(log.foodName.trim()) }.getOrNull()
        val user = if (catalog == null) {
            runCatching { userFoodDao.findByName(log.foodName.trim()) }.getOrNull()
        } else null
        return com.qingji.app.domain.DrinkWaterRules.waterMl(
            name = log.foodName,
            grams = log.grams,
            category = catalog?.category ?: user?.category ?: "",
            subcategory = catalog?.subcategory ?: ""
        )
    }

    /**
     * 识别偏好「饮料和汤自动计入饮水」开启时，保存饮料/汤顺带加一条饮水记录，
     * note 带餐食名（如「汤面」）、foodLogId 关联餐食，删/改餐食时同步。
     * 失败只记日志、不拖垮餐食保存本身。
     */
    private suspend fun maybeAutoWaterForFood(log: FoodLog) {
        runCatching {
            if (!SettingsStore.observe(context).first().drinkWaterAuto) return
            val ml = drinkWaterMlFor(log)
            if (ml <= 0) return
            val row = WaterLog(
                date = log.date, ml = ml, createdAt = log.createdAt,
                note = log.foodName, foodLogId = log.id
            )
            db.waterLogDao().insert(row)
            com.qingji.app.healthconnect.HealthConnectWriteBack.water(context, row)
        }.onFailure {
            com.qingji.app.util.AppErrorLog.record("饮料汤自动饮水", "自动计入饮水失败", it)
        }
    }

    /** 详情页删一条后留给「撤销」的快照：记录本体 + 自动计入的饮水。 */
    data class DeletedFoodLog(val log: FoodLog, val waterLog: WaterLog?)

    /**
     * 删除单条饮食记录。返回是否真的删到了记录（0 行 = 记录已不存在）。
     * 依赖 Room Flow 自动刷新列表，不另建第二套刷新机制。
     */
    suspend fun deleteFoodLog(id: Long): Boolean {
        val deleted = deleteFoodLogForUndo(id) ?: return false
        purgeDeletedFoodLogFiles(deleted)
        return true
    }

    /**
     * 详情页删除（可撤销）：只删库行，原图/贴纸文件先留着，
     * 撤销窗口内 [restoreDeletedFoodLog] 原样恢复（同 id、同图）；
     * 窗口过了调用方再 [purgeDeletedFoodLogFiles] 清文件。
     * 进程在窗口内被杀只会多留一张无引用图，不会丢记录本体之外的东西。
     */
    suspend fun deleteFoodLogForUndo(id: Long): DeletedFoodLog? {
        val before = runCatching { db.foodLogDao().findById(id) }.getOrNull()
            ?: return null
        val water = runCatching { db.waterLogDao().findByFoodLogId(id) }.getOrNull()
        if (db.foodLogDao().deleteByIdCount(id) <= 0) return null
        // 自动计入的饮水跟着餐食一起删，不留无主饮水（撤销时一并恢复）
        runCatching { db.waterLogDao().deleteByFoodLogId(id) }
        refreshHook(context, setOf(com.qingji.app.widget.WidgetTarget.OVERVIEW))
        return DeletedFoodLog(before, water)
    }

    /** 撤销删除：记录与自动饮水原样写回（insert REPLACE，同 id）。 */
    suspend fun restoreDeletedFoodLog(deleted: DeletedFoodLog) {
        db.foodLogDao().insert(deleted.log)
        deleted.waterLog?.let { runCatching { db.waterLogDao().insert(it) } }
        refreshHook(context, setOf(com.qingji.app.widget.WidgetTarget.OVERVIEW))
    }

    /** 撤销窗口结束：原图/贴纸无引用才真删（同图多菜共用时保留）。 */
    suspend fun purgeDeletedFoodLogFiles(deleted: DeletedFoodLog) {
        // 记录已被撤销恢复时不许清它的图
        if (runCatching { db.foodLogDao().findById(deleted.log.id) }.getOrNull() != null) {
            return
        }
        ImageLifecycle.deleteIfUnreferenced(
            context, deleted.log.imagePath, db,
            com.qingji.app.data.local.ai.AiDatabase.get(context)
        )
        deleteStickerIfUnreferenced(deleted.log.stickerPath)
    }

    // ---------- 用餐详情 ----------

    /** 把这一餐的几条记录整体挪到别的日期 / 餐次（详情页菜单里的「改时间」「改餐次」）。 */
    suspend fun moveMeal(ids: List<Long>, newDate: LocalDate, newMealType: String) {
        if (ids.isEmpty()) return
        db.foodLogDao().moveLogs(ids, newDate, newMealType)
        runCatching { db.waterLogDao().moveByFoodLogIds(ids, newDate) }
        com.qingji.app.widget.WidgetRefresher.refresh(context, setOf(com.qingji.app.widget.WidgetTarget.OVERVIEW))
    }

    /** 整餐替换撤销快照：旧记录 + 旧自动饮水 + 新记录 id。 */
    data class ReplacedMeal(
        val date: LocalDate,
        val mealType: String,
        val oldLogs: List<FoodLog>,
        val oldWaters: List<WaterLog>,
        val newIds: List<Long>
    )

    /**
     * 重新识别后整体替换这一餐（可撤销，v1.5.9 数据 P1）。
     * 范围明示：替换同日同餐次全部记录（大于详情下方点选批），
     * 调用方须先向用户明示并在替换后留撤销条。撤销窗口内旧原图/
     * 贴纸不删（本函数不清文件，窗口结束调用方 purge），撤销原样
     * 恢复旧记录与自动饮水。用事务保证「先删后插」不留半餐。
     */
    suspend fun replaceMealForUndo(
        date: LocalDate,
        mealType: String,
        logs: List<FoodLog>
    ): ReplacedMeal {
        val oldLogs = runCatching {
            db.foodLogDao().findByMeal(date, mealType)
        }.getOrDefault(emptyList())
        val oldIds = oldLogs.map { it.id }
        val oldWaters = oldIds.mapNotNull { id ->
            runCatching { db.waterLogDao().findByFoodLogId(id) }.getOrNull()
        }
        val newIds = db.withTransaction {
            db.foodLogDao().deleteByMeal(date, mealType)
            if (oldIds.isNotEmpty()) db.waterLogDao().deleteByFoodLogIds(oldIds)
            if (logs.isNotEmpty()) db.foodLogDao().insertAll(logs) else emptyList()
        }
        // 重新识别替换出的新餐食同样走自动饮水（开关关着时内部直接返回）
        logs.zip(newIds).forEach { (log, id) -> maybeAutoWaterForFood(log.copy(id = id)) }
        // v1.5.7：替换出的新餐食同样后台生成贴纸（旧贴纸窗口内保留）
        logs.zip(newIds).forEach { (log, id) -> scheduleStickerGeneration(log.copy(id = id)) }
        com.qingji.app.widget.WidgetRefresher.refresh(context, setOf(com.qingji.app.widget.WidgetTarget.OVERVIEW))
        return ReplacedMeal(date, mealType, oldLogs, oldWaters, newIds)
    }

    /** 撤销整餐替换：删新记录及其自动饮水，旧记录/旧饮水原样写回。 */
    suspend fun restoreReplacedMeal(snapshot: ReplacedMeal) {
        db.withTransaction {
            if (snapshot.newIds.isNotEmpty()) {
                db.waterLogDao().deleteByFoodLogIds(snapshot.newIds)
                snapshot.newIds.forEach { db.foodLogDao().deleteById(it) }
            }
            if (snapshot.oldLogs.isNotEmpty()) db.foodLogDao().insertAll(snapshot.oldLogs)
            snapshot.oldWaters.forEach { db.waterLogDao().insert(it) }
        }
        com.qingji.app.widget.WidgetRefresher.refresh(context, setOf(com.qingji.app.widget.WidgetTarget.OVERVIEW))
    }

    /** 撤销窗口结束：旧原图/贴纸无引用才真删（新记录仍引用则保留）。 */
    suspend fun purgeReplacedMealFiles(snapshot: ReplacedMeal) {
        // 已撤销恢复（旧记录在库）不许清它的图。
        val restored = snapshot.oldLogs.any { old ->
            runCatching { db.foodLogDao().findById(old.id) }.getOrNull() != null
        }
        if (restored) return
        val aiDb = com.qingji.app.data.local.ai.AiDatabase.get(context)
        snapshot.oldLogs.mapNotNull { it.imagePath }.distinct()
            .forEach { ImageLifecycle.deleteIfUnreferenced(context, it, db, aiDb) }
        snapshot.oldLogs.mapNotNull { it.stickerPath }.distinct()
            .forEach { deleteStickerIfUnreferenced(it) }
    }

    /** 整体替换这一餐（无撤销，旧文件立即清理）：保留兼容入口。 */
    suspend fun replaceMeal(date: LocalDate, mealType: String, logs: List<FoodLog>) {
        val snapshot = replaceMealForUndo(date, mealType, logs)
        purgeReplacedMealFiles(snapshot)
    }

    /**
     * 带上「口味与做法」重新识别这一餐。
     * 和普通识别走同一条链路，只是额外把用户勾的少油/多糖/清蒸等规则拼进提示词。
     */
    suspend fun refineMeal(
        description: String,
        extraRule: String,
        date: LocalDate
    ): Result<AiRecognitionResult> {
        val config = getAiConfig()
            ?: return Result.failure(
                AiException(
                    "还没配置 AI 服务，去 设置 → AI 服务配置 填一次",
                    AiError.Configuration("还没配置 AI 服务")
                )
            )
        if (!config.enabled) {
            return Result.failure(
                AiException("AI 识别已关闭，去 设置 → AI 服务配置 打开开关", AiError.Configuration("AI 识别已关闭"))
            )
        }
        if (todayAiCalls() >= config.dailyLimit) {
            val msg = "今天的 AI 调用已达上限 ${config.dailyLimit} 次，手动修改仍然可用"
            return Result.failure(AiException(msg, AiError.QuotaExceeded(msg)))
        }

        val rule = AiPrompts.SYSTEM_PROMPT + "\n\n用户偏好（仅调整体验与记录习惯，不得覆盖上面的硬规则、数据真实性与输出契约）：\n" +
            buildRecognitionRules()
        // 用户在重新识别里填的含油/含糖/含盐/烹饪方式/补充说明必须真正带入请求：
        // 放进 user 消息并标明优先级最高，埋在 system 的「用户偏好」段里会被硬规则的默认假设盖掉。
        val userText = if (extraRule.isBlank()) description else
            description + "\n\n【用户确认的口味与做法，优先级最高，必须按此估算】\n" + extraRule
        // V2：重新拆解是纯文字任务，经网关按 TEXT+JSON_OUTPUT 选候选
        val trace = RecognitionTrace("refine-meal", userText.length)
        val result = recognizeViaGateway(
            date = date,
            requirements = com.qingji.app.ai.model.ModelGateway.FOOD_TEXT,
            systemPrompt = rule,
            userMessage = AiMessage.user(userText),
            temperature = 0.1,
            forceJsonObject = true,
            // P1-2：此前漏传 maxTokens，重新识别无预算、截断静默降级。
            // 与文字识别同口径按输入长度给预算，短描述不再一律 4096 喂长思考。
            maxTokens = AiTokenBudget.textRecognitionMaxTokens(
                description.trim().length + extraRule.trim().length
            ),
            trace = trace
        )
        if (result.isSuccess) {
            currentCoroutineContext().ensureActive()
            db.usageStatDao().increment(com.qingji.app.domain.AiDailyLimit.callDate(), com.qingji.app.domain.AiDailyLimit.LOGICAL_TYPE)
            return Result.success(correctWithLocalFood(result.getOrThrow(), trace = trace))
        }
        return result
    }

    /**
     * 食物识别的自然语言补充修正包装。
     *
     * 与识别共用同一道闸门（没配置 / 没启用 / 超日限），**只在真正成功解析到补丁后**
     * 才计一次 AI 调用，失败不扣额度。AI 只回局部补丁，份量变化后的营养数值
     * 由 domain 层用本地口径重算，不采信模型给的数字。
     */
    suspend fun refineFoodRecognition(
        correctionText: String,
        currentItems: List<RefineRequestItem>,
        baseRevision: Int,
        date: LocalDate = AppClock.today()
    ): Result<FoodRefinePatch> = try {
        val config = requireAi(date)
        val requestJson = buildRefineItemsJson(currentItems, baseRevision)
        val userMessage = buildString {
            append("当前识别结果：").append(requestJson)
            append("\n\n用户补充修正：").append(correctionText.trim())
        }
        // V2：重新拆解是纯文字补丁任务，经网关按 TEXT+JSON_OUTPUT 选候选。
        // requireAi(date) 仍保留为闸门（没配/没启用/超限的明确文案）。
        requireAi(date)
        val response = generateViaGateway(
            date = date,
            requirements = com.qingji.app.ai.model.ModelGateway.FOOD_TEXT,
            request = AiRequest(
                config = config,
                key = getApiKeyFor(config.id),
                messages = listOf(AiMessage.system(AiPrompts.REFINE_FOOD_PROMPT), AiMessage.user(userMessage)),
                temperature = 0.0,
                // P1-2：带预算防截断补丁 JSON；按条目数收紧，少条目不喂 4096 长思考。
                maxTokens = AiTokenBudget.refineMaxTokens(currentItems.size),
                forceJsonObject = true,
                disableThinking = true,
                onHttpAttempt = { recordAiHttpAttempt() }
            )
        )
        val parsed = FoodRefinePatchParser.parse(response.content)
        if (parsed.isSuccess) {
            currentCoroutineContext().ensureActive()
            db.usageStatDao().increment(com.qingji.app.domain.AiDailyLimit.callDate(), com.qingji.app.domain.AiDailyLimit.LOGICAL_TYPE)
        }
        parsed
    } catch (e: AiError) {
        // 截断等可行动错误原样透传（含「截断」文案），不埋进「补充修正失败」前缀里截短。
        Result.failure(e.toLegacy())
    } catch (e: AiException) {
        Result.failure(e)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(AiException("补充修正失败：${e.message?.take(100) ?: "未知错误"}"))
    }

    /** 发给模型的当前结果摘要：只给 clientId / 名称 / 克数 / 是否用户手动改过，不给营养值。 */
    private fun buildRefineItemsJson(
        items: List<RefineRequestItem>,
        baseRevision: Int
    ): String {
        val array = org.json.JSONArray()
        items.forEach { item ->
            array.put(
                org.json.JSONObject()
                    .put("clientId", item.clientId)
                    .put("name", item.name)
                    .put("grams", item.grams)
                    .put("kcal", item.kcal)
                    .put("proteinG", item.proteinG)
                    .put("carbG", item.carbG)
                    .put("fatG", item.fatG)
                    .put("userEdited", item.userEdited)
                    .put("editedFields", org.json.JSONArray(item.editedFields.toList()))
            )
        }
        return org.json.JSONObject()
            .put("version", 2)
            .put("baseRevision", baseRevision)
            .put("items", array)
            .toString()
    }

    suspend fun addWater(ml: Int, date: LocalDate) {
        if (ml <= 0) return
        val row = WaterLog(date = date, ml = ml)
        db.waterLogDao().insert(row)
        com.qingji.app.healthconnect.HealthConnectWriteBack.water(context, row)
        db.usageStatDao().increment(date, "water")
        com.qingji.app.widget.WidgetRefresher.refresh(context, setOf(com.qingji.app.widget.WidgetTarget.OVERVIEW))
    }

    /**
     * QJ-HEALTH-DATE-WATER-004：支持指定日期 + 时间的饮水记录。
     * 只复用 WaterLog.createdAt（不新增时间字段/表）：把 (date, time) 按
     * AppClock.zone 转成 epoch 毫秒写进 createdAt，时区口径与全 App 一致（不假设 UTC）。
     * 上面两参的 addWater(ml, date) 保持不变，所有旧调用点无需改动。
     */
    suspend fun addWater(ml: Int, date: LocalDate, time: java.time.LocalTime) {
        if (ml <= 0) return
        val createdAt = java.time.LocalDateTime.of(date, time)
            .atZone(com.qingji.app.domain.AppClock.zone)
            .toInstant().toEpochMilli()
        db.waterLogDao().insert(WaterLog(date = date, ml = ml, createdAt = createdAt))
        db.usageStatDao().increment(date, "water")
        com.qingji.app.widget.WidgetRefresher.refresh(context, setOf(com.qingji.app.widget.WidgetTarget.OVERVIEW))
    }

    /**
     * 单条饮水改量（v1.5.9 可逆）：只改 ml，日期/时刻/来源餐食关联
     * 不动；自动计入的饮水改量后与餐食脱钩属用户手动修正，删餐仍
     * 按 foodLogId 同步删除。非法 ml 拒绝，返回是否写成功。
     * 饮水总量/剩余统计读同一 Flow，自动同步。
     */
    suspend fun updateWaterLog(id: Long, ml: Int): Boolean {
        if (!com.qingji.app.domain.RecordEditRules.isValidWaterMl(ml)) return false
        val before = runCatching { db.waterLogDao().findById(id) }.getOrNull()
            ?: return false
        db.waterLogDao().update(before.copy(ml = ml))
        com.qingji.app.widget.WidgetRefresher.refresh(context, setOf(com.qingji.app.widget.WidgetTarget.OVERVIEW))
        return true
    }

    /** 单条饮水删除（可撤销）：返回快照供撤销写回，无记录返回 null。 */
    suspend fun deleteWaterLog(id: Long): WaterLog? {
        val before = runCatching { db.waterLogDao().findById(id) }.getOrNull()
            ?: return null
        if (db.waterLogDao().deleteById(id) <= 0) return null
        com.qingji.app.widget.WidgetRefresher.refresh(context, setOf(com.qingji.app.widget.WidgetTarget.OVERVIEW))
        return before
    }

    /** 饮水删除撤销：快照原样写回（同 id REPLACE）。 */
    suspend fun restoreWaterLog(log: WaterLog) {
        db.waterLogDao().insert(log)
        com.qingji.app.widget.WidgetRefresher.refresh(context, setOf(com.qingji.app.widget.WidgetTarget.OVERVIEW))
    }

    // ---------- AI 调用（带单日熔断） ----------
    /**
     * 日限计数：统一按实际调用日（AiDailyLimit.callDate），不按餐食/
     * 分析日期。只返回逻辑成功调用数——失败/取消/重试不扣用户额度，
     * 真实 HTTP 数仅作诊断观测、不参与截断（见 AiDailyLimit）。
     */
    private suspend fun todayAiCalls(): Int {
        val callDate = com.qingji.app.domain.AiDailyLimit.callDate()
        return db.usageStatDao()
            .countByType(callDate, com.qingji.app.domain.AiDailyLimit.LOGICAL_TYPE) ?: 0
    }

    /** 真实 HTTP 诊断计数：每次真正发出请求记一次（含重试/降级重发），不扣额度。 */
    suspend fun recordAiHttpAttempt() {
        com.qingji.app.domain.AiDailyLimit.recordHttpAttempt()
    }

    /** AI 管家/聊天入口复用同一配置闸门：未配置、关闭、超日限都在这里挡住。 */
    suspend fun ensureAiAvailable(date: LocalDate): AiConfig {
        val config = getAiConfig()
            ?: throw AiException("还没配置 AI 服务，去 设置 → AI 服务配置 填一次")
        if (!config.enabled) throw AiException("AI 功能已关闭，去 设置 → AI 服务配置 打开开关")
        if (todayAiCalls() >= config.dailyLimit) {
            throw AiException("今天的 AI 调用已达上限 ${config.dailyLimit} 次，手动修改仍然可用")
        }
        return config
    }

    /**
     * 一次助手任务记一次逻辑调用，不按内部 Agent 轮次重复扣。
     * [date] 参数保留兼容旧调用方，计数统一按实际调用日。
     */
    suspend fun recordAiCall(date: LocalDate) {
        db.usageStatDao().increment(com.qingji.app.domain.AiDailyLimit.callDate(), com.qingji.app.domain.AiDailyLimit.LOGICAL_TYPE)
    }

    /**
     * 语音转写走用户配置的 AI 服务商（录音不落盘）。
     * 与识别共用配置闸门和单日上限；成功记一次 ai 调用。
     */
    /**
     * 当前激活配置的语音转写路线（无配置返回 null）。系统语音失败
     * 准备回退云端前先查：NONE（如 MiniMax/Kimi）直接提示手打，
     * 不录音、不发无效转写请求白等。
     */
    suspend fun speechRoute(): com.qingji.app.data.local.entity.SpeechRoute? =
        getAiConfig()?.capabilities()?.speechRoute

    /** 点语音先查闸门：无 Key/无转写接口不录音、不白等。 */
    suspend fun speechTranscribeGate(): com.qingji.app.ui.components.VoiceTranscribeGate {
        val config = getAiConfig()
        return com.qingji.app.ui.components.AiTranscribeFallbackRules.gate(
            hasConfig = config != null,
            enabled = config?.enabled == true,
            hasApiKey = config != null && hasApiKey(config.id),
            speechRoute = config?.capabilities()?.speechRoute
        )
    }

    suspend fun transcribeSpeech(wav: ByteArray): String {
        val config = ensureAiAvailable(AppClock.today())
        val key = getActiveApiKey()
        val text = com.qingji.app.data.remote.ai.SpeechTranscriber.transcribe(config, key, wav)
        recordAiCall(AppClock.today())
        return text
    }

    /**
     * v3.4.0：把用户在确认页改过的名字记下来，下次识别到同样的 AI 原名自动套用。
     * 存的是 DataStore 里一个字符串，不建表、不升 Room 版本。
     */
    suspend fun rememberAiNameCorrections(pairs: List<Pair<String, String>>) {
        if (pairs.isEmpty()) return
        try {
            var raw = SettingsStore.observe(context).first().aiNameCorrections
            pairs.forEach { (from, to) ->
                raw = com.qingji.app.domain.AiNameCorrections.put(raw, from, to)
            }
            SettingsStore.set(context, com.qingji.app.data.prefs.SettingsKeys.AI_NAME_CORRECTIONS, raw)
        } catch (e: Exception) {
            // 记不住纠错不影响这一餐正常保存，静默跳过
        }
    }

    /**
     * 份量校准：用户确认候选卡且最终克数改离卡上建议时，记一条本地样本，
     * 下次同类菜样本足够时在候选卡上明示校准。只存本机 DataStore，
     * 不上传、不进备份包；记失败只进可导出日志，不影响这一餐保存。
     */
    suspend fun rememberPortionCalibration(
        payload: com.qingji.app.data.recognition.RecognitionCandidatePayload
    ) {
        val finalGrams = payload.grams.toDoubleOrNull() ?: return
        rememberPortionSample(payload.name, payload.aiGrams, payload.suggestedGrams, finalGrams)
    }

    suspend fun rememberPortionSample(name: String, aiGrams: Double, suggestedGrams: Double, finalGrams: Double) {
        if (!com.qingji.app.domain.PortionCalibration.shouldRecord(aiGrams, suggestedGrams, finalGrams)) return
        try {
            val raw = SettingsStore.observe(context).first().portionCalibration
            val updated = com.qingji.app.domain.PortionCalibration.record(
                raw = raw,
                dishName = name,
                aiGrams = aiGrams,
                suggestedGrams = suggestedGrams,
                finalGrams = finalGrams,
                todayEpochDay = com.qingji.app.domain.AppClock.today().toEpochDay()
            )
            if (updated != raw) {
                SettingsStore.set(
                    context,
                    com.qingji.app.data.prefs.SettingsKeys.PORTION_CALIBRATION,
                    updated
                )
            }
        } catch (e: Exception) {
            com.qingji.app.util.AppErrorLog.record("份量校准", "记校准样本失败 stage=record", e)
        }
    }

    /** 清空全部份量校准样本（设置页入口）；失败进可导出日志并向上抛给界面提示。 */
    suspend fun clearPortionCalibration() {
        try {
            SettingsStore.set(
                context,
                com.qingji.app.data.prefs.SettingsKeys.PORTION_CALIBRATION,
                ""
            )
        } catch (e: Exception) {
            com.qingji.app.util.AppErrorLog.record("份量校准", "清空校准样本失败 stage=clear", e)
            throw e
        }
    }

    /**
     * 用本地食物库校正 AI 的识别结果。
     *
     * 逻辑：AI 说了「白米饭 150g」，本地库里有「米饭」→ 用本地库的 116 kcal/100g
     * 算出 174 kcal，而不是信模型自己编的数字。匹配不上才保留 AI 的值。
     * 顺带把克数和热量都做一次合理性兜底（防止 0 克、9999 克、每百克 2000 千卡）。
     *
     * v3.4.0：先套用用户的名字纠错，再拿改后的名字去本地库匹配，
     * 否则「改了名却还是按 AI 原名算热量」会让人以为改了没用。
     */
    /**
     * AiChat 提案确认时复用识别护栏：Sanitizer + 本地库匹配
     * （含 NutritionMatch 偏差熔断）+ NutritionSanity + AiSaveGate。
     * 提案生成时算过一次不够——用户编辑提案后数值可任意改，
     * 确认落库前必须按最终值再过一遍。返回校正后条目；
     * 营养未知 / suspect / 闸门不过返回 null，调用方拒绝执行。
     */
    suspend fun sanitizeAiFoodForSave(
        item: com.qingji.app.data.remote.AiFoodItem,
        userEditedFields: Set<String> = emptySet()
    ): com.qingji.app.data.remote.AiFoodItem? {
        if (item.nutritionUnknown) return null
        // W7：用户在候选卡上手动改过名称/克数时，卡面营养是按其克数
        // 比例重算并经用户确认的值，保留原值、不被 correctWithLocalFood
        // 的库匹配静默覆盖；只做非负/NaN/物理上限校验（AiSaveGate），
        // 不过闸返回 null 明示拒绝，不偷偷改数。
        if (userEditedFields.any { it == "foodName" || it == "grams" }) {
            val values = listOf(item.grams, item.kcal, item.proteinG, item.carbG, item.fatG)
            if (values.any { !it.isFinite() || it < 0.0 } || item.grams <= 0.0 ||
                item.grams > 3000.0 || item.kcal > item.grams * 9.0
            ) return null
            val gate = com.qingji.app.domain.AiSaveGate.check(
                listOf(
                    com.qingji.app.domain.AiItemSnapshot(
                        item.name, item.grams, item.kcal,
                        item.proteinG, item.carbG, item.fatG
                    )
                )
            )
            return if (gate.canSave) item else null
        }
        val corrected = correctWithLocalFood(
            AiRecognitionResult(
                mealType = "",
                items = listOf(item),
                totalKcal = item.kcal,
                advice = "",
                needClarify = false
            )
        ).items.firstOrNull() ?: return null
        val suspect = com.qingji.app.domain.NutritionSanity.sanitize(
            corrected.name, corrected.grams, corrected.kcal,
            corrected.proteinG, corrected.carbG, corrected.fatG,
            labelMode = corrected.nutritionSource.equals("label", true)
        ).suspect
        if (suspect) return null
        val gate = com.qingji.app.domain.AiSaveGate.check(
            listOf(
                com.qingji.app.domain.AiItemSnapshot(
                    corrected.name, corrected.grams, corrected.kcal,
                    corrected.proteinG, corrected.carbG, corrected.fatG
                )
            )
        )
        return if (gate.canSave) corrected else null
    }

    private suspend fun correctWithLocalFood(result: AiRecognitionResult, requestId: String = "", trace: RecognitionTrace? = null): AiRecognitionResult {
        // 顺序锁定（勿调换）：① AiRecognitionSanitizer 先做调味料并入
        // 主菜与密度合理性修正 → ② 食物库匹配覆盖 → ③ v1.3.10 宏量
        // 全 0 回填 → ④ NutritionSanity 最终护栏。调换会重复补全或
        // 让库覆盖绕过密度修正。
        val sanitized = com.qingji.app.data.remote.ai.AiRecognitionSanitizer.sanitize(result)
        trace?.let {
            val changed = sanitized.items.count { item ->
                val orig = result.items.firstOrNull { o -> o.name == item.name }
                orig == null || orig.kcal != item.kcal || orig.grams != item.grams
            } + (result.items.size - sanitized.items.size).coerceAtLeast(0)
            it.sanitizerChanges = "changed=$changed/${result.items.size}"
        }
        val corrections = try {
            SettingsStore.observe(context).first().aiNameCorrections
        } catch (e: Exception) {
            ""
        }
        val renamed = if (corrections.isBlank()) {
            sanitized
        } else {
            sanitized.copy(
                items = sanitized.items.map {
                    it.copy(name = com.qingji.app.domain.AiNameCorrections.apply(corrections, it.name))
                }
            )
        }

        val candidates = try {
            val foods = allFoodsOnce()
            // v1.3.10：候选表带上别名（split "|"），AI 叫别名时也能命中同名库条目。
            val base = foods.flatMap {
                val per = Per100g(
                    kcal = it.kcalPer100g,
                    protein = it.proteinPer100g,
                    carb = it.carbPer100g,
                    fat = it.fatPer100g
                )
                // 别名候选保留主条目的生熟状态：冬瓜（生）的别名「冬瓜」
                // 此前状态变 UNKNOWN，绕过生条目降权抢走含肉菜。
                val state = com.qingji.app.domain.FoodState.of(it.name)
                val primary = Triple(it.name, per, state)
                val aliasList = it.aliases.split("|")
                    .map { a -> a.trim() }
                    .filter { a -> a.isNotEmpty() && a != it.name }
                    .map { a -> Triple(a, per, state) }
                listOf(primary) + aliasList
            }
            // F 阶段：版本化只读别名补丁只追加召回候选，不写回公共食物库。
            // 版本不匹配时 loader 返回失败，这里跳过补丁，保持旧行为不误伤。
            val patch = com.qingji.app.domain.FoodAliasPatchLoader.load(context).getOrNull()
            val patchCandidates = if (patch == null) emptyList() else {
                val byId = foods.associateBy { it.id }
                patch.aliases.flatMap { entry ->
                    entry.candidateFoodIds.mapNotNull { id ->
                        byId[id]?.let { food ->
                            Triple(
                                entry.alias,
                                Per100g(
                                    kcal = food.kcalPer100g,
                                    protein = food.proteinPer100g,
                                    carb = food.carbPer100g,
                                    fat = food.fatPer100g
                                ),
                                com.qingji.app.domain.FoodState.of(food.name)
                            )
                        }
                    }
                }
            }
            base + patchCandidates
        } catch (e: Exception) {
            emptyList()
        }
        if (candidates.isEmpty()) {
            // 库加载失败/为空也不能绕过护栏：与正常路径同口径过 NutritionSanity
            // （标签照抄除外），否则含肉菜纯蔬菜密度原样落卡。
            val guardedEmpty = renamed.items.map { item ->
                if (item.nutritionSource.equals("label", true)) return@map item
                val fixed = com.qingji.app.domain.NutritionSanity.sanitize(
                    item.name, item.grams, item.kcal, item.proteinG, item.carbG, item.fatG
                )
                if (fixed.corrected) item.copy(
                    kcal = fixed.kcal, proteinG = fixed.proteinG,
                    carbG = fixed.carbG, fatG = fixed.fatG,
                    confidence = minOf(item.confidence, 0.6)
                ) else item
            }
            val audited = auditNutritionConsistency(
                renamed.copy(items = guardedEmpty, totalKcal = guardedEmpty.sumOf { it.kcal })
            )
            logRecognitionFourStage(result, renamed, emptyList(), audited)
            trace?.let {
                it.matchSummary = "catalog=0 label=" +
                    audited.items.count { i -> i.nutritionSource.equals("label", true) } +
                    " estimate=" + audited.items.count { i ->
                        !i.nutritionSource.equals("label", true)
                    }
                emitRecognitionTrace(it)
            }
            return audited
        }

        // 四段日志第③段：逐条记库命中情况，与 items 同序。
        val hitDescs = mutableListOf<String>()
        val items = renamed.items.map { item ->
            val grams = NutritionMatch.saneGrams(item.grams)
            // 包装标签数值是照抄+本地折算的确定值，不许被食物库同名条目覆盖。
            // v1.5.7 生熟消歧：此前 pickStateAware 只写了纯函数与单测、仓储仍走
            // 普通 pick，干/生条目仍可能抢走熟重查询；这里真正接上。
            val hit = if (item.nutritionSource.equals("label", true)) null
                else NutritionMatch.pickStateAware(item.name, candidates)
            // 清淡做法（含普通「清炒」，v1.5.9 扩围；此前只认少油/过水
            // 等修饰，普通清炒估算被库高值条目抬高）：库值明显高于
            // 模型清淡估算时保留估算，不整份覆盖。中英判定走
            // NutritionMatch.isLightCooking 唯一入口。
            val lightCooking = NutritionMatch.isLightCooking(item.name)
            val estimatePer100 = if (grams > 0) item.kcal / grams * 100 else 0.0
            // 库覆盖偏差熔断：折算值与模型原值差 >1.8x/<0.45x 多半是
            // 干态/生重密度错配（炒腐竹被干腐竹覆盖翻2.26倍），保留估算。
            val deviationFuse = hit != null && NutritionMatch.catalogDeviationTooLarge(
                item.name, hit.dbName, grams, item.kcal, item.proteinG, hit.per100g, item.carbG
            )
            if (hit != null && deviationFuse) {
                hitDescs += "命中「${hit.dbName}」但偏差熔断保留模型估算" +
                    "（库折算${fmt1(hit.per100g.kcal * grams / 100)}千卡 vs 模型${fmt1(item.kcal)}千卡）"
                item.copy(
                    grams = grams,
                    kcal = NutritionMatch.saneKcal(item.kcal, grams),
                    confidence = minOf(item.confidence, 0.6),
                    nutritionSource = item.nutritionSource.ifBlank { "estimate" }
                )
            } else if (hit != null && lightCooking && estimatePer100 > 0 &&
                hit.per100g.kcal > estimatePer100 * 1.15
            ) {
                hitDescs += "命中「${hit.dbName}」但清淡做法保留模型估算" +
                    "（库每100g ${fmt1(hit.per100g.kcal)}千卡 > 估算${fmt1(estimatePer100)}千卡）"
                item.copy(
                    grams = grams,
                    kcal = NutritionMatch.saneKcal(item.kcal, grams),
                    nutritionSource = item.nutritionSource.ifBlank { "estimate" }
                )
            } else if (hit != null) {
                hitDescs += "命中「${hit.dbName}」score=${hit.score} 每100g " +
                    "${fmt1(hit.per100g.kcal)}千卡/蛋白${fmt1(hit.per100g.protein)}g" +
                    "/碳水${fmt1(hit.per100g.carb)}g/脂肪${fmt1(hit.per100g.fat)}g"
                val per = NutritionMatch.compute(hit.per100g, grams)
                item.copy(
                    grams = grams,
                    kcal = per.kcal,
                    proteinG = per.protein,
                    carbG = per.carb,
                    fatG = per.fat,
                    nutritionSource = "catalog"
                )
            } else {
                hitDescs += if (item.nutritionSource.equals("label", true)) {
                    "标签照抄，未走库匹配"
                } else {
                    "未命中库，保留模型估算"
                }
                item.copy(
                    grams = grams,
                    kcal = NutritionMatch.saneKcal(item.kcal, grams),
                    nutritionSource = item.nutritionSource.ifBlank { "estimate" }
                )
            }
        }
        // v1.3.10 兜底：命不中库（或命中的库条目本身宏量全 0）时，AI 偷懒只给热量，
        // 蛋白/碳水/脂肪就会落成 0（用户吃了个 250 千卡的姜母鸭三大营养素全是 0）。
        // 对这些条目按「精确名（含别名）」回查一次库，命中就用库宏量按克数折算；
        // 查不到 / 库里本身是真实 0（白酒、无糖茶）就保持原样，不编数。
        val backfilled = items.mapIndexed { index, item ->
            // v1.5.9 边界核查：包装标签照抄值不被食物库覆盖，宏量
            // 回填同样跳过 label（缺失保持未知，不借库值冒充标签值）。
            if (item.nutritionSource.equals("label", true)) return@mapIndexed item
            if (!(item.kcal > 0 && item.proteinG <= 0 && item.carbG <= 0 && item.fatG <= 0)) {
                return@mapIndexed item
            }
            val key = NutritionMatch.normalizeName(item.name)
            val hasMacro: (Per100g) -> Boolean =
                { per -> per.protein > 0 || per.carb > 0 || per.fat > 0 }
            val exact = candidates.firstOrNull { (name, per, _) ->
                NutritionMatch.normalizeName(name) == key && hasMacro(per)
            } ?: candidates.firstOrNull { (name, per, _) ->
                val n = NutritionMatch.normalizeName(name)
                // 宏量回填同样防主料不一致：含肉菜不许借纯蔬菜条目宏量。
                (n.contains(key) || key.contains(n)) && hasMacro(per) &&
                    !NutritionMatch.proteinMismatch(item.name, name) &&
                    !NutritionMatch.dryStateMismatch(item.name, name)
            }
            if (exact == null) {
                item
            } else {
                hitDescs[index] += "；宏量回填「${exact.first}」每100g " +
                    "${fmt1(exact.second.kcal)}千卡/蛋白${fmt1(exact.second.protein)}g" +
                    "/碳水${fmt1(exact.second.carb)}g/脂肪${fmt1(exact.second.fat)}g"
                val per = NutritionMatch.compute(exact.second, item.grams)
                item.copy(proteinG = per.protein, carbG = per.carb, fatG = per.fat)
            }
        }
        // 护栏复查（2026-12-26 GPT 审查）：sanitize 在匹配之前跑，食物库命中
        // 会整份覆盖数值，坏条目能把已校正的估算二次覆盖回虚高。最终落卡
        // 数值再过一遍 NutritionSanity（标签照抄除外），与质量筛选双保险。
        val guarded = backfilled.map { item ->
            if (item.nutritionSource.equals("label", true)) return@map item
            val fixed = com.qingji.app.domain.NutritionSanity.sanitize(
                item.name, item.grams, item.kcal, item.proteinG, item.carbG, item.fatG
            )
            if (fixed.corrected) item.copy(
                kcal = fixed.kcal, proteinG = fixed.proteinG,
                carbG = fixed.carbG, fatG = fixed.fatG,
                confidence = minOf(item.confidence, 0.6)
            ) else item
        }
        if (requestId.isNotBlank()) {
            com.qingji.app.data.remote.RecognitionPerf.stage(requestId, "match")
        }
        val audited = auditNutritionConsistency(
            renamed.copy(items = guarded, totalKcal = guarded.sumOf { it.kcal })
        )
        logRecognitionFourStage(result, renamed, hitDescs, audited)
        trace?.let {
            it.matchSummary = "catalog=" +
                audited.items.count { i -> i.nutritionSource == "catalog" } +
                " label=" + audited.items.count { i ->
                    i.nutritionSource.equals("label", true)
                } +
                " estimate=" + audited.items.count { i ->
                    i.nutritionSource != "catalog" &&
                        !i.nutritionSource.equals("label", true)
                }
            emitRecognitionTrace(it)
        }
        return audited
    }


    /**
     * 识别落卡四段日志（2026-12-26 上海青 145 vs 说明 75 查无原值后补）：
     * ①模型原值 ②sanitize 后 ③食物库命中条目与每100g 值 ④最终落卡值，
     * 逐条一行进可导出日志。只记菜名与数值，不记密钥与用户原文；
     * 数值对不上时导出日志即可复原是哪一段改的，不再靠截图对账。
     */
    private fun logRecognitionFourStage(
        original: AiRecognitionResult,
        sanitized: AiRecognitionResult,
        hitDescs: List<String>,
        final: AiRecognitionResult
    ) {
        fun seg(item: com.qingji.app.data.remote.AiFoodItem?): String =
            if (item == null) "无" else
                "${fmt1(item.grams)}克 ${fmt1(item.kcal)}千卡 蛋白${fmt1(item.proteinG)}g " +
                    "碳水${fmt1(item.carbG)}g 脂肪${fmt1(item.fatG)}g"
        final.items.forEachIndexed { i, item ->
            com.qingji.app.util.AppErrorLog.record(
                "识别落卡四段",
                "「${item.name}」①模型原值 ${seg(original.items.getOrNull(i))}" +
                    " ②sanitize后 ${seg(sanitized.items.getOrNull(i))}" +
                    " ③库匹配 ${hitDescs.getOrNull(i) ?: "无候选库"}" +
                    " ④最终落卡 ${seg(item)} 来源=${item.nutritionSource}"
            )
        }
    }

    /**
     * 写库前的最后一道一致性检查（Review 提的那条：AI 营养数据自相矛盾）。
     *
     * 放在这里而不是解析层，是因为**这一步拿到才是要真正存进数据库的数**：
     * 命中本地食物库的条目已经被本地营养值覆盖，这时候没问题的就不该再报警；
     * 没命中、还留着 AI 自己编的数字，才需要人来核对。
     *
     * 判定交给 [AiResultRules.auditNutrition]（纯函数，有单测）：
     * 三大营养素加起来比食物还重、热量和 4-9-4 反推值差太远，都算对不上。
     *
     * 处理方式刻意**不改数字**：改了用户就看不出来哪条有问题，反而更容易被存下去。
     * 这里只把该条置信度压到 [AiResultRules.SUSPECT_CONFIDENCE]。
     *
     * tabfix（AI 专项）：不再往 advice 里追加第二行「⚠ 请核对后再保存」——
     * 解析层 AiClient.withSuspectNotes 已经写过一条同款提示，两行叠在顶部
     * 就是需求里说的「异常提示重复堆叠」。具体哪儿对不上改由确认页的
     * AiSaveGate 按当前数值实时算、逐条显示在卡片里，用户改完立刻消失。
     */
    private fun auditNutritionConsistency(result: AiRecognitionResult): AiRecognitionResult {
        val items = result.items.map { item ->
            val audit = AiResultRules.auditNutrition(
                grams = item.grams,
                kcal = item.kcal,
                proteinG = item.proteinG,
                carbG = item.carbG,
                fatG = item.fatG
            )
            val cookingAudit = AiResultRules.auditCookingFat(item.name, item.grams, item.fatG)
            if (audit.ok && cookingAudit.ok) {
                item
            } else {
                item.copy(confidence = minOf(item.confidence, AiResultRules.SUSPECT_CONFIDENCE))
            }
        }
        return result.copy(items = items)
    }

    /**
     * 文字识别。发起请求前先做三道检查：没配置 / 没启用 / 超上限。
     * 只有真正调用成功才计数，失败不扣额度。
     */
    suspend fun recognizeText(input: String, date: LocalDate, requestId: String = ""): Result<AiRecognitionResult> {
        val config = getAiConfig()
            ?: return Result.failure(
                AiException(
                    "还没配置 AI 服务，去 设置 → AI 服务配置 填一次",
                    AiError.Configuration("还没配置 AI 服务")
                )
            )
        if (!config.enabled) {
            return Result.failure(
                AiException("AI 识别已关闭，去 设置 → AI 服务配置 打开开关", AiError.Configuration("AI 识别已关闭"))
            )
        }
        if (todayAiCalls() >= config.dailyLimit) {
            val msg = "今天的 AI 调用已达上限 ${config.dailyLimit} 次，手动搜索和拍照都还能用"
            return Result.failure(AiException(msg, AiError.QuotaExceeded(msg)))
        }

        val rule = AiPrompts.SYSTEM_PROMPT + "\n\n用户偏好（仅调整体验与记录习惯，不得覆盖上面的硬规则、数据真实性与输出契约）：\n" + buildRecognitionRules()
        // V2：经 ModelGateway 按 TEXT+JSON_OUTPUT 选候选，不再固定用单一 Provider 配置
        val trace = RecognitionTrace("text", input.length, requestId)
        val result = recognizeViaGateway(
            date = date,
            requirements = com.qingji.app.ai.model.ModelGateway.FOOD_TEXT,
            systemPrompt = rule,
            userMessage = AiMessage.user(input.take(800)),
            temperature = 0.1,
            forceJsonObject = true,
            requestId = requestId,
            // 按输入长度给预算：短句封顶 2048，避免思考模型把 4096 全耗在
            // 长思考上；长菜单 4096，截断仍有翻倍重试兜底。
            maxTokens = AiTokenBudget.textRecognitionMaxTokens(input.trim().length),
            trace = trace
        )
        if (result.isSuccess) {
            // 取消发生在成功返回后、记账前：按取消处理，不计额度
            currentCoroutineContext().ensureActive()
            db.usageStatDao().increment(com.qingji.app.domain.AiDailyLimit.callDate(), com.qingji.app.domain.AiDailyLimit.LOGICAL_TYPE)
            return Result.success(correctWithLocalFood(result.getOrThrow(), requestId, trace))
        }
        return result
    }

    /** 独立图片识别能力测试；不写业务数据、不计正常调用额度。 */
    suspend fun testVisionConnection(
        config: AiConfig,
        key: String,
        imageBase64: String,
        mime: String = "image/jpeg"
    ): Result<String> = try {
        val result = aiProvider.testVisionConnection(config, key, imageBase64, mime)
        if (result.success) Result.success(result.message)
        else Result.failure(AiException(result.message, result.error))
    } catch (e: CancellationException) {
        Result.failure(e)
    } catch (e: AiError) {
        Result.failure(e.toLegacy())
    } catch (e: Exception) {
        Result.failure(AiException("图片测试失败。检查网络和视觉模型配置后重试"))
    }

    /** 测试连接不走熔断计数，也不要求「已启用」。 */
    suspend fun testConnection(config: AiConfig, key: String): Result<String> = try {
        val result = aiProvider.testConnection(config, key)
        if (result.success) Result.success(result.message)
        else Result.failure(AiException(result.message, result.error))
    } catch (e: CancellationException) {
        throw e
    } catch (e: AiError) {
        Result.failure(e.toLegacy())
    } catch (e: Exception) {
        Result.failure(AiException("连不上 AI 服务。检查网络，或核对 Base URL 后重试"))
    }

    /** 图片识别和分析共用的一道闸：没配 / 没启用 / 超上限都在这里挡住。 */
    private suspend fun requireAi(date: LocalDate): AiConfig {
        val config = getAiConfig()
            ?: throw AiException(
                "还没配置 AI 服务，去 设置 → AI 服务配置 填一次",
                AiError.Configuration("还没配置 AI 服务")
            )
        if (!config.enabled) {
            throw AiException("AI 识别已关闭，去 设置 → AI 服务配置 打开开关", AiError.Configuration("AI 识别已关闭"))
        }
        if (todayAiCalls() >= config.dailyLimit) {
            val msg = "今天的 AI 调用已达上限 ${config.dailyLimit} 次，手动搜索仍然可用"
            throw AiException(msg, AiError.QuotaExceeded(msg))
        }
        return config
    }

    suspend fun recognizeImage(
        base64Jpeg: String,
        date: LocalDate,
        requestId: String = "",
        userHint: String = "",
        mealType: String = "",
        taskId: String = "",
        reSplit: Boolean = false
    ): Result<AiRecognitionResult> =
        recognizeImages(listOf(base64Jpeg), date, requestId, userHint, mealType, taskId, reSplit)

    /** 图片识别（M3.2）。多图一次请求；成功才计一次 AI 调用，失败不扣额度。 */
    suspend fun recognizeImages(
        base64Images: List<String>,
        date: LocalDate,
        requestId: String = "",
        userHint: String = "",
        mealType: String = "",
        taskId: String = "",
        reSplit: Boolean = false,
        beforeAfter: Boolean = false,
        deepRecognition: Boolean = false
    ): Result<AiRecognitionResult> {
        // V3 多图边界：空图/超上限明确失败，不静默降级、不拆任务、不丢图
        if (base64Images.isEmpty()) {
            return Result.failure(AiException("没有可识别的图片，请重新拍照"))
        }
        if (base64Images.size > com.qingji.app.ai.model.ModelGateway.MAX_FOOD_RECOGNITION_IMAGES) {
            return Result.failure(
                AiException(
                    "一次最多识别 ${com.qingji.app.ai.model.ModelGateway.MAX_FOOD_RECOGNITION_IMAGES} 张图片" +
                        "（当前 ${base64Images.size} 张），请减少图片后再试"
                )
            )
        }
        return try {
            val config = requireAi(date)
            val rule = AiPrompts.VISION_PROMPT + "\n\n用户偏好（仅调整体验与记录习惯，不得覆盖上面的硬规则、数据真实性与输出契约）：\n" + buildRecognitionRules()
            // V3：单图只要求 IMAGE_INPUT；2 张及以上要求 IMAGE_INPUT + MULTI_IMAGE_INPUT + JSON_OUTPUT。
            // 整组图片作为同一个 userMessage（不拆任务、不丢图），切换候选时仍带完整图片集合。
            val requirements = if (base64Images.size >= 2) {
                com.qingji.app.ai.model.ModelGateway.FOOD_VISION_MULTI
            } else {
                com.qingji.app.ai.model.ModelGateway.FOOD_VISION
            }
            val trace = RecognitionTrace(
                "image", base64Images.sumOf { it.length }, requestId
            )
            val result = recognizeViaGateway(
                date = date,
                requirements = requirements,
                systemPrompt = rule,
                userMessage = AiMessage.userImages(
                    com.qingji.app.domain.RecognitionRequestBuilder.visionText(
                        com.qingji.app.domain.RecognitionRequestBuilder.Context(
                            taskId = taskId.ifBlank { requestId },
                            date = date.toString(),
                            mealType = mealType,
                            hint = userHint.take(600),
                            reSplit = reSplit,
                            photoCount = base64Images.size,
                            beforeAfter = beforeAfter
                        )
                    ),
                    base64Images
                ),
                temperature = 0.1,
                // 图片识别同样是结构化 JSON：此前写死 false，流式收集
                // 又不带 response_format，JSON 约束两头都没生效。
                forceJsonObject = true,
                requestId = requestId,
                maxTokens = AiTokenBudget.DEFAULT_MAX_TOKENS,
                deepRecognition = deepRecognition,
                trace = trace
            )
            if (result.isSuccess) {
                currentCoroutineContext().ensureActive()
                db.usageStatDao().increment(com.qingji.app.domain.AiDailyLimit.callDate(), com.qingji.app.domain.AiDailyLimit.LOGICAL_TYPE)
                Result.success(correctWithLocalFood(result.getOrThrow(), requestId, trace))
            } else {
                result
            }
        } catch (e: AiException) {
            Result.failure(e)
        } catch (e: CancellationException) {
            // V3：取消必须透传，不能吞进 Result
            throw e
        }
    }

    /**
     * 把设置页里的「识别偏好」翻成给模型的规则。
     * 这样改了设置不用改代码，下一次识别就生效。
     */
    private suspend fun buildRecognitionRules(): String {
        val s = SettingsStore.observe(context).first()
        return buildString {
            if (s.dietPreference.isNotBlank()) {
                append("用户忌口/过敏：${s.dietPreference}。涉及这些食材时要在 advice 里明确提醒。\n")
            }
            if (!s.autoMeal) {
                append("不要根据时间判断餐次，meal_type 统一输出 snack，由用户自己选。\n")
            }
            if (s.conservativeEstimate) {
                append("份量估算请偏保守（宁可略少），避免高估热量。\n")
            } else {
                append("份量估算按市场上常见的大份量给。\n")
            }

            // 忌口与过敏原（设置 → 饮食偏好与忌口）：
            // 拼进每一次 AI 识别的规则里，重新识别时也自动带上。
            val avoidRule = com.qingji.app.domain.AllergenRules.toPrompt(
                allergens = s.allergens.split(",").map { it.trim() }.filter { it.isNotBlank() },
                avoidFoods = s.avoidFoods.split(",").map { it.trim() }.filter { it.isNotBlank() }
            )
            if (avoidRule.isNotBlank()) {
                append("\n").append(avoidRule).append("\n")
            }

            // 语言（设置 → 记录与识别 → AI 识别语言）：默认强制简体中文
            append("\n【输出语言】")
            if (s.aiLanguage == "auto") {
                append("输出语言跟随用户输入：用户用中文就全部用简体中文回答。\n")
            } else {
                append("所有输出（name、advice）必须使用简体中文，外国菜翻译成常用中文名。\n")
            }
        }.trim()
    }

    /**
     * AI 分析（M3.8）：facts 是仓库层聚合好的数字，prompt 里不许模型编数据。
     * QJ-AI-HISTORY-DATE-V1：第二参 usageDate = 实际调用当天，仅用于每日额度查询与调用统计写入；
     * 分析对象日期（dataDate）已经体现在 facts 里，不得用 usageDate 反推或替换。
     */
    suspend fun analyze(facts: String, usageDate: LocalDate): Result<String> = try {
        val config = requireAi(usageDate)
        val result = if (analyzeExecutor != null) {
            analyzeExecutor(config, getApiKeyFor(config.id), facts)
        } else {
            val response = generateWithTruncationRetry(
                AiRequest(
                    config = config,
                    key = getApiKeyFor(config.id),
                    messages = listOf(
                        AiMessage.system(AiPrompts.ANALYSIS_RULE),
                        AiMessage.user(facts)
                    ),
                    temperature = config.temperature,
                    // P1-2：与识别同预算，思考耗尽不再把半截分析当成功返回。
                    maxTokens = AiTokenBudget.DEFAULT_MAX_TOKENS,
                    forceJsonObject = false,
                    disableThinking = true,
                    onHttpAttempt = { recordAiHttpAttempt() }
                )
            )
            val text = response.content.replace("```json", "").replace("```", "").trim()
            Result.success(text.ifBlank { "AI 没有给出内容，换个时间范围再试" })
        }
        if (result.isSuccess) db.usageStatDao().increment(com.qingji.app.domain.AiDailyLimit.callDate(), com.qingji.app.domain.AiDailyLimit.LOGICAL_TYPE)
        result
    } catch (e: AiError) {
        // 截断等可行动错误原样透传，不误报成「连不上 AI 服务」。
        Result.failure(e.toLegacy())
    } catch (e: AiException) {
        Result.failure(e)
    } catch (e: Exception) {
        Result.failure(AiException("连不上 AI 服务：${e.message?.take(100) ?: "未知错误"}"))
    }

    /**
     * 复盘完整版的档案事实：性别/年龄/身高/活动水平/起始与目标体重，
     * 以及统一能量结果（EnergyCalculator）的 BMR/TDEE/预算/缺口，AI 只引用不重算。档案没填全的项明确写「未填写」，
     * 不让模型自己猜。目标值是用户当前配置，不是历史快照。
     */
    private suspend fun profileFacts(profile: UserProfile?, latestWeightKg: Double?, onDate: LocalDate): String {
        if (profile == null) return "【档案】用户尚未填写个人档案，无法计算基础代谢与目标缺口。"
        val age = profile.birthday?.let { java.time.Period.between(it, onDate).years }
        val weightForCalc = latestWeightKg ?: profile.startWeight.takeIf { it > 0 }
        return buildString {
            append("【档案（当前配置）】")
            append(if (profile.gender == "female") "女性" else "男性")
            append("，年龄").append(age?.let { "${it}岁" } ?: "未填写")
            append("，身高").append(if (profile.heightCm > 0) "${profile.heightCm.toInt()}cm" else "未填写")
            append("，活动水平：").append(NutritionCalculator.activityLabel(profile.activityLevel))
            append("，起始体重").append(if (profile.startWeight > 0) "${fmt1(profile.startWeight)}kg" else "未填写")
            append("，目标体重").append(if (profile.targetWeight > 0) "${fmt1(profile.targetWeight)}kg" else "未填写")
            append("，当前体重").append(latestWeightKg?.let { "${fmt1(it)}kg" } ?: "无体重记录")
            if (latestWeightKg != null && profile.heightCm > 0) {
                val bmi = NutritionCalculator.bmi(latestWeightKg, profile.heightCm)
                append("，BMI ${fmt1(bmi)}（${NutritionCalculator.bmiCategory(bmi)}）")
            }
            append("。")
            if (age != null && weightForCalc != null && profile.heightCm > 0) {
                // 统一能量结果（EnergyCalculator）：与首页预算同一份数，
                // 自适应已应用时 TDEE 用反推值不再是纯公式；AI 只引用不重算
                val settings = com.qingji.app.data.prefs.SettingsStore
                    .observe(context).first()
                val adaptiveApplied = settings.adaptiveTdeeAppliedKcal
                    .takeIf { settings.adaptiveTdeeEnabled && it > 0 }
                val energy = com.qingji.app.domain.EnergyCalculator.calculate(
                    gender = profile.gender,
                    age = age,
                    heightCm = profile.heightCm,
                    currentWeightKg = weightForCalc,
                    targetWeightKg = profile.targetWeight,
                    activityLevel = profile.activityLevel,
                    mode = settings.goalMode,
                    planDays = settings.goalPlanDays,
                    weeklyTargetKgPerWeek = settings.weeklyTargetKgPerWeek,
                    adaptiveTdeeKcal = adaptiveApplied,
                    customKcal = settings.customKcalGoal
                )
                if (energy != null) {
                    val tdeeLabel = if (energy.tdeeSource ==
                        com.qingji.app.domain.TdeeSource.ADAPTIVE
                    ) "自适应反推" else "公式估算"
                    append("本地已算好（只引用、不要自己重算）：基础代谢约 ${energy.bmrKcal}千卡/天，")
                    append("总消耗约 ${energy.effectiveTdeeKcal}千卡/天（$tdeeLabel")
                    if (energy.tdeeSource == com.qingji.app.domain.TdeeSource.ADAPTIVE) {
                        append("，公式值约 ${energy.formulaTdeeKcal}千卡/天")
                    }
                    append("），每日目标 ${energy.budgetKcal}千卡，")
                    append("目标缺口约 ${energy.dailyGapKcal}千卡/天")
                    append("（对应每周约 ${fmt1(-energy.achievableKgPerWeek)}kg 变化，仅为估算）。")
                }
            } else {
                append("档案不完整（缺年龄/体重/身高之一），不计算基础代谢与目标缺口，不要自行估算。")
            }
        }
    }

    private fun fmt1(v: Double): String = String.format(java.util.Locale.US, "%.1f", v)

    /**
     * 体重趋势事实 + 异常标记。变化速度明显超出常见范围时只提示核对记录，
     * 不把异常当成果夸（例：30 天减 17kg 大概率是起始体重录错）。
     */
    private fun weightTrendFacts(weights: List<WeightLog>, windowLabel: String): String {
        if (weights.isEmpty()) return "【体重趋势】$windowLabel 无体重记录（无记录不代表体重没变化）。"
        val first = weights.first()
        val last = weights.last()
        if (weights.size == 1 || first.date == last.date) {
            return "【体重趋势】$windowLabel 只有 ${last.date} 一条体重记录 ${fmt1(last.weightKg)}kg，数据不足以判断趋势。"
        }
        val days = java.time.temporal.ChronoUnit.DAYS.between(first.date, last.date).coerceAtLeast(1)
        val delta = last.weightKg - first.weightKg
        val perWeek = delta * 7.0 / days
        return buildString {
            append("【体重趋势】$windowLabel 共 ${weights.size} 条记录，")
            append("${first.date} ${fmt1(first.weightKg)}kg → ${last.date} ${fmt1(last.weightKg)}kg，")
            append("${days}天变化 ${if (delta >= 0) "+" else ""}${fmt1(delta)}kg，约每周 ${if (perWeek >= 0) "+" else ""}${fmt1(perWeek)}kg。")
            if (kotlin.math.abs(perWeek) > 1.5) {
                append("⚠️数据异常提示：该变化速度明显超出常见范围，可能有体重记录录入错误（如起始体重填错、单位混淆）；")
                append("解读时必须先提示用户核对这几条体重记录，不得把异常变化当作减重/增重成果夸奖，也不得据此给激进建议。")
            }
        }
    }

    /**
     * v1.6.0 数据依据第一档：今日小摘要。
     * 只给剩余/摄入/饮水/运动/最新体重/连续天数，平时聊天不带整份日事实。
     * 无记录明示，不把无记录说成 0 执行。
     */
    suspend fun buildTodaySummaryFacts(date: LocalDate): String {
        val profile = db.userProfileDao().get()
        val summary = db.foodLogDao().observeDailySummary(date).first()
        val meals = db.foodLogDao().observeMealSummary(date).first()
        val water = db.waterLogDao().observeTodayMl(date).first() ?: 0
        val exercises = db.exerciseLogDao().findRange(date, date)
        val latestWeight = db.weightLogDao().latestEffective(date)
        val activeDates = observeActiveDates().first()
        val streak = com.qingji.app.domain.Achievements.streakDays(
            activeDates.map { it.toString() }.toSet(),
            date.toString(),
            date.minusDays(1).toString()
        )
        val kcal = summary?.totalKcal?.toInt() ?: 0
        val goal = profile?.dailyKcalGoal ?: 0
        return buildString {
            append("【今日小摘要】$date。")
            if (meals.isEmpty()) append("今日饮食无记录（不代表没吃）。")
            else append("今日已摄入 $kcal 千卡，热量预算 $goal 千卡，剩余 ${goal - kcal} 千卡。")
            append(if (water > 0) "饮水 $water/${profile?.waterGoalMl ?: 0}ml。" else "饮水无记录。")
            if (exercises.isEmpty()) append("运动无记录。")
            else append("运动 ${exercises.sumOf { it.minutes }}分钟/${exercises.sumOf { it.kcal }.toInt()}千卡。")
            append(latestWeight?.let { "最新体重 ${fmt1(it.weightKg)}kg（${it.date}）。" } ?: "体重无记录。")
            append("连续记录 $streak 天。")
            append("只依据以上今日小摘要回答，缺失项不得猜测。")
        }.take(600)
    }

    /**
     * v1.6.0 数据依据第二档：只查被问的域。
     * 每个域只读自己的表并封顶 1200 字；问饮水不带饮食趋势，问体重不带日记。
     */
    suspend fun buildFocusedFacts(
        date: LocalDate,
        domains: Set<com.qingji.app.ai.orchestrator.HealthDomain>
    ): String {
        val profile = db.userProfileDao().get()
        val parts = mutableListOf<String>()
        if (domains.any {
                it == com.qingji.app.ai.orchestrator.HealthDomain.FOOD_LOG ||
                    it == com.qingji.app.ai.orchestrator.HealthDomain.NUTRITION_TARGET ||
                    it == com.qingji.app.ai.orchestrator.HealthDomain.FOOD_LIBRARY
            }) {
            val summary = db.foodLogDao().observeDailySummary(date).first()
            val meals = db.foodLogDao().observeMealSummary(date).first()
            if (meals.isEmpty()) {
                parts += "【饮食】$date 无饮食记录（不代表没吃）。"
            } else {
                val mealText = meals.joinToString("、") {
                    "${it.mealType}:${it.kcal?.toInt() ?: 0}千卡/${it.itemCount}项"
                }
                parts += "【饮食】$date 摄入 ${summary?.totalKcal?.toInt() ?: 0}千卡" +
                    "（预算 ${profile?.dailyKcalGoal ?: 0}千卡），蛋白 ${summary?.totalProtein?.toInt() ?: 0}g、" +
                    "碳水 ${summary?.totalCarb?.toInt() ?: 0}g、脂肪 ${summary?.totalFat?.toInt() ?: 0}g；各餐 $mealText。"
            }
        }
        if (com.qingji.app.ai.orchestrator.HealthDomain.WATER in domains) {
            val water = db.waterLogDao().observeTodayMl(date).first() ?: 0
            parts += if (water > 0) {
                "【饮水】$date 饮水 $water/${profile?.waterGoalMl ?: 0}ml。"
            } else "【饮水】$date 无饮水记录（不代表没喝）。"
        }
        if (domains.any {
                it == com.qingji.app.ai.orchestrator.HealthDomain.WEIGHT ||
                    it == com.qingji.app.ai.orchestrator.HealthDomain.BODY ||
                    it == com.qingji.app.ai.orchestrator.HealthDomain.GOAL
            }) {
            val weights = db.weightLogDao().observeRange(date.minusDays(6), date).first()
            val latest = db.weightLogDao().latestEffective(date)
            parts += when {
                latest == null -> "【体重】无体重记录。"
                weights.size >= 2 -> "【体重】最新 ${fmt1(latest.weightKg)}kg（${latest.date}），" +
                    "近7天 ${weights.size} 条，${weights.first().date} ${fmt1(weights.first().weightKg)}kg → " +
                    "${weights.last().date} ${fmt1(weights.last().weightKg)}kg。"
                else -> "【体重】最新 ${fmt1(latest.weightKg)}kg（${latest.date}），近7天只有 ${weights.size} 条。"
            }
        }
        if (domains.any {
                it == com.qingji.app.ai.orchestrator.HealthDomain.TRAINING ||
                    it == com.qingji.app.ai.orchestrator.HealthDomain.TRAINING_PLAN ||
                    it == com.qingji.app.ai.orchestrator.HealthDomain.ENERGY ||
                    it == com.qingji.app.ai.orchestrator.HealthDomain.STEPS ||
                    it == com.qingji.app.ai.orchestrator.HealthDomain.DISTANCE
            }) {
            val exercises = db.exerciseLogDao().findRange(date, date)
            parts += if (exercises.isEmpty()) {
                "【运动】$date 无运动记录（不代表没活动）。"
            } else {
                "【运动】$date " + exercises.joinToString("、") {
                    "${it.type}${it.minutes}分钟/${it.kcal.toInt()}千卡"
                } + "，合计 ${exercises.sumOf { it.minutes }}分钟/${exercises.sumOf { it.kcal }.toInt()}千卡。"
            }
        }
        if (com.qingji.app.ai.orchestrator.HealthDomain.SLEEP in domains) {
            val minutes = com.qingji.app.domain.SleepDayTotal.minutesOf(
                db.sleepDao().findRange(date.toString(), date.toString())
            )
            parts += if (minutes > 0) "【睡眠】$date 睡眠记录 $minutes 分钟。"
            else "【睡眠】$date 无睡眠记录（不代表没睡）。"
        }
        if (parts.isEmpty()) return buildTodaySummaryFacts(date)
        return (parts.joinToString("") + "只依据以上被问数据回答，缺失项不得猜测。").take(1200)
    }

    /**
     * 指定日期复盘的事实材料：档案、30 天趋势、目标缺口 + 当天饮食/餐次/营养素/饮水/运动。
     * QJ-AI-HISTORY-DATE-V1：date = dataDate（分析哪天），所有记录查询都锚定它；
     * 热量预算/三大营养素目标是当前档案配置，不是历史快照，必须如实告诉模型，
     * 不能说成「那天定的目标」，更不能拿今天的数据补空缺。
     * 缺失项一律写「无记录」：无记录只代表没记，不代表没吃/没喝/没运动。
     */
    suspend fun buildDailyFacts(date: LocalDate): String {
        val profile = db.userProfileDao().get()
        val summary = db.foodLogDao().observeDailySummary(date).first()
        val meals = db.foodLogDao().observeMealSummary(date).first()
        val water = db.waterLogDao().observeTodayMl(date).first() ?: 0
        val exercises = db.exerciseLogDao().findRange(date, date)
        val latestWeight = db.weightLogDao().latestEffective(date)
        val trendWeights = db.weightLogDao().observeRange(date.minusDays(29), date).first()
        val trendFood = db.foodLogDao().observeRange(date.minusDays(29), date).first()
        val kcal = summary?.totalKcal?.toInt() ?: 0
        val goal = profile?.dailyKcalGoal ?: 0
        val isToday = date == AppClock.today()
        val dayLabel = if (isToday) "今天" else "$date"
        val mealText = if (meals.isEmpty()) "${dayLabel}没有饮食记录" else meals.joinToString("、") {
            "${it.mealType}:${it.kcal?.toInt() ?: 0}千卡/${it.itemCount}项"
        }
        val missing = mutableListOf<String>()
        if (meals.isEmpty()) missing += "饮食"
        if (water <= 0) missing += "饮水"
        if (exercises.isEmpty()) missing += "运动"
        if (latestWeight == null) missing += "体重"
        val trendDays = trendFood.map { it.date }.distinct().size
        val dayDiaries = db.diaryDao().observeRange(date, date).first()
        val dayMood = dayDiaries.maxByOrNull { it.updatedAt }
        val daySleepMin = com.qingji.app.domain.SleepDayTotal.minutesOf(
            db.sleepDao().findRange(date.toString(), date.toString())
        ).takeIf { it > 0 }
        return buildString {
            append("【${if (isToday) "今日复盘" else "历史复盘"}】分析日期：$date（$dayLabel）。")
            append(profileFacts(profile, latestWeight?.weightKg, date))
            append(weightTrendFacts(trendWeights, "近30天（截至$date）"))
            if (trendDays > 0) {
                val avg = (trendFood.sumOf { it.kcal } / trendDays).toInt()
                append("近30天有 $trendDays 天饮食记录，记录日平均摄入 $avg 千卡（未记录日不计入平均，也不代表未进食）。")
            } else {
                append("近30天无饮食记录，数据不足以判断摄入趋势。")
            }
            append("【当日数据】热量预算 ${goal}千卡（用户当前配置的目标，非该日历史目标），${dayLabel}摄入 ${kcal}千卡，按当前预算差额 ${goal - kcal}千卡。")
            append("蛋白 ${summary?.totalProtein?.toInt() ?: 0}/${profile?.proteinGoalG ?: 0}g，")
            append("碳水 ${summary?.totalCarb?.toInt() ?: 0}/${profile?.carbGoalG ?: 0}g，")
            append("脂肪 ${summary?.totalFat?.toInt() ?: 0}/${profile?.fatGoalG ?: 0}g（目标均为当前配置）。")
            append("${dayLabel}饮水 ${water}ml（目标 ${profile?.waterGoalMl ?: 0}ml）。${dayLabel}各餐：$mealText。")
            if (exercises.isEmpty()) {
                append("${dayLabel}无运动记录（无记录不代表没有活动）。")
            } else {
                val exText = exercises.joinToString("、") {
                    "${it.type}${it.minutes}分钟/${it.kcal.toInt()}千卡"
                }
                append("${dayLabel}运动：$exText，合计 ${exercises.sumOf { it.minutes }}分钟/${exercises.sumOf { it.kcal }.toInt()}千卡。")
            }
            db.healthConnectDailySnapshotDao().get(date.toString())?.let { hc ->
                append("外部健康数据（Health Connect）：来源=").append(hc.sourcesCsv.ifBlank { "未知" })
                append("；步数=").append(hc.steps)
                append("；活动消耗=").append(hc.activeKcal)
                append("kcal；运动会话=").append(hc.exerciseSessions)
                append("；睡眠=").append(hc.sleepMinutes)
                append("分钟。该汇总独立保存，不与其他运动消耗重复累计。")
            }
            if (dayMood != null && (dayMood.rating > 0 || dayMood.mood.isNotBlank())) {
                append("【心情】${dayLabel}心情评分 ${dayMood.rating}/5（${dayMood.mood.ifBlank { com.qingji.app.domain.DiaryRules.moodLabelKey(dayMood.rating) }}）。")
                append("心情会影响食欲与坚持度：解读时在风险与注意/小行动里给一条生活方式建议（如散步、补蛋白、早睡），不做医疗判断、不把单日心情与摄入硬归因。")
            } else {
                append("【心情】${dayLabel}无心情记录（不代表心情好坏）。")
            }
            append(daySleepMin?.let { "睡眠记录 ${it} 分钟。" } ?: "睡眠无记录（不代表没睡）。")
            if (missing.isNotEmpty()) {
                append("【数据缺失】以下项目该日无记录：${missing.joinToString("、")}。")
                append("无记录只代表没有记录，绝不能解读为用户没有吃/没有喝/没有运动/体重没变化。")
            }
            append("请按完整版复盘结构解读（综合评估/数据/配餐/运动与饮水/风险与注意/小行动），")
            append("只针对 $date 及上述趋势范围，不编造数字，不混入其他日期的数据，不带医疗表述。")
        }
    }

    /**
     * 周复盘事实材料：近 7 天逐日聚合饮食/饮水/运动/体重 + 缺失日期清单。
     * 平均值只按有记录的天数算；无记录日明确列出，不当作 0 执行。
     */
    suspend fun buildWeeklyFacts(): String {
        val today = AppClock.today()
        val from = today.minusDays(6)
        val profile = db.userProfileDao().get()
        val logs = db.foodLogDao().observeRange(from, today).first()
        val waters = db.waterLogDao().observeRange(from, today).first()
        val exercises = db.exerciseLogDao().findRange(from, today)
        val weights = db.weightLogDao().observeRange(from, today).first()
        val latestWeight = db.weightLogDao().latestEffective(today)
        val foodByDay = logs.groupBy { it.date }
        val waterByDay = waters.groupBy { it.date }.mapValues { e -> e.value.sumOf { it.ml } }
        val exerciseByDay = exercises.groupBy { it.date }
        val weightByDay = weights.associateBy { it.date }
        val weekDiaries = db.diaryDao().observeRange(from, today).first()
        val moodByDay = weekDiaries.groupBy { it.date }
            .mapValues { (_, list) -> list.maxByOrNull { it.updatedAt } }
        val sleepByDay = db.sleepDao().findRange(from.toString(), today.toString())
            .groupBy { it.date }.mapValues { e -> com.qingji.app.domain.SleepDayTotal.minutesOf(e.value) }
        val days = (0..6).map { from.plusDays(it.toLong()) }
        val foodDays = days.filter { foodByDay[it]?.isNotEmpty() == true }
        val total = logs.sumOf { it.kcal }
        val average = if (foodDays.isNotEmpty()) (total / foodDays.size).toInt() else 0
        val topFoods = logs.groupingBy { it.foodName }.eachCount()
            .entries.sortedByDescending { it.value }.take(3)
            .joinToString("、") { "${it.key}(${it.value}次)" }
            .ifBlank { "无" }
        fun missingDates(has: (LocalDate) -> Boolean): String =
            days.filterNot(has).joinToString("、") { it.toString() }.ifBlank { "无" }
        return buildString {
            append("【周报】本周复盘 $from 到 $today（近7天）。")
            append(profileFacts(profile, latestWeight?.weightKg, today))
            append(weightTrendFacts(weights, "本周"))
            append("【逐日数据】")
            days.forEach { day ->
                append("\n$day：")
                val dayFood = foodByDay[day].orEmpty()
                if (dayFood.isEmpty()) {
                    append("饮食无记录；")
                } else {
                    append("摄入 ${dayFood.sumOf { it.kcal }.toInt()}千卡")
                    append("（蛋白${dayFood.sumOf { it.proteinG }.toInt()}g/碳水${dayFood.sumOf { it.carbG }.toInt()}g/脂肪${dayFood.sumOf { it.fatG }.toInt()}g，${dayFood.size}项）；")
                }
                val ml = waterByDay[day]
                append(if (ml == null) "饮水无记录；" else "饮水 ${ml}ml；")
                val dayEx = exerciseByDay[day].orEmpty()
                if (dayEx.isEmpty()) {
                    append("运动无记录；")
                } else {
                    append("运动 ${dayEx.joinToString("、") { "${it.type}${it.minutes}分钟" }}")
                    append("合计${dayEx.sumOf { it.kcal }.toInt()}千卡；")
                }
                append(weightByDay[day]?.let { "体重 ${fmt1(it.weightKg)}kg" } ?: "体重无记录")
                append("；")
                val mood = moodByDay[day]
                append(if (mood != null && mood.rating > 0) "心情 ${mood.rating}/5" else "心情无记录")
                append("；")
                append(sleepByDay[day]?.let { "睡眠 ${it}分钟" } ?: "睡眠无记录")
                append("。")
            }
            append("\n【本周汇总】有饮食记录 ${foodDays.size}/7 天，总摄入 ${total.toInt()}千卡，")
            append("记录日平均 $average 千卡（目标 ${profile?.dailyKcalGoal ?: 0}千卡/天，当前配置）；")
            append("运动共 ${exercises.size} 次、${exercises.sumOf { it.minutes }}分钟、${exercises.sumOf { it.kcal }.toInt()}千卡；")
            append("最常吃：$topFoods。")
            val moodDays = days.mapNotNull { d -> moodByDay[d]?.rating?.takeIf { it > 0 }?.let { d to it } }
            if (moodDays.isNotEmpty()) {
                append("【心情汇总】有心情记录 ${moodDays.size}/7 天，平均 ${fmt1(moodDays.map { it.second }.average())}/5。")
                val lowKcal = moodDays.filter { it.second <= 2 }
                    .mapNotNull { (d, _) -> foodByDay[d]?.sumOf { it.kcal } }
                val okKcal = moodDays.filter { it.second >= 4 }
                    .mapNotNull { (d, _) -> foodByDay[d]?.sumOf { it.kcal } }
                if (lowKcal.isNotEmpty() && okKcal.isNotEmpty()) {
                    append("低心情日记录摄入平均 ${(lowKcal.average()).toInt()}千卡、好心情日 ${(okKcal.average()).toInt()}千卡，")
                    append("这只是记录中的伴随现象，不代表因果；解读时给一条应对低心情/睡眠不足时食欲的生活方式建议（如提前备高蛋白加餐、散步、早睡），不做医疗判断。")
                } else {
                    append("心情与摄入的伴随关系数据不足，不要硬下结论；可给一条低心情时防暴食的生活方式小建议。")
                }
            } else {
                append("【心情汇总】本周无心情记录，不要推断心情好坏。")
            }
            append("【数据缺失】饮食无记录日期：${missingDates { foodByDay[it]?.isNotEmpty() == true }}；")
            append("饮水无记录日期：${missingDates { waterByDay.containsKey(it) }}；")
            append("运动无记录日期：${missingDates { exerciseByDay[it]?.isNotEmpty() == true }}；")
            append("体重无记录日期：${missingDates { weightByDay.containsKey(it) }}。")
            append("无记录只代表没有记录，绝不能解读为用户当天没有吃/没有喝/没有运动。")
            append("请按完整版复盘结构解读（综合评估/数据/配餐/运动与饮水/风险与注意/小行动），")
            append("不编造数字，不带医疗表述。")
        }
    }

    // ---------- M3.5 常吃食物置顶 ----------
    fun observeRecentFoodNames(): Flow<List<String>> =
        db.foodLogDao().observeRecentNames(AppClock.today().minusDays(30))

    // ---------- M3.4 条码 ----------
    /** 先查用户库里缓存过的条码（断网也能用）。标准库没有条码列，不用查。 */
    suspend fun findFoodByBarcode(code: String): Food? =
        userFoodDao.findByBarcode(code)?.let { row ->
            row.toFood(favorite = row.name in favoriteDao.allNames())
        }

    /** 本机没有才联网查，查不到返回中文原因。 */
    suspend fun lookupBarcodeRemote(code: String) = foodApi.lookup(code)

    /** 条码查到或手动录入后，缓存进用户库，下次同一条码直接命中。 */
    suspend fun saveFood(food: Food): Long = userFoodDao.insert(food.toUserFood())

    // ---------- M5 日记 ----------
    fun observeDiaries(): Flow<List<Diary>> = db.diaryDao().observeAll()

    suspend fun findDiary(id: Long): Diary? = db.diaryDao().findById(id)

    suspend fun saveDiary(diary: Diary): Long {
        val id = db.diaryDao().save(diary)
        db.usageStatDao().increment(diary.date, "diary")
        return id
    }

    /** 清空全部日记 */
    /** 记录心情：写当天最新一篇日记的 mood，没有则新建只有 mood 的日记。 */
    suspend fun recordMood(date: java.time.LocalDate, mood: String) {
        val dao = db.diaryDao()
        val latest = dao.findLatestByDate(date)
        if (latest != null) dao.save(latest.copy(mood = mood, updatedAt = System.currentTimeMillis()))
        else dao.save(Diary(date = date, mood = mood))
    }

    /** 两点完成快捷心情：选五档之一即存当天最新一篇（没有则新建），不强迫写正文。 */
    suspend fun recordMoodRating(date: java.time.LocalDate, rating: Int, moodLabel: String = "") {
        val safe = rating.coerceIn(1, 5)
        // A 版 emoji 心情传具体标签（开心/焦虑…）；不传时沿用五档标签，旧调用不变。
        val label = moodLabel.ifBlank { com.qingji.app.domain.DiaryRules.moodLabelKey(safe) }
        val dao = db.diaryDao()
        val latest = dao.findLatestByDate(date)
        if (latest != null) {
            dao.save(latest.copy(rating = safe, mood = label, updatedAt = System.currentTimeMillis()))
        } else {
            dao.save(Diary(date = date, rating = safe, mood = label))
        }
    }

    suspend fun clearAllDiaries() = db.diaryDao().clearAll()

    suspend fun deleteDiary(id: Long) = db.diaryDao().deleteById(id)

    // ============================================================
    // M6 / M7 新增：给「我的」页和提醒用的几个统计
    // 全部是一次性查询（不是 Flow），因为只在打开页面时算一次。
    // ============================================================

    /** 热量提醒用：今天有没有记过饮食。没记才提醒，记了就别烦人。 */
    suspend fun hasFoodLogToday(): Boolean =
        db.foodLogDao().countOn(com.qingji.app.domain.AppClock.today()) > 0

    /**
     * 成就统计：把算徽章需要的数字一次查全。
     * 注意「连续天数」要把饮食日期和体重日期合起来算 —— 只记体重那天也算记录了。
     */
    suspend fun achievementStats(): com.qingji.app.domain.AchievementStats {
        val profile = db.userProfileDao().get()
        val weightLogs = db.weightLogDao().findAll()
        val usage = db.usageStatDao().findAll()
        val today = com.qingji.app.domain.AppClock.today()

        val activeDates = buildSet {
            db.foodLogDao().distinctDates().forEach { add(it.toString()) }
            weightLogs.forEach { add(it.date.toString()) }
        }

        val startWeight = profile?.startWeight ?: 0.0
        val latestWeight = weightLogs.maxByOrNull { it.date }?.weightKg ?: 0.0
        val lost = if (startWeight > 0.0 && latestWeight > 0.0) {
            (startWeight - latestWeight).coerceAtLeast(0.0)
        } else {
            0.0
        }

        return com.qingji.app.domain.AchievementStats(
            foodLogCount = db.foodLogDao().countAll(),
            weightLogCount = weightLogs.size,
            diaryCount = db.diaryDao().countAll(),
            waterCount = db.waterLogDao().countAll(),
            aiCount = usage.filter { it.type == "ai" }.sumOf { it.count },
            streakDays = com.qingji.app.domain.Achievements.streakDays(
                activeDates = activeDates,
                today = today.toString(),
                yesterday = today.minusDays(1).toString()
            ),
            maxStreakDays = com.qingji.app.domain.Achievements.maxStreakDays(
                activeDates = activeDates,
                today = today.toString()
            ),
            weightLostKg = lost,
            distinctFoodCount = db.foodLogDao().countDistinctNames()
        )
    }

    // ============================================================
    // 清除数据（v1.0.6：原来只有一个「清空本地数据」，而且只清了 6 张表）
    // ------------------------------------------------------------
    // 以前这里只有一个 clearAllData()，清的是饮食/体重/饮水/日记/统计/档案 6 张表，
    // 而设置页那句文案写的是「会删掉饮食、体重、饮水、日记、围度、运动、照片记录和统计」
    // —— 围度、运动、照片这三样根本就没清。用户点了「确认清空」，以为清干净了，
    // 实际上隐私相关的数据还在库里。这是承诺和实现不一致，比缺功能严重。
    //
    // 现在拆成两档，语义各自说清楚：
    //   · clearRecords()  「清除记录」：只清记录，档案/目标/AI 配置/自建食物/设置全留着
    //   · factoryReset()  「恢复出厂」：主库 46 表 + AI 库 9 表 + 设置 + API Key + 本地图片全清，回到刚装好
    // 清表清单的单一事实源是 TableClearing（46/9 表逐表归类 + 对账单测），这里只调用。
    // ============================================================

    /**
     * 清除全部记录，保留「配置类」的东西。
     *
     * 清的（28 张）：饮食 / 饮水 / 体重 / 日记 / 围度 / 进度照片 / 运动 / 断食 / 使用统计 / 搜索历史
     *   + 训练会话、训练明细、有氧明细（训练中心是记录类，用户说「清记录」就得一起没）
     *   + 自律模块 7 张表（目标/周期/打卡/冲动/设置/里程碑/应对记录，整体清空）
     *   + 睡眠 / 消耗账本 / 每日汇总缓存 / 外部健康记录 / HC 同步 4 表（P1-7 补齐，
     *     以前漏清，点「清除记录」后睡眠与外部健康还在）
     * 留的（18 张 + DataStore + AI 库）：个人档案、AI 配置、自建食物/品牌/食物组、收藏、
     *   预置运动库、动作库、训练计划与模板、用户 MET 覆盖、提案台账/审计
     *   （这些是配置/资产，不是记录；逐表归类见 TableClearing）
     *
     * 为什么这么分：用户想「重新开始记」的时候，不该被迫重新填一遍身高体重、
     * 也不该丢掉自己录的几十种常吃食物 —— 那是他攒的资产，不是记录。
     */
    suspend fun clearRecords() {
        // 照片文件要先从库里取路径，清表之后就查不到了
        val photoPaths = runCatching { db.progressPhotoDao().findAll().map { it.path } }
            .getOrDefault(emptyList())
        val foodLogsBeforeClear = runCatching { db.foodLogDao().findAll() }
            .getOrDefault(emptyList())
        val foodImagePaths = foodLogsBeforeClear.mapNotNull { it.imagePath }
        val stickerPaths = foodLogsBeforeClear.mapNotNull { it.stickerPath }
        // 头像不算记录，必须留着（它就在同一个目录里）
        val avatar = runCatching { SettingsStore.observe(context).first().avatarPath }
            .getOrDefault("")
        // 先删文件再清表：清表事务万一失败回滚，也不会留下指向空记录的孤儿图片；
        // 反过来先清表后删文件，中途抛异常就只剩没人引用的文件了。
        photoPaths.forEach { path -> PhotoDirs.deleteImageFile(context, path, avatar) }

        db.withTransaction {
            com.qingji.app.data.local.TableClearing.clearRecordTables(db)
        }

        // A2：清记录后清理饮食图（聊天消息仍引用的保留）
        val aiDb = com.qingji.app.data.local.ai.AiDatabase.get(context)
        foodImagePaths.distinct().forEach { ImageLifecycle.deleteIfUnreferenced(context, it, db, aiDb) }
        // v1.5.7：记录全清，贴纸文件一并删（此时已无任何引用）
        stickerPaths.distinct().forEach { deleteStickerIfUnreferenced(it) }

        // 还没保存的「进行中训练」也算记录，一并作废
        com.qingji.app.data.prefs.WorkoutDraftStore(context).clear()

        // P1-01：清记录后失效每日健康汇总缓存，避免首页/进展页读到旧汇总
        // （daily_health_summary 已在清表事务内清掉，这里再失效一次无副作用）
        com.qingji.app.data.repository.DailyHealthRepository(context).invalidateAll()
        // P1-7：消耗账本已整表清，重置补算门闩让后续记录能重新镜像进账本
        HealthRepository.resetLedgerBackfillGate()

        // 断食/饮水的通知文案依赖记录，清完顺手刷一次桌面
        com.qingji.app.widget.WidgetRefresher.refresh(context)
    }

    /**
     * 恢复出厂：回到「刚装完这个 App」的状态。
     *
     * 主库 46 表 + AI 库 9 表全清（逐表归类见 TableClearing；exercise_calorie_config
     * 只清用户 MET 覆盖行，类型级种子是 App 自带参数）+ DataStore 设置全清
     * + 训练草稿/单位偏好全清 + API Key 清掉 + 本地图片全删 + 闹钟全取消。
     * 清完之后 `onboarding_done` 变成 false，QingJiAppRoot 订阅的 settings 流
     * 会自动把界面切回引导页 —— 不需要重启 App，也不用自己写导航逻辑。
     *
     * 唯一「不清」的是 `getExternalFilesDir/backup/` 里的备份文件：
     * 那是用户自己导出来准备带走的东西，删了等于把他最后的保险也烧了。
     */
    suspend fun factoryReset() {
        factoryResetDetailed()
    }

    /**
     * QJ-DEEP-AUDIT-REPAIR-V1：带跨进程进度的恢复出厂。
     * 每个阶段成功才提交进度；失败不报告成功、下次启动继续；连续触发由 runner 串行化。
     */
    suspend fun factoryResetDetailed(): com.qingji.app.data.backup.FactoryResetRunner.Result {
        val progress = com.qingji.app.data.backup.FactoryResetProgress(context)
        val runner = com.qingji.app.data.backup.FactoryResetRunner(
            progress = progress,
            actions = mapOf(
                com.qingji.app.data.backup.FactoryResetStage.MAIN_DB_CLEARED to {
                    db.withTransaction {
                        com.qingji.app.data.local.TableClearing.factoryResetTables(db)
                    }
                },
                com.qingji.app.data.backup.FactoryResetStage.AI_DB_CLEARED to {
                    val aiDb = com.qingji.app.data.local.ai.AiDatabase.get(context)
                    aiDb.withTransaction { com.qingji.app.data.local.TableClearing.clearAiTables(aiDb) }
                    HealthRepository.resetLedgerBackfillGate()
                },
                com.qingji.app.data.backup.FactoryResetStage.SETTINGS_CLEARED to {
                    SettingsStore.clear(context)
                    com.qingji.app.data.prefs.AiMemoryPrefs.clear(context)
                    com.qingji.app.data.prefs.NudgePrefs.clear(context)
                    com.qingji.app.data.prefs.WorldBookPrefs.clear(context)
                    com.qingji.app.data.prefs.WorkoutDraftStore(context).clearAll()
                    com.qingji.app.data.prefs.DiaryPrivacyStore.disable(context)
                    com.qingji.app.data.prefs.UpdateNoticeStore(context).clear()
                },
                com.qingji.app.data.backup.FactoryResetStage.SECRETS_CLEARED to {
                    // Key 清失败必须让整个恢复失败，绝不继续报成功
                    ApiKeyStore.clearAll(context)
                },
                com.qingji.app.data.backup.FactoryResetStage.FILES_CLEARED to {
                    PhotoDirs.clearDirs(context)
                    ensurePresetExercises()
                    com.qingji.app.data.repository.DailyHealthRepository(context).invalidateAll()
                },
                com.qingji.app.data.backup.FactoryResetStage.BACKGROUND_CANCELLED to {
                    com.qingji.app.notify.Reminders.apply(
                        context, com.qingji.app.data.prefs.QingJiSettings()
                    )
                    androidx.core.app.NotificationManagerCompat.from(context).cancelAll()
                    androidx.work.WorkManager.getInstance(context).cancelAllWork()
                    com.qingji.app.widget.WidgetRefresher.refresh(context)
                }
            )
        )
        val result = runner.run()
        if (!result.success) {
            // 恢复出厂失败进可导出日志：只记失败阶段与非敏感错误码，不记异常原文。
            com.qingji.app.util.AppErrorLog.record(
                "恢复出厂",
                "恢复出厂未完成 failedStage=${result.failedStage} errorCode=${result.errorCode} completedThrough=${result.completedThrough}"
            )
        }
        return result
    }
}
