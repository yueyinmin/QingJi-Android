package com.qingji.app.ui.screen

import androidx.compose.ui.zIndex
import android.Manifest
import android.content.pm.PackageManager
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qingji.app.data.remote.ImageRecorder
import com.qingji.app.domain.ai.AiAnalysisLauncher
import com.qingji.app.data.prefs.SettingsKeys
import com.qingji.app.data.prefs.SettingsStore
import com.qingji.app.ui.LocalAppSettings
import com.qingji.app.ui.components.AiTranscribeFallbackDialog
import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade
import com.qingji.app.ui.components.AiTranscribeFallbackRules
import com.qingji.app.ui.components.InAppVoiceRecognizer
import com.qingji.app.ui.components.ProviderVoiceRecorder
import com.qingji.app.ui.components.VoiceCapsulePhase
import com.qingji.app.ui.components.NudgeCard
import com.qingji.app.ui.navigation.DockBottomMargin
import com.qingji.app.ui.navigation.DockHorizontalMargin
import com.qingji.app.ui.components.VoiceRecognitionRules
import com.qingji.app.ui.components.PermissionRationaleDialog
import com.qingji.app.ui.screen.aichat.AiChatCircleBar
import com.qingji.app.ui.screen.aichat.aiChatMessageTopFade
import com.qingji.app.ui.screen.aichat.ChatDimens
import com.qingji.app.ui.screen.aichat.ChatComposer
import com.qingji.app.ui.screen.aichat.ChatMessageList
import com.qingji.app.ui.screen.aichat.ChatMoreSheet
import com.qingji.app.ui.screen.aichat.ChatScrollPolicy
import com.qingji.app.ui.screen.aichat.ConversationListSheet
import com.qingji.app.ui.screen.aichat.CustomPersonaEditorDialog
import com.qingji.app.ui.screen.aichat.PersonaHeader
import com.qingji.app.ui.theme.personaHeaderSharedElement
import com.qingji.app.domain.ai.persona.displayName
import com.qingji.app.ui.screen.aichat.PersonaPickerSheet
import com.qingji.app.domain.ai.persona.CharacterCard
import com.qingji.app.ui.screen.aichat.PersonaImageCropDialog
import com.qingji.app.ui.screen.aichat.deletePersonaTempFile
import com.qingji.app.ui.theme.pressable
import com.qingji.app.ui.theme.DangerRed
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.viewmodel.AiChatViewModel
import com.qingji.app.ui.viewmodel.ChatRole
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.i18n.sNow

/**
 * 统一 AI 管家对话页（工单 QJ-AI-CHAT-UI-V2 重构后）。
 *
 * 结构从上到下固定四段：
 *   顶栏（56dp，恒定）→ 消息列表（weight 撑满）→ 快捷提问（可隐藏）→ 输入容器
 *
 * 业务能力全部保留，只是换了承载方式：
 * · 会话管理从顶部一行胶囊搬进「更多 → 历史会话」的底部弹层；
 * · 记忆 / 提醒入口从胶囊搬进「更多」；
 * · 图片 / 语音 / 发送从 Material Button 换成固定尺寸图标按钮；
 * · 重试从输入区的独立大按钮搬进失败气泡内部。
 *
 * 键盘适配不用固定 dp：只在 IME 高度超出导航栏高度的部分补 padding，
 * 因为宿主 Scaffold 已经统一给所有页面垫了导航栏高度，再叠一次 imePadding
 * 会出现「双重底部间距」——这也是旧版底部空一块的根因之一。
 */
@Composable
fun AiChatScreen(
    onBack: () -> Unit,
    context: String = "首页",
    onOpenMemory: () -> Unit = {},
    onOpenNudge: () -> Unit = {},
    /** 阶段 D：去记一笔深链，参数是原始描述；只预填，不写库。 */
    onOpenRecord: (com.qingji.app.ui.viewmodel.RecordDeepLink) -> Unit = {},
    vm: AiChatViewModel = viewModel()
) {
    val state by vm.uiState.collectAsState()
    val listState = rememberLazyListState()

    var showConversations by remember { mutableStateOf(false) }
    var showPersonaPicker by remember { mutableStateOf(false) }
    var editingCustom by remember { mutableStateOf<com.qingji.app.domain.ai.persona.PersonaDefinition?>(null) }
    var showCustomEditor by remember { mutableStateOf(false) }
    var personaImageBase64 by remember { mutableStateOf<String?>(null) }
    var personaImagePreviewPath by remember { mutableStateOf("") }
    // B3：选图后先进圆形裁切，确认才换预览/待保存图，取消保留原图。
    var personaCropSourcePath by remember { mutableStateOf<String?>(null) }
    // B3：删除人物先确认（连图片一起删，误删找不回来）。
    var deletePersonaTarget by remember {
        mutableStateOf<com.qingji.app.domain.ai.persona.PersonaDefinition?>(null)
    }
    // v1.5.8 酒馆角色卡：导入先预览确认才写入；导出选 PNG/JSON 分享或另存。
    var pendingCardImport by remember { mutableStateOf<CharacterCard.Imported?>(null) }
    var pendingCardImagePath by remember { mutableStateOf("") }
    var exportCardTarget by remember {
        mutableStateOf<com.qingji.app.domain.ai.persona.PersonaDefinition?>(null)
    }
    var pendingExportBytes by remember { mutableStateOf<ByteArray?>(null) }
    var showMore by remember { mutableStateOf(false) }
    // V6.1：任务记录清理确认框
    var showClearTasks by remember { mutableStateOf(false) }
    var renameTargetId by remember { mutableStateOf<String?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteTargetIds by remember { mutableStateOf<List<String>>(emptyList()) }
    // 阶段 K：删除会话时顺带处理这段对话产生的记忆
    var deleteTargetMemoryCount by remember { mutableStateOf(0) }
    var deleteTargetDropMemories by remember { mutableStateOf(false) }
    /** 语音识别是系统弹窗，这里给一行「正在打开」的反馈，不假装有录音动效 */
    var voiceHint by remember { mutableStateOf<String?>(null) }
    // 第三版输入胶囊 morph 状态：阶段/真实电平/计时，驱动 ChatComposer 长高变形
    var voicePhase by remember { mutableStateOf(VoiceCapsulePhase.Idle) }
    var voiceLevel by remember { mutableStateOf(0f) }
    var voiceStartedAtMs by remember { mutableStateOf(0L) }
    var voiceElapsedSeconds by remember { mutableStateOf(0L) }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    fun resetVoiceCapsule() {
        voicePhase = VoiceCapsulePhase.Idle
        voiceLevel = 0f
        voiceElapsedSeconds = 0
    }
    fun beginVoiceCapsule(phase: VoiceCapsulePhase) {
        // 先收键盘再 morph：外层 imeExtra 逐帧归零与胶囊长高同步，
        // 盖住键盘消失时输入栏直接落底那一跳。
        focusManager.clearFocus()
        keyboardController?.hide()
        voiceHint = null
        voiceLevel = 0f
        voiceStartedAtMs = android.os.SystemClock.elapsedRealtime()
        voiceElapsedSeconds = 0
        voicePhase = phase
    }
    LaunchedEffect(voicePhase) {
        if (voicePhase == VoiceCapsulePhase.Opening ||
            voicePhase == VoiceCapsulePhase.Listening
        ) {
            while (true) {
                voiceElapsedSeconds =
                    (android.os.SystemClock.elapsedRealtime() - voiceStartedAtMs) / 1000
                kotlinx.coroutines.delay(250)
            }
        }
    }
    /** 用户手动发消息时强制贴底（哪怕他刚往上翻） */
    var forceScrollTick by remember { mutableIntStateOf(0) }

    val appContext = LocalContext.current
    val pickScope = androidx.compose.runtime.rememberCoroutineScope()

    val pickImage = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        // P1-5：聊天发图复用识别压缩链路（长边 1024/JPEG 80 重编码）——
        // 原图直传会把 GPS 等 EXIF 发给模型，全量读入大图还会 OOM。
        // archive=false：不另存 food_ 图，附件本体由 attachImage 存聊天目录。
        pickScope.launch {
            ImageRecorder.compressToBase64(appContext, uri, archive = false).fold(
                onSuccess = { vm.attachImage(it.base64, "image/jpeg") },
                onFailure = { com.qingji.app.util.AppErrorLog.record("AI管家/图片读取", it.message, it); vm.onInputChange(sNow("图片读取失败，请换一张")) }
            )
        }
    }

    val pickPersonaImage = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        pickScope.launch {
            // 压缩链路重编码去 EXIF、方向烘焙进像素；裁切在压缩图上做。
            ImageRecorder.compressToBase64(appContext, uri, archive = false).fold(
                onSuccess = { compressed ->
                    val sourcePath = runCatching {
                        val file = java.io.File(
                            appContext.cacheDir,
                            "persona_crop_${System.currentTimeMillis()}.jpg"
                        )
                        file.writeBytes(
                            android.util.Base64.decode(compressed.base64, android.util.Base64.NO_WRAP)
                        )
                        file.absolutePath
                    }.getOrElse { e ->
                        com.qingji.app.util.AppErrorLog.record(
                            "AI管家/人物图片读取", e.message, e
                        )
                        ""
                    }
                    if (sourcePath.isNotBlank()) {
                        personaCropSourcePath = sourcePath
                    } else {
                        android.widget.Toast.makeText(
                            appContext, sNow("图片读取失败，请换一张"),
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                },
                onFailure = {
                    com.qingji.app.util.AppErrorLog.record("AI管家/人物图片读取", it.message, it)
                    android.widget.Toast.makeText(
                        appContext, sNow("图片读取失败，请换一张"),
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            )
        }
    }

    // ---- v1.5.8 角色卡导入导出（SAF 选文件 / 另存，分享走 FileProvider）----
    fun cardErrorText(code: CharacterCard.ErrorCode): String = sNow(
        when (code) {
            CharacterCard.ErrorCode.TOO_LARGE -> "角色卡文件太大了，换一张 16MB 以内的"
            CharacterCard.ErrorCode.NOT_A_CARD ->
                "这不是角色卡文件，选酒馆导出的 PNG 或 JSON 角色卡"
            CharacterCard.ErrorCode.CORRUPT_PNG -> "这张角色卡图片已损坏，换一张试试"
            CharacterCard.ErrorCode.INVALID_JSON -> "角色卡内容读不懂，文件可能已损坏"
            CharacterCard.ErrorCode.EMPTY_NAME -> "这张角色卡没有名字，没法导入"
            CharacterCard.ErrorCode.EMPTY_CONTENT -> "这张角色卡里没有可导入的人设内容"
        }
    )

    val pickCharacterCard = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        pickScope.launch {
            val result = runCatching {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val bytes = appContext.contentResolver.openInputStream(uri)?.use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buffer)
                            if (n <= 0) break
                            out.write(buffer, 0, n)
                            if (out.size() > CharacterCard.MAX_FILE_BYTES) {
                                throw CharacterCard.CardException(
                                    CharacterCard.ErrorCode.TOO_LARGE,
                                    "bytes_over_limit"
                                )
                            }
                        }
                        out.toByteArray()
                    } ?: throw CharacterCard.CardException(
                        CharacterCard.ErrorCode.NOT_A_CARD, "unreadable"
                    )
                    val imported = CharacterCard.parse(bytes)
                    // PNG 卡顺带留一份原图，确认后取头像；取消即删，不落库。
                    val imagePath = if (imported.fromPng) {
                        val file = java.io.File(
                            appContext.cacheDir,
                            "character_card_import_${System.currentTimeMillis()}.png"
                        )
                        file.writeBytes(bytes)
                        file.absolutePath
                    } else {
                        ""
                    }
                    imported to imagePath
                }
            }
            result.fold(
                onSuccess = { (imported, imagePath) ->
                    pendingCardImport = imported
                    pendingCardImagePath = imagePath
                },
                onFailure = { e ->
                    // 日志只记错误代码，不记卡内容原文。
                    com.qingji.app.util.AppErrorLog.record("角色卡导入", e.message, e)
                    val text = if (e is CharacterCard.CardException) {
                        cardErrorText(e.code)
                    } else {
                        sNow("角色卡读取失败，请换一个文件试试")
                    }
                    android.widget.Toast.makeText(
                        appContext, text, android.widget.Toast.LENGTH_LONG
                    ).show()
                }
            )
        }
    }

    fun writeExportTo(uri: android.net.Uri) {
        val bytes = pendingExportBytes
        pendingExportBytes = null
        if (bytes == null) return
        pickScope.launch {
            val ok = runCatching {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    appContext.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                        out.write(bytes)
                    } ?: error("openOutputStream null")
                }
            }.onFailure { e ->
                com.qingji.app.util.AppErrorLog.record("角色卡导出", e.message, e)
            }.isSuccess
            android.widget.Toast.makeText(
                appContext,
                sNow(if (ok) "角色卡已保存" else "角色卡保存失败，请重试"),
                android.widget.Toast.LENGTH_SHORT
            ).show()
        }
    }

    val createCardPngDoc = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("image/png")
    ) { uri -> if (uri != null) writeExportTo(uri) else pendingExportBytes = null }
    val createCardJsonDoc = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> if (uri != null) writeExportTo(uri) else pendingExportBytes = null }

    fun exportCharacterCard(
        definition: com.qingji.app.domain.ai.persona.PersonaDefinition,
        asPng: Boolean,
        share: Boolean
    ) {
        exportCardTarget = null
        pickScope.launch {
            val result = runCatching {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    if (asPng) {
                        val basePng = runCatching {
                            val imageFile = java.io.File(definition.imagePath)
                            if (definition.imagePath.isBlank() || !imageFile.exists()) {
                                CharacterCard.placeholderPng()
                            } else {
                                val bitmap = android.graphics.BitmapFactory
                                    .decodeFile(imageFile.absolutePath)
                                    ?: error("decode persona image failed")
                                val out = java.io.ByteArrayOutputStream()
                                bitmap.compress(
                                    android.graphics.Bitmap.CompressFormat.PNG, 100, out
                                )
                                out.toByteArray()
                            }
                        }.getOrElse { e ->
                            com.qingji.app.util.AppErrorLog.record(
                                "角色卡导出/头像", e.message, e
                            )
                            CharacterCard.placeholderPng()
                        }
                        CharacterCard.embedIntoPng(basePng, definition)
                    } else {
                        CharacterCard.buildCardJson(definition, 2)
                            .toByteArray(Charsets.UTF_8)
                    }
                }
            }
            result.fold(
                onSuccess = { bytes ->
                    val fileName = CharacterCard.exportFileName(
                        definition.name, if (asPng) "png" else "json"
                    )
                    if (share) {
                        val shared = runCatching {
                            val dir = java.io.File(appContext.cacheDir, "character_cards")
                            dir.mkdirs()
                            val file = java.io.File(dir, fileName)
                            file.writeBytes(bytes)
                            val uri = androidx.core.content.FileProvider.getUriForFile(
                                appContext, "${appContext.packageName}.fileprovider", file
                            )
                            val intent = android.content.Intent(
                                android.content.Intent.ACTION_SEND
                            ).apply {
                                type = if (asPng) "image/png" else "application/json"
                                putExtra(android.content.Intent.EXTRA_STREAM, uri)
                                addFlags(
                                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                                )
                            }
                            appContext.startActivity(
                                android.content.Intent.createChooser(
                                    intent, sNow("分享角色卡")
                                )
                            )
                        }.onFailure { e ->
                            com.qingji.app.util.AppErrorLog.record(
                                "角色卡导出/分享", e.message, e
                            )
                        }.isSuccess
                        if (!shared) {
                            android.widget.Toast.makeText(
                                appContext, sNow("角色卡分享失败，请重试"),
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                        }
                    } else {
                        pendingExportBytes = bytes
                        if (asPng) createCardPngDoc.launch(fileName)
                        else createCardJsonDoc.launch(fileName)
                    }
                },
                onFailure = { e ->
                    com.qingji.app.util.AppErrorLog.record("角色卡导出", e.message, e)
                    android.widget.Toast.makeText(
                        appContext, sNow("角色卡导出失败，请重试"),
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            )
        }
    }

    var showMicRationale by remember { mutableStateOf(false) }
    var pendingAiTranscribe by remember { mutableStateOf(false) }
    // 无系统语音自动改 AI 转写（2026-12-20）：不再有漂浮的「使用 AI 转写」
    // 入口，点麦克风发现没系统语音就自动切换，提示行带「以后不再提示」。
    val aiFallbackHintDismissed =
        LocalAppSettings.current.aiTranscribeFallbackHintDismissed
    val voiceEngine = LocalAppSettings.current.voiceEngine
    val voiceAutoSend = LocalAppSettings.current.voiceAutoSend
    var showAiFallbackHint by remember { mutableStateOf(false) }
    var aiFallbackPending by remember { mutableStateOf(false) }
    // 兜底：系统识别界面（ACTION_RECOGNIZE_SPEECH）在部分国产 ROM 上没有
    // Activity 处理者，但厂商语音服务可能只提供 RecognitionService。
    // 界面拉不起来时改走应用内 SpeechRecognizer（与语音记录页同一套），
    // 而不是直接判「没有语音识别」；错误只进提示行，不覆盖输入框草稿。
    var fallbackRecognizer by remember { mutableStateOf<InAppVoiceRecognizer?>(null) }
    DisposableEffect(Unit) {
        onDispose { fallbackRecognizer?.destroy() }
    }

    fun startInAppVoice() {
        // 正在听时再点麦克风 = 停止（与语音记录页同口径）
        if (fallbackRecognizer?.isActive == true) {
            fallbackRecognizer?.stop()
            voiceHint = null
            resetVoiceCapsule()
            return
        }
        if (voiceEngine == "cloud" ||
            AiTranscribeFallbackRules.shouldAutoTranscribe(
                systemAvailable = SpeechRecognizer.isRecognitionAvailable(appContext),
                allServicesFailed = false
            )
        ) {
            // 没有系统语音：自动改 AI 转写录音，不再让用户点漂浮入口。
            // 有系统语音则继续走下面的应用内识别，不耗 AI 额度。
            aiFallbackPending = true
            return
        }
        // 与语音记录页共用：逐个尝试已注册服务，默认服务启动即失败时
        // 换厂商服务/去语言重试，全部失败才提示手打，不覆盖输入框草稿。
        val recognizer = fallbackRecognizer ?: InAppVoiceRecognizer(
            context = appContext,
            onReady = { voicePhase = VoiceCapsulePhase.Listening },
            onPartial = {},
            onResult = { text ->
                voiceHint = null
                resetVoiceCapsule()
                vm.onVoiceResult(text)
                if (voiceAutoSend && text.isNotBlank()) vm.send()
            },
            onError = { error ->
                resetVoiceCapsule()
                // 已授权还收到权限错误码是服务误报（识别器已重试/换服务），
                // 不许提示去开权限；真没授权才走权限文案。
                val micGranted = appContext.checkSelfPermission(
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                voiceHint = sNow(
                    if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS && micGranted)
                        "没听清，再说一遍试试"
                    else VoiceRecognitionRules.errorMessageKey(error)
                )
            },
            onUnavailable = { error ->
                resetVoiceCapsule()
                // 已注册的系统服务全部失败 = 这台手机没有能用的系统语音，
                // 自动改 AI 转写；错误码进可导出日志，不甩给用户看。
                com.qingji.app.util.AppErrorLog.record(
                    "语音识别", "AI管家系统语音全部候选失败 error=$error，自动改 AI 转写", null
                )
                if (AiTranscribeFallbackRules.shouldAutoTranscribe(
                        systemAvailable = true, allServicesFailed = true
                    )
                ) aiFallbackPending = true
                else voiceHint = sNow(VoiceRecognitionRules.errorMessageKey(error))
            },
            onLevel = { voiceLevel = it }
        ).also { fallbackRecognizer = it }
        beginVoiceCapsule(VoiceCapsulePhase.Opening)
        recognizer.start(language = "zh-CN", partialResults = false)
    }

    var voiceRecorder by remember { mutableStateOf<ProviderVoiceRecorder?>(null) }
    var isTranscribingVoice by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { voiceRecorder?.destroy() } }

    fun transcribeVoice(wav: ByteArray) {
        isTranscribingVoice = true
        voiceHint = null
        voiceLevel = 0f
        voicePhase = VoiceCapsulePhase.Transcribing
        pickScope.launch {
            runCatching {
                com.qingji.app.data.repository.QingJiRepository.getInstance(appContext)
                    .transcribeSpeech(wav)
            }.onSuccess { text ->
                voiceHint = null
                resetVoiceCapsule()
                vm.onVoiceResult(text)
            }.onFailure { e ->
                com.qingji.app.util.AppErrorLog.record(
                    appContext, "语音识别/服务商转写", e.message, e
                )
                resetVoiceCapsule()
                voiceHint = com.qingji.app.util.UserErrorMessage.ai(e, "语音转写失败。可以再说一遍，或直接手动输入")
            }
            isTranscribingVoice = false
        }
    }

    fun toggleProviderVoice() {
        if (isTranscribingVoice) return
        val existing = voiceRecorder
        if (existing != null && existing.isRecording) {
            existing.stop()?.let { transcribeVoice(it) }
            return
        }
        val recorder = ProviderVoiceRecorder(
            onAutoStop = { wav -> transcribeVoice(wav) },
            onError = { msg -> resetVoiceCapsule(); voiceHint = sNow(msg) },
            onLevel = { voiceLevel = it }
        )
        voiceRecorder = recorder
        if (recorder.start()) beginVoiceCapsule(VoiceCapsulePhase.Listening)
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            if (pendingAiTranscribe) toggleProviderVoice() else startInAppVoice()
        } else voiceHint = sNow("需要麦克风权限才能语音输入，也可以直接在下面手打")
        pendingAiTranscribe = false
    }

    fun startVoice() {
        // AI 转写录音中再点麦克风 = 停录音去转写，不能又去试系统识别。
        if (voiceRecorder?.isRecording == true) {
            toggleProviderVoice()
            return
        }
        // 主路径：系统 SpeechRecognizer，不消耗 AI 额度；没有系统语音时
        // startInAppVoice 会自动改 AI 转写。
        pendingAiTranscribe = false
        if (appContext.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) startInAppVoice() else showMicRationale = true
    }

    fun startAiTranscribe(autoFallback: Boolean = false) {
        // 录音发给已配置 AI 服务商，会消耗 AI 调用额度。自动切换时提示一句，
        // 用户点过「以后不再提示」就不再提示（本机设置，见 SettingsStore）。
        if (autoFallback &&
            AiTranscribeFallbackRules.shouldShowHint(aiFallbackHintDismissed)
        ) showAiFallbackHint = true
        pendingAiTranscribe = true
        if (appContext.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) toggleProviderVoice() else showMicRationale = true
    }

    // 无系统语音的自动切换延到组合外执行：startInAppVoice 的回调里
    // 直接开录音会和识别器收尾打架，同一口径。
    androidx.compose.runtime.LaunchedEffect(aiFallbackPending) {
        if (aiFallbackPending) {
            aiFallbackPending = false
            // 服务商无转写接口（NONE）不录音白等，直接提示手打
            val route = com.qingji.app.data.repository.QingJiRepository.getInstance(appContext)
                .speechRoute()
            if (AiTranscribeFallbackRules.shouldAutoTranscribe(
                    systemAvailable = false, allServicesFailed = true,
                    speechRoute = route
                )
            ) startAiTranscribe(autoFallback = true)
            else voiceHint =
                sNow("当前 AI 服务商没有语音转写接口，请直接手打，或换一个服务商。")
        }
    }

    if (showMicRationale) {
        PermissionRationaleDialog(
            title = s("用麦克风说一句"),
            body = if (pendingAiTranscribe) s("这台手机没有系统语音，录音会发给你配置的 AI 服务商转成文字，会消耗 AI 调用额度，轻记不保存录音。") else s("只在你点录音按钮说话时用麦克风，由手机系统转成文字，通常不消耗 AI 额度，轻记不保存录音。"),
            onDismiss = { showMicRationale = false },
            onConfirm = {
                showMicRationale = false
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        )
    }

    fun sendNow(question: String? = null, clientMessageId: String? = null) {
        // 提示只陪这一轮语音，发出去就收起；没点「以后不再提示」下次还提示。
        showAiFallbackHint = false
        vm.send(overrideQuestion = question, clientMessageId = clientMessageId)
        forceScrollTick++
    }

    LaunchedEffect(context) { vm.setContext(context) }
    // 阶段 J：进页面才算一次提醒，且只跑本地规则
    LaunchedEffect(context) { vm.loadNudge() }

    // 阶段 D：「去记一笔」深链由页面消费一次。原始描述原样带去文字记录页。
    LaunchedEffect(state.pendingDeepLink) {
        val deepLink = state.pendingDeepLink ?: return@LaunchedEffect
        onOpenRecord(deepLink)
        vm.consumeDeepLink()
    }

    val messageCount = state.messages.size
    val streamingLength = state.pendingMessage?.text?.length ?: 0
    // 快捷问题：输入框有内容或正在生成时就收起（工单 6.6），其余时候挂在消息列表末尾
    val showQuickPrompts = state.input.isBlank() && !state.isRunning
    val latestIndex = ChatScrollPolicy.lastItemIndex(
        hasOlderMessages = state.hasOlderMessages,
        messageCount = messageCount,
        quickPromptsAsItem = showQuickPrompts
    )

    // 跟随策略：只有用户本来就贴着底部才跟随；往上翻历史时不再被拽回来
    LaunchedEffect(messageCount, streamingLength) {
        if (messageCount <= 0) return@LaunchedEffect
        val info = listState.layoutInfo
        val follow = ChatScrollPolicy.shouldFollow(
            lastVisibleIndex = info.visibleItemsInfo.lastOrNull()?.index ?: -1,
            totalCount = info.totalItemsCount
        )
        if (follow && latestIndex >= 0) {
            runCatching { listState.scrollToItem(latestIndex) }
        }
    }

    // 手动发送：无条件贴底（等一帧让新消息先完成测量）
    LaunchedEffect(forceScrollTick) {
        if (forceScrollTick == 0) return@LaunchedEffect
        withFrameMillis { }
        val last = listState.layoutInfo.totalItemsCount - 1
        if (last >= 0) runCatching { listState.animateScrollToItem(last) }
    }

    val imeVisible = WindowInsets.ime
        .asPaddingValues()
        .calculateBottomPadding() > 0.dp

    // 只补「IME 比导航栏多出来的那部分」，避免和宿主 Scaffold 的底部内边距叠加
    val imeBottom = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val imeExtra = if (imeBottom > navBottom) imeBottom - navBottom else 0.dp

    // 键盘弹起/收起时内容自然跟随（2026-12-20 mulin 录屏）：以前只有输入栏
    // 随 imeExtra 上浮，消息列表的底部留白没带 imeExtra、只在键盘刚弹出时
    // 跳滚一次，气泡和快捷胶囊就被输入栏和键盘盖住透叠。现在列表底部留白
    // 带 imeExtra 逐帧长高（见下方 bottomPadding），键盘动画每一帧 imeExtra
    // 都变；弹起前本来贴着底部的话，每帧把列表钉回末尾，内容就跟着键盘
    // 一起自然上移、最后一条完整露在输入栏上方，收键盘同样跟随回正。
    // 弹起前在翻历史、或键盘开着时自己拖动列表，就不钉、不拽人。
    var pinBottomWhileIme by remember { mutableStateOf(false) }
    LaunchedEffect(imeVisible) {
        if (imeVisible) {
            val info = listState.layoutInfo
            pinBottomWhileIme = ChatScrollPolicy.shouldFollow(
                lastVisibleIndex = info.visibleItemsInfo.lastOrNull()?.index ?: -1,
                totalCount = info.totalItemsCount
            )
        }
    }
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) pinBottomWhileIme = false
        }
    }
    LaunchedEffect(imeExtra, latestIndex) {
        if (pinBottomWhileIme && latestIndex >= 0) {
            // scrollOffset 给到最大 = 末尾 item 底边贴齐列表可视区底边
            // （已含 bottomPadding），不只是把末尾 item 顶边滚进屏幕。
            runCatching { listState.scrollToItem(latestIndex, Int.MAX_VALUE) }
        }
    }

    // 仿 Muse 排法：消息区铺满整页，气泡滚进头像区时透明淡出（不画
    // 白色遮罩，露出根层自定义背景/页面底色），头像浮在背景上、胶囊压
    // 下半部，左右圆钮；底部输入区悬浮，首尾消息完整可见。
    var bottomBarHeight by remember { mutableStateOf(0.dp) }
    val density = LocalDensity.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ScreenBackground)
    ) {
        ChatMessageList(
            messages = state.messages,
            context = state.context,
            hasOlderMessages = state.hasOlderMessages,
            isRunning = state.isRunning,
            listState = listState,
            onLoadOlder = { vm.loadOlderMessages() },
            onRetry = { messageId -> vm.retryFrom(messageId) },
            modifier = Modifier.fillMaxSize().zIndex(0f)
                .aiChatMessageTopFade(density.fontScale),
            // 底部留白 = 输入区高度 + 键盘多出导航栏的部分 + 间距：
            // 键盘弹起时逐帧长高，最后一项（含快捷胶囊）能完整滚到
            // 输入栏上方，不被输入栏和键盘盖住。
            bottomPadding = bottomBarHeight + imeExtra + 12.dp,
            topPadding = ChatDimens.listTopPad(density.fontScale),
            quickPrompts = if (showQuickPrompts) QUICK_PROMPTS.map { s(it) } else emptyList(),
            onQuickPrompt = { question -> sendNow(question) },
            proposalBusyId = state.proposalBusyId,
            onConfirmProposal = { id -> vm.confirmProposal(id) },
            onIgnoreProposal = { id -> vm.ignoreProposal(id) },
            onEditProposal = { id, json -> vm.editProposal(id, json) },
            onEditAndConfirmProposal = { id, json -> vm.editAndConfirmProposal(id, json) },
            onConfirmFoodLogGroup = { selected, unselected -> vm.confirmFoodLogGroup(selected, unselected) },
            onIgnoreFoodLogGroup = { ids -> vm.ignoreFoodLogGroup(ids) },
            foodProgressByDate = state.foodProgressByDate,
            onUndoFoodLogGroup = { ids -> vm.undoFoodLogGroup(ids) },
            onViewFoodRecords = onBack,
            onRecordRecommendation = { date, meal, items ->
                vm.queueRecommendationForRecord(date, meal, items)
            }
        )

        // 点空白收键盘：键盘弹起时消息区盖一层透明点击层（不盖头像/圆钮/
        // 输入栏），点一下清焦点收键盘，输入栏随 imeExtra 归零回到底栏位置；
        // 键盘没弹起时这层不存在，消息区按钮照常点。
        if (imeVisible) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(1.5f)
                    .padding(
                        top = ChatDimens.listTopPad(density.fontScale),
                        bottom = bottomBarHeight + imeExtra
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        focusManager.clearFocus()
                        keyboardController?.hide()
                    }
            )
        }

        // 头像浮在背景上居中（气泡在其下层淡出），胶囊平时姓名、工作时动态；点头像换人物
        PersonaHeader(
            persona = state.persona,
            onClick = { if (!state.isRunning) showPersonaPicker = true },
            statusLabel = if (state.isRunning) state.stageLabel ?: s("思考中…") else null,
            badgeStatus = state.personaStatus,
            motionEvent = state.personaMotion,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .zIndex(2f)
                .padding(top = 2.dp)
                // 与首页人格层同一 key：进页 morph 落位、返回 morph 回首页
                .personaHeaderSharedElement()
        )

        // 左圆返回、右圆设置（新建会话/换人物/历史等收进设置面板）
        AiChatCircleBar(
            onBack = onBack,
            onOpenSettings = { showMore = true },
            modifier = Modifier.align(Alignment.TopCenter)
                .zIndex(3f)
        )

        // 底部功能区（提醒卡 / 快捷发送 / 输入栏）层级在消息之上，
        // 不被顶部淡出影响。
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .zIndex(4f)
                .fillMaxWidth()
                .padding(bottom = imeExtra)
                .onSizeChanged { bottomBarHeight = with(density) { it.height.toDp() } }
        ) {
            // 阶段 J：本地规则算出来的主动提醒。一天最多一条，说完就不再出现。
            state.nudge?.let { nudge ->
                NudgeCard(
                    title = nudge.title,
                    body = nudge.body,
                    canAnalyze = nudge.needsAnalysis,
                    askEnabled = !state.isRunning,
                    onAsk = { vm.askAboutNudge() },
                    onDismiss = { vm.dismissNudge() }
                )
            }

            // 阶段 I：刚记住的内容给一行反馈，并可跳到记忆管理去改
            state.justRemembered?.let { content ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = s("已记住：") + (content),
                        fontSize = 11.sp,
                        color = QingJiGreenDark,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = s("管理"),
                        fontSize = 11.sp,
                        // 同类胶囊统一轻断食配色：极浅半透底+深灰字+细描边
                        color = TextSecondary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(com.qingji.app.ui.theme.CardWhite)
                            .border(1.dp, TextSecondary.copy(alpha = 0.10f), RoundedCornerShape(999.dp))
                            .clickable { onOpenMemory() }
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            // B3：当前自定义人物图片不在本机（恢复备份后图片不带过来，
            // 或文件被清掉）：头像已回退默认图，这里给重新选图入口。
            // 从没设过图的人物不提示。点开编辑框选图保存即可。
            val currentCustom = state.customPersonas
                .firstOrNull { it.id == state.persona.personaId }
            val personaImageMissing = remember(
                currentCustom?.id, currentCustom?.imagePath, currentCustom?.imageMissing
            ) {
                currentCustom != null && (currentCustom.imageMissing ||
                    (currentCustom.imagePath.isNotBlank() &&
                        com.qingji.app.data.prefs.PersonaImageStore
                            .isMissing(currentCustom.imagePath)))
            }
            if (currentCustom != null && personaImageMissing) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(QingJiGreenLight)
                        .pressable {
                            editingCustom = currentCustom
                            personaImageBase64 = null
                            deletePersonaTempFile(personaImagePreviewPath)
                            personaImagePreviewPath = ""
                            showCustomEditor = true
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = s("人物图片不在本机，先用默认头像。点这里重新选图"),
                        fontSize = 12.sp,
                        color = QingJiGreenDark,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = s("重新选图"),
                        fontSize = 12.sp,
                        color = QingJiGreenDark
                    )
                }
            }

            // 记忆候选：偏好/忌口/目标先提议，用户确认后才存长期记忆
            state.memoryCandidate?.let { candidate ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(QingJiGreenLight)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = s("要记住吗？「") + candidate.content + s("」"),
                        fontSize = 12.sp,
                        color = QingJiGreenDark,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = s("记住"),
                        fontSize = 12.sp,
                        color = QingJiGreenDark,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(PageBackground)
                            .clickable { vm.confirmMemoryCandidate() }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                    Text(
                        text = s("不用了"),
                        fontSize = 12.sp,
                        color = TextSecondary,
                        modifier = Modifier
                            .clickable { vm.dismissMemoryCandidate() }
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    )
                }
            }

            // v1.5.8 AI 间歇询问：对话间歇顺带问一个档案问题，一次一个；
            // 回答先变记忆候选（上方卡片）确认才存，可跳过、可整体关闭。
            state.coachQuestion?.let { question ->
                var coachAnswer by remember(question.id) { mutableStateOf("") }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(QingJiGreenLight)
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = state.persona.displayName(
                            com.qingji.app.ui.i18n.LocalUiLang.current
                        ) + s("顺带问一句"),
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = s(question.questionZh),
                        fontSize = 14.sp,
                        color = QingJiGreenDark
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = s("回答后会先给你确认，确认才存进长期记忆；不想答可以跳过。"),
                        fontSize = 11.sp,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = coachAnswer,
                        onValueChange = { coachAnswer = it },
                        placeholder = { Text(s("简单说一句就行"), fontSize = 13.sp) },
                        singleLine = false,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = s("以后别问了"),
                            fontSize = 12.sp,
                            color = TextSecondary,
                            modifier = Modifier
                                .heightIn(min = 44.dp)
                                .clickable { vm.optOutCoachQuestions() }
                                .padding(horizontal = 8.dp, vertical = 12.dp)
                        )
                        Text(
                            text = s("跳过"),
                            fontSize = 12.sp,
                            color = TextSecondary,
                            modifier = Modifier
                                .heightIn(min = 44.dp)
                                .clickable { vm.skipCoachQuestion() }
                                .padding(horizontal = 8.dp, vertical = 12.dp)
                        )
                        Text(
                            text = s("就这样答"),
                            fontSize = 12.sp,
                            color = QingJiGreenDark,
                            modifier = Modifier
                                .heightIn(min = 44.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(PageBackground)
                                .clickable(enabled = coachAnswer.isNotBlank()) {
                                    vm.answerCoachQuestion(coachAnswer)
                                }
                                .padding(horizontal = 12.dp, vertical = 12.dp)
                        )
                    }
                }
            }

            // 运行中的阶段已显示在头像下，这里只留终态（已取消等），不重复播报
            if (!state.isRunning) state.stageLabel?.let { label ->
                Text(
                    text = label,
                    fontSize = 11.sp,
                    color = TextSecondary
                )
            }

            voiceHint?.let { hint ->
                Text(
                    text = hint,
                    fontSize = 11.sp,
                    color = TextSecondary
                )
            }

            val pendingReview = state.pendingReviewQuestion
            if (pendingReview != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp)
                        .clip(RoundedCornerShape(999.dp))
                        // 复盘发送胶囊同轻断食配色：极浅半透底+深灰字+细描边
                        .background(com.qingji.app.ui.theme.CardWhite)
                        .border(1.dp, TextSecondary.copy(alpha = 0.10f), RoundedCornerShape(999.dp))
                        .clickable(enabled = !state.isRunning) {
                            sendNow(pendingReview, vm.autoClientMessageId(context))
                            vm.consumePendingReview()
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "⏱ " + s(state.pendingReviewLabel ?: "生成总结") + s(" · 点击发送"),
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                }
            }

            // 上下文压缩后仍超限 / 连续截断：提醒开新对话，不静默失败。
            if (state.showNewConversationHint) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(QingJiGreenLight)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = s("这段对话太长了，AI 容易忘事或被截断。开个新对话更稳，旧对话还在历史里。"),
                        fontSize = 12.sp,
                        color = QingJiGreenDark,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = s("一键新建对话"),
                        fontSize = 12.sp,
                        color = QingJiGreenDark,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(PageBackground)
                            .clickable(enabled = !state.isRunning) { vm.newConversation() }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                    Text(
                        text = s("继续聊"),
                        fontSize = 12.sp,
                        color = TextSecondary,
                        modifier = Modifier
                            .clickable { vm.dismissNewConversationHint() }
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    )
                }
            }

            if (showAiFallbackHint && !aiFallbackHintDismissed) {
                AiTranscribeFallbackDialog(
                    onConfirm = { showAiFallbackHint = false },
                    onDismissForever = {
                        showAiFallbackHint = false
                        pickScope.launch {
                            SettingsStore.set(
                                appContext,
                                SettingsKeys.AI_TRANSCRIBE_FALLBACK_HINT_DISMISSED,
                                true
                            )
                        }
                    }
                )
            }


            state.queuedQuestions.forEachIndexed { index, queued ->
                Text(
                    text = s("排队中：") + queued,
                    fontSize = 12.sp,
                    color = TextSecondary,
                    modifier = Modifier
                        .padding(horizontal = DockHorizontalMargin, vertical = 2.dp)
                        .clickable { vm.dequeueToInput(index) }
                )
            }

            ChatComposer(
                input = state.input,
                onInputChange = vm::onInputChange,
                hasAttachment = state.attachedImageBase64 != null,
                onClearAttachment = { vm.clearAttachment() },
                onPickImage = { pickImage.launch("image/*") },
                onStartVoice = { startVoice() },
                voicePhase = voicePhase,
                voiceLevel = voiceLevel,
                voiceElapsedSeconds = voiceElapsedSeconds,
                onStopVoice = { startVoice() },
                isRunning = state.isRunning,
                onSend = { sendNow() },
                onCancel = { vm.cancel() },
                onSteer = { vm.steer(); forceScrollTick++ },
                // 与首页底部导航栏同位置：左右 16dp、距导航栏 22dp
                // （高度在 ChatComposer 内同 dockHeightFor）；
                // 键盘弹起时贴键盘只留 8dp，不悬空一截。
                modifier = Modifier.padding(
                    start = DockHorizontalMargin,
                    end = DockHorizontalMargin,
                    top = 8.dp,
                    bottom = if (imeExtra > 0.dp) 8.dp else DockBottomMargin
                )
            )

            state.error?.let { error ->
                Text(
                    text = error,
                    fontSize = 11.sp,
                    color = DangerRed
                )
            }
        }
    }

    if (showPersonaPicker) {
        PersonaPickerSheet(
            currentId = state.persona.personaId,
            currentName = state.persona.displayName(com.qingji.app.ui.i18n.LocalUiLang.current),
            customs = state.customPersonas,
            style = state.personaStyles[state.persona.personaId]
                ?: com.qingji.app.domain.ai.persona.PersonaRegistry
                    .defaultStyleFor(state.persona.personaId),
            // 选完人物不关抽屉：下面就是这个人物的风格滑杆，可顺手调；下滑/点外关闭。
            onSelect = { definition -> vm.selectPersona(definition) },
            onStyleChange = { vm.updatePersonaStyle(it) },
            onStyleProfile = { vm.applyPersonaStyleProfile(it) },
            onAddCustom = {
                editingCustom = null
                personaImageBase64 = null
                deletePersonaTempFile(personaImagePreviewPath)
                personaImagePreviewPath = ""
                showPersonaPicker = false
                showCustomEditor = true
            },
            onEditCustom = { definition ->
                editingCustom = definition
                personaImageBase64 = null
                deletePersonaTempFile(personaImagePreviewPath)
                personaImagePreviewPath = ""
                showPersonaPicker = false
                showCustomEditor = true
            },
            onImportCard = {
                showPersonaPicker = false
                // 有些文件管理器把 .json 报成 octet-stream，用 */* 兜底，
                // 是不是角色卡由解析器判断并明说。
                pickCharacterCard.launch(arrayOf("*/*"))
            },
            onExportCustom = { definition -> exportCardTarget = definition },
            onDismiss = { showPersonaPicker = false }
        )
    }

    if (showCustomEditor) {
        CustomPersonaEditorDialog(
            existing = editingCustom,
            pickedImagePath = personaImagePreviewPath,
            onPickImage = { pickPersonaImage.launch("image/*") },
            onSave = { name, prompt ->
                vm.saveCustomPersona(editingCustom?.id, name, prompt, personaImageBase64)
                deletePersonaTempFile(personaImagePreviewPath)
                personaImagePreviewPath = ""
                personaImageBase64 = null
                showCustomEditor = false
            },
            onDelete = editingCustom?.let { target ->
                { deletePersonaTarget = target }
            },
            onDismiss = {
                deletePersonaTempFile(personaImagePreviewPath)
                personaImagePreviewPath = ""
                personaImageBase64 = null
                showCustomEditor = false
            }
        )
    }

    // B3 裁切：确认才把裁切结果设为待保存图 + 预览；取消保留原图不动。
    personaCropSourcePath?.let { cropSource ->
        PersonaImageCropDialog(
            sourcePath = cropSource,
            onConfirm = { jpegBytes ->
                deletePersonaTempFile(personaImagePreviewPath)
                personaImageBase64 = android.util.Base64.encodeToString(
                    jpegBytes, android.util.Base64.NO_WRAP
                )
                personaImagePreviewPath = runCatching {
                    val file = java.io.File(
                        appContext.cacheDir,
                        "persona_preview_${System.currentTimeMillis()}.jpg"
                    )
                    file.writeBytes(jpegBytes)
                    file.absolutePath
                }.getOrElse { e ->
                    com.qingji.app.util.AppErrorLog.record(
                        "AI管家/人物图片预览", e.message, e
                    )
                    ""
                }
                deletePersonaTempFile(cropSource)
                personaCropSourcePath = null
            },
            onCancel = {
                deletePersonaTempFile(cropSource)
                personaCropSourcePath = null
            }
        )
    }

    // B3 删除确认：人物与头像图片一起删，当前正用它会切回默认大肥鱼。
    deletePersonaTarget?.let { target ->
        AlertDialog(
            containerColor = com.qingji.app.ui.theme.SurfaceDialog,
            onDismissRequest = { deletePersonaTarget = null },
            title = { Text(s("删除这个人物？")) },
            text = {
                Text(
                    s("名字、人设和头像图片会一起删掉，找不回来。正在用它的话，会切回大肥鱼。"),
                    fontSize = 13.sp, color = TextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteCustomPersona(target.id)
                    deletePersonaTarget = null
                    deletePersonaTempFile(personaImagePreviewPath)
                    personaImagePreviewPath = ""
                    personaImageBase64 = null
                    showCustomEditor = false
                }) { Text(s("删除"), color = DangerRed) }
            },
            dismissButton = {
                TextButton(onClick = { deletePersonaTarget = null }) {
                    Text(s("取消"))
                }
            }
        )
    }

    // v1.5.8 角色卡导入确认预览：看清将导入什么、丢弃什么，确认才写入。
    pendingCardImport?.let { card ->
        AlertDialog(
            containerColor = com.qingji.app.ui.theme.SurfaceDialog,
            onDismissRequest = {
                deletePersonaTempFile(pendingCardImagePath)
                pendingCardImagePath = ""
                pendingCardImport = null
            },
            title = { Text(s("导入这个人物？")) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 520.dp)
                        .qingJiVerticalScrollWithEdgeFade()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            card.name, fontSize = 16.sp,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            s("来源：") + s(
                                if (card.fromPng) "PNG 角色卡" else "JSON 角色卡"
                            ) + " · " + card.sourceVersion.uppercase(),
                            fontSize = 11.sp, color = TextSecondary
                        )
                        listOf(
                            "描述" to card.description,
                            "性格与说话方式" to card.personality,
                            "场景" to card.scenario,
                            "开场白" to card.firstMessage
                        ).filter { it.second.isNotBlank() }.forEach { (label, value) ->
                            Spacer(Modifier.height(10.dp))
                            Text(
                                s(label), fontSize = 12.sp,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                                color = TextPrimary
                            )
                            Text(
                                value, fontSize = 12.sp, color = TextSecondary,
                                lineHeight = 17.sp
                            )
                        }
                        if (card.droppedFields.isNotEmpty()) {
                            Spacer(Modifier.height(12.dp))
                            Text(
                                s("卡里的这些内容已被丢弃，不会生效：") +
                                    card.droppedFields.joinToString("、"),
                                fontSize = 11.sp, color = DangerRed, lineHeight = 15.sp
                            )
                        }
                        if (card.truncated) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                s("名字或人设太长，已按轻记上限截断。"),
                                fontSize = 11.sp, color = TextSecondary
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            s("导入后只是换说话风格，记录、计算和确认规则不变。"),
                            fontSize = 11.sp, color = TextSecondary, lineHeight = 15.sp
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val imageBase64 = if (pendingCardImagePath.isNotBlank()) {
                        runCatching {
                            val bounds = android.graphics.BitmapFactory.Options().apply {
                                inJustDecodeBounds = true
                            }
                            android.graphics.BitmapFactory.decodeFile(
                                pendingCardImagePath, bounds
                            )
                            var sample = 1
                            while (bounds.outWidth / (sample * 2) >= 512 &&
                                bounds.outHeight / (sample * 2) >= 512
                            ) {
                                sample *= 2
                            }
                            val bitmap = android.graphics.BitmapFactory.decodeFile(
                                pendingCardImagePath,
                                android.graphics.BitmapFactory.Options().apply {
                                    inSampleSize = sample
                                }
                            ) ?: error("decode card image failed")
                            val out = java.io.ByteArrayOutputStream()
                            bitmap.compress(
                                android.graphics.Bitmap.CompressFormat.JPEG, 90, out
                            )
                            android.util.Base64.encodeToString(
                                out.toByteArray(), android.util.Base64.NO_WRAP
                            )
                        }.getOrElse { e ->
                            com.qingji.app.util.AppErrorLog.record(
                                "角色卡导入/头像", e.message, e
                            )
                            null
                        }
                    } else {
                        null
                    }
                    vm.saveCustomPersona(null, card.name, card.composedPrompt, imageBase64)
                    deletePersonaTempFile(pendingCardImagePath)
                    pendingCardImagePath = ""
                    pendingCardImport = null
                    android.widget.Toast.makeText(
                        appContext, sNow("已导入人物"), android.widget.Toast.LENGTH_SHORT
                    ).show()
                }) { Text(s("导入并使用")) }
            },
            dismissButton = {
                TextButton(onClick = {
                    deletePersonaTempFile(pendingCardImagePath)
                    pendingCardImagePath = ""
                    pendingCardImport = null
                }) { Text(s("取消")) }
            }
        )
    }

    // v1.5.8 角色卡导出方式：PNG/JSON × 分享/另存。
    exportCardTarget?.let { target ->
        AlertDialog(
            containerColor = com.qingji.app.ui.theme.SurfaceDialog,
            onDismissRequest = { exportCardTarget = null },
            title = { Text(s("导出角色卡")) },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        target.name, fontSize = 14.sp,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        s("导出的是名字和说话风格，不含系统提示，别人导入也只换风格。PNG 带头像，JSON 是纯文本卡。"),
                        fontSize = 12.sp, color = TextSecondary, lineHeight = 17.sp
                    )
                    Spacer(Modifier.height(12.dp))
                    listOf(
                        Triple("分享 PNG 角色卡", true, true),
                        Triple("另存 PNG 角色卡", true, false),
                        Triple("分享 JSON 角色卡", false, true),
                        Triple("另存 JSON 角色卡", false, false)
                    ).forEach { (label, asPng, share) ->
                        Text(
                            s(label), fontSize = 14.sp, color = QingJiGreenDark,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { exportCharacterCard(target, asPng, share) }
                                .padding(vertical = 10.dp)
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { exportCardTarget = null }) { Text(s("取消")) }
            }
        )
    }

    if (showMore) {
        ChatMoreSheet(
            historyEnabled = !state.isRunning,
            onNewConversation = {
                showMore = false
                vm.newConversation()
            },
            onOpenPersona = {
                showMore = false
                showPersonaPicker = true
            },
            onOpenHistory = {
                showMore = false
                showConversations = true
            },
            onOpenMemory = {
                showMore = false
                onOpenMemory()
            },
            onOpenNudge = {
                showMore = false
                onOpenNudge()
            },
            onOpenRecord = {
                showMore = false
                // 输入框里已有的文字原样带过去；没有就打开空白记录页
                vm.requestRecordInput(state.input)
            },
            onClearTasks = {
                showMore = false
                showClearTasks = true
            },
            onDismiss = { showMore = false }
        )
    }

    // V6.1：任务记录清理。只清 ai_agent_task 与提案关联，聊天记录、健康数据都不动。
    if (showClearTasks) {
        AlertDialog(
            containerColor = com.qingji.app.ui.theme.SurfaceDialog,
            onDismissRequest = { showClearTasks = false },
            title = { Text(s("清理 AI 任务记录？")) },
            text = {
                Text(
                    s("会清空「谁在什么时候问了什么、执行到哪一步」的运行记录。") +
                        s("聊天内容、健康数据和已经写入的记录都不受影响。")
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.clearAgentTasks()
                    showClearTasks = false
                }) { Text(s("清理")) }
            },
            dismissButton = {
                TextButton(onClick = { showClearTasks = false }) { Text(s("取消")) }
            }
        )
    }

    if (showConversations) {
        ConversationListSheet(
            conversations = state.conversations,
            activeId = state.activeConversationId,
            canEdit = !state.isRunning,
            onSelect = { id ->
                vm.selectConversation(id)
                showConversations = false
            },
            onRename = { conversation ->
                showConversations = false
                renameTargetId = conversation.id
                renameText = conversation.title
            },
            onDelete = { conversation ->
                showConversations = false
                deleteTargetIds = listOf(conversation.id)
            },
            onDeleteMany = { ids ->
                showConversations = false
                deleteTargetIds = ids
            },
            onDismiss = { showConversations = false }
        )
    }

    val targetRenameId = renameTargetId
    if (targetRenameId != null) {
        AlertDialog(
            containerColor = com.qingji.app.ui.theme.SurfaceDialog,
            onDismissRequest = { renameTargetId = null },
            title = { Text(s("修改会话名称")) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    placeholder = { Text(s("给这段对话起个名字")) }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.renameConversation(targetRenameId, renameText)
                    renameTargetId = null
                }) { Text(s("保存")) }
            },
            dismissButton = {
                TextButton(onClick = { renameTargetId = null }) { Text(s("取消")) }
            }
        )
    }

    val targetDeleteIds = deleteTargetIds
    // 阶段 K：打开删除确认时先查这些对话产生了几条记忆，好让用户知道会连带影响什么
    LaunchedEffect(targetDeleteIds) {
        deleteTargetDropMemories = false
        deleteTargetMemoryCount = targetDeleteIds.sumOf { vm.countMemoriesFrom(it) }
    }
    if (targetDeleteIds.isNotEmpty()) {
        AlertDialog(
            containerColor = com.qingji.app.ui.theme.SurfaceDialog,
            onDismissRequest = { deleteTargetIds = emptyList() },
            title = {
                Text(
                    if (targetDeleteIds.size > 1) s("删除选中的 ") + targetDeleteIds.size + s(" 个会话？")
                    else s("删除这个会话？")
                )
            },
            text = {
                Column {
                    Text(s("会话里的消息、工具调用记录会从本机删掉，不能恢复。"))
                    Spacer(Modifier.height(8.dp))
                    if (deleteTargetMemoryCount > 0) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { deleteTargetDropMemories = !deleteTargetDropMemories }
                                .padding(vertical = 4.dp)
                        ) {
                            Checkbox(
                                checked = deleteTargetDropMemories,
                                onCheckedChange = { deleteTargetDropMemories = it }
                            )
                            Text(
                                s("同时删除这段对话记住的内容（") + (deleteTargetMemoryCount) + s(" 条）"),
                                fontSize = 13.sp,
                                color = TextPrimary
                            )
                        }
                        Text(
                            if (deleteTargetDropMemories) {
                                s("这 ") + (deleteTargetMemoryCount) + s(" 条长期记忆会一起删掉。")
                            } else {
                                s("不勾选也行：记忆会留着，但标成「来源已失效」，不再参与回答。")
                            },
                            fontSize = 11.sp,
                            color = TextSecondary,
                            lineHeight = 16.sp
                        )
                    } else {
                        Text(
                            s("这段对话没有产生长期记忆，不影响「记忆」里的内容。"),
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteConversations(targetDeleteIds, deleteTargetDropMemories)
                    deleteTargetIds = emptyList()
                }) { Text(s("删除")) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTargetIds = emptyList() }) { Text(s("取消")) }
            }
        )
    }
}

/**
 * 快捷提问内容：沿用改造前页面里已有的三条，不自造新问题
 * （工单要求「具体内容以现有业务实现为准」）。
 */
private val QUICK_PROMPTS = listOf(
    "中午吃了牛肉面，帮我记一下",
    "喝了 300ml 水",
    "我今天吃得怎么样？",
    "这周训练怎么样？"
)
