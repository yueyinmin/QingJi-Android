package com.qingji.app.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.qingji.app.ai.ToolExecutor
import com.qingji.app.ai.agent.AgentRequest
import com.qingji.app.ai.agent.AgentResult
import com.qingji.app.ai.agent.QingJiAgent
import com.qingji.app.ai.event.AgentEvent
import com.qingji.app.ai.orchestrator.HealthIntent
import com.qingji.app.ai.orchestrator.HealthIntentResolver
import com.qingji.app.ai.orchestrator.toAiIntent
import com.qingji.app.ai.task.AgentTaskManager
import com.qingji.app.data.local.ai.AgentTaskStatus
import com.qingji.app.ai.memory.MemoryManager
import com.qingji.app.ai.proposal.PlanProposalDraft
import com.qingji.app.ai.proposal.PlanProposalExecutor
import com.qingji.app.ai.proposal.ProposalManager
import com.qingji.app.ai.proposal.ProposalResult
import com.qingji.app.ai.proposal.ProposalStatus
import com.qingji.app.ai.proposal.ProposalUiRules
import com.qingji.app.ai.nudge.NudgeManager
import com.qingji.app.ai.nudge.RepositoryNudgeFactsSource
import com.qingji.app.ai.tools.ReadonlyToolFactory
import com.qingji.app.data.ai.AiChatStore
import com.qingji.app.data.ai.MemoryStore
import com.qingji.app.data.ai.RoomAiChatStore
import com.qingji.app.data.ai.RoomMemoryStore
import com.qingji.app.data.ai.RoomNudgeStore
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.local.ai.AiDatabase
import com.qingji.app.data.local.ai.AiProposalEntity
import com.qingji.app.data.prefs.AiMemoryPrefs
import com.qingji.app.data.prefs.NudgePrefs
import com.qingji.app.data.prefs.PersonaPrefs
import com.qingji.app.data.prefs.WorldBookPrefs
import com.qingji.app.data.prefs.personaSnapshotOrDefault
import com.qingji.app.domain.ai.persona.PersonaDefinition
import com.qingji.app.domain.ai.persona.PersonaPromptComposer
import com.qingji.app.domain.ai.persona.PersonaRegistry
import com.qingji.app.domain.ai.persona.PersonaSnapshot
import com.qingji.app.domain.ai.persona.PersonaStyleProfile
import com.qingji.app.domain.ai.persona.PersonaStyleSettings
import com.qingji.app.data.remote.ai.AiError
import com.qingji.app.data.remote.ai.countsTowardGatewayCooldown
import com.qingji.app.data.remote.ai.AiProviderFactory
import com.qingji.app.data.repository.HealthRepository
import com.qingji.app.data.repository.QingJiRepository
import com.qingji.app.data.repository.TrainingRepository
import com.qingji.app.domain.AppClock
import com.qingji.app.domain.ai.AiAnalysisLauncher
import com.qingji.app.domain.ai.AiFoodAnalysisCardBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.UUID
import com.qingji.app.ui.i18n.sNow
import com.qingji.app.ui.screen.aichat.PersonaBadgeStatus
import com.qingji.app.ui.screen.aichat.PersonaMotionEvent
import com.qingji.app.ui.screen.aichat.PersonaMotionKind
import com.qingji.app.ui.screen.aichat.personaBadgeStatus
import com.qingji.app.ui.screen.aichat.personaStatusAfterTransient
import com.qingji.app.ui.screen.aichat.personaTransientHoldMs
import com.qingji.app.ui.screen.aichat.shouldPlayPersonaNod

/** AI 管家会话 ViewModel。会话与消息持久化在独立 qingji_ai.db。 */
class AiChatViewModel private constructor(
    app: Application,
    injectedStore: AiChatStore?,
    injectedRunner: (suspend (String, String) -> AgentResult)?,
    injectedStreamRunner: (suspend (String, String, (String) -> Unit) -> AgentResult)?,
    injectedClock: (() -> LocalDate)?,
    marker: Unit = Unit
) : AndroidViewModel(app) {

    private val repo by lazy { QingJiRepository(app) }
    private val trainingRepo by lazy { TrainingRepository(app) }
    /** QJ-HEALTH-PLATFORM-V3：AI 健康上下文（只读、按问题选层）。 */
    private val healthContextProvider by lazy {
        com.qingji.app.ai.health.HealthContextProvider(
            com.qingji.app.data.repository.ExternalHealthRepository(app)
        )
    }
    private val store: AiChatStore = injectedStore ?: RoomAiChatStore(AiDatabase.get(app))
    /** 阶段 I：长期记忆与 AI 会话同一个库（qingji_ai.db），会话删了记忆不跟着删。 */
    private val memoryStore: MemoryStore by lazy { RoomMemoryStore(AiDatabase.get(app)) }
    /** 测试注入存储时不碰真实库，避免单测依赖 Room。 */
    private val usesRealStore: Boolean = injectedStore == null
    private val agent by lazy {
        val toolFactory = ReadonlyToolFactory(
            qingJiRepository = repo,
            healthRepository = HealthRepository(app),
            trainingRepository = TrainingRepository(app),
            healthDataRepository = com.qingji.app.health.data.HealthDataRepositoryFactory.create(app)
        )
        val registry = toolFactory.createRegistry()
        QingJiAgent(
            // v1.6.0 多协议：按每条请求自己的 config 快照选协议实现，
            // 对话内热切模型只改激活 id，在跑请求不受影响。
            provider = AiProviderFactory.routing(
                // 聊天真实 HTTP 计数仅作诊断观测，不扣用户逻辑额度
                onHttpAttempt = { repo.recordAiHttpAttempt() }
            ),
            registry = registry,
            executor = ToolExecutor(registry, maxConcurrency = 2),
            // V6.1：事件回调不再挂在构造函数上。
            // 构造级回调是「全局」的，旧请求的迟到事件会打到新请求的任务上（并发串任务）。
            // 现在由每次调用传入绑定 taskId 的闭包，见 runDefaultStreaming()。
        )
    }

    /**
     * V6：Agent 任务生命周期（独立 AI 库，不碰主业务库）。
     * 测试注入 store 时禁用，避免单测拉起真实 Room。
     */
    private val taskManager: AgentTaskManager? by lazy {
        if (!usesRealStore) {
            null
        } else {
            AgentTaskManager(
                dao = AiDatabase.get(app).aiAgentTaskDao(),
                linkDao = AiDatabase.get(app).aiAgentTaskProposalDao()
            )
        }
    }

    /**
     * V6.1：模型网关。每次请求先按「任务需要的能力」选配置，而不是硬编码取当前那一行。
     * 未验证的能力不算支持，但也不会被永久排除（分不清「没测过」和「不支持」会误伤新配置）。
     */
    private val modelGateway: com.qingji.app.ai.model.ModelGateway by lazy {
        com.qingji.app.ai.model.ModelGateway(
            store = if (usesRealStore) com.qingji.app.ai.model.ModelCapabilityStore(app) else null
        )
    }

    /** 本次请求生成并落库的提案 id（用于把任务置为等待确认）。 */
    private var linkedProposalId: String? = null
    /** 当前正在跑的任务；真实事件据此推进状态。 */
    /**
     * 当前**展示中**的任务 id。
     *
     * 只用于两件事：UI 状态行归属、cancel() 取消谁。
     * **不参与事件归属**——事件按自己携带的 taskId 落库，迟到的旧事件打不到新任务上。
     */
    private var runningTaskId: String? = null

    // ---------- v1.5.6 头像徽章/微动效状态（只改呈现，不改确认边界） ----------
    /** 完成/取消短暂态的到期任务；新状态到达时取消，新请求立刻覆盖。 */
    private var personaTransientJob: Job? = null
    private var personaMotionSeq = 0L
    private var lastPersonaNodAtMs = 0L

    private fun cancelPersonaTransient() {
        personaTransientJob?.cancel()
        personaTransientJob = null
    }

    private fun nextPersonaMotion(kind: PersonaMotionKind): PersonaMotionEvent =
        PersonaMotionEvent(id = ++personaMotionSeq, kind = kind)

    /** 设置徽章状态（可带一次性点头/庆祝）；取消未到期的短暂态计时。 */
    private fun setPersonaStatus(
        status: PersonaBadgeStatus?,
        motion: PersonaMotionKind? = null
    ) {
        cancelPersonaTransient()
        val event = motion?.let { nextPersonaMotion(it) }
        _uiState.update {
            it.copy(
                personaStatus = status,
                personaMotion = event ?: it.personaMotion
            )
        }
    }

    /**
     * 设置短暂态（记好了约 1.6 秒 / 已取消约 1.2 秒）：到期后按
     * [returnTo] 回落（还有候选卡等确认就回等确认，否则回姓名）。
     * 到期前新请求/新状态会取消计时并直接覆盖，不等它走完。
     */
    private fun setPersonaTransientStatus(
        status: PersonaBadgeStatus,
        motion: PersonaMotionKind? = null,
        returnTo: () -> PersonaBadgeStatus? = { null }
    ) {
        val holdMs = personaTransientHoldMs(status)
        if (holdMs == null) {
            setPersonaStatus(status, motion)
            return
        }
        setPersonaStatus(status, motion)
        personaTransientJob = viewModelScope.launch {
            delay(holdMs)
            // 只有仍停在该短暂态且没在跑新请求时才回落
            if (_uiState.value.personaStatus == status && !_uiState.value.isRunning) {
                _uiState.update { it.copy(personaStatus = returnTo()) }
            }
        }
    }

    /** 确认候选卡后的徽章：真入账才庆祝；失败显红；其余按剩余待确认卡定。 */
    private fun applyPersonaAfterConfirm(result: ProposalResult, proposalId: String) {
        when {
            result is ProposalResult.Done && result.status == ProposalStatus.EXECUTED ->
                setPersonaTransientStatus(
                    PersonaBadgeStatus.Completed,
                    motion = PersonaMotionKind.Celebrate
                ) {
                    personaStatusAfterTransient(
                        _uiState.value.proposals.any {
                            it.id != proposalId && it.status == ProposalStatus.PENDING
                        }
                    )
                }
            result is ProposalResult.Error -> setPersonaStatus(PersonaBadgeStatus.Failed)
            result.status == ProposalStatus.STALE ||
                result.status == ProposalStatus.FAILED ||
                result.status == ProposalStatus.EXPIRED ||
                result.status == ProposalStatus.REJECTED ->
                setPersonaStatus(PersonaBadgeStatus.Failed)
            else -> setPersonaStatus(
                personaStatusAfterTransient(
                    _uiState.value.proposals.any {
                        it.id != proposalId && it.status == ProposalStatus.PENDING
                    }
                )
            )
        }
    }

    /** 真实事件 → 指定任务。找不到该任务就丢弃：旧请求不能污染新请求。 */
    private suspend fun onAgentEvent(taskId: String, event: AgentEvent) {
        // 任务落库失败/无任务管理器时，UI 状态仍要跟真实事件走，不能整段丢弃
        taskManager?.let { manager -> runCatching { manager.onEventById(taskId, event) } }
        // UI 状态行只由「当前这次请求」更新
        if (taskId != runningTaskId) return
        // Completed 先于候选卡落卡到达：立刻显「记好了」会在生成候选卡时
        // 提前庆祝。终态由 send() 收尾按 linkedProposalId 定（有卡=等确认）。
        if (event is AgentEvent.Completed) return
        cancelPersonaTransient()
        val label = event.uiLabel()
        // 查完记录点头一次（防抖：连查多条不连播）；工具失败不点头
        val motion = if (event is AgentEvent.ToolCompleted && event.ok) {
            val now = System.currentTimeMillis()
            if (shouldPlayPersonaNod(lastPersonaNodAtMs, now)) {
                lastPersonaNodAtMs = now
                nextPersonaMotion(PersonaMotionKind.Nod)
            } else {
                null
            }
        } else {
            null
        }
        _uiState.update {
            it.copy(
                stageLabel = label.ifBlank { it.stageLabel },
                personaStatus = event.personaBadgeStatus(),
                personaMotion = motion ?: it.personaMotion
            )
        }
        if (event is AgentEvent.Cancelled) {
            setPersonaTransientStatus(PersonaBadgeStatus.Cancelled)
        }
    }

    /** 按 id 结束任务；终态不可被覆盖（取消后 finally 不能再标完成）。 */
    private suspend fun finishTask(taskId: String, status: String, code: String = "") {
        val manager = taskManager ?: return
        runCatching { manager.finishById(taskId, status, code) }
        if (runningTaskId == taskId) runningTaskId = null
    }

    private val clock: () -> LocalDate = injectedClock ?: { AppClock.today() }
    /**
     * 阶段 J：主动管家。只在真实存储下启用——测试注入的 store 意味着不碰 Room，
     * 这时如果去查提醒会顺带把真库拉起来，测试就不纯粹了。
     */
    private val nudgeManager: NudgeManager? by lazy {
        if (!usesRealStore) {
            null
        } else {
            NudgeManager(
                store = RoomNudgeStore(AiDatabase.get(app)),
                factsSource = RepositoryNudgeFactsSource(
                    repo = repo,
                    training = TrainingRepository(app)
                ),
                policySource = { NudgePrefs.policy(app) }
            )
        }
    }
    /**
     * 阶段 D：提案状态机。只在真实存储下启用；测试注入 store 时不碰任何 Room 库。
     * 写工具依旧不注册，提案只能由用户点确认才落到主库。
     */
    private val proposalManager: ProposalManager? by lazy {
        if (!usesRealStore) {
            null
        } else {
            ProposalManager(
                mainDb = AppDatabase.get(app),
                aiDb = AiDatabase.get(app),
                imageRoots = com.qingji.app.data.local.PhotoDirs.allowedImageRoots(app),
                executors = listOf(PlanProposalExecutor(trainingRepo), com.qingji.app.ai.proposal.FoodLibraryProposalExecutor(
                                repo, AppDatabase.get(app).aiProposalDao()
                            ),
                            com.qingji.app.ai.proposal.FoodLogAddProposalExecutor(
                                repo, AppDatabase.get(app).aiProposalDao()
                            ),
                            com.qingji.app.ai.proposal.TrainingPlanCreateProposalExecutor(
                                trainingRepo, AppDatabase.get(app).aiProposalDao()
                            ),
                            com.qingji.app.ai.proposal.TrainingRecordCreateProposalExecutor(
                                trainingRepo, AppDatabase.get(app).aiProposalDao()
                            ),
                            com.qingji.app.ai.proposal.BusinessProposalExecutor(
                                repo, com.qingji.app.data.repository.SelfDisciplineRepository(app),
                                AppDatabase.get(app).aiProposalDao()
                            ),
                            // V6.1：健康目标与训练计划修改提案
                            com.qingji.app.ai.proposal.HealthGoalUpdateExecutor(repo),
                            com.qingji.app.ai.proposal.TrainingPlanUpdateExecutor(trainingRepo),
                            com.qingji.app.ai.proposal.CustomStrengthExerciseAddProposalExecutor(
                                trainingRepo, AppDatabase.get(app).aiProposalDao()
                            ),
                            com.qingji.app.ai.proposal.CustomCardioExerciseAddProposalExecutor(
                                trainingRepo, AppDatabase.get(app).aiProposalDao()
                            ),
                            com.qingji.app.ai.proposal.CustomCardioMetUpdateProposalExecutor(
                                trainingRepo, AppDatabase.get(app).aiProposalDao()
                            ))
            )
        }
    }
    /** 提醒每次进页面只算一次，避免来回切页重复判断。 */
    private var nudgeLoaded = false
    private val legacyRunner = injectedRunner
    /** 三参 runner 支持流式片段；旧测试注入的两参 runner 自动降级为一次性结果。 */
    private val runner: suspend (
        String,
        String,
        (String) -> Unit,
        suspend (com.qingji.app.ai.event.AgentEvent) -> Unit
    ) -> AgentResult =
        { question, context, onDelta, emit ->
            injectedStreamRunner?.invoke(question, context, onDelta)
                ?: legacyRunner?.invoke(question, context)
                ?: runDefaultStreaming(question, context, onDelta, emit)
        }

    private var job: Job? = null
    private var runGeneration = 0
    /** 重试前压缩图片的防重入标记（压缩是异步的，连点不能重发两次）。 */
    private var retryPreparing = false
    private var pendingImageBase64: String? = null
    // A1：本次识别任务绑定的图片路径（发送时快照，防连续上传串图）
    private var pendingImagePath: String = ""
    private var pendingImageMime: String = "image/jpeg"
    private var messagesJob: Job? = null
    /** v1.6.0 会话压缩增量缓存：按会话隔离，热切模型不失效。 */
    private val historyCompactionCache = com.qingji.app.ai.agent.HistoryCompactionCache()
    private var messageLimit = 100
    /** 连续输出截断次数；成功一轮清零，达到 2 次提醒开新对话。 */
    private var consecutiveTruncations = 0

    // 首帧人格用 PersonaPrefs 缓存种子：ViewModel 重建时不先画默认
    // 大肥鱼再跳所选人格，与首页同一口径，共享 morph 两端同一个人。
    private val _uiState = MutableStateFlow(
        AiChatUiState(
            persona = PersonaPrefs.lastKnown().personaSnapshotOrDefault()
        )
    )
    val uiState: StateFlow<AiChatUiState> = _uiState

    // ---------- v1.6.0 对话内热切模型 ----------
    // 只改激活 id：不新建会话、不清历史；生成中禁用切换，
    // 在跑请求用它自己那份 config 快照，下一条消息才走新模型。
    private val _modelOptions = MutableStateFlow<List<ChatModelOption>>(emptyList())
    val modelOptions: StateFlow<List<ChatModelOption>> = _modelOptions
    private val _activeModelConfigId = MutableStateFlow(0)
    val activeModelConfigId: StateFlow<Int> = _activeModelConfigId

    private fun refreshModelOptions() {
        if (!usesRealStore) return
        viewModelScope.launch {
            val configs = runCatching { repo.getAiConfigs() }.getOrDefault(emptyList())
            val active = runCatching { repo.getActiveAiConfig() }.getOrNull()
            _activeModelConfigId.value = active?.id ?: 0
            val usable = mutableListOf<com.qingji.app.data.local.entity.AiConfig>()
            for (config in configs) {
                if (config.id > 0 && config.enabled && repo.hasApiKey(config.id)) {
                    usable += config
                }
            }
            _modelOptions.value = usable
                .map { config ->
                    ChatModelOption(
                        configId = config.id,
                        label = config.displayName.ifBlank {
                            when (config.provider) {
                                "qwen" -> sNow("通义千问")
                                "glm" -> sNow("智谱")
                                "siliconflow" -> sNow("硅基流动")
                                "doubao" -> sNow("豆包")
                                "custom" -> sNow("自定义")
                                else -> config.provider
                            }
                        },
                        modelName = config.textModel
                    )
                }
        }
    }

    fun switchModel(configId: Int) {
        if (_uiState.value.isRunning) return
        if (_modelOptions.value.none { it.configId == configId }) return
        if (configId == _activeModelConfigId.value) return
        _activeModelConfigId.value = configId
        viewModelScope.launch {
            runCatching { repo.setActiveAiConfig(configId) }
                .onFailure {
                    com.qingji.app.util.AppErrorLog.record(
                        "AI管家/热切模型", it.message, it
                    )
                    refreshModelOptions()
                }
        }
    }

    constructor(app: Application) : this(app, null, null, null, null, Unit)

    /** 测试注入点：替换 Agent 调用与存储，避免测试依赖网络或数据库。 */
    constructor(
        app: Application,
        testStore: AiChatStore,
        testRunner: suspend (String, String) -> AgentResult,
        testClock: () -> LocalDate
    ) : this(app, testStore, testRunner, null, testClock, Unit)

    /** 流式测试注入点。 */
    constructor(
        app: Application,
        testStore: AiChatStore,
        testStreamRunner: suspend (String, String, (String) -> Unit) -> AgentResult,
        testClock: () -> LocalDate,
        streamMarker: Boolean = true
    ) : this(app, testStore, null, testStreamRunner, testClock, Unit)

    init {
        // V6：把上次进程被杀时残留的 RUNNING 任务收尾，避免「永远转圈」。
        taskManager?.let { manager ->
            viewModelScope.launch {
                runCatching { manager.recoverInterrupted() }
                // V6.0 修补：prune() 之前没有任何调用点，等于「7 天清理」从未生效。
                runCatching { manager.prune() }
            }
        }
        // 阶段 D：会话恢复时也把提案展示状态读回来，PENDING 卡片不会因页面重建消失。
        refreshProposals()
        // 提案表变化即推送到 UI：旧链路只靠落卡后手动 refreshProposals 一次性重读，
        // 重读失败还静默清空列表，卡要退出重进才出现、有时干脆不出。改订阅状态流，
        // 落卡/确认/忽略立刻反映到当前会话。
        proposalManager?.let { manager ->
            viewModelScope.launch {
                manager.observeProposals().collect { list ->
                    _uiState.update { it.copy(proposals = list) }
                    list.filter { it.proposalType == "FOOD_LOG_ADD" && it.status == ProposalStatus.EXECUTED }
                        .mapNotNull { runCatching { org.json.JSONObject(it.afterJson).optString("date") }.getOrNull() }
                        .filter { it.isNotBlank() }.distinct()
                        .forEach { loadFoodProgress(it) }
                }
            }
        }
        refreshModelOptions()
        if (usesRealStore) {
            viewModelScope.launch {
                PersonaPrefs.observe(getApplication()).collect { prefs ->
                    _uiState.update { it.copy(customPersonas = prefs.customs, personaStyles = prefs.styleByPersona) }
                }
            }
        }
        viewModelScope.launch {
            store.observeConversations().collect { conversations ->
                _uiState.update { state ->
                    val activeId = state.activeConversationId
                        ?.takeIf { id -> conversations.any { it.id == id } }
                        ?: conversations.firstOrNull()?.id
                    val activePersona = conversations.firstOrNull { it.id == activeId }?.persona
                    state.copy(
                        conversations = conversations,
                        activeConversationId = activeId,
                        persona = activePersona ?: state.persona
                    )
                }
                // 当前人格单源：首页读 PersonaPrefs 默认人格，AI 页读会话快照，
                // 两边曾分叉（首页大肥鱼、点进去克劳德）。活动会话人格落定后
                // 同步回默认人格，首页手柄/主角层与 AI 页永远同一个人。
                _uiState.value.persona.takeIf { conversations.isNotEmpty() }
                    ?.let { syncCurrentPersona(it) }
                val activeId = _uiState.value.activeConversationId
                if (activeId != null && messagesJob == null) observeMessages(activeId)
                if (conversations.isEmpty()) {
                    val created = store.ensureConversation(_uiState.value.context)
                    selectConversationInternal(created.id)
                }
            }
        }
    }

    fun onInputChange(value: String) {
        _uiState.update { it.copy(input = value, error = null) }
    }

    /**
     * 附件图片（须已是压缩重编码的 JPEG，见 ImageRecorder；原图含 EXIF 不得直传）。
     * 本体存聊天目录供消息留档与重试，Base64 只留在内存里随本次请求发送、不进日志。
     */
    fun attachImage(base64: String, mime: String = "image/jpeg") {
        if (base64.isBlank()) return
        if (base64.length > MAX_IMAGE_BASE64_CHARS) {
            _uiState.update { it.copy(error = sNow("图片太大，请换一张小一些的")) }
            return
        }
        val path = runCatching {
            val dir = java.io.File(getApplication<Application>().filesDir, com.qingji.app.data.local.PhotoDirs.CHAT_IMAGES_DIR)
            if (!dir.exists()) dir.mkdirs()
            val file = java.io.File(dir, "${UUID.randomUUID()}.jpg")
            file.writeBytes(android.util.Base64.decode(base64, android.util.Base64.NO_WRAP))
            file.absolutePath
        }.getOrDefault("")
        _uiState.update {
            it.copy(
                attachedImageBase64 = base64,
                attachedImageMime = mime,
                attachedImagePath = path,
                error = null
            )
        }
    }

    /** 系统语音识别结果直接填进输入框，用户可改后再发。 */
    fun onVoiceResult(text: String) {
        if (text.isBlank()) return
        _uiState.update { it.copy(input = listOf(it.input, text).filter { v -> v.isNotBlank() }.joinToString(" ")) }
    }

    /** 输入容器里的「移除」：只清掉待发送的图片，不动已发出的消息。 */
    fun clearAttachment() {
        // A2：附件尚未发送（发送时已清空 attachedImagePath），移除即删文件；
        // 与识别中任务的图片相同则不删（引用保护）。
        val path = _uiState.value.attachedImagePath
        if (path.isNotBlank() && path != pendingImagePath &&
            com.qingji.app.data.local.PhotoDirs.isAllowedImagePath(getApplication<Application>(), path)
        ) {
            runCatching { java.io.File(path).takeIf { it.exists() }?.delete() }
        }
        _uiState.update {
            it.copy(attachedImageBase64 = null, attachedImageMime = "image/jpeg", attachedImagePath = "")
        }
    }

    /**
     * 阶段 J：进页面时算一次主动提醒。
     *
     * 注意这里**只跑本地规则**，不联网；而且只在用户真正打开管家页时才跑，
     * 不做后台定时检查——不主动弹窗、不推通知，避免变成骚扰。
     */
    fun loadNudge() {
        val manager = nudgeManager ?: return
        if (nudgeLoaded) return
        nudgeLoaded = true
        viewModelScope.launch {
            val record = runCatching { manager.checkRecord() }.getOrNull()
            _uiState.update { it.copy(nudge = record) }
        }
    }

    /** 用户点「知道了」：只改反馈状态，不删历史。 */
    fun dismissNudge() {
        val record = _uiState.value.nudge ?: return
        _uiState.update { it.copy(nudge = null) }
        viewModelScope.launch { runCatching { nudgeManager?.dismiss(record.id) } }
    }

    /**
     * 用户点「让管家看看」：把提醒里已经算好的数字变成一个问题发出去。
     * 这是唯一会因此产生网络请求的入口，必须用户亲手点。
     */
    fun askAboutNudge() {
        val record = _uiState.value.nudge ?: return
        val manager = nudgeManager ?: return
        _uiState.update { it.copy(nudge = null) }
        viewModelScope.launch { runCatching { manager.markActed(record.id) } }
        send(manager.analysisPrompt(record))
    }

    // ==================== 阶段 D：去记一笔深链 + 计划提案 ====================

    /** 页面「更多 → 去记一笔」：把当前输入框内容作为原始描述带去文字记录页。 */
    fun requestRecordInput(text: String = _uiState.value.input) {
        _uiState.update { it.copy(pendingDeepLink = RecordDeepLink(text.trim())) }
    }

    /** 页面消费掉深链后清掉，避免重组反复跳转。 */
    fun consumeDeepLink() {
        _uiState.update { it.copy(pendingDeepLink = null) }
    }

    private fun refreshProposals() {
        val manager = proposalManager ?: return
        viewModelScope.launch {
            val list = runCatching { manager.allProposals() }
                .onFailure {
                    com.qingji.app.util.AppErrorLog.record("AI管家/候选卡刷新", it.message, it)
                }
                .getOrNull() ?: return@launch
            _uiState.update { it.copy(proposals = list) }
            // 已保存的饮食卡同卡展开进度：按卡上日期各算一份（与首页剩余同一口径）。
            list.filter { it.proposalType == "FOOD_LOG_ADD" && it.status == ProposalStatus.EXECUTED }
                .mapNotNull { runCatching { org.json.JSONObject(it.afterJson).optString("date") }.getOrNull() }
                .filter { it.isNotBlank() }.distinct()
                .forEach { loadFoodProgress(it) }
        }
    }

    /** 饮食进度：已摄入/推荐预算/剩余/运动消耗；没设目标就不放，不编剩余。 */
    private suspend fun loadFoodProgress(dateText: String) {
        if (!usesRealStore) return
        val date = runCatching { LocalDate.parse(dateText) }.getOrNull() ?: return
        val progress = runCatching {
            val profile = repo.currentProfile() ?: return@runCatching null
            val goal = profile.dailyKcalGoal.takeIf { it > 0 } ?: return@runCatching null
            val eaten = (repo.observeDailySummary(date).first()?.totalKcal ?: 0.0).toInt()
            val exercise = HealthRepository(getApplication())
                .observeDailyExerciseCalories(date).first()
            val settings = com.qingji.app.data.prefs.SettingsStore
                .observe(getApplication()).first()
            FoodDayProgress(
                date = dateText,
                eatenKcal = eaten,
                goalKcal = goal,
                remainingKcal = com.qingji.app.domain.ExerciseCompensation.remainingWithBonus(
                    goalKcal = goal, eatenKcal = eaten, exerciseKcal = exercise,
                    enabled = settings.exerciseCompensation,
                    pct = settings.exerciseCompensationPct
                ),
                exerciseKcal = exercise.toInt().coerceAtLeast(0)
            )
        }.getOrNull() ?: return
        _uiState.update { it.copy(foodProgressByDate = it.foodProgressByDate + (dateText to progress)) }
    }

    /**
     * 保存后撤销整组：按日期/餐次/菜名/克数/热量匹配刚入账的记录逐条删除
     * （同名同量多条时删最新一条），提案转已撤销终态，进度随之刷新。
     */
    fun undoFoodLogGroup(proposalIds: List<String>) {
        val manager = proposalManager ?: return
        if (proposalIds.isEmpty() || _uiState.value.proposalBusyId != null) return
        val executed = _uiState.value.proposals
            .filter { it.id in proposalIds && it.status == ProposalStatus.EXECUTED }
        if (executed.isEmpty()) return
        _uiState.update { it.copy(proposalBusyId = executed.first().id, error = null) }
        viewModelScope.launch {
            var undoneAny = false
            val dates = mutableSetOf<String>()
            for (proposal in executed) {
                val json = runCatching { org.json.JSONObject(proposal.afterJson) }.getOrNull() ?: continue
                val dateText = json.optString("date")
                val date = runCatching { LocalDate.parse(dateText) }.getOrNull() ?: continue
                dates += dateText
                val logs = runCatching { repo.observeFoodLogs(date).first() }.getOrDefault(emptyList())
                val match = logs.filter { log ->
                    log.mealType == json.optString("mealType") &&
                        log.foodName == json.optString("foodName") &&
                        kotlin.math.abs(log.grams - json.optDouble("grams", -1.0)) < 0.6 &&
                        kotlin.math.abs(log.kcal - json.optDouble("kcal", -1.0)) < 1.6
                }.maxByOrNull { it.id }
                if (match != null && repo.deleteFoodLog(match.id)) {
                    manager.markUndone(proposal.id)
                    undoneAny = true
                }
            }
            refreshProposals()
            dates.forEach { loadFoodProgress(it) }
            _uiState.update {
                it.copy(
                    proposalBusyId = null,
                    error = if (undoneAny) null else sNow("没找到这组记录，可能已经删过了")
                )
            }
        }
    }

    /**
     * V6.1：按意图生成 HEALTH_GOAL_UPDATE / TRAINING_PLAN_UPDATE 提案。
     *
     * 生成前重新读当前数据（目标版本 / 计划版本），把 baseVersion 写进提案；
     * 用户确认时版本对不上就 STALE，旧提案不可能覆盖用户刚改过的数据。
     *
     * @return 是否真的生成了提案（true 时不再生成通用 ActionCard，避免两张卡说同一件事）
     */
    private suspend fun maybeCreateIntentProposal(
        question: String,
        intent: HealthIntent,
        assistantMessageId: String,
        conversationId: String
    ): Boolean {
        val manager = proposalManager ?: return false
        if (intent.proposedActions.isEmpty()) return false

        // 提案 id 必须由助手消息 id 派生：会话页就是靠这个 id 把提案挂回消息的。
        // 换成别的前缀会「提案落库了、卡片却挂不上去」，用户根本看不到确认入口。
        val proposalId = AiChatUiState.proposalIdOf(assistantMessageId)
        val exists = runCatching { manager.allProposals().any { it.id == proposalId } }.getOrDefault(false)
        // 这条消息已经有提案（例如 suggest_plan_change 草稿），不重复生成第二张卡。
        if (exists) return true

        val draft = when {
            com.qingji.app.ai.orchestrator.ProposedAction.HEALTH_GOAL_UPDATE in intent.proposedActions -> {
                val profile = runCatching { repo.currentProfile() }.getOrNull()
                com.qingji.app.ai.proposal.HealthGoalUpdateBuilder.build(question, profile)?.let {
                    IntentProposalDraft(
                        it.proposalType, it.title, it.reason, it.beforeJson, it.afterJson,
                        it.targetTable, it.targetRecordId, it.baseVersion
                    )
                }
            }

            com.qingji.app.ai.orchestrator.ProposedAction.TRAINING_PLAN_UPDATE in intent.proposedActions -> {
                val plan = runCatching { trainingRepo.observeActivePlan().first() }.getOrNull()
                if (plan == null) {
                    null
                } else {
                    val days = runCatching { trainingRepo.observeAllPlanDays().first() }.getOrDefault(emptyList())
                    val exercises = runCatching { trainingRepo.observePlanExercises().first() }.getOrDefault(emptyList())
                    com.qingji.app.ai.proposal.TrainingPlanUpdateBuilder.build(
                        question, plan, days, exercises
                    )?.let {
                        IntentProposalDraft(
                            it.proposalType, it.title, it.reason, it.beforeJson, it.afterJson,
                            it.targetTable, it.targetRecordId, it.baseVersion
                        )
                    }
                }
            }

            else -> null
        } ?: return false

        val created = runCatching {
            manager.createProposal(
                id = proposalId,
                proposalType = draft.proposalType,
                title = draft.title,
                reason = draft.reason,
                beforeJson = draft.beforeJson,
                afterJson = draft.afterJson,
                targetTable = draft.targetTable,
                targetRecordId = draft.targetRecordId,
                baseVersion = draft.baseVersion
            )
        }.isSuccess
        if (!created) return false

        linkProposalToTask(proposalId, conversationId)
        refreshProposals()
        return true
    }

    /**
     * V6.1：建立「任务 ↔ 提案」关联。
     *
     * 不这样做的话，提案执行成功与否都回不到任务，
     * 任务表里的 proposalId 只能靠事件文本，用户确认后任务仍停在等待确认。
     */
    private suspend fun linkProposalToTask(proposalId: String, conversationId: String) {
        // 先记本轮落卡：任务关联失败时头像终态仍要如实显「等你确认」
        linkedProposalId = proposalId
        val manager = taskManager ?: return
        val taskId = runningTaskId ?: return
        val userMessageId = runCatching { manager.byId(taskId) }.getOrNull()?.userMessageId.orEmpty()
        runCatching {
            manager.linkProposal(taskId, proposalId, conversationId, userMessageId)
        }
        linkedProposalId = proposalId
    }

    private suspend fun maybeCreateProposal(
        result: AgentResult,
        assistantMessageId: String,
        conversationId: String
    ) {
        val manager = proposalManager ?: return
        // suggest_plan_change 是只读工具，草稿只来自它的成功调用；没调用就不凭空造提案。
        val call = result.toolExecutions.firstOrNull {
            it.name == PlanProposalDraft.TOOL_NAME && it.ok
        } ?: return
        val draft = runCatching {
            PlanProposalDraft.resolve(
                argumentsJson = call.argumentsJson,
                snapshots = { trainingRepo.recentTrainingSnapshots(it) },
                plans = { trainingRepo.observePlans().first() },
                today = clock()
            )
        }.getOrNull() ?: return

        // id 由助手消息 id 派生：重发/重试复用同一条，不重复落提案；
        // 页面重建后也能凭消息 id 找回展示状态。
        val proposalId = AiChatUiState.proposalIdOf(assistantMessageId)
        runCatching {
            manager.createProposal(
                id = proposalId,
                proposalType = draft.proposalType,
                title = draft.title,
                reason = draft.reason,
                beforeJson = draft.beforeJson,
                afterJson = draft.afterJson,
                targetTable = PlanProposalDraft.TARGET_TABLE,
                targetRecordId = draft.targetRecordId,
                baseVersion = draft.baseVersion
            )
        }
        linkProposalToTask(proposalId, conversationId)
        refreshProposals()
    }

    /** V4.1 F：把“改成 200 克”等修订应用到最近一个 PENDING 提案，不新建卡片。 */
    private suspend fun applyPendingProposalRevision(proposalId: String, question: String) {
        val manager = proposalManager ?: return
        val proposal = _uiState.value.proposals.firstOrNull { it.id == proposalId } ?: return
        val grams = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:克|g)", RegexOption.IGNORE_CASE)
            .find(question)?.groupValues?.get(1)?.toDoubleOrNull() ?: return
        if (grams <= 0.0) return
        val updated = runCatching { org.json.JSONObject(proposal.afterJson) }.getOrNull() ?: return
        if (!updated.has("grams")) return
        val baseGrams = updated.optDouble("grams", 1.0).takeIf { it > 0 } ?: 1.0
        val ratio = grams / baseGrams
        updated.put("grams", grams)
        if (updated.has("kcal")) updated.put("kcal", round1(updated.optDouble("kcal", 0.0) * ratio))
        if (updated.has("proteinG")) updated.put("proteinG", round1(updated.optDouble("proteinG", 0.0) * ratio))
        if (updated.has("carbG")) updated.put("carbG", round1(updated.optDouble("carbG", 0.0) * ratio))
        if (updated.has("fatG")) updated.put("fatG", round1(updated.optDouble("fatG", 0.0) * ratio))
        runCatching { manager.updatePending(proposalId, proposal.title, updated.toString()) }
        // 修订的仍是待确认卡：本轮终态是等确认，不是记好了
        linkedProposalId = proposalId
        refreshProposals()
    }

    /**
     * 生命周期 V2：把「MET 应该填多少」「改成 4.3」「清除 MET」应用到待确认的有氧动作候选卡。
     * 只改 PENDING 提案，沿用 ProposalManager.updatePending 的 CAS/幂等语义，不创建新动作。
     */
    private suspend fun applyPendingCustomMetRevision(proposal: com.qingji.app.data.local.ai.AiProposalEntity, question: String) {
        val manager = proposalManager ?: return
        val addType = com.qingji.app.ai.proposal.CustomCardioExerciseAddProposalExecutor.TYPE_ADD
        val updateType = com.qingji.app.ai.proposal.CustomCardioMetUpdateProposalExecutor.TYPE_UPDATE
        if (proposal.status != com.qingji.app.ai.proposal.ProposalStatus.PENDING ||
            proposal.proposalType != addType && proposal.proposalType != updateType
        ) return
        val after = runCatching { org.json.JSONObject(proposal.afterJson) }.getOrNull() ?: return
        val name = after.optString("name")
        if (name.isBlank()) return
        val wantsClear = Regex("清除|删除|去掉|取消|不要").containsMatchIn(question)
        val explicit = Regex(
            "MET\\s*(?:改成|改为|设为|填成|填|用|是|=)?\\s*([0-9]+(?:\\.[0-9]+)?)",
            RegexOption.IGNORE_CASE
        ).find(question)?.groupValues?.get(1)
        val raw = if (wantsClear) "" else explicit
            ?: com.qingji.app.domain.exercise.AerobicExerciseValidator.suggestMet(name)?.toString()
            ?: return
        if (wantsClear) {
            after.put("met", "")
            if (proposal.proposalType == updateType) after.put("clearMet", true)
        } else {
            val check = com.qingji.app.domain.exercise.AerobicExerciseValidator.validateMet(raw)
            if (check.error != null || check.value == null) return
            after.put("met", raw)
            if (proposal.proposalType == updateType) after.put("clearMet", false)
        }
        runCatching { manager.updatePending(proposal.id, proposal.title, after.toString()) }
        linkedProposalId = proposal.id
        refreshProposals()
    }

    private fun round1(value: Double): Double = Math.round(value * 10) / 10.0

    private fun lastAssistantAnswer(): String =
        _uiState.value.persistedMessages.lastOrNull { it.role == ChatRole.ASSISTANT }?.text.orEmpty()

    /** V3.2：AI 回答 + 用户原话 → 结构化候选卡 + 本地 Proposal。不信任模型直接写库。 */
    private suspend fun maybeCreateActionCard(
        question: String,
        result: AgentResult,
        conversationId: String,
        healthIntent: HealthIntent = HealthIntent.CHAT,
        // W10：本轮已用本地追问覆盖回答时，追问本身就是引导，不再叠无卡提示。
        isClarification: Boolean = false
    ) {
        val manager = proposalManager ?: return
        val pending = _uiState.value.proposals.lastOrNull {
            it.status == com.qingji.app.ai.proposal.ProposalStatus.PENDING
        }
        val intent = com.qingji.app.domain.ai.AiIntentRouter.route(
            question, _uiState.value.context, pending != null
        )
        // MET 追问优先匹配待确认的有氧动作卡，避免生成第二张相同动作卡。
        val metPending = _uiState.value.proposals.lastOrNull {
            it.status == com.qingji.app.ai.proposal.ProposalStatus.PENDING &&
                (it.proposalType == com.qingji.app.ai.proposal.CustomCardioExerciseAddProposalExecutor.TYPE_ADD ||
                    it.proposalType == com.qingji.app.ai.proposal.CustomCardioMetUpdateProposalExecutor.TYPE_UPDATE)
        }
        if (intent.type == "ACTION_UPDATE" && metPending != null &&
            Regex("MET", RegexOption.IGNORE_CASE).containsMatchIn(question)
        ) {
            applyPendingCustomMetRevision(metPending, question)
            return
        }
        if (intent.type == "ACTION_UPDATE" && pending != null) {
            applyPendingProposalRevision(pending.id, question)
            return
        }
        val exercises = runCatching { trainingRepo.observeExercises().first() }.getOrDefault(emptyList())
        val currentMet = runCatching { trainingRepo.health().actionMetOverrides() }
            .getOrDefault(emptyMap()).mapValues { it.value.second }
        // 一菜一卡、多菜多卡：结构化 proposals 全部保留（精确重复去重），每张独立可改、独立确认；
        // 某张生成/落卡失败不影响其他已识别的菜。无结构化提案时才走 regex/图片兜底单卡。
        // P1-6：结构化 proposals 过记录意图门禁（记录意图/附餐食图/明确报菜名才落卡）；
        // 复盘/查询/闲聊轮次模型返回的 FOOD_LOG_ADD 直接丢弃并记日志，不靠提示词自律。
        val structuredOutcomes = result.proposals.map {
            com.qingji.app.domain.ai.AiActionCardGenerator.fromStructuredWithReason(
                question = question,
                proposal = it,
                hasImage = pendingImageBase64 != null || pendingImagePath.isNotBlank(),
                proposedActions = healthIntent.proposedActions
            )
        }
        val structuredRaw = structuredOutcomes.mapNotNull { it.generated }
        // W10：dropped 必须带具体原因（解析层+门控层），只记原因码不记菜名/正文/Key；
        // 解析层全丢时 proposals=0 也要记，此前这种情形日志里完全看不到。
        val dropReasons = result.droppedProposalReasons +
            structuredOutcomes.mapNotNull { it.dropReason }
        if (dropReasons.isNotEmpty()) {
            com.qingji.app.util.AppErrorLog.record(
                "AI管家/提案门控",
                "dropped structured proposals: total=" +
                    "${result.proposals.size + result.droppedProposalReasons.size} " +
                    "accepted=${structuredRaw.size} reasons=${dropReasons.joinToString(",")} " +
                    "intent=${healthIntent.kind} actions=${healthIntent.proposedActions}"
            )
        }
        val structured = structuredRaw.distinctBy { it.proposalType + "|" + it.afterJson }
        if (structured.size < structuredRaw.size) {
            com.qingji.app.util.AppErrorLog.record(
                "AI管家/提案门控",
                "dropped structured proposals: reasons=EXACT_DUPLICATE_AFTER_GATE" +
                    "x${structuredRaw.size - structured.size} intent=${healthIntent.kind}"
            )
        }
        val hasImage = pendingImageBase64 != null || pendingImagePath.isNotBlank()
        // 结构化提案只剩一部分时不能直接采用：按用户清单补齐缺菜，
        // 已有卡数值与正文逐项估算对齐。真机曾正文声称 4 张、只落 1 张饭，
        // 且正文 150g、卡上 120g，就是这里 structured 非空便跳过兜底。
        val reconciledStructured = com.qingji.app.domain.ai.AiActionCardGenerator
            .reconcileFoodCards(question, result.answer, structured, lastAssistantAnswer())
        val generatedList = reconciledStructured.ifEmpty {
            // 带图优先从模型回答逐项提取菜名份量营养一菜一卡：正文认对了
            // 「一个馒头约80g、一盒香菇炖鸡约200g、几片午餐肉约50g」，
            // 卡就必须跟正文一致。旧顺序先切用户原话，把「今日吃了这些」
            // 「一下 今天的饮食」当两道菜出假卡，图片提取反而排最后没轮到。
            (if (hasImage) {
                com.qingji.app.domain.ai.AiActionCardGenerator.generateForImageList(question, result.answer)
            } else emptyList()).ifEmpty {
                // 裸食物清单（「蘑菇炖豆花加三片午餐肉，还有半个纯手工大馒头」）
                // 一菜一卡本地兜底，营养逐项取模型回答；模型只在正文声称
                // 生成了卡、没给结构化 proposals 时也不能无卡。
                com.qingji.app.domain.ai.AiActionCardGenerator.generateFoodList(
                    question, result.answer, lastAssistantAnswer()
                )
            }.ifEmpty {
                listOfNotNull(
                    com.qingji.app.domain.ai.AiActionCardGenerator.generateWithExercises(
                        question, result.answer, lastAssistantAnswer(), exercises, currentMet
                    )
                )
            }
        }
        if (generatedList.isEmpty()) {
            // 正文声称已生成候选卡却一张都没落：记可导出日志，并明说没生成，
            // 不让用户对着「三张候选卡」的话术找不到卡；提取不到宁可不出卡，
            // 也不拿用户原话片段凑假卡。
            // W10：ACTION/FOOD_LOG_ADD 无卡必引导（不靠正文话术）；QUERY 等非 ACTION
            // 仅正文明确声称已生成卡才提示，单纯提及候选卡不再误报。
            val noticeReason = if (isClarification) null else
                com.qingji.app.domain.ai.AiActionCardGenerator.missingCardNoticeReason(
                    answer = result.answer,
                    isAction = healthIntent.isAction,
                    proposedActions = healthIntent.proposedActions,
                    hasImage = hasImage,
                    question = question
                )
            if (noticeReason != null) {
                com.qingji.app.util.AppErrorLog.record(
                    "AI管家/候选卡缺失",
                    "no card generated: trigger=$noticeReason intent=${healthIntent.kind} " +
                        "actions=${healthIntent.proposedActions} proposals=${result.proposals.size} " +
                        "dropped=${dropReasons.joinToString(",")} hasImage=$hasImage"
                )
                store.appendAssistantMessage(
                    UUID.randomUUID().toString(),
                    conversationId,
                    result.copy(
                        answer = sNow("这次没能生成候选卡，我就不拿猜的菜名凑卡了。你可以再发一次，或把菜名和大概份量打字告诉我，我再生成卡片；也可以在首页记一笔里手动记录。"),
                        conclusions = emptyList(),
                        warnings = emptyList(),
                        toolExecutions = emptyList()
                    )
                )
            }
            return
        }
        // 同一场运动重复补充（如先说跑步一小时、再补配速）更新待确认的训练卡，不叠第二张重复卡。
        val singleTraining = generatedList.singleOrNull()
            ?.takeIf { it.proposalType == "TRAINING_RECORD_CREATE" }
        if (singleTraining != null && pending?.proposalType == "TRAINING_RECORD_CREATE") {
            fun itemNames(json: String): Set<String> = runCatching {
                val arr = org.json.JSONObject(json).optJSONArray("items")
                (0 until (arr?.length() ?: 0)).mapNotNull { i ->
                    arr?.optString(i)?.let { raw ->
                        runCatching { org.json.JSONObject(raw).optString("n") }.getOrNull()
                    }?.takeIf { it.isNotBlank() }
                }.toSet()
            }.getOrDefault(emptySet())
            val sameDate = runCatching {
                org.json.JSONObject(singleTraining.afterJson).optString("date") ==
                    org.json.JSONObject(pending.afterJson).optString("date")
            }.getOrDefault(false)
            if (sameDate && itemNames(singleTraining.afterJson) == itemNames(pending.afterJson) &&
                itemNames(singleTraining.afterJson).isNotEmpty()
            ) {
                runCatching {
                    manager.updatePending(pending.id, singleTraining.payload.title, singleTraining.afterJson)
                }
                linkedProposalId = pending.id
                refreshProposals()
                return
            }
        }
        // A1：饮食候选绑定本次任务图片（结构化/regex/图片兜底三路统一注入；多菜同图共用，引用保护删图）
        val taskImagePath = pendingImagePath
        val expectedFoodCount = maxOf(
            com.qingji.app.domain.ai.AiActionCardGenerator.foodListFromQuestion(question).size,
            com.qingji.app.domain.ai.AiActionCardGenerator.claimedCandidateCount(result.answer) ?: 0
        )
        var createdCount = 0
        generatedList.forEachIndexed { index, rawGenerated ->
            val generated = enrichFromFoodLibrary(rawGenerated)
            val boundAfterJson = if (generated.proposalType == "FOOD_LOG_ADD" && taskImagePath.isNotBlank()) {
                runCatching {
                    org.json.JSONObject(generated.afterJson).put("imagePath", taskImagePath).toString()
                }.getOrDefault(generated.afterJson)
            } else generated.afterJson
            val messageId = UUID.randomUUID().toString()
            val proposalId = "action-$messageId"
            runCatching {
                val created = manager.createProposal(
                    id = proposalId,
                    proposalType = generated.proposalType,
                    title = generated.payload.title,
                    reason = generated.reason,
                    beforeJson = "{}",
                    afterJson = boundAfterJson,
                    targetTable = generated.targetTable,
                    targetRecordId = generated.targetRecordId,
                    baseVersion = generated.baseVersion
                )
                // 新候选卡只能是待确认。id 冲突复用到已执行提案时宁可明示失败，
                // 也不能把旧终态冒充本轮新卡，更不能跳过用户确认直接入账。
                check(created.status == com.qingji.app.ai.proposal.ProposalStatus.PENDING) {
                    "candidate card was not pending: ${created.status}"
                }
                store.appendAssistantMessage(
                    messageId,
                    conversationId,
                    result.copy(
                        answer = if (generatedList.size > 1 && index == 0) {
                            sNow("已生成 ") + (generatedList.size) + sNow(" 张候选卡片（一菜一卡），请逐张确认后再写入。")
                        } else if (generatedList.size > 1) {
                            generated.payload.title
                        } else {
                            sNow("已生成候选卡片，请确认后再写入。")
                        },
                        conclusions = emptyList(),
                        warnings = emptyList(),
                        toolExecutions = emptyList()
                    ),
                    generated.payload.copy(proposalId = proposalId)
                )
                linkProposalToTask(proposalId, conversationId)
                createdCount++
            }.onFailure {
                // 落卡失败不能静默：记可导出日志，下面统一明说。
                com.qingji.app.util.AppErrorLog.record(
                    "AI管家/候选卡落卡", "create failed type=${generated.proposalType}: ${it.message}", it
                )
            }
        }
        if (createdCount == 0) {
            store.appendAssistantMessage(
                UUID.randomUUID().toString(),
                conversationId,
                result.copy(
                    answer = sNow("候选卡生成了但没能保存下来，我就不装作记好了。你可以再发一次，或在首页记一笔里手动记录。"),
                    conclusions = emptyList(),
                    warnings = emptyList(),
                    toolExecutions = emptyList()
                )
            )
        } else if (createdCount < maxOf(generatedList.size, expectedFoodCount)) {
            val missing = maxOf(generatedList.size, expectedFoodCount) - createdCount
            com.qingji.app.util.AppErrorLog.record(
                "AI管家/候选卡缺失",
                "partial cards: expected=${maxOf(generatedList.size, expectedFoodCount)} " +
                    "created=$createdCount missing=$missing proposals=${result.proposals.size} " +
                    "dropped=${dropReasons.joinToString(",")}"
            )
            store.appendAssistantMessage(
                UUID.randomUUID().toString(),
                conversationId,
                result.copy(
                    answer = sNow("这次只生成了 ") + createdCount +
                        sNow(" 张候选卡，还有 ") + missing +
                        sNow(" 张没能生成，我就不装作都记好了。已生成的请逐张确认；缺的那几道可以再发一次，或在首页记一笔里手动记录。"),
                    conclusions = emptyList(),
                    warnings = emptyList(),
                    toolExecutions = emptyList()
                )
            )
        }
        refreshProposals()
    }

    /**
     * 食物库同名匹配补营养：模型没给数值、卡上标了待核对的字段，
     * 库里有同名食物就按每 100g 营养折算带出来，不再全靠类别默认估。
     * 只补标了默认的字段，模型/正文给的值不动；份量默认时优先库里一份克数。
     */
    private suspend fun enrichFromFoodLibrary(
        generated: com.qingji.app.domain.ai.AiActionCardGenerator.Generated
    ): com.qingji.app.domain.ai.AiActionCardGenerator.Generated {
        if (generated.proposalType != "FOOD_LOG_ADD" || !usesRealStore) return generated
        val after = runCatching { org.json.JSONObject(generated.afterJson) }.getOrNull() ?: return generated
        val defaulted = after.optJSONArray("defaultedFields") ?: return generated
        if (defaulted.length() == 0) return generated
        val name = after.optString("foodName").trim()
        if (name.isBlank()) return generated
        val match = runCatching { repo.searchFood(name) }.getOrDefault(emptyList())
            .firstOrNull { it.name == name || name.contains(it.name) || it.name.contains(name) }
            ?: return generated
        val fields = (0 until defaulted.length()).map { defaulted.optString(it) }.toMutableSet()
        var grams = after.optDouble("grams", 0.0)
        if ("grams" in fields && match.defaultGrams in 50.0..1000.0) {
            grams = match.defaultGrams
            after.put("grams", grams)
            fields.remove("grams")
        }
        if (grams <= 0) return generated
        val ratio = grams / 100.0
        if ("kcal" in fields && match.kcalPer100g > 0) {
            after.put("kcal", round1(match.kcalPer100g * ratio)); fields.remove("kcal")
        }
        if ("proteinG" in fields && match.proteinPer100g > 0) {
            after.put("proteinG", round1(match.proteinPer100g * ratio)); fields.remove("proteinG")
        }
        if ("carbG" in fields && match.carbPer100g > 0) {
            after.put("carbG", round1(match.carbPer100g * ratio)); fields.remove("carbG")
        }
        if ("fatG" in fields && match.fatPer100g > 0) {
            after.put("fatG", round1(match.fatPer100g * ratio)); fields.remove("fatG")
        }
        after.put("defaultedFields", org.json.JSONArray(fields.toList()))
        after.put("needsReview", fields.isNotEmpty())
        return generated.copy(afterJson = after.toString())
    }

    /** V3.2：编辑 PENDING 提案数据；真实状态仍由 ProposalManager 决定。 */
    fun editProposal(proposalId: String, afterJson: String) {
        val manager = proposalManager ?: return
        val current = _uiState.value.proposals.firstOrNull { it.id == proposalId }
        if (current != null && !ProposalUiRules.canDecide(current.status)) {
            _uiState.update { it.copy(error = sNow("这张卡已处理，不能再记录；想记的话重新跟管家说一句")) }
            return
        }
        val title = current?.title.orEmpty()
        if (_uiState.value.proposalBusyId != null) return
        _uiState.update { it.copy(proposalBusyId = proposalId, error = null) }
        viewModelScope.launch {
            val result = runCatching { manager.updatePending(proposalId, title, afterJson) }
                .getOrElse { ProposalResult.Error(ProposalStatus.FAILED, com.qingji.app.util.UserErrorMessage.generic(it, "修改失败，原记录没有改动。刷新后再试")) }
            refreshProposals()
            // 改完仍是待确认卡；改失败显红徽章
            if (result is ProposalResult.Error) {
                setPersonaStatus(PersonaBadgeStatus.Failed)
            } else {
                setPersonaStatus(PersonaBadgeStatus.WaitingConfirmation)
            }
            _uiState.update { state ->
                state.copy(
                    proposalBusyId = null,
                    error = (result as? ProposalResult.Error)?.reason
                )
            }
        }
    }

    /** V4.0：保存候选修改后立即确认，确保执行使用最后一次保存的数据。 */
    fun editAndConfirmProposal(proposalId: String, afterJson: String) {
        val manager = proposalManager ?: return
        if (_uiState.value.proposalBusyId != null) return
        val current = _uiState.value.proposals.firstOrNull { it.id == proposalId }
        // 已忽略等终态不能再确认：以前这里不拦，状态机把终态原样返回 Done，
        // 界面既不报错、按钮又卡在「正在保存…」，看起来像点了没反应。
        if (current != null && !ProposalUiRules.canDecide(current.status)) {
            _uiState.update { it.copy(error = sNow("这张卡已处理，不能再记录；想记的话重新跟管家说一句")) }
            return
        }
        val title = current?.title.orEmpty()
        _uiState.update { it.copy(proposalBusyId = proposalId, error = null) }
        viewModelScope.launch {
            val edited = runCatching { manager.updatePending(proposalId, title, afterJson) }
                .getOrElse { ProposalResult.Error(ProposalStatus.FAILED, com.qingji.app.util.UserErrorMessage.generic(it, "修改失败，原记录没有改动。刷新后再试")) }
            if (edited is ProposalResult.Error) {
                refreshProposals()
                setPersonaStatus(PersonaBadgeStatus.Failed)
                _uiState.update { it.copy(proposalBusyId = null, error = edited.reason) }
                return@launch
            }
            if (edited.status != ProposalStatus.PENDING) {
                refreshProposals()
                setPersonaStatus(PersonaBadgeStatus.Failed)
                _uiState.update {
                    it.copy(
                        proposalBusyId = null,
                        error = sNow("这张卡已处理，不能再记录；想记的话重新跟管家说一句")
                    )
                }
                return@launch
            }
            val result = runCatching { manager.confirm(proposalId) }
                .getOrElse { ProposalResult.Error(ProposalStatus.FAILED, com.qingji.app.util.UserErrorMessage.generic(it, "确认失败，这次没有写入记录。刷新后再试")) }
            // V6.1：提案状态变化回写任务，避免任务永远停在「等待确认」
            taskManager?.let { tm ->
                val finalStatus = when (result) {
                    is ProposalResult.Done -> result.status
                    is ProposalResult.Error -> ProposalStatus.FAILED
                }
                runCatching { tm.onProposalStatus(proposalId, finalStatus) }
            }
            refreshProposals()
            applyPersonaAfterConfirm(result, proposalId)
            _uiState.update { state ->
                state.copy(
                    proposalBusyId = null,
                    error = when (result) {
                        is ProposalResult.Error -> result.reason
                        is ProposalResult.Done -> if (result.status == ProposalStatus.EXECUTED) null
                        else sNow("这张卡已处理，不能再记录；想记的话重新跟管家说一句")
                    }
                )
            }
        }
    }

    /** 用户点「确认执行」。唯一会写正式数据的入口，且必须处于 PENDING。 */
    fun confirmProposal(proposalId: String) {
        val manager = proposalManager ?: return
        val status = _uiState.value.proposals.firstOrNull { it.id == proposalId }?.status
        if (!ProposalUiRules.canDecide(status.orEmpty())) {
            _uiState.update { it.copy(error = sNow("这张卡已处理，不能再记录；想记的话重新跟管家说一句")) }
            return
        }
        if (_uiState.value.proposalBusyId != null) return
        _uiState.update { it.copy(proposalBusyId = proposalId, error = null) }
        viewModelScope.launch {
            val result = runCatching { manager.confirm(proposalId) }
                .getOrElse { ProposalResult.Error(ProposalStatus.FAILED, com.qingji.app.util.UserErrorMessage.generic(it, "确认失败，这次没有写入记录。刷新后再试")) }
            // V6.1：提案状态变化回写任务，避免任务永远停在「等待确认」
            taskManager?.let { tm ->
                val finalStatus = when (result) {
                    is ProposalResult.Done -> result.status
                    is ProposalResult.Error -> ProposalStatus.FAILED
                }
                runCatching { tm.onProposalStatus(proposalId, finalStatus) }
            }
            refreshProposals()
            applyPersonaAfterConfirm(result, proposalId)
            _uiState.update { state ->
                state.copy(
                    proposalBusyId = null,
                    error = when (result) {
                        is ProposalResult.Error -> result.reason
                        is ProposalResult.Done -> if (result.status == ProposalStatus.STALE) {
                            sNow("提案已失效：数据已变化，请重新分析后再确认")
                        } else null
                    }
                )
            }
        }
    }

    /** 用户点「忽略」：只标 IGNORED，不执行、不改训练计划、不写审计。 */
    fun ignoreProposal(proposalId: String) {
        val manager = proposalManager ?: return
        val status = _uiState.value.proposals.firstOrNull { it.id == proposalId }?.status
        if (!ProposalUiRules.canDecide(status.orEmpty())) return
        if (_uiState.value.proposalBusyId != null) return
        _uiState.update { it.copy(proposalBusyId = proposalId, error = null) }
        viewModelScope.launch {
            runCatching { manager.ignore(proposalId) }
            taskManager?.let { tm -> runCatching { tm.onProposalStatus(proposalId, ProposalStatus.IGNORED) } }
            refreshProposals()
            // 忽略不庆祝：还有待确认卡就继续等确认，没有就回姓名
            setPersonaStatus(
                personaStatusAfterTransient(
                    _uiState.value.proposals.any {
                        it.id != proposalId && it.status == ProposalStatus.PENDING
                    }
                )
            )
            _uiState.update { it.copy(proposalBusyId = null) }
        }
    }

    /**
     * A+C 合卡批量确认：选中逐条「保存编辑后确认」、未选逐条忽略，串行走原提案状态机。
     * 任一条失败不回滚已入账的（数据分条），失败原因回显；庆祝只在真有入账时触发。
     */
    fun confirmFoodLogGroup(selected: List<Pair<String, String>>, unselectedIds: List<String>) {
        val manager = proposalManager ?: return
        if (selected.isEmpty() || _uiState.value.proposalBusyId != null) return
        val decidable = _uiState.value.proposals
            .filter { ProposalUiRules.canDecide(it.status) }.map { it.id }.toSet()
        val todo = selected.filter { it.first in decidable }
        if (todo.isEmpty()) {
            _uiState.update { it.copy(error = sNow("这张卡已处理，不能再记录；想记的话重新跟管家说一句")) }
            return
        }
        _uiState.update { it.copy(proposalBusyId = todo.first().first, error = null) }
        viewModelScope.launch {
            var lastResult: ProposalResult? = null
            var firstError: String? = null
            for ((proposalId, afterJson) in todo) {
                val title = _uiState.value.proposals.firstOrNull { it.id == proposalId }?.title.orEmpty()
                val edited = runCatching { manager.updatePending(proposalId, title, afterJson) }
                    .getOrElse { ProposalResult.Error(ProposalStatus.FAILED, com.qingji.app.util.UserErrorMessage.generic(it, "修改失败，原记录没有改动。刷新后再试")) }
                if (edited is ProposalResult.Error || edited.status != ProposalStatus.PENDING) {
                    if (firstError == null) {
                        firstError = (edited as? ProposalResult.Error)?.reason
                            ?: sNow("这张卡已处理，不能再记录；想记的话重新跟管家说一句")
                    }
                    continue
                }
                val result = runCatching { manager.confirm(proposalId) }
                    .getOrElse { ProposalResult.Error(ProposalStatus.FAILED, com.qingji.app.util.UserErrorMessage.generic(it, "确认失败，这次没有写入记录。刷新后再试")) }
                taskManager?.let { tm ->
                    val finalStatus = when (result) {
                        is ProposalResult.Done -> result.status
                        is ProposalResult.Error -> ProposalStatus.FAILED
                    }
                    runCatching { tm.onProposalStatus(proposalId, finalStatus) }
                }
                if (result is ProposalResult.Error && firstError == null) firstError = result.reason
                lastResult = result
            }
            for (proposalId in unselectedIds.filter { it in decidable }) {
                runCatching { manager.ignore(proposalId) }
                taskManager?.let { tm -> runCatching { tm.onProposalStatus(proposalId, ProposalStatus.IGNORED) } }
            }
            refreshProposals()
            val executedAny = (lastResult as? ProposalResult.Done)?.status == ProposalStatus.EXECUTED
            when {
                executedAny -> applyPersonaAfterConfirm(lastResult!!, todo.last().first)
                firstError != null -> setPersonaStatus(PersonaBadgeStatus.Failed)
                else -> setPersonaStatus(PersonaBadgeStatus.WaitingConfirmation)
            }
            _uiState.update { it.copy(proposalBusyId = null, error = firstError) }
        }
    }

    /** A+C 合卡整卡忽略：待确认的逐条标 IGNORED，不写任何记录。 */
    fun ignoreFoodLogGroup(proposalIds: List<String>) {
        val manager = proposalManager ?: return
        if (proposalIds.isEmpty() || _uiState.value.proposalBusyId != null) return
        val decidable = _uiState.value.proposals
            .filter { ProposalUiRules.canDecide(it.status) }.map { it.id }.toSet()
        val todo = proposalIds.filter { it in decidable }
        if (todo.isEmpty()) return
        _uiState.update { it.copy(proposalBusyId = todo.first(), error = null) }
        viewModelScope.launch {
            for (proposalId in todo) {
                runCatching { manager.ignore(proposalId) }
                taskManager?.let { tm -> runCatching { tm.onProposalStatus(proposalId, ProposalStatus.IGNORED) } }
            }
            refreshProposals()
            setPersonaStatus(
                personaStatusAfterTransient(
                    _uiState.value.proposals.any {
                        it.id !in todo && it.status == ProposalStatus.PENDING
                    }
                )
            )
            _uiState.update { it.copy(proposalBusyId = null) }
        }
    }

    /** v1.5.4 切换人格：更新当前会话快照 + 设为默认；历史消息身份不变。 */
    fun selectPersona(definition: PersonaDefinition) {
        val snapshot = PersonaSnapshot.of(definition)
        _uiState.update { it.copy(persona = snapshot, error = null) }
        val conversationId = _uiState.value.activeConversationId
        viewModelScope.launch {
            if (conversationId != null) {
                runCatching { store.updateConversationPersona(conversationId, snapshot) }
            }
            if (usesRealStore) {
                runCatching { PersonaPrefs.setDefault(getApplication(), definition.id) }
            }
        }
    }

    /** 当前人格的风格滑杆值（用户调过的优先，否则出厂默认）。 */
    fun currentPersonaStyle(): PersonaStyleSettings {
        val id = _uiState.value.persona.personaId
        return _uiState.value.personaStyles[id] ?: PersonaRegistry.defaultStyleFor(id)
    }

    /**
     * v1.5.4 风格滑杆细调：只改当前人格那一份，乐观更新、当前会话下一条消息立刻生效，
     * 历史消息不动；落盘到 qingji_persona，不升 Room。
     */
    fun updatePersonaStyle(settings: PersonaStyleSettings) {
        val id = _uiState.value.persona.personaId
        if (id.isBlank()) return
        val normalized = settings.normalized()
        _uiState.update { it.copy(personaStyles = it.personaStyles + (id to normalized)) }
        if (usesRealStore) {
            viewModelScope.launch {
                runCatching { PersonaPrefs.setStyle(getApplication(), id, normalized) }
                    .onFailure {
                        com.qingji.app.util.AppErrorLog.record("AI管家/风格滑杆保存", it.message, it)
                    }
            }
        }
    }

    /** B 版快捷档：温和 / 均衡 / 犀利，一点五维全变，之后仍可细调。 */
    fun applyPersonaStyleProfile(profile: PersonaStyleProfile) {
        updatePersonaStyle(profile.settings)
    }

    /**
     * 保存自定义人物（名字 + 整段人设 + 可选图片 Base64）。
     * 图片已由页面走压缩 + 圆形裁切链路（重编码去 EXIF），落
     * filesDir/persona_images 的带版本文件名，首页/AI 页/设置预览
     * 共用同一文件；换图清更早旧版本（留最近一份给历史会话快照），
     * 写失败保留原图。保存后立即切到该人物，图片缺失标记清掉
     * （用户已在编辑框里有重新选图的机会）。
     */
    fun saveCustomPersona(
        existingId: String?,
        name: String,
        prompt: String,
        imageBase64: String?
    ) {
        val problem = PersonaRegistry.validateCustom(name, prompt)
        if (problem != null) {
            _uiState.update { it.copy(error = problem) }
            return
        }
        val existing = _uiState.value.customPersonas.firstOrNull { it.id == existingId }
        val id = existing?.id ?: "custom-${UUID.randomUUID()}"
        var imagePath = existing?.imagePath.orEmpty()
        if (!imageBase64.isNullOrBlank()) {
            imagePath = runCatching {
                val dir = java.io.File(
                    getApplication<Application>().filesDir,
                    com.qingji.app.data.local.PhotoDirs.PERSONA_DIR
                )
                val file = com.qingji.app.data.prefs.PersonaImageStore.write(
                    dir, id,
                    android.util.Base64.decode(imageBase64, android.util.Base64.NO_WRAP),
                    System.currentTimeMillis()
                )
                com.qingji.app.data.prefs.PersonaImageStore
                    .pruneOldVersions(dir, id, file.absolutePath)
                file.absolutePath
            }.getOrElse {
                com.qingji.app.util.AppErrorLog.record("AI管家/自定义人物图片", it.message, it)
                imagePath
            }
        }
        val definition = PersonaDefinition(
            id = id, name = name.trim(), label = "自定义",
            description = "用户自定义人物", styleRules = "", example = "",
            custom = true, imagePath = imagePath, customPrompt = prompt.trim()
        )
        _uiState.update { state ->
            val customs = state.customPersonas.filter { it.id != id } + definition
            state.copy(customPersonas = customs)
        }
        if (usesRealStore) {
            viewModelScope.launch {
                runCatching { PersonaPrefs.saveCustom(getApplication(), definition) }
                    .onFailure {
                        com.qingji.app.util.AppErrorLog.record("AI管家/自定义人物保存", it.message, it)
                    }
            }
        }
        selectPersona(definition)
    }

    /**
     * 删除自定义人物：该 id 的全部头像版本文件一并删（哪怕列表里已
     * 找不到它，也不留孤儿图）；当前正用它则切回默认大肥鱼，
     * 默认人格指向它时 PersonaPrefs.deleteCustom 同步回退。
     */
    fun deleteCustomPersona(id: String) {
        _uiState.update { it.copy(customPersonas = it.customPersonas.filter { c -> c.id != id }, personaStyles = it.personaStyles - id) }
        runCatching {
            val dir = java.io.File(
                getApplication<Application>().filesDir,
                com.qingji.app.data.local.PhotoDirs.PERSONA_DIR
            )
            com.qingji.app.data.prefs.PersonaImageStore.deleteAll(dir, id)
        }.onFailure {
            com.qingji.app.util.AppErrorLog.record("AI管家/自定义人物图片清理", it.message, it)
        }
        if (usesRealStore) {
            viewModelScope.launch { runCatching { PersonaPrefs.deleteCustom(getApplication(), id) } }
        }
        if (_uiState.value.persona.personaId == id) selectPersona(PersonaRegistry.default)
    }

    fun setContext(context: String) {
        if (context.isBlank()) return
        val reviewQuestion = com.qingji.app.domain.ai.AiAnalysisLauncher.questionFor(context, clock())
        val reviewLabel = when {
            com.qingji.app.domain.ai.AiAnalysisLauncher.isWeekly(context) -> sNow("复盘本周")
            com.qingji.app.domain.ai.AiAnalysisLauncher.isMeal(context) -> sNow("分析这一餐")
            reviewQuestion != null -> "复盘今日"
            else -> null
        }
        _uiState.update {
            it.copy(
                context = context,
                pendingReviewLabel = reviewLabel,
                pendingReviewQuestion = reviewQuestion
            )
        }
        val current = _uiState.value
        val active = current.conversations.firstOrNull { it.id == current.activeConversationId }
        if (active != null && active.entryPage == context) return

        viewModelScope.launch {
            // observeConversations() 的首帧可能还没到；此时直接读库，避免每次进同一入口都新建会话。
            val candidates = _uiState.value.conversations.ifEmpty { store.conversationsOnce() }
            val currentActive = candidates.firstOrNull { it.id == _uiState.value.activeConversationId }
            if (currentActive != null && currentActive.entryPage == context) return@launch
            val target = candidates.firstOrNull { it.entryPage == context }
                ?: store.createConversation(context, _uiState.value.persona)
            selectConversationInternal(target.id)
        }
    }

    fun selectConversation(id: String) {
        selectConversationInternal(id)
    }

    fun loadOlderMessages() {
        messageLimit += 100
        val id = _uiState.value.activeConversationId ?: return
        observeMessages(id)
    }

    /** V6.1：用户主动清理全部任务历史（不动聊天记录、不动健康数据）。 */
    fun clearAgentTasks() {
        val manager = taskManager ?: return
        viewModelScope.launch {
            runCatching { manager.clearAll() }
        }
    }

    fun newConversation() {
        viewModelScope.launch {
            val created = store.createConversation(_uiState.value.context, _uiState.value.persona)
            selectConversationInternal(created.id)
        }
    }

    fun renameConversation(id: String, title: String) {
        if (title.isBlank()) return
        viewModelScope.launch { store.renameConversation(id, title) }
    }

    /**
     * 阶段 K：彻底删除会话（消息 / 工具调用 / Token 记录真的从库里消失）。
     *
     * @param dropMemories true = 连这段对话记住的内容一起删；false = 记忆保留，标来源失效。
     */
    fun deleteConversation(id: String, dropMemories: Boolean = false) {
        viewModelScope.launch {
            // V6.1：删会话时把该会话的任务与关联一起清掉，
            // 否则任务表会留下孤儿行（不删健康业务数据）。
            taskManager?.let { runCatching { it.clearForConversation(id) } }
            store.deleteConversation(id, dropMemories)
            if (_uiState.value.activeConversationId == id) {
                val next = _uiState.value.conversations.firstOrNull { it.id != id }
                if (next != null) selectConversationInternal(next.id)
                else {
                    val created = store.createConversation(_uiState.value.context, _uiState.value.persona)
                    selectConversationInternal(created.id)
                }
            }
        }
    }

    /** 批量删除历史会话（全选/清空）：逐个清任务与会话，当前会话被删则切到剩余或新建。 */
    fun deleteConversations(ids: List<String>, dropMemories: Boolean = false) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            ids.forEach { id ->
                taskManager?.let { runCatching { it.clearForConversation(id) } }
                store.deleteConversation(id, dropMemories)
            }
            if (_uiState.value.activeConversationId in ids) {
                val next = _uiState.value.conversations.firstOrNull { it.id !in ids }
                if (next != null) selectConversationInternal(next.id)
                else {
                    val created = store.createConversation(_uiState.value.context, _uiState.value.persona)
                    selectConversationInternal(created.id)
                }
            }
        }
    }

    /** 用户确认记忆候选：这时才真正写入长期记忆。 */
    fun confirmMemoryCandidate() {
        val candidate = _uiState.value.memoryCandidate ?: return
        val sourceRef = _uiState.value.memoryCandidateSourceRef
        _uiState.update { it.copy(memoryCandidate = null, memoryCandidateSourceRef = "") }
        if (!usesRealStore) return
        viewModelScope.launch {
            val record = runCatching {
                MemoryManager.captureConfirmedCandidate(
                    store = memoryStore,
                    candidate = candidate,
                    sourceRef = sourceRef,
                    disabled = AiMemoryPrefs.disabled(getApplication())
                )
            }.getOrNull()
            if (record != null) {
                _uiState.update { it.copy(justRemembered = record.content) }
            }
        }
    }

    fun dismissMemoryCandidate() {
        _uiState.update { it.copy(memoryCandidate = null, memoryCandidateSourceRef = "") }
    }

    /**
     * v1.5.8 AI 间歇询问：一轮对话正常结束后才考虑顺带问一个档案问题。
     * 有待确认候选/提案、排队消息或复盘入口时不问，不打断记录与确认流程；
     * 冷却与问过不再提由 CoachIntermittentQuestions 纯逻辑判定。
     * 失败只进可导出日志（不记对话原文），不影响聊天。
     */
    private suspend fun maybeShowCoachQuestion() {
        if (!usesRealStore) return
        val state = _uiState.value
        val busy = state.isRunning || state.memoryCandidate != null ||
            state.pendingReviewQuestion != null || state.queuedQuestions.isNotEmpty() ||
            state.proposals.any { it.status == com.qingji.app.ai.proposal.ProposalStatus.PENDING }
        if (busy) return
        runCatching {
            val coachState = AiMemoryPrefs.coachState(getApplication())
            val question = com.qingji.app.domain.CoachIntermittentQuestions.nextQuestion(
                state = coachState,
                nowMs = System.currentTimeMillis(),
                hasCompletedExchange = true,
                busy = false
            )
            if (question != null) {
                _uiState.update { it.copy(coachQuestion = question) }
            }
        }.onFailure { e ->
            if (e is CancellationException) throw e
            com.qingji.app.util.AppErrorLog.record("AI间歇询问/读取状态", e.message, e)
        }
    }

    /** 回答间歇询问：只生成记忆候选，用户再点「记住」才写入长期记忆。 */
    fun answerCoachQuestion(answer: String) {
        val question = _uiState.value.coachQuestion ?: return
        val content = com.qingji.app.domain.CoachIntermittentQuestions.candidateContent(
            question, answer, sNow(question.memoryPrefixZh)
        ) ?: return
        _uiState.update {
            it.copy(
                coachQuestion = null,
                memoryCandidate = MemoryManager.ExplicitCandidate(content, question.category),
                memoryCandidateSourceRef = "coach-question:${question.id}"
            )
        }
        persistCoachState { state ->
            com.qingji.app.domain.CoachIntermittentQuestions.markAnswered(
                state, question.id, System.currentTimeMillis()
            )
        }
    }

    /** 跳过这一题：记为已问，不再提；冷却期内不再问下一题。 */
    fun skipCoachQuestion() {
        val question = _uiState.value.coachQuestion ?: return
        _uiState.update { it.copy(coachQuestion = null) }
        persistCoachState { state ->
            com.qingji.app.domain.CoachIntermittentQuestions.markSkipped(
                state, question.id, System.currentTimeMillis()
            )
        }
    }

    /** 以后别问了：整体关闭间歇询问。 */
    fun optOutCoachQuestions() {
        _uiState.update { it.copy(coachQuestion = null) }
        persistCoachState { state ->
            com.qingji.app.domain.CoachIntermittentQuestions.optOut(state)
        }
    }

    private fun persistCoachState(
        transform: (com.qingji.app.domain.CoachIntermittentQuestions.State) ->
            com.qingji.app.domain.CoachIntermittentQuestions.State
    ) {
        if (!usesRealStore) return
        viewModelScope.launch {
            runCatching {
                val current = AiMemoryPrefs.coachState(getApplication())
                AiMemoryPrefs.saveCoachState(getApplication(), transform(current))
            }.onFailure { e ->
                if (e is CancellationException) throw e
                com.qingji.app.util.AppErrorLog.record("AI间歇询问/保存状态", e.message, e)
            }
        }
    }

    /** 删除确认弹窗用：这段对话一共产生了几条长期记忆。 */
    suspend fun countMemoriesFrom(conversationId: String): Int =
        runCatching { store.countMemoriesFrom(conversationId) }.getOrDefault(0)

    /** 推荐卡 → 结构化预填 → RecordConfirm；不在这里写 food_log。 */
    fun queueRecommendationForRecord(
        date: String,
        mealType: String,
        items: List<com.qingji.app.data.ai.rich.AiFoodRecommendationItem>
    ) {
        val token = com.qingji.app.domain.ai.AiRecordPrefillStore.put(
            date = date,
            mealType = mealType,
            items = items.map {
                com.qingji.app.domain.ai.AiRecordPrefillStore.Item(
                    name = it.name,
                    grams = it.grams,
                    kcal = it.kcal,
                    proteinG = it.proteinG,
                    carbG = it.carbG,
                    fatG = it.fatG,
                    reason = it.reason
                )
            }
        )
        _uiState.update {
            it.copy(pendingDeepLink = RecordDeepLink("", token, date, mealType))
        }
    }

    /** 自动复盘/这一餐任务的幂等键：同一个 context 只消费一次。 */
    private val consumedAutoContexts = mutableSetOf<String>()

    fun consumePendingReview() {
        _uiState.update { it.copy(pendingReviewLabel = null, pendingReviewQuestion = null) }
    }

    fun consumeAutoContext(context: String): String? {
        val question = com.qingji.app.domain.ai.AiAnalysisLauncher.questionFor(context) ?: return null
        if (!consumedAutoContexts.add(context)) return null
        return question
    }

    fun send(
        overrideQuestion: String? = null,
        clientMessageId: String? = null,
        imagePath: String? = null,
        imageMime: String? = null,
        imageBase64: String? = null
    ) {
        if (_uiState.value.isRunning) {
            // 生成中排队：生成中发送不丢弃，排到队列，当前轮结束自动发下一条
            val queued = (overrideQuestion ?: _uiState.value.input).trim()
            if (queued.isNotBlank()) {
                _uiState.update {
                    it.copy(input = "", queuedQuestions = it.queuedQuestions + queued,
                        stageLabel = sNow("已排队，当前回复完自动发送"))
                }
            }
            return
        }
        val question = (overrideQuestion ?: _uiState.value.input).trim()
        if (question.isBlank()) {
            _uiState.update { it.copy(error = sNow("先说想问什么")) }
            return
        }

        // 阶段 D：明确以「记一笔 / 去记一笔」开头的输入是记录指令，不是提问。
        // 只把原始描述带去文字记录页，绝不在这里写 food_log，也不消耗一次 AI 额度。
        val recordDescription = recordIntentTextOf(question)
        if (recordDescription != null) {
            cancelPersonaTransient()
            _uiState.update {
                it.copy(
                    input = "", error = null, personaStatus = null,
                    pendingDeepLink = RecordDeepLink(recordDescription)
                )
            }
            return
        }

        val userId = clientMessageId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val pendingId = "assistant-$userId"
        val snapshotImagePath = imagePath ?: _uiState.value.attachedImagePath
        val snapshotImageMime = imageMime ?: _uiState.value.attachedImageMime
        pendingImageBase64 = imageBase64 ?: _uiState.value.attachedImageBase64
        pendingImagePath = snapshotImagePath
        pendingImageMime = snapshotImageMime
        cancelPersonaTransient()
        _uiState.update {
            it.copy(
                input = "",
                error = null,
                justRemembered = null,
                isRunning = true,
                stageLabel = sNow("思考中…"),
                personaStatus = PersonaBadgeStatus.Thinking,
                attachedImageBase64 = null,
                attachedImageMime = "image/jpeg",
                attachedImagePath = "",
                pendingMessage = ChatMessageUi(pendingId, ChatRole.ASSISTANT, "", pending = true)
            )
        }

        job?.cancel()
        val gen = ++runGeneration
        com.qingji.app.notify.AiTaskService.acquire(getApplication(), "ai_chat:$userId")
        job = viewModelScope.launch {
            val conversationId = _uiState.value.activeConversationId
                ?: store.ensureConversation(_uiState.value.context).id.also { selectConversationInternal(it) }
            val context = _uiState.value.context
            store.appendUserMessage(
                id = userId,
                conversationId = conversationId,
                text = question,
                clientMessageId = userId,
                imagePath = snapshotImagePath,
                imageMime = snapshotImageMime
            )

            // V6：真实意图（可多域）→ 任务表；失败不影响主流程
            val healthIntent = runCatching {
                HealthIntentResolver.resolve(
                    question = question,
                    hasPendingProposal = _uiState.value.proposals.any {
                        it.status == com.qingji.app.ai.proposal.ProposalStatus.PENDING
                    }
                )
            }.getOrNull() ?: HealthIntent.CHAT
            val requestTaskId = runCatching {
                taskManager?.start(conversationId, userId, question, healthIntent)?.id
            }.getOrNull()
            runningTaskId = requestTaskId
            linkedProposalId = null
            // 工单 6.4：模糊问题先追问，不查全部数据、不下确定结论。
            // 追问由本地生成，不消耗一次模型调用，也不会被模型改写成「已分析」。
            val clarification = if (healthIntent.needsClarification) {
                com.qingji.app.ai.orchestrator.HealthClarification.message(healthIntent)
            } else null

            // 阶段 I：明说「记住…」直接写；偏好/忌口/目标类陈述只生成候选，确认后才存
            if (usesRealStore) {
                val disabled = AiMemoryPrefs.disabled(getApplication())
                val explicit = runCatching {
                    MemoryManager.captureExplicit(
                        store = memoryStore,
                        text = question,
                        sourceRef = userId,
                        disabled = disabled
                    )
                }.getOrNull()
                if (explicit != null) {
                    _uiState.update { it.copy(justRemembered = explicit.content) }
                } else {
                    MemoryManager.detectCandidate(question)
                        ?.takeIf { it.category !in disabled }
                        ?.let { candidate ->
                            _uiState.update {
                                it.copy(memoryCandidate = candidate, memoryCandidateSourceRef = userId)
                            }
                        }
                }
            }

            var personaOutcome = PersonaBadgeStatus.Completed
            try {
                var streamStarted = false
                val result = if (clarification != null) {
                    AgentResult(
                        answer = clarification,
                        conclusions = emptyList(),
                        rounds = 0,
                        toolExecutions = emptyList(),
                        taskType = "clarify"
                    )
                } else {
                    // 切后台时系统可能掐断流式连接：自动重试一次，不让用户重发。
                    runCatching {
                    runner(
                        question,
                        context,
                        { delta ->
                            if (delta.isNotEmpty()) {
                                _uiState.update { state ->
                                    val current = state.pendingMessage ?: return@update state
                                    val text = if (streamStarted) current.text + delta else delta
                                    streamStarted = true
                                    state.copy(
                                        pendingMessage = current.copy(text = text, pending = true),
                                        stageLabel = sNow("生成中…"),
                                        personaStatus = PersonaBadgeStatus.Generating
                                    )
                                }
                            }
                        },
                        // V6.1：事件闭包绑定本次请求的 taskId，旧请求的迟到事件不可能改到新任务
                        { event -> requestTaskId?.let { onAgentEvent(it, event) } }
                    )
                    }.recoverCatching { e ->
                        if (e is CancellationException) throw e
                        // 只对网络类异常自动重试，业务/配置错误直接暴露
                        val net = generateSequence(e as Throwable?) { it?.cause }.any {
                            it is java.io.IOException
                        }
                        if (!net) throw e
                        _uiState.update {
                            it.copy(
                                stageLabel = sNow("重新连接中…"),
                                personaStatus = PersonaBadgeStatus.Thinking
                            )
                        }
                        kotlinx.coroutines.delay(1500)
                        streamStarted = false
                        runner(
                            question, context,
                            { delta ->
                                if (delta.isNotEmpty()) {
                                    _uiState.update { state ->
                                        val current = state.pendingMessage ?: return@update state
                                        val text = if (streamStarted) current.text + delta else delta
                                        streamStarted = true
                                        state.copy(
                                        pendingMessage = current.copy(text = text, pending = true),
                                        stageLabel = sNow("生成中…"),
                                        personaStatus = PersonaBadgeStatus.Generating
                                    )
                                    }
                                }
                            },
                            { event -> requestTaskId?.let { onAgentEvent(it, event) } }
                        )
                    }.getOrThrow()
                }
                // V3.2.1：先判定能否生成业务候选；信息不足时用本地追问覆盖旧只读话术。
                val generatedCard = com.qingji.app.domain.ai.AiActionCardGenerator.generate(
                    question, result.answer, lastAssistantAnswer()
                )
                // 带图或模型已给结构化候选时绝不本地追问覆盖回答：
                // 图里就是食物，名称由识别给出（真机：发图+「记一下今天的饮食」
                // 被追问「告诉我食物名称」，图等于白发）。
                val clarification = if (generatedCard == null && result.proposals.isEmpty()) {
                    com.qingji.app.domain.ai.AiActionCardGenerator.clarification(
                        question,
                        hasImage = pendingImageBase64 != null || pendingImagePath.isNotBlank()
                    )
                } else null
                val finalResult = if (clarification != null) {
                    result.copy(
                        answer = clarification,
                        conclusions = emptyList(),
                        warnings = emptyList(),
                        toolExecutions = emptyList()
                    )
                } else result

                // V6.1：输出后置校验。Prompt 管不住的（诊断式结论、无依据数值、极端节食）在这里拦。
                val validated = if (clarification == null) {
                    val report = com.qingji.app.ai.validate.HealthOutputValidator.validate(finalResult, healthIntent)
                    if (report.violations.isEmpty()) finalResult else finalResult.copy(
                        answer = com.qingji.app.ai.validate.HealthOutputValidator
                            .stripLegacyAppendix(finalResult.answer) + report.appendix,
                        warnings = finalResult.warnings + report.warnings
                    )
                } else finalResult

                // 饮食复盘的首问落一张本地数据卡：数字由 FoodLog/UserProfile 装配，
                // 模型 answer 只作为卡片里的「AI 解读」。后续追问仍是普通文本，
                // 避免每次补问都重复塞一张同样的卡。
                // 数据卡是当日饮食卡：只挂今日/历史日复盘，周复盘不挂（否则会把今天的卡冒充本周）。
                val isDailyReviewQuestion = !AiAnalysisLauncher.isWeekly(context) &&
                    (AiAnalysisLauncher.questionFor(context, clock())?.let { it == question } ?: false)
                val foodPayload = if (isDailyReviewQuestion) {
                    AiAnalysisLauncher.targetDate(context, clock())?.let { dataDate ->
                        runCatching {
                            AiFoodAnalysisCardBuilder.build(
                                date = dataDate,
                                logs = repo.observeFoodLogs(dataDate).first(),
                                profile = repo.observeProfile().first(),
                                aiExplanation = validated.answer
                            )
                        }.getOrNull()
                    }
                } else {
                    null
                }

                val recommendationPayload = if (isDailyReviewQuestion) {
                    AiAnalysisLauncher.targetDate(context, clock())?.let { dataDate ->
                        runCatching {
                            com.qingji.app.domain.ai.AiFoodAnalysisCardBuilder.buildRecommendation(
                                date = dataDate,
                                logs = repo.observeFoodLogs(dataDate).first(),
                                profile = repo.observeProfile().first()
                            )
                        }.getOrNull()
                    }
                } else null

                if (foodPayload != null) {
                    store.appendAssistantMessage(pendingId, conversationId, validated, foodPayload)
                    if (recommendationPayload != null) {
                        store.appendAssistantMessage(
                            java.util.UUID.randomUUID().toString(),
                            conversationId,
                            finalResult.copy(
                                answer = sNow("已按今天缺口整理出可记录的推荐食物。"),
                                conclusions = emptyList(),
                                warnings = emptyList(),
                                toolExecutions = emptyList(),
                                usage = null
                            ),
                            recommendationPayload
                        )
                    }
                } else if (recommendationPayload != null) {
                    store.appendAssistantMessage(pendingId, conversationId, validated, recommendationPayload)
                } else {
                    store.appendAssistantMessage(pendingId, conversationId, validated)
                }
                // 只读工具 suggest_plan_change 出草稿 → 落 PENDING 提案；不写正式计划。
                maybeCreateProposal(validated, pendingId, conversationId)
                // V6.1：健康目标 / 训练计划修改提案（只生成候选，必须用户确认才写）
                val createdIntentProposal = maybeCreateIntentProposal(
                    question, healthIntent, pendingId, conversationId
                )
                if (!createdIntentProposal) maybeCreateActionCard(
                    question, validated, conversationId, healthIntent,
                    isClarification = clarification != null
                )
                // 成功一轮：连续截断计数清零，提醒收起。
                consecutiveTruncations = 0
                _uiState.update { it.copy(showNewConversationHint = false) }
            } catch (e: CancellationException) {
                personaOutcome = PersonaBadgeStatus.Cancelled
                requestTaskId?.let { finishTask(it, AgentTaskStatus.CANCELLED, "USER_CANCELLED") }
                store.appendErrorMessage(pendingId, conversationId, sNow("已取消"))
            } catch (e: Throwable) {
                personaOutcome = PersonaBadgeStatus.Failed
                requestTaskId?.let { finishTask(it, AgentTaskStatus.FAILED, e::class.simpleName ?: "ERROR") }
                com.qingji.app.util.AppErrorLog.record("AI管家", e.message, e)
                val readable = readableAiChatError(e)
                store.appendErrorMessage(pendingId, conversationId, readable)
                // 连续截断：不静默失败，提醒开新对话窗口。
                if (com.qingji.app.ai.agent.HistoryCompactor.isTruncationError(readable)) {
                    consecutiveTruncations++
                    if (consecutiveTruncations >= 2) {
                        _uiState.update { it.copy(showNewConversationHint = true) }
                    }
                }
            } finally {
                // 正常走完才收尾；异常/取消已先落终态，finishById 的终态保护会拒绝覆盖。
                // 生成了提案的任务不能标 COMPLETED——它还在等用户确认。
                requestTaskId?.let {
                    val proposal = linkedProposalId
                    finishTask(
                        it,
                        if (proposal != null) AgentTaskStatus.WAITING_CONFIRMATION else AgentTaskStatus.COMPLETED
                    )
                }
                com.qingji.app.notify.AiTaskService.release(getApplication(), "ai_chat:$userId")
                if (gen == runGeneration) {
                    _uiState.update {
                        it.copy(isRunning = false, pendingMessage = null, stageLabel = null)
                    }
                    // 头像终态按真实结果定：失败红、取消灰短暂、本轮落了
                    // 候选卡等确认（不提前庆祝）、真完成记好了+小跳。
                    // 有排队消息马上自动发下一条时不庆祝，新请求直接覆盖。
                    when {
                        personaOutcome == PersonaBadgeStatus.Failed ->
                            setPersonaStatus(PersonaBadgeStatus.Failed)
                        personaOutcome == PersonaBadgeStatus.Cancelled ->
                            setPersonaTransientStatus(PersonaBadgeStatus.Cancelled)
                        linkedProposalId != null ->
                            setPersonaStatus(PersonaBadgeStatus.WaitingConfirmation)
                        _uiState.value.queuedQuestions.isNotEmpty() ->
                            setPersonaStatus(PersonaBadgeStatus.Completed)
                        else -> setPersonaTransientStatus(
                            PersonaBadgeStatus.Completed,
                            motion = PersonaMotionKind.Celebrate
                        )
                    }
                    // v1.5.8 间歇询问：只在一轮正常完成、没有排队/待确认时顺带问
                    if (personaOutcome == PersonaBadgeStatus.Completed &&
                        linkedProposalId == null &&
                        _uiState.value.queuedQuestions.isEmpty()
                    ) {
                        maybeShowCoachQuestion()
                    }
                    val next = _uiState.value.queuedQuestions.firstOrNull()
                    if (next != null) {
                        _uiState.update { it.copy(queuedQuestions = it.queuedQuestions.drop(1)) }
                        send(overrideQuestion = next)
                    }
                }
            }
        }
    }

    fun cancel() {
        runGeneration++
        job?.cancel()
        job = null
        val cancelling = runningTaskId
        runningTaskId = null
        if (cancelling != null) {
            taskManager?.let { manager ->
                viewModelScope.launch { runCatching { manager.finishById(cancelling, AgentTaskStatus.CANCELLED, "USER_CANCELLED") } }
            }
        }
        _uiState.update {
            it.copy(isRunning = false, pendingMessage = null, queuedQuestions = emptyList(),
                stageLabel = sNow("已取消"), error = sNow("已取消"))
        }
        // 已取消：灰徽章短暂停留后回姓名，不庆祝
        setPersonaTransientStatus(PersonaBadgeStatus.Cancelled)
    }

    /** 插话打断：打断当前轮，立刻带新指令开新轮；已排队的不丢，排在插话之后。候选卡确认边界不变。 */
    fun steer() {
        val question = _uiState.value.input.trim()
        if (question.isBlank()) return
        if (!_uiState.value.isRunning) { send(); return }
        runGeneration++
        job?.cancel(); job = null
        val cancelling = runningTaskId; runningTaskId = null
        if (cancelling != null) {
            taskManager?.let { manager ->
                viewModelScope.launch { runCatching { manager.finishById(cancelling, AgentTaskStatus.CANCELLED, "USER_STEER") } }
            }
        }
        _uiState.update { it.copy(input = "", isRunning = false, pendingMessage = null, error = null) }
        send(overrideQuestion = question)
    }

    /** 点排队消息回编辑器。 */
    fun dequeueToInput(index: Int) {
        val queued = _uiState.value.queuedQuestions.getOrNull(index) ?: return
        _uiState.update {
            it.copy(input = queued,
                queuedQuestions = it.queuedQuestions.filterIndexed { i, _ -> i != index })
        }
    }

    fun retry() {
        if (_uiState.value.isRunning || retryPreparing) return
        val state = _uiState.value
        val lastUser = state.persistedMessages.lastOrNull { it.role == ChatRole.USER }
        if (lastUser == null) {
            _uiState.update { it.copy(error = sNow("没有可重试的问题")) }
            return
        }
        // 先删错误气泡再重发：重发复用同一 clientMessageId，助手消息 id 与
        // 错误消息 id 相同（assistant-<id>），顺序反了会把新回复一起删掉。
        state.persistedMessages.lastOrNull { it.isError }?.let { errorMessage ->
            viewModelScope.launch { store.deleteMessage(errorMessage.id) }
        }
        resendWithCompressedImage(
            question = lastUser.text,
            clientMessageId = lastUser.clientMessageId.ifBlank { lastUser.id },
            imagePath = lastUser.imagePath
        )
    }

    /**
     * 工单 QJ-AI-CHAT-UI-V2：失败消息气泡里的「重试」。
     *
     * 和 [retry] 的区别只在于定位方式：这里按被点的那条失败消息，
     * 找它前面最近的一条用户消息重发；找不到（比如历史被清过）再退回 [retry]。
     * 业务行为不变——仍然是删掉那条错误消息后重发同一个问题。
     */
    fun retryFrom(errorMessageId: String) {
        if (_uiState.value.isRunning || retryPreparing) return
        val messages = _uiState.value.persistedMessages
        val index = messages.indexOfFirst { it.id == errorMessageId }
        val source = if (index > 0) {
            messages.subList(0, index).lastOrNull { it.role == ChatRole.USER }
        } else null
        val question = source?.text
        if (question.isNullOrBlank()) {
            retry()
            return
        }
        // 先删错误气泡再重发（理由同 retry：新旧助手消息 id 相同）
        viewModelScope.launch { runCatching { store.deleteMessage(errorMessageId) } }
        resendWithCompressedImage(
            question = question,
            clientMessageId = source.clientMessageId.ifBlank { source.id },
            imagePath = source.imagePath
        )
    }

    /**
     * 重试重发：图片先走与识别相同的压缩链路（长边 1024/JPEG 80 重编码），
     * 再把 Base64 交给 [send]。修复前这里对存档文件无界 readBytes 直传——
     * 旧版本存下的原图带 GPS 等 EXIF，大图全量读入还有 OOM 风险（审计 P1-5）。
     * 压缩失败时只重发文字（图片路径仍保留在消息上），不回退到原图直传。
     * 返回是否已启动（防重入/正在生成时为 false）。
     */
    private fun resendWithCompressedImage(
        question: String,
        clientMessageId: String?,
        imagePath: String
    ): Boolean {
        if (_uiState.value.isRunning || retryPreparing) return false
        // 无图重试不需要压缩，直接同步重发（保持原有即时行为）
        if (imagePath.isBlank()) {
            send(
                overrideQuestion = question,
                clientMessageId = clientMessageId,
                imagePath = null,
                imageMime = "image/jpeg",
                imageBase64 = null
            )
            return true
        }
        retryPreparing = true
        viewModelScope.launch {
            try {
                val base64 = compressedBase64FromPath(imagePath)
                send(
                    overrideQuestion = question,
                    clientMessageId = clientMessageId,
                    imagePath = imagePath.ifBlank { null },
                    imageMime = "image/jpeg",
                    imageBase64 = base64
                )
            } finally {
                retryPreparing = false
            }
        }
        return true
    }

    fun clear() {
        newConversation()
    }

    /** 测试/页面销毁时清理会话观察与进行中的任务。 */
    fun close() {
        job?.cancel()
        messagesJob?.cancel()
        job = null
        messagesJob = null
    }

    override fun onCleared() {
        close()
        super.onCleared()
    }

    /** 一次路由的结果：候选链 + 每个配置的 Key + 配置实体。 */
    private data class RoutePlan(
        val requirements: Set<com.qingji.app.ai.model.ModelRequirement>,
        val candidates: List<com.qingji.app.ai.model.ModelEndpoint>,
        val keys: Map<Int, String>,
        val configs: Map<Int, com.qingji.app.data.local.entity.AiConfig>
    )

    /**
     * V6.1：真实路由。
     *
     * 顺序按工单 7.3：用户当前选择 → 任务所需能力 → 允许的备用模型。
     * 无可用模型时抛 [AiError.Configuration]，把「缺什么能力」直接告诉用户，
     * 不用「请求失败」糊过去。
     */
    private suspend fun routePlan(date: LocalDate): RoutePlan {
        val configs = repo.getAiConfigs().filter { it.id > 0 }
        if (configs.isEmpty()) throw AiError.Configuration(sNow("还没有配置任何 AI 服务，去 设置 → AI 服务配置"))
        val keys = configs.associate { it.id to repo.getApiKeyFor(it.id) }
        val hasKey: (Int) -> Boolean = { !keys[it].isNullOrBlank() }

        // 用户当前选择优先；其余按配置顺序作为备用
        val active = runCatching { repo.ensureAiAvailable(date) }.getOrElse { throw it }
        val ordered = listOfNotNull(active.takeIf { a -> configs.any { it.id == a.id } }) +
            configs.filter { it.id != active.id }

        val endpoints = modelGateway.endpoints(ordered, hasKey)
        val requirements = if (pendingImageBase64 != null) {
            com.qingji.app.ai.model.ModelGateway.VISION_CHAT
        } else {
            com.qingji.app.ai.model.ModelGateway.HEALTH_CHAT
        }
        return when (val decision = modelGateway.route(endpoints, requirements, hasKey)) {
            is com.qingji.app.ai.model.RouteDecision.Unavailable ->
                throw AiError.Configuration(decision.detail)
            is com.qingji.app.ai.model.RouteDecision.Available ->
                RoutePlan(requirements, decision.candidates, keys, ordered.associateBy { it.id })
        }
    }

    /** 换一个服务商还可能成功的错误；工具/参数/权限错误换谁都没用。 */
    private fun isRetryableOnAnotherEndpoint(e: Throwable): Boolean = when (e) {
        // v1.5.9：404 模型不存在切备用（与识别网关同口径）；
        // 401/403 换的是另一个配置的 Key，不在同渠道盲目重试。
        is AiError.Network, is AiError.Timeout, is AiError.RateLimited, is AiError.ModelUnavailable,
        is AiError.ModelNotFound,
        is AiError.StreamInterrupted, is AiError.InvalidApiKey, is AiError.InsufficientBalance -> true
        is AiError -> e.retryable
        else -> false
    }

    private suspend fun runDefaultStreaming(
        question: String,
        context: String,
        onDelta: (String) -> Unit,
        emit: suspend (com.qingji.app.ai.event.AgentEvent) -> Unit = {}
    ): AgentResult {
        val date = clock()
        val plan = routePlan(date)
        var emitted = false
        var lastError: Throwable? = null
        plan.candidates.forEach { candidate ->
            val config = plan.configs[candidate.configId] ?: return@forEach
            val key = plan.keys[config.id].orEmpty()
            try {
                val result = agent.runStreaming(agentRequest(date, config, key, question, context), emit) { delta ->
                    if (delta.isNotEmpty()) emitted = true
                    onDelta(delta)
                }
                modelGateway.reportSuccess(candidate, plan.requirements)
                repo.recordAiCall(date)
                return result
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                com.qingji.app.util.AppErrorLog.record("AI管家/候选模型", e.message, e)
                // 冷却口径与识别网关一致：参数兼容 400/422 等不推进冷却
                if ((e as? AiError)?.countsTowardGatewayCooldown != false) {
                    modelGateway.reportFailure(candidate.configId)
                }
                lastError = e
                // 已经吐出文本再换模型会重复输出同一段答案，不如如实报错让用户重试
                if (emitted || !isRetryableOnAnotherEndpoint(e)) throw e
            }
        }
        throw lastError ?: AiError.Configuration(sNow("没有可用模型"))
    }

    private suspend fun agentRequest(
        date: LocalDate,
        config: com.qingji.app.data.local.entity.AiConfig,
        key: String,
        question: String,
        context: String
    ): AgentRequest {
        // 阶段 D：额度与「当前日期」始终用实际调用当天；事实材料用复盘的目标日期。
        // 历史复盘要读 dataDate 那天的记录，不能把今天的摘要当那天的证据。
        val factsDate = AiAnalysisLauncher.targetDate(context) ?: date
        // V6.1：统一意图是唯一权威。不再把旧路由与新解析结果做并集——
        // 并集会让「权重」被旧路由器放大成 8 个工具，也会让 CLARIFY 失效。
        val healthIntent = runCatching {
            HealthIntentResolver.resolve(
                question,
                _uiState.value.proposals.any { it.status == com.qingji.app.ai.proposal.ProposalStatus.PENDING }
            )
        }.getOrNull() ?: HealthIntent.CHAT
        val intent = healthIntent.toAiIntent()
        // P1-4：按本轮问题意图/内容取少量相关记忆，不再按页面入口选类别
        // （入口文本不含饮食词，忌口类 NUTRITION 记忆此前永远注入不了）。
        // 复盘入口补 REPORT 域，跨域记忆一起看；附餐食图同样带忌口。
        // 记忆读取失败不影响回答主流程。
        val memories = runCatching {
            MemoryManager.retrieveForQuestion(
                store = memoryStore,
                question = question,
                intentDomains = healthIntent.domains.map { it.name }.toSet() +
                    if (com.qingji.app.domain.ai.AiAnalysisLauncher.isReview(context)) {
                        setOf("REPORT")
                    } else {
                        emptySet()
                    },
                proposedActions = healthIntent.proposedActions,
                hasImage = pendingImageBase64 != null
            ).notes
        }.getOrDefault(emptyList())
        // v1.6.0 世界书：按本轮问题匹配用户维护的健康档案条目（常驻或关键词命中），
        // 组装成注入块与记忆/摘要同级走 user 级上下文；读失败回落 null，不影响主流程。
        val worldBookBlock = runCatching {
            com.qingji.app.domain.ai.WorldBook.buildBlock(
                WorldBookPrefs.entries(getApplication()),
                question
            )
        }.getOrNull()
        // 上下文压缩：旧轮次压成一条摘要（user 级上下文注入），最近轮次保留原文，总长封顶。
        val compacted = compactChatHistory(
            _uiState.value.persistedMessages, question,
            cache = historyCompactionCache,
            conversationId = _uiState.value.activeConversationId.orEmpty()
        )
        if (compacted.stillOverLimit) {
            _uiState.update { it.copy(showNewConversationHint = true) }
        }
        val allowedTools = healthIntent.tools
        return AgentRequest(
            config = config,
            key = key,
            question = question,
            taskType = "ai_chat",
            date = date,
            page = context,
            // 复盘完整版：周复盘必须接周事实（逐日聚合+缺失日期），不能再走日事实；
            // 今日/历史复盘走日事实（档案+30天趋势+目标缺口+当日数据）。
            // v1.6.0 数据依据三档：平时今日小摘要、问记录只查被问域、分析复盘才深查。
            recentSummary = run {
                val plan = com.qingji.app.ai.agent.AiDataTierResolver.resolve(
                    question = question,
                    intent = healthIntent,
                    isReview = com.qingji.app.domain.ai.AiAnalysisLauncher.isReview(context),
                    isWeeklyReview = com.qingji.app.domain.ai.AiAnalysisLauncher.isWeekly(context)
                )
                when (plan.tier) {
                    com.qingji.app.ai.agent.AiDataTier.TODAY ->
                        repo.buildTodaySummaryFacts(factsDate)
                    com.qingji.app.ai.agent.AiDataTier.FOCUSED ->
                        repo.buildFocusedFacts(factsDate, plan.domains)
                    com.qingji.app.ai.agent.AiDataTier.DEEP -> when {
                        com.qingji.app.domain.ai.AiAnalysisLauncher.isWeekly(context) ->
                            repo.buildWeeklyFacts()
                        plan.lookbackDays >= 28 || com.qingji.app.domain.ai.AiAnalysisLauncher.isReview(context) ->
                            repo.buildDailyFacts(factsDate)
                        else -> repo.buildWeeklyFacts()
                    }
                }
            },
            recentSummaryMaxChars = if (com.qingji.app.domain.ai.AiAnalysisLauncher.isReview(context)) 6000 else 1200,
            reviewMode = com.qingji.app.domain.ai.AiAnalysisLauncher.isReview(context),
            // QJ-HEALTH-PLATFORM-V3：健康数据按问题选层读取，读失败不影响正常回答。
            healthContext = runCatching {
                val plan = com.qingji.app.ai.agent.AiDataTierResolver.resolve(
                    question, healthIntent,
                    com.qingji.app.domain.ai.AiAnalysisLauncher.isReview(context),
                    com.qingji.app.domain.ai.AiAnalysisLauncher.isWeekly(context)
                )
                // 今日档不读 Health Connect；聚焦/深查才按被问层读取。
                if (plan.tier == com.qingji.app.ai.agent.AiDataTier.TODAY) ""
                else healthContextProvider.build(question, factsDate, healthIntent)
            }.getOrNull()?.takeIf { it.isNotBlank() },
            imageBase64 = pendingImageBase64,
            imageMime = pendingImageMime,
            memories = memories,
            maxToolsPerRound = if (com.qingji.app.domain.ai.AiAnalysisLauncher.isReview(context)) 12 else 5,
            maxTotalTools = if (com.qingji.app.domain.ai.AiAnalysisLauncher.isReview(context)) 24 else 10,
            allowedToolNames = allowedTools,
            intent = intent,
            history = compacted.recent,
            historySummary = compacted.summary,
            personaPrompt = PersonaPromptComposer.compose(
                _uiState.value.persona.toDefinition(),
                currentPersonaStyle()
            ),
            worldBookBlock = worldBookBlock
        )
    }

    /** 关闭「开新对话」提醒（用户选择继续当前对话）。 */
    fun dismissNewConversationHint() {
        consecutiveTruncations = 0
        _uiState.update { it.copy(showNewConversationHint = false) }
    }

    private fun observeMessages(conversationId: String) {
        messagesJob?.cancel()
        messagesJob = viewModelScope.launch {
            store.observeMessagesPaged(conversationId, messageLimit).collect { messages ->
                val total = store.countMessages(conversationId)
                _uiState.update {
                    it.copy(
                        persistedMessages = messages.map { message -> message.toChatMessageUi() },
                        hasOlderMessages = total > messages.size
                    )
                }
            }
        }
    }

    private fun selectConversationInternal(id: String) {
        messageLimit = 100
        consecutiveTruncations = 0
        val persona = _uiState.value.conversations.firstOrNull { it.id == id }?.persona
        // 切会话不把上一段的徽章带过去；运行中切（发送时建会话）不清思考态
        if (!_uiState.value.isRunning) cancelPersonaTransient()
        _uiState.update {
            it.copy(
                persona = persona ?: it.persona,
                activeConversationId = id,
                pendingMessage = null,
                error = null,
                showNewConversationHint = false,
                hasOlderMessages = false,
                personaStatus = if (it.isRunning) it.personaStatus else null
            )
        }
        persona?.let { syncCurrentPersona(it) }
        observeMessages(id)
    }

    /** 当前人格单源同步：活动会话人格写回默认人格，首页与 AI 页共用。 */
    private fun syncCurrentPersona(snapshot: PersonaSnapshot) {
        if (!usesRealStore || snapshot.personaId.isBlank()) return
        viewModelScope.launch {
            runCatching { PersonaPrefs.setDefault(getApplication(), snapshot.personaId) }
        }
    }

    /** 存档图片 → 压缩重编码后的 Base64（去 EXIF、有界解码）；无图/失败返回 null。 */
    private suspend fun compressedBase64FromPath(path: String): String? {
        if (path.isBlank()) return null
        return com.qingji.app.data.remote.ImageRecorder.compressFileToBase64(
            getApplication(), java.io.File(path), archive = false
        ).getOrNull()?.base64
    }

    fun autoClientMessageId(context: String): String = autoClientMessageIdFor(context)

    private companion object {
        const val MAX_IMAGE_BASE64_CHARS = 2_000_000

    }

}

/**
 * V6.1：两个意图提案生成器（健康目标 / 训练计划）字段一致，
 * 建提案时统一成一个中间结构，避免 ViewModel 里写两遍 createProposal。
 */
private data class IntentProposalDraft(
    val proposalType: String,
    val title: String,
    val reason: String,
    val beforeJson: String,
    val afterJson: String,
    val targetTable: String,
    val targetRecordId: String,
    val baseVersion: Long
)
