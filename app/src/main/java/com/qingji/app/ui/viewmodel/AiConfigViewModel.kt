package com.qingji.app.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.qingji.app.data.local.entity.AiConfig
import com.qingji.app.data.prefs.AiTestRecord
import com.qingji.app.data.prefs.AiTestRecordStore
import com.qingji.app.data.repository.QingJiRepository
import com.qingji.app.ui.i18n.sNow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * AI 服务配置页（多服务）。
 * 配置本体在 Room、Key 在按 ID 加密的 SP、当前激活 ID 在 DataStore——
 * ViewModel 只负责把三条数据源汇给 UI，不自行保存任何「当前服务商」状态。
 */
class AiConfigViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = QingJiRepository(app)

    /** 全部已保存服务。 */
    val configs: StateFlow<List<AiConfig>> = repo.observeAiConfigs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 当前激活配置（随切换实时刷新）。 */
    val activeConfig: StateFlow<AiConfig?> = repo.observeAiConfig()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** 每个服务是否已存 Key（用配置 id 区分，绝不回显明文）。 */
    val keyStatus: StateFlow<Map<Int, Boolean>> = configs.map { list ->
        list.associate { it.id to repo.hasApiKey(it.id) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** 最近一次测试结果（按配置 id）：分类 + 文案 + 测试时间戳。 */
    data class TestRecord(
        val label: String,
        val detail: String,
        val atMillis: Long,
        val ok: Boolean
    )

    /** 当前激活 id（供 UI 高亮）。 */
    val activeId: StateFlow<Int> = activeConfig.map { it?.id ?: 0 }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** v1.6.0 渠道中心：按服务商分组，汇启用/Key/当前/冷却状态。 */
    val channelGroups: StateFlow<List<com.qingji.app.ai.model.AiChannelGroup>> =
        combine(configs, keyStatus, activeId) { list, keys, active ->
            val gateway = com.qingji.app.ai.model.ModelGateway()
            com.qingji.app.ai.model.AiChannelCenter.groups(
                configs = list,
                hasKey = { keys[it] == true },
                activeId = active,
                isCoolingDown = { gateway.isCoolingDown(it) }
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // v1.6.0 连通性持久化：进页面先读上次测试状态/时间，不再只存内存。
    // 持久化只存分类/时间/成功与否，不存 Key、不存原始错误全文；
    // detail 只在本会话测试后展示。
    private val testRecordStore = AiTestRecordStore(app)
    private val _testResults = MutableStateFlow<Map<Int, TestRecord>>(
        testRecordStore.loadAll().mapValues { (_, record) ->
            TestRecord(record.label, "", record.atMillis, record.ok)
        }
    )
    val testResults: StateFlow<Map<Int, TestRecord>> = _testResults.asStateFlow()

    private fun recordTest(configId: Int, record: TestRecord) {
        _testResults.value = _testResults.value + (configId to record)
        testRecordStore.save(
            configId,
            AiTestRecord(record.label, record.atMillis, record.ok)
        )
    }

    /** 正在整组测试的渠道 key；防连点重复整组请求。 */
    private val _testingGroupKey = MutableStateFlow<String?>(null)
    val testingGroupKey: StateFlow<String?> = _testingGroupKey.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()
    fun consumeMessage() { _message.value = null }

    fun hasKey(id: Int): Boolean = keyStatus.value[id] == true

    /** 输入框留空 → 继续用「正在编辑配置」的旧 Key；由调用方传 id 明确指定。 */
    suspend fun effectiveKey(configId: Int, input: String): String =
        input.trim().ifBlank { if (configId > 0) repo.getApiKeyFor(configId) else "" }

    /** 保存（新增或编辑）。id=0 新增；keyInput 非空才覆盖该配置的 Key。 */
    suspend fun save(config: AiConfig, keyInput: String) {
        repo.saveAiConfig(config, keyInput.ifBlank { null })
        _message.value = "已保存「${config.displayName.ifBlank { config.provider }}」"
    }

    /** 删除服务（连带该配置的 Key），当前服务自动改选。 */
    suspend fun delete(id: Int) {
        repo.deleteAiConfig(id)
        testRecordStore.clear(id)
        _testResults.value = _testResults.value - id
        _message.value = "已删除该服务"
    }

    // ---------- v1.6.0 渠道整组管理 ----------

    private fun groupName(group: com.qingji.app.ai.model.AiChannelGroup): String =
        group.configs.firstOrNull()?.displayName?.ifBlank { group.provider } ?: group.provider

    /** 整组启用/停用。停用含当前使用的组时，自动改选其它可用服务并明示。 */
    fun setGroupEnabled(group: com.qingji.app.ai.model.AiChannelGroup, enabled: Boolean) {
        viewModelScope.launch {
            group.configs.forEach { config ->
                if (config.enabled != enabled) {
                    repo.saveAiConfig(config.copy(enabled = enabled), null)
                }
            }
            if (!enabled && group.hasActive) {
                val groupIds = group.configs.map { it.id }.toSet()
                val fallback = configs.value.firstOrNull {
                    it.id !in groupIds && it.enabled && repo.hasApiKey(it.id)
                }
                if (fallback != null) {
                    repo.setActiveAiConfig(fallback.id)
                    _message.value = sNow("已停用渠道「") + groupName(group) +
                        sNow("」，当前使用已自动切换到「") +
                        fallback.displayName.ifBlank { fallback.provider } + "」"
                    return@launch
                }
                _message.value = sNow("已停用渠道「") + groupName(group) +
                    sNow("」，当前使用也在这一组，暂时没有其它可用服务")
                return@launch
            }
            _message.value = (if (enabled) sNow("已启用渠道「") else sNow("已停用渠道「")) +
                groupName(group) + "」"
        }
    }

    /** 整组测试连通性：逐个串行测（防并发撞限流），结果逐个持久化。 */
    fun testGroup(group: com.qingji.app.ai.model.AiChannelGroup) {
        if (_testingGroupKey.value != null) return
        viewModelScope.launch {
            _testingGroupKey.value = group.channelKey
            var okCount = 0
            var tested = 0
            try {
                group.configs.forEach { config ->
                    if (!repo.hasApiKey(config.id)) return@forEach
                    tested++
                    val result = test(config, "")
                    if (result.isSuccess) okCount++
                }
            } finally {
                _testingGroupKey.value = null
            }
            _message.value = sNow("渠道「") + groupName(group) + sNow("」连通性测试：") +
                okCount + "/" + tested + sNow(" 个模型可用") +
                (if (tested < group.configs.size) {
                    sNow("（") + (group.configs.size - tested) + sNow(" 个未填 Key 未测）")
                } else "")
        }
    }

    /**
     * 删除整组（调用方已二次确认）。删到当前使用时仓库层自动改选，
     * 这里把改选结果明示给用户，不静默换服务。
     */
    fun deleteGroup(group: com.qingji.app.ai.model.AiChannelGroup) {
        viewModelScope.launch {
            val activeBefore = activeId.value
            group.configs.forEach { config ->
                repo.deleteAiConfig(config.id)
                testRecordStore.clear(config.id)
            }
            _testResults.value = _testResults.value - group.configs.map { it.id }.toSet()
            val activeAfter = repo.getActiveAiConfig()
            _message.value = buildString {
                append(sNow("已删除渠道「")).append(groupName(group))
                append(sNow("」（")).append(group.configs.size).append(sNow(" 个模型）"))
                if (group.configs.any { it.id == activeBefore }) {
                    if (activeAfter != null) {
                        append(sNow("，当前使用已自动切换到「"))
                        append(activeAfter.displayName.ifBlank { activeAfter.provider })
                        append("」")
                    } else {
                        append(sNow("，当前没有可用服务了，去添加一个"))
                    }
                }
            }
        }
    }

    /** 切换当前服务。要求目标已保存 Key 且 enabled，否则提示先完善配置。 */
    fun switchTo(config: AiConfig) {
        viewModelScope.launch {
            if (!repo.hasApiKey(config.id)) {
                _message.value = "该服务还没有保存 API Key，先编辑填好再切换"
                return@launch
            }
            if (!config.enabled) {
                _message.value = "该服务未启用，先打开启用开关"
                return@launch
            }
            repo.setActiveAiConfig(config.id)
            _message.value = "已切换到「${config.displayName.ifBlank { config.provider }}」"
        }
    }

    /** 测试连接（用正在编辑的配置 + 其 Key），不改激活服务、不计入正常调用额度。 */
    suspend fun test(config: AiConfig, keyInput: String): Result<String> {
        val key = effectiveKey(config.id, keyInput)
        val result = repo.testConnection(config, key)
        val rawMessage = result.getOrNull() ?: result.exceptionOrNull()?.message.orEmpty()
        val category = com.qingji.app.domain.AiTestResultClassifier.classify(result.isSuccess, rawMessage)
        // 分类可用原始错误判断，界面记录只显示统一出口文案，不带服务商原文。
        val message = if (result.isSuccess) rawMessage else com.qingji.app.util.UserErrorMessage.ai(result.exceptionOrNull())
        recordTest(
            config.id,
            TestRecord(category.label, message, System.currentTimeMillis(), result.isSuccess)
        )
        return result
    }

    /** 测试图片识别能力（用用户选中的真实图片 + 正在编辑的 visionModel）。 */
    suspend fun testVision(
        config: AiConfig,
        keyInput: String,
        imageBase64: String,
        mime: String
    ): Result<String> {
        val key = effectiveKey(config.id, keyInput)
        val result = repo.testVisionConnection(config, key, imageBase64, mime)
        val rawMessage = result.getOrNull() ?: result.exceptionOrNull()?.message.orEmpty()
        val category = com.qingji.app.domain.AiTestResultClassifier.classify(result.isSuccess, rawMessage)
        // 分类可用原始错误判断，界面记录只显示统一出口文案，不带服务商原文。
        val message = if (result.isSuccess) rawMessage else com.qingji.app.util.UserErrorMessage.ai(result.exceptionOrNull())
        recordTest(
            config.id,
            TestRecord(category.label, message, System.currentTimeMillis(), result.isSuccess)
        )
        return result
    }
}
