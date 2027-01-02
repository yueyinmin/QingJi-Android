package com.qingji.app.ui.screen

import com.qingji.app.ui.guide.GuideId
import com.qingji.app.ui.guide.GuideReplayRequests
import com.qingji.app.ui.guide.RegisterGuidePrepare
import com.qingji.app.ui.guide.guideAnchor
import com.qingji.app.ui.guide.scrollToGuideAnchor
import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qingji.app.data.local.entity.AiConfig
import com.qingji.app.data.local.entity.capabilities
import com.qingji.app.data.local.entity.classifyModel
import com.qingji.app.data.local.entity.effectiveVisionModel
import com.qingji.app.ui.components.AppDialog
import com.qingji.app.ui.components.adaptiveColumns
import com.qingji.app.ui.components.ExportLogButton
import com.qingji.app.ui.components.HintBox
import com.qingji.app.ui.components.LabeledTextField
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.components.PrimaryButton
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.DangerRed
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.viewmodel.AiConfigViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.qingji.app.ui.i18n.sNow
import com.qingji.app.ui.i18n.s

/**
 * ============================================================
 * AI 服务配置（多服务管理 · AI 多服务工单）
 * ------------------------------------------------------------
 * 1. 顶部：当前使用服务（名称/服务商/模型/Key 状态/启用态）。
 * 2. 中部：已保存服务列表（切换/编辑/测试/删除 + 最近测试 + 当前标识）。
 * 3. 编辑表单：新增走新 ID、编辑保留 ID；Key 留空不改、绝不回显。
 * 4. 切换只改激活 ID；删除当前服务自动改选；测试不改激活服务、不扣额度。
 * Key 永远不进数据库/备份/日志。
 * ============================================================
 */

private data class Preset(
    val name: String,
    val baseUrl: String,
    val model: String,
    val visionModel: String = "",
    val speechModel: String = "",
    val hint: String = "",
    /** 超时默认 120 秒：思考型模型识图慢，90 秒真机仍超时（2026-12-26）。 */
    val timeoutSec: Int = 120
)

private val presets = listOf(
    // 能力口径：全模态=同模型吃文本+图片+音频；文本+识图只是多模态，
    // 语音另走服务商转写模型/端点。预设语音模型与 classifyModel 默认一致。
    // 模型名按 2026-12-19 各厂商官方文档核对；上下线频繁，填好后可手改，
    // 连接测试失败先去厂商模型广场核对全名与大小写。
    Preset(
        "DeepSeek", "https://api.deepseek.com/v1", "deepseek-flash", "deepseek-flash",
        hint = "deepseek-flash 文本+识图（非全模态）；识别自动关思考提速，深度识别才开；语音走 DeepSeek 转写接口，无需填语音模型"
    ),
    Preset(
        "通义千问", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-plus", "qwen3-vl-plus",
        speechModel = "qwen3-asr-flash",
        hint = "qwen-plus 纯文本、qwen3-vl-plus 识图，均非全模态；识别自动关思考；语音用 qwen3-asr-flash 转写。换 qwen3-omni-flash 才是全模态"
    ),
    Preset(
        "Kimi", "https://api.moonshot.cn/v1", "kimi-k2.6", "kimi-k2.6",
        hint = "kimi-k2.6 文本+识图，识别自动关思考；旧 moonshot-v1 系列已下线不要再填；Kimi 无语音转写接口，语音输入请手动输入或换支持转写的服务商"
    ),
    Preset(
        "智谱", "https://open.bigmodel.cn/api/paas/v4", "glm-5.3-flash", "glm-5.3-flash",
        speechModel = "glm-asr-2512",
        hint = "glm-5.3-flash 文本+识图（非全模态），思考强制开启，识别自动降到 low 档；语音用 glm-asr-2512 转写；想省钱识图可把视觉模型改成 glm-4v-flash（免费但估算较粗）"
    ),
    Preset(
        "MiniMax", "https://api.minimax.cn/v1", "MiniMax-M3.1-Flash", "MiniMax-M3.1-Flash",
        hint = "MiniMax-M3.1-Flash 文本+识图，模型名大小写敏感照抄；思考不能关，识别自动传 reasoning_effort=low（不传默认 max 会超时）；无语音转写，语音输入请手动输入或换支持转写的服务商；国际站把地址改成 api.minimax.io",
        timeoutSec = 120
    ),
    Preset(
        "硅基流动", "https://api.siliconflow.cn/v1", "zai-org/GLM-5.3-Flash", "zai-org/GLM-5.3-Flash",
        speechModel = "FunAudioLLM/SenseVoiceSmall",
        hint = "zai-org/GLM-5.3-Flash 文本+识图，必须填全名、大小写不能错；识别自动关思考（enable_thinking=false）；语音用 SenseVoiceSmall 免费转写；免费兜底可改 Qwen/Qwen2.5-7B-Instruct + THUDM/GLM-4.1V-9B-Thinking（慢）",
        timeoutSec = 120
    ),
    Preset(
        "豆包", "https://ark.cn-beijing.volces.com/api/v3",
        "doubao-seed-2-2-turbo-261215", "doubao-seed-2-2-turbo-261215",
        speechModel = "doubao-seed-2-2-turbo-261215",
        hint = "豆包需先在火山方舟开通该模型；doubao-seed-2-2-turbo 支持文本+图片+音频（全模态），识别自动关思考，语音直接用它；模型 ID 以方舟模型列表为准，可手改"
    ),
    Preset(
        "OpenAI", "https://api.openai.com/v1", "gpt-5-mini", "gpt-5-mini",
        speechModel = "gpt-4o-mini-transcribe",
        hint = "gpt-5-mini 文本+识图（非全模态），识别自动用 minimal 推理档提速；语音用 gpt-4o-mini-transcribe 转写"
    ),
    // v1.6.0 原生协议：官方地址自动走 Anthropic Messages / Gemini
    // generateContent，不再拼 chat/completions。模型名以官网为准，可手改。
    Preset(
        "Anthropic", "https://api.anthropic.com", "claude-sonnet-4-5", "claude-sonnet-4-5",
        hint = "Anthropic 原生协议（Messages），文本+识图；模型名以 Anthropic 官网为准，可手改；无语音转写接口，语音输入请手动输入或换支持转写的服务商"
    ),
    Preset(
        "Gemini", "https://generativelanguage.googleapis.com/v1beta", "gemini-2.5-flash", "gemini-2.5-flash",
        hint = "Gemini 原生协议（generateContent），文本+识图；模型名以 Google AI 官网为准，可手改；语音转写未接原生音频接口，语音输入请手动输入或换支持转写的服务商"
    ),
    Preset("自定义", "", "")
)

@Composable
fun AiConfigScreen(
    onBack: () -> Unit,
    vm: AiConfigViewModel = viewModel()
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val configs by vm.configs.collectAsState()
    val active by vm.activeConfig.collectAsState()
    val activeId by vm.activeId.collectAsState()
    val keyStatus by vm.keyStatus.collectAsState()
    val testResults by vm.testResults.collectAsState()
    val channelGroups by vm.channelGroups.collectAsState()
    val testingGroupKey by vm.testingGroupKey.collectAsState()
    val vmMessage by vm.message.collectAsState()

    var editing by remember { mutableStateOf<AiConfig?>(null) } // null=不显示表单
    var isNew by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<AiConfig?>(null) }
    var pendingDeleteGroup by remember { mutableStateOf<com.qingji.app.ai.model.AiChannelGroup?>(null) }
    // 点预设前若已填模型名，先确认，避免把用户填好的模型名冲掉
    // （硅基流动用户填 zai-org/GLM-5.3-Flash 后点预设会被 Qwen 预设覆盖）。
    var pendingPreset by remember { mutableStateOf<Preset?>(null) }
    // 语音栏填了不支持转写的模型：保存时拦截，可确认继续
    var pendingSpeechIntercept by remember { mutableStateOf(false) }
    // 填写引导走 Spotlight 聚光（根层按路由触发），页内只留重看入口。
    val guideScope = scope
    val guideScrollState = rememberScrollState()
    val guideDensity = LocalDensity.current

    // 表单状态
    var displayName by remember { mutableStateOf("") }
    var provider by remember { mutableStateOf("custom") }
    var baseUrl by remember { mutableStateOf("") }
    var textModel by remember { mutableStateOf("") }
    var visionModel by remember { mutableStateOf("") }
    var speechModel by remember { mutableStateOf("") }
    var presetHint by remember { mutableStateOf("") }
    var keyInput by remember { mutableStateOf("") }
    var timeout by remember { mutableStateOf("120") }
    var dailyLimit by remember { mutableStateOf("100") }
    var enabled by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var isError by remember { mutableStateOf(false) }
    var isTesting by remember { mutableStateOf(false) }
    var hasKeyInForm by remember { mutableStateOf(false) }

    // 关闭表单：editing 与 isNew 必须一起清。
    // 显示条件是 (editing != null || isNew)，只清 editing 会导致新建表单关不掉，
    // 或下次打开编辑页残留 isNew=true 把「编辑」显示成「新增」。
    fun closeEditor() {
        editing = null
        isNew = false
    }

    fun openEditor(config: AiConfig?, new: Boolean) {
        editing = config
        isNew = new
        displayName = config?.displayName.orEmpty()
        provider = config?.provider ?: "custom"
        baseUrl = config?.baseUrl.orEmpty()
        textModel = config?.textModel.orEmpty()
        visionModel = config?.visionModel.orEmpty()
        speechModel = config?.speechModel.orEmpty()
        timeout = (config?.timeoutSec ?: 120).toString()
        dailyLimit = (config?.dailyLimit ?: 100).toString()
        enabled = config?.enabled ?: true
        keyInput = ""
        presetHint = ""
        hasKeyInForm = config?.let { keyStatus[it.id] == true } ?: false
        message = ""
        isError = false
        isTesting = false
    }

    // 聚光 prepare（2026-12-30 mulin 录屏）：添加按钮常在已保存服务
    // 列表下方折叠外、Key/测试保存要先展开表单——不准备就等不到锚点，
    // 旧版跳步吞掉第一步。展开只在表单未开时做，绝不冲掉用户已填内容；
    // 展开后等锚点注册再滚动，坐标由宿主稳定门控复测。
    RegisterGuidePrepare(GuideId.AI_CONFIG) { anchor ->
        val topOffsetPx = with(guideDensity) { 120.dp.toPx() }
        when (anchor) {
            "ai_config_add" ->
                scrollToGuideAnchor(guideScrollState, anchor, topOffsetPx)
            "ai_config_key", "ai_config_test_save" -> {
                if (editing == null && !isNew) openEditor(null, true)
                scrollToGuideAnchor(guideScrollState, anchor, topOffsetPx)
            }
            else -> false
        }
    }

    fun applyPreset(p: Preset, overwriteModels: Boolean) {
        provider = p.key(); baseUrl = p.baseUrl; presetHint = p.hint
        if (p.baseUrl.isNotBlank()) timeout = p.timeoutSec.toString()
        if (overwriteModels) {
            // 自定义预设 model 为空也要清：旧写法不覆盖，切到自定义会
            // 带入上一个服务商的文本模型（2026-12-19 mulin 反馈）。
            textModel = p.model
            visionModel = p.visionModel
            speechModel = p.speechModel
        }
    }

    fun buildConfig(): AiConfig = AiConfig(
        id = editing?.id ?: 0,
        displayName = displayName.trim(),
        provider = provider,
        baseUrl = baseUrl.trim(),
        textModel = textModel.trim(),
        visionModel = visionModel.trim(),
        speechModel = speechModel.trim(),
        temperature = editing?.temperature ?: 0.2,
        timeoutSec = timeout.toIntOrNull()?.coerceIn(90, 180) ?: 120,
        dailyLimit = dailyLimit.toIntOrNull()?.coerceIn(1, 10000) ?: 100,
        enabled = enabled,
        updatedAt = System.currentTimeMillis()
    )

    fun performSave() {
        scope.launch {
            vm.save(buildConfig(), keyInput)
            Toast.makeText(context, sNow("已保存"), Toast.LENGTH_SHORT).show()
            closeEditor()
        }
    }

    fun attemptSave() {
        if (baseUrl.isBlank() || textModel.isBlank()) {
            message = sNow("Base URL 和模型名不能为空"); isError = true; return
        }
        if (!hasKeyInForm && keyInput.isBlank()) {
            message = sNow("还没填 API Key"); isError = true; return
        }
        val caps = classifyModel(provider, textModel, visionModel, speechModel, baseUrl)
        if (caps.speechModelLooksLikeTextModel ||
            (speechModel.isNotBlank() && !caps.supportsSpeech)
        ) {
            pendingSpeechIntercept = true; return
        }
        performSave()
    }

    LaunchedEffect(vmMessage) {
        if (vmMessage != null) { message = vmMessage!!; isError = false; vm.consumeMessage() }
    }

    Column(modifier = Modifier.fillMaxSize().background(ScreenBackground)) {
        PageTopBar(title = sNow("AI 服务配置"), onBack = onBack)

        Column(
            modifier = Modifier.fillMaxSize().qingJiVerticalScrollWithEdgeFade(guideScrollState).padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(14.dp))
            HintBox(
                text = sNow("可保存多个服务（如公益站 A/B）。切换只改当前使用的服务，") +
                    sNow("每个服务各自记住地址、模型和加密 Key；Key 不进数据库和备份。"),
            )
            Spacer(Modifier.height(12.dp))

            // ---------- 当前使用服务 ----------
            if (active != null) {
                SectionCard {
                    Text(sNow("当前使用"), fontSize = 12.sp, color = QingJiGreen, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text(active!!.displayName.ifBlank { providerName(active!!.provider) },
                        fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    Spacer(Modifier.height(4.dp))
                    Text(sNow("服务商 ") + (providerName(active!!.provider)) + sNow(" · 文本 ") + (active!!.textModel),
                        fontSize = 12.sp, color = TextSecondary)
                    Text(s(active!!.capabilities().summary),
                        fontSize = 12.sp, color = TextSecondary)
                    Text(
                        s("识图模型 ") + active!!.effectiveVisionModel().ifBlank { s("未配置") } + " · " +
                            "Key ${if (keyStatus[active!!.id] == true) "已保存" else "未保存"} · " +
                            "${if (active!!.enabled) "已启用" else "未启用"}",
                        fontSize = 12.sp, color = TextSecondary
                    )
                }
                Spacer(Modifier.height(12.dp))
            }

            // ---------- v1.6.0 渠道中心 ----------
            if (channelGroups.isNotEmpty()) {
                SectionCard {
                    Text(sNow("渠道中心"), fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    Spacer(Modifier.height(4.dp))
                    Text(sNow("同一服务商的模型归为一个渠道，填一次 Key 会同步到同渠道模型；自定义渠道只同步同一接口地址。"),
                        fontSize = 12.sp, color = TextSecondary)
                    Spacer(Modifier.height(10.dp))
                    channelGroups.forEach { group ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(providerName(group.provider), fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold, color = TextPrimary)
                                Text(
                                    sNow("模型 ") + group.modelNames.size + " · " +
                                        sNow("启用 ") + group.enabledCount + "/" + group.configs.size + " · " +
                                        "Key " + group.keyConfiguredCount + "/" + group.configs.size +
                                        if (group.coolingDownCount > 0) {
                                            " · " + sNow("冷却中 ") + group.coolingDownCount
                                        } else "",
                                    fontSize = 12.sp, color = TextSecondary
                                )
                                if (group.modelNames.isNotEmpty()) {
                                    Text(group.modelNames.joinToString("、"),
                                        fontSize = 12.sp, color = TextSecondary)
                                }
                            }
                            if (group.hasActive) {
                                Text(sNow("当前使用"), fontSize = 12.sp, color = QingJiGreen,
                                    modifier = Modifier.clip(RoundedCornerShape(999.dp))
                                        .background(QingJiGreen.copy(alpha = 0.14f))
                                        .padding(horizontal = 8.dp, vertical = 3.dp))
                            }
                        }
                        // v1.6.0 渠道整组管理：启用/停用、整组测试、删除整组（二次确认）
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            val allEnabled = group.enabledCount == group.configs.size
                            Text(
                                if (allEnabled) sNow("全部停用") else sNow("全部启用"),
                                fontSize = 12.sp, color = QingJiGreenDark,
                                modifier = Modifier.clip(RoundedCornerShape(6.dp))
                                    .clickable { vm.setGroupEnabled(group, !allEnabled) }
                                    .padding(horizontal = 4.dp, vertical = 6.dp)
                            )
                            Text(
                                if (testingGroupKey == group.channelKey) sNow("测试中…")
                                else sNow("测试连通性"),
                                fontSize = 12.sp, color = QingJiGreenDark,
                                modifier = Modifier.clip(RoundedCornerShape(6.dp))
                                    .clickable(enabled = testingGroupKey == null) {
                                        vm.testGroup(group)
                                    }
                                    .padding(horizontal = 4.dp, vertical = 6.dp)
                            )
                            Text(
                                sNow("删除整组"), fontSize = 12.sp, color = TextSecondary,
                                modifier = Modifier.clip(RoundedCornerShape(6.dp))
                                    .clickable { pendingDeleteGroup = group }
                                    .padding(horizontal = 4.dp, vertical = 6.dp)
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
                Spacer(Modifier.height(12.dp))
            }

            // ---------- 已保存服务列表 ----------
            SectionCard {
                Text(sNow("已保存服务（") + (configs.size) + "）", fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Spacer(Modifier.height(10.dp))
                if (configs.isEmpty()) {
                    Text(sNow("还没有保存任何服务，点下面的「添加 AI 服务」开始。"),
                        fontSize = 12.sp, color = TextSecondary)
                } else {
                    configs.forEach { c ->
                        val isCurrent = c.id == activeId
                        val test = testResults[c.id]
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isCurrent) QingJiGreen.copy(alpha = 0.10f) else PageBackground)
                                .padding(10.dp)
                        ) {
                            Column {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        c.displayName.ifBlank { providerName(c.provider) },
                                        fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                                        color = TextPrimary, modifier = Modifier.weight(1f)
                                    )
                                    if (isCurrent) {
                                        Text(sNow("当前使用"), fontSize = 12.sp, color = QingJiGreen,
                                            modifier = Modifier.clip(RoundedCornerShape(999.dp))
                                                .background(QingJiGreen.copy(alpha = 0.14f))
                                                .padding(horizontal = 8.dp, vertical = 3.dp))
                                    }
                                }
                                Spacer(Modifier.height(3.dp))
                                Text("${providerName(c.provider)} · ${c.textModel}" +
                                    " · Key ${if (keyStatus[c.id] == true) "已保存" else "未保存"}" +
                                    " · ${if (c.enabled) "启用" else "停用"}",
                                    fontSize = 12.sp, color = TextSecondary)
                                Text(s(c.capabilities().summary),
                                    fontSize = 12.sp, color = TextSecondary)
                                if (test != null) {
                                    Spacer(Modifier.height(2.dp))
                                    val time = java.time.Instant.ofEpochMilli(test.atMillis)
                                        .atZone(java.time.ZoneId.systemDefault())
                                        .format(java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm"))
                                    val stale = System.currentTimeMillis() - test.atMillis >
                                        com.qingji.app.data.prefs.AiTestRecord.STALE_AFTER_MS
                                    Text(
                                        s("最近测试（") + time + s("）：") + s(test.label) +
                                            (if (test.detail.isNotBlank()) " · ${test.detail.take(40)}" else "") +
                                            (if (stale) sNow(" · 已超过 7 天，需重测") else ""),
                                        fontSize = 12.sp,
                                        color = if (test.ok && !stale) QingJiGreen else TextSecondary
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    if (!isCurrent) {
                                        Text(sNow("切换"), fontSize = 12.sp, color = QingJiGreen,
                                            modifier = Modifier.clickable { vm.switchTo(c) })
                                    }
                                    Text(sNow("编辑"), fontSize = 12.sp, color = QingJiGreenDark,
                                        modifier = Modifier.clickable { openEditor(c, false) })
                                    Text(sNow("删除"), fontSize = 12.sp, color = TextSecondary,
                                        modifier = Modifier.clickable { pendingDelete = c })
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
            Spacer(Modifier.height(12.dp))

            // ---------- 添加按钮 ----------
            PrimaryButton(text = sNow("添加 AI 服务"), onClick = { openEditor(null, true) }, modifier = Modifier.guideAnchor("ai_config_add"))
            Spacer(Modifier.height(6.dp))
            Text(sNow("不知道 Key 怎么填？看填写引导"), fontSize = 13.sp, color = QingJiGreenDark,
                modifier = Modifier.clip(RoundedCornerShape(8.dp))
                    .clickable {
                        // 显式重播请求：宿主已在场也能重新拉起，不靠清标记竞态
                        GuideReplayRequests.request(GuideId.AI_CONFIG)
                        guideScope.launch {
                            com.qingji.app.data.prefs.SettingsStore.resetGuide(context, "ai_config")
                        }
                    }
                    .padding(horizontal = 8.dp, vertical = 8.dp))
            Spacer(Modifier.height(12.dp))

            // ---------- 编辑表单 ----------
            // 新建时 editing=null、isNew=true；只看 editing 会让「添加 AI 服务」点了没反应。
            if (editing != null || isNew) {
                SectionCard {
                    Text(if (isNew) sNow("新增服务") else sNow("编辑服务"), fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    Spacer(Modifier.height(10.dp))
                    LabeledTextField(
                        label = sNow("服务名称（如：公益站 A / DeepSeek 官方）"),
                        value = displayName, onValueChange = { displayName = it },
                        hint = sNow("给自己看的备注名")
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(sNow("选个服务商（自动填地址和模型名，可再手改）"), fontSize = 13.sp, color = TextPrimary)
                    Spacer(Modifier.height(8.dp))
                    val presetColumns = adaptiveColumns(normal = 4, large = 3, huge = 2)
                    presets.chunked(presetColumns).forEach { row ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { p ->
                                val selected = provider == p.key()
                                Box(
                                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                                        .background(if (selected) QingJiGreen else PageBackground)
                                        .clickable {
                                            val hasFilledModels = textModel.isNotBlank() ||
                                                visionModel.isNotBlank() || speechModel.isNotBlank()
                                            val wouldOverwrite = hasFilledModels &&
                                                (textModel != p.model || visionModel != p.visionModel ||
                                                    speechModel != p.speechModel)
                                            if (wouldOverwrite) pendingPreset = p
                                            else applyPreset(p, overwriteModels = true)
                                        }.padding(vertical = 9.dp, horizontal = 4.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(s(p.name), fontSize = 12.sp,
                                        color = if (selected) Color.White else TextSecondary,
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                }
                            }
                            repeat(presetColumns - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    if (presetHint.isNotBlank()) { Spacer(Modifier.height(6.dp)); HintBox(text = s(presetHint)) }
                    Spacer(Modifier.height(10.dp))
                    LabeledTextField(label = sNow("Base URL（接口地址）"), value = baseUrl,
                        onValueChange = { baseUrl = it }, hint = "https://api.deepseek.com/v1")
                    Spacer(Modifier.height(10.dp))
                    LabeledTextField(label = sNow("文本模型名"), value = textModel,
                        onValueChange = { textModel = it }, hint = "deepseek-flash")
                    Spacer(Modifier.height(10.dp))
                    LabeledTextField(label = sNow("视觉模型名（拍照识别用，可留空）"), value = visionModel,
                        onValueChange = { visionModel = it },
                        hint = sNow("留空则用文本模型识图（需原生多模态，如 glm-5.3-flash）；也可填 glm-4v-flash"))
                    Spacer(Modifier.height(10.dp))
                    LabeledTextField(label = sNow("语音模型名（语音转文字用，可留空）"), value = speechModel,
                        onValueChange = { speechModel = it },
                        hint = sNow("留空按服务商默认（如 glm-asr-2512）；全模态模型可直接填它自己"))
                    val caps = classifyModel(provider, textModel, visionModel, speechModel, baseUrl)
                    if (caps.speechModelLooksLikeTextModel) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            sNow("语音栏填的是文本模型，不能转写，已忽略并按服务商默认转写模型走；") +
                                sNow("也可以清空这一栏，或填转写模型（如 glm-asr-2512）"),
                            fontSize = 12.sp, color = DangerRed
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(s(caps.summary), fontSize = 12.sp, color = QingJiGreenDark)
                    Spacer(Modifier.height(10.dp))
                    LabeledTextField(
                        modifier = Modifier.guideAnchor("ai_config_key"),
                        label = if (hasKeyInForm) sNow("API Key（已保存，留空表示不改）") else "API Key",
                        value = keyInput, onValueChange = { keyInput = it },
                        hint = if (hasKeyInForm) "••••••••••••••••" else "sk-...",
                        isPassword = true
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(sNow("Key 加密后单独存放，不进数据库和备份，也不会明文回显。"),
                        fontSize = 12.sp, color = TextSecondary)
                    Spacer(Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(sNow("启用此服务"), fontSize = 14.sp, color = TextPrimary)
                            Text(sNow("关掉后不会用它识别"), fontSize = 12.sp, color = TextSecondary)
                        }
                        Switch(checked = enabled, onCheckedChange = { enabled = it })
                    }
                    val visionLauncher = rememberLauncherForActivityResult(
                        ActivityResultContracts.GetContent()
                    ) { uri ->
                        if (uri == null) return@rememberLauncherForActivityResult
                        scope.launch {
                            isTesting = true; message = ""
                            // P1-5：与聊天发图同一条压缩链路（长边 1024/JPEG 80
                            // 重编码去 EXIF），不把含 GPS 的原图直传、不全量读入。
                            val compressed = com.qingji.app.data.remote.ImageRecorder
                                .compressToBase64(context, uri, archive = false)
                            val image = compressed.getOrNull()
                            if (image == null) {
                                // 压缩失败要把真实原因说出来；旧写法吞成空串再去
                                // 测，只会报误导性的「没有可测试的图片」。
                                isTesting = false
                                com.qingji.app.util.AppErrorLog.record(
                                    context, "AI服务配置/图片测试读图",
                                    compressed.exceptionOrNull()?.message,
                                    compressed.exceptionOrNull()
                                )
                                message = sNow("图片测试失败：") + com.qingji.app.util.UserErrorMessage.generic(
                                    compressed.exceptionOrNull(),
                                    "打不开这张图片。换一张 JPG 或 PNG 照片再测试"
                                )
                                isError = true
                            } else {
                                val result = vm.testVision(
                                    buildConfig(), keyInput, image.base64, "image/jpeg"
                                )
                                isTesting = false
                                result.fold(
                                    onSuccess = { message = it; isError = false },
                                    onFailure = {
                                        com.qingji.app.util.AppErrorLog.record(
                                            context, "AI服务配置/图片测试", it.message, it
                                        )
                                        message = sNow("图片测试失败：") + com.qingji.app.util.UserErrorMessage.ai(it); isError = true
                                    }
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Box(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 42.dp).clip(RoundedCornerShape(10.dp))
                            .background(CardWhite).clickable(enabled = !isTesting) {
                                visionLauncher.launch("image/*")
                            }, contentAlignment = Alignment.Center
                    ) {
                        Text(if (isTesting) sNow("测试中…") else sNow("测试视觉模型（选一张图）"), fontSize = 13.sp, color = QingJiGreenDark, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp))
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(modifier = Modifier.weight(1f)) {
                            LabeledTextField(label = sNow("超时（秒）"), value = timeout,
                                onValueChange = { timeout = it }, numberOnly = true)
                        }
                        Box(modifier = Modifier.weight(1f)) {
                            LabeledTextField(label = sNow("单日上限"), value = dailyLimit,
                                onValueChange = { dailyLimit = it }, numberOnly = true)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(sNow("思考型模型（如 GLM）识图较慢，超时建议 120 秒；低于 90 秒按 90 秒生效。文本和视觉模型要分别测试。"),
                        fontSize = 12.sp, color = TextSecondary)
                    Spacer(Modifier.height(10.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.guideAnchor("ai_config_test_save")
                    ) {
                        Box(
                            modifier = Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
                                .background(CardWhite).clickable(enabled = !isTesting) {
                                    scope.launch {
                                        isTesting = true; message = ""
                                        val result = vm.test(buildConfig(), keyInput)
                                        isTesting = false
                                        result.fold(
                                            onSuccess = { message = it; isError = false },
                                            onFailure = {
                                                com.qingji.app.util.AppErrorLog.record(
                                                    context, "AI服务配置/连接测试", it.message, it
                                                )
                                                message = sNow("测试失败：") + com.qingji.app.util.UserErrorMessage.ai(it); isError = true
                                            }
                                        )
                                    }
                                }, contentAlignment = Alignment.Center
                        ) {
                            Text(if (isTesting) sNow("测试中…") else sNow("测试文本模型连接"), fontSize = 13.sp, color = QingJiGreenDark, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp))
                        }
                        Box(
                            modifier = Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
                                .background(QingJiGreen).clickable { attemptSave() },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(sNow("保存"), fontSize = 13.sp, color = Color.White)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        sNow("取消"), fontSize = 13.sp, color = TextSecondary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { closeEditor() }
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }
                Spacer(Modifier.height(12.dp))
            }

            if (message.isNotBlank()) {
                HintBox(text = message, isError = isError)
                if (isError) ExportLogButton()
                Spacer(Modifier.height(12.dp))
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    if (pendingSpeechIntercept) {
        val caps = classifyModel(provider, textModel, visionModel, speechModel, baseUrl)
        AppDialog(
            title = sNow("语音模型不支持转写"),
            confirmText = sNow("清空语音栏，用默认转写"),
            dismissText = sNow("回去改"),
            onConfirm = {
                pendingSpeechIntercept = false
                speechModel = ""
                performSave()
            },
            onDismiss = { pendingSpeechIntercept = false }
        ) {
            Text(
                sNow("语音栏填的「") + speechModel.trim() +
                    sNow("」是文本/视觉模型，不能语音转写，照填会报错。") +
                    if (caps.effectiveSpeechModel.isNotBlank())
                        sNow("清空后按服务商默认转写模型 ") + caps.effectiveSpeechModel + sNow(" 走。")
                    else sNow("当前服务商没有默认转写模型，语音输入请手动输入或换支持转写的服务商。"),
                fontSize = 13.sp, color = TextSecondary
            )
            Spacer(Modifier.height(10.dp))
            Text(
                sNow("非要用这个模型，确认继续保存 →"),
                fontSize = 13.sp, color = QingJiGreenDark,
                modifier = Modifier.clickable {
                    pendingSpeechIntercept = false
                    performSave()
                }.padding(vertical = 6.dp)
            )
            Text(
                sNow("继续保存后这一栏仍会被忽略、按默认转写走，不会拿它去转写。"),
                fontSize = 12.sp, color = TextSecondary
            )
        }
    }

    pendingPreset?.let { p ->
        AppDialog(
            title = sNow("已填的模型名会被覆盖"),
            confirmText = sNow("覆盖，用预设模型"),
            dismissText = sNow("取消切换"),
            onConfirm = { applyPreset(p, overwriteModels = true); pendingPreset = null },
            // 点弹窗外/返回 = 取消切换。旧写法 onDismiss 直接套用预设并
            // 保留旧模型，切服务商却带入之前模型信息（2026-12-19 反馈）。
            onDismiss = { pendingPreset = null }
        ) {
            Text(
                sNow("你已经填了模型名。选「") + s(p.name) +
                    sNow("」预设会把文本/视觉/语音模型换成预设值。"),
                fontSize = 13.sp, color = TextSecondary
            )
            Spacer(Modifier.height(10.dp))
            Text(
                sNow("只换服务商和接口地址，保留已填模型 →"),
                fontSize = 13.sp, color = QingJiGreenDark,
                modifier = Modifier.clickable {
                    applyPreset(p, overwriteModels = false); pendingPreset = null
                }.padding(vertical = 6.dp)
            )
        }
    }

    pendingDelete?.let { target ->
        AppDialog(
            title = sNow("删除服务"),
            confirmText = sNow("删除"),
            danger = true,
            onConfirm = {
                scope.launch { vm.delete(target.id) }
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null }
        ) {
            Text(
                s("确定删除「") + target.displayName.ifBlank { providerName(target.provider) } + s("」？") +
                    sNow("只删这个服务，其它配置和 Key 不受影响。"),
                fontSize = 13.sp, color = TextSecondary
            )
        }
    }
    pendingDeleteGroup?.let { group ->
        AppDialog(
            title = sNow("删除整组渠道"),
            confirmText = sNow("删除整组"),
            danger = true,
            onConfirm = {
                vm.deleteGroup(group)
                pendingDeleteGroup = null
            },
            onDismiss = { pendingDeleteGroup = null }
        ) {
            Text(
                sNow("确定删除渠道「") + providerName(group.provider) + sNow("」的 ") +
                    group.configs.size + sNow(" 个模型配置？各自的 Key 一并删除，删了找不回来。") +
                    if (group.hasActive) {
                        sNow("当前使用在这一组，删后会自动切换到其它可用服务。")
                    } else "",
                fontSize = 13.sp, color = TextSecondary
            )
        }
    }
}

/** 服务商英文代号 → 中文显示名。 */
private fun providerName(provider: String): String = when (provider) {
    "deepseek" -> "DeepSeek"
    "qwen" -> sNow("通义千问")
    "kimi" -> "Kimi"
    "glm" -> sNow("智谱")
    "siliconflow" -> sNow("硅基流动")
    "minimax" -> "MiniMax"
    "doubao" -> sNow("豆包")
    "openai" -> "OpenAI"
    "anthropic" -> "Anthropic"
    "gemini" -> "Gemini"
    else -> sNow("自定义")
}

private fun Preset.key(): String = when (name) {
    "DeepSeek" -> "deepseek"
    "通义千问" -> "qwen"
    "Kimi" -> "kimi"
    "智谱" -> "glm"
    "硅基流动" -> "siliconflow"
    "MiniMax" -> "minimax"
    "豆包" -> "doubao"
    "OpenAI" -> "openai"
    "Anthropic" -> "anthropic"
    "Gemini" -> "gemini"
    else -> "custom"
}
