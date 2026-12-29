package com.qingji.app.ui.screen.record

import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade

import com.qingji.app.domain.AppClock
import android.Manifest
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qingji.app.data.repository.QingJiRepository
import com.qingji.app.domain.MealRules
import com.qingji.app.data.prefs.SettingsKeys
import com.qingji.app.data.prefs.SettingsStore
import com.qingji.app.ui.LocalAppSettings
import com.qingji.app.ui.components.AiTranscribeFallbackDialog
import com.qingji.app.ui.components.AiTranscribeFallbackRules
import com.qingji.app.ui.components.HintBox
import com.qingji.app.ui.components.InAppVoiceRecognizer
import com.qingji.app.ui.components.ProviderVoiceRecorder
import com.qingji.app.ui.components.VoiceCapsulePhase
import com.qingji.app.ui.components.VoiceRecordingCapsuleContent
import com.qingji.app.ui.components.voiceDiagnosticSummary
import com.qingji.app.ui.components.VoiceRecognitionRules
import com.qingji.app.ui.components.LabeledTextField
import com.qingji.app.ui.components.MealSelector
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.components.PermissionRationaleDialog
import com.qingji.app.ui.components.PrimaryButton
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.theme.SurfaceElevated
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.viewmodel.TextAiViewModel
import kotlinx.coroutines.launch
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.i18n.sNow

/**
 * ============================================================
 * 语音记录（M3.3）
 * ------------------------------------------------------------
 * 系统 SpeechRecognizer 优先转文字（不消耗 AI 额度）；没有系统语音
 * （或系统服务全部失败）时自动改 AI 服务商转写并提示耗额度，可选
 * 以后不再提示，不再有单独的漂浮入口。转出来的文字可手改，再走文字 AI 拆条。
 * ============================================================
 */
@Composable
fun VoiceRecordScreen(
    onBack: () -> Unit,
    onFallback: () -> Unit,
    onOpenAiConfig: () -> Unit,
    /** 阶段 3：提交建任务后进识别等待页停留（带任务日期+id），想退出再点离开后台继续。 */
    onSubmitted: (java.time.LocalDate, String) -> Unit = { _, _ -> },
    vm: TextAiViewModel = viewModel()
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var recognizedText by remember { mutableStateOf("") }
    var isListening by remember { mutableStateOf(false) }
    var isTranscribing by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    val busy by vm.busy.collectAsState()
    // 阶段 3：识别走持久化任务，提交即回首页（阶段 4 已删旧内存识别与本页候选区）。
    var errorText by remember { mutableStateOf("") }
    var mealType by remember { mutableStateOf(MealRules.guess()) }
    // v3.5.0：记到哪一天可选（默认今天），复用日期/时/分三列滚轮
    var recordDate by remember { mutableStateOf(AppClock.today()) }
    var showDatePicker by remember { mutableStateOf(false) }

    // 只走 RecognitionService（同 Eta），不拉系统语音界面：真我等机型
    // queryIntentActivities 查得到处理者、界面却拉不起来，按可达性显隐
    // 入口仍会露出点必报错的入口（2026-12-21 分支包真机），入口直接去掉。
    val canRecognize = remember { SpeechRecognizer.isRecognitionAvailable(context) }
    val noVoiceOnDevice = !canRecognize
    var voiceRecorder by remember { mutableStateOf<ProviderVoiceRecorder?>(null) }
    var voiceRecognizer by remember { mutableStateOf<InAppVoiceRecognizer?>(null) }
    // partial 保护：识别开始时的已有文字作底，用户中途手改后不再自动覆盖
    var sessionBaseText by remember { mutableStateOf("") }
    var userEditedDuringListening by remember { mutableStateOf(false) }
    var pendingAiTranscribe by remember { mutableStateOf(false) }
    val aiFallbackHintDismissed =
        LocalAppSettings.current.aiTranscribeFallbackHintDismissed
    // 与 AI 管家同一识别方式设置：选了云端就直接 AI 转写。旧版记录页
    // 不读这个设置，管家走云端能用、记录页却硬走坏掉的系统语音，
    // 表现为「管家语音可以，记录里语音不行」（2026-12-21 真机）。
    val voiceEngine = LocalAppSettings.current.voiceEngine
    var aiFallbackPending by remember { mutableStateOf(false) }
    var showAiFallbackHint by remember { mutableStateOf(false) }
    // isListening 系统/AI 共用，必须分清当前是哪种在听，否则点大按钮
    // 停的是没在跑的那个，正在录的停不下来（2026-12-19 真机）。
    var aiRecording by remember { mutableStateOf(false) }
    // 与 AI 页同形态录音胶囊：真实电平+计时+红色停止
    var voiceLevel by remember { mutableStateOf(0f) }
    var voiceStartedAtMs by remember { mutableStateOf(0L) }
    var voiceElapsedSeconds by remember { mutableStateOf(0L) }
    androidx.compose.runtime.LaunchedEffect(isListening) {
        if (isListening) {
            if (voiceStartedAtMs == 0L) {
                voiceStartedAtMs = android.os.SystemClock.elapsedRealtime()
            }
            while (true) {
                voiceElapsedSeconds =
                    (android.os.SystemClock.elapsedRealtime() - voiceStartedAtMs) / 1000
                kotlinx.coroutines.delay(250)
            }
        } else {
            voiceStartedAtMs = 0L
            voiceElapsedSeconds = 0
            voiceLevel = 0f
        }
    }

    DisposableEffect(Unit) {
        onDispose { voiceRecorder?.destroy(); voiceRecognizer?.destroy() }
    }

    fun transcribe(wav: ByteArray) {
        isListening = false
        aiRecording = false
        isTranscribing = true
        errorText = ""
        scope.launch {
            runCatching { QingJiRepository.getInstance(context).transcribeSpeech(wav) }
                .onSuccess { recognizedText = it; errorText = "" }
                .onFailure { e ->
                    com.qingji.app.util.AppErrorLog.record(
                        context, "语音识别/服务商转写", e.message, e
                    )
                    errorText = com.qingji.app.util.UserErrorMessage.ai(
                        e, "语音转写失败。可以再说一遍，或直接在下面手打"
                    )
                }
            isTranscribing = false
        }
    }

    fun startAiTranscribe(autoFallback: Boolean = false) {
        if (autoFallback &&
            AiTranscribeFallbackRules.shouldShowHint(aiFallbackHintDismissed)
        ) showAiFallbackHint = true
        errorText = ""
        if (isTranscribing || isListening) return
        val existing = voiceRecorder
        if (existing != null && existing.isRecording) {
            existing.stop()?.let { transcribe(it) }
            return
        }
        val recorder = ProviderVoiceRecorder(
            onAutoStop = { wav -> transcribe(wav) },
            onError = { msg -> isListening = false; aiRecording = false; errorText = sNow(msg) },
            onLevel = { voiceLevel = it }
        )
        voiceRecorder = recorder
        if (recorder.start()) { isListening = true; aiRecording = true }
    }

    // 自动切换延到组合外执行（同 AI 管家）：识别回调里直接开录音会和
    // 识别器收尾抢麦克风，录音起不来又没提示。
    androidx.compose.runtime.LaunchedEffect(aiFallbackPending) {
        if (aiFallbackPending) {
            aiFallbackPending = false
            // 服务商无转写接口（NONE）不录音白等，直接提示手打
            val route = QingJiRepository.getInstance(context).speechRoute()
            if (AiTranscribeFallbackRules.shouldAutoTranscribe(
                    systemAvailable = false, allServicesFailed = true,
                    speechRoute = route
                )
            ) startAiTranscribe(autoFallback = true)
            else errorText = sNow("当前 AI 服务商没有语音转写接口，请直接手打，或换一个服务商。")
        }
    }

    fun startListening() {
        // 主路径：系统 SpeechRecognizer，不调用 AI、不计 AI 额度。
        errorText = ""
        if (isTranscribing) return
        if (isListening) {
            // 立刻复位界面：服务收尾慢/不回调时也不能卡在「正在聆听」
            isListening = false
            voiceRecognizer?.stop()
            return
        }
        if (voiceEngine == "cloud") {
            // 用户在设置里选了云端转写（同 AI 管家），直接录音转写，
            // 不再先试系统语音失败一轮。服务商无转写接口时不录音白等。
            scope.launch {
                val route = QingJiRepository.getInstance(context).speechRoute()
                if (route == null ||
                    route == com.qingji.app.data.local.entity.SpeechRoute.NONE
                ) {
                    errorText =
                        sNow("当前 AI 服务商没有语音转写接口，请直接手打，或换一个服务商。")
                } else startAiTranscribe()
            }
            return
        }
        if (AiTranscribeFallbackRules.shouldAutoTranscribe(
                systemAvailable = canRecognize, allServicesFailed = false
            )
        ) {
            // 没有系统语音：自动改 AI 转写录音（提示耗额度，可不再提示）。
            com.qingji.app.util.AppErrorLog.record(
                "语音识别", "系统识别不可用，自动改 AI 转写 " + voiceDiagnosticSummary(context), null
            )
            aiFallbackPending = true
            return
        }
        sessionBaseText = recognizedText.trim()
        userEditedDuringListening = false
        val recognizer = voiceRecognizer ?: InAppVoiceRecognizer(
            context = context,
            onReady = { isListening = true; errorText = "" },
            onPartial = { partial ->
                if (!userEditedDuringListening) {
                    recognizedText = if (sessionBaseText.isBlank()) partial
                        else sessionBaseText + " " + partial
                }
            },
            onResult = { text ->
                isListening = false
                if (!userEditedDuringListening && text.isNotBlank()) {
                    recognizedText = if (sessionBaseText.isBlank()) text
                        else sessionBaseText + " " + text
                }
            },
            onError = { error ->
                isListening = false
                // 已授权还收到权限错误码是服务误报（已在识别器里重试/换服务，
                // 走到这里只剩已有 partial 的终局），不许再提示去开权限。
                val micGranted = context.checkSelfPermission(
                    Manifest.permission.RECORD_AUDIO
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                errorText = sNow(
                    if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS && micGranted)
                        "没听清，再说一遍试试"
                    else VoiceRecognitionRules.errorMessageKey(error)
                )
            },
            onUnavailable = { error ->
                isListening = false
                com.qingji.app.util.AppErrorLog.record(
                    "语音识别",
                    "全部系统候选失败 error=$error，自动改 AI 转写 " +
                        voiceDiagnosticSummary(context), null
                )
                if (AiTranscribeFallbackRules.shouldAutoTranscribe(
                        systemAvailable = true, allServicesFailed = true
                    )
                ) aiFallbackPending = true
                else errorText =
                    sNow("当前手机没有可用的系统语音识别服务，你可以直接输入文字。")
            },
            onLevel = { voiceLevel = it }
        ).also { voiceRecognizer = it }
        isListening = true
        recognizer.start(language = "zh-CN", partialResults = false)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            if (pendingAiTranscribe) startAiTranscribe() else startListening()
        } else errorText = sNow("需要麦克风权限才能语音输入，也可以直接在下面手打")
        pendingAiTranscribe = false
    }
    // 麦克风按需申请：没授权时先说明用途，确认后才弹系统框；已授权直接开始听。
    var showMicRationale by remember { mutableStateOf(false) }
    val voiceContext = LocalContext.current
    if (showMicRationale) {
        PermissionRationaleDialog(
            title = "用麦克风说一句",
            body = if (pendingAiTranscribe || voiceEngine == "cloud" || !canRecognize) "录音会发给你配置的 AI 服务商转成文字，会消耗 AI 调用额度，轻记不保存录音。不授权也可以直接在下面手打。" else "只在你点录音按钮说话时用麦克风，由手机系统转成文字，通常不消耗 AI 额度，轻记不保存录音。不授权也可以直接在下面手打。",
            onDismiss = { showMicRationale = false },
            onConfirm = {
                showMicRationale = false
                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ScreenBackground)
    ) {
        PageTopBar(title = s("语音记录"), onBack = onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .qingJiVerticalScrollWithEdgeFade()
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(18.dp))
            HintBox(
                text = if (voiceEngine == "cloud") s("已在设置里选云端转写：录音发给你配置的 AI 服务商转成文字，会消耗 AI 调用额度；食物拆解也使用 AI。")
                else if (canRecognize) s("说话转文字由手机系统完成，通常不消耗 AI 额度；食物拆解才使用 AI。")
                else s("这台手机没有系统语音，点开始说话会自动用 AI 转写，会消耗 AI 调用额度；食物拆解也使用 AI。")
            )
            Spacer(Modifier.height(12.dp))

            SectionCard {
                Text(text = s("说一句吃了什么"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Spacer(Modifier.height(12.dp))

                // 一个大大的录音按钮，点一下就开始听
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize(spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMediumLow
                        ))
                        .height(if (isListening || isTranscribing) 112.dp else 96.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isListening) QingJiGreenLight else PageBackground)
                        .clickable {
                            val granted = androidx.core.content.ContextCompat.checkSelfPermission(
                                voiceContext, Manifest.permission.RECORD_AUDIO
                            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                            pendingAiTranscribe = voiceEngine == "cloud"
                            if (aiRecording) {
                                // AI 录音中点大按钮 = 停录音去转写
                                voiceRecorder?.stop()?.let { transcribe(it) }
                                    ?: run { isListening = false; aiRecording = false }
                            } else if (granted) startListening() else showMicRationale = true
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (isListening || isTranscribing) {
                        VoiceRecordingCapsuleContent(
                            phase = if (isTranscribing) VoiceCapsulePhase.Transcribing
                                else VoiceCapsulePhase.Listening,
                            level = voiceLevel,
                            elapsedSeconds = voiceElapsedSeconds,
                            onStop = {
                                if (aiRecording) {
                                    voiceRecorder?.stop()?.let { transcribe(it) }
                                        ?: run { isListening = false; aiRecording = false }
                                } else {
                                    isListening = false
                                    voiceRecognizer?.stop()
                                }
                            }
                        )
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = s("点击开始说话"),
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Medium,
                                color = TextPrimary
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = s("例如：中午吃了米饭、番茄炒蛋和一碗汤"),
                                fontSize = 11.sp,
                                color = TextSecondary
                            )
                        }
                    }
                }

                if (showAiFallbackHint && !aiFallbackHintDismissed) {
                    AiTranscribeFallbackDialog(
                        onConfirm = { showAiFallbackHint = false },
                        onDismissForever = {
                            showAiFallbackHint = false
                            scope.launch {
                                SettingsStore.set(
                                    context,
                                    SettingsKeys.AI_TRANSCRIBE_FALLBACK_HINT_DISMISSED,
                                    true
                                )
                            }
                        }
                    )
                }
                Spacer(Modifier.height(12.dp))
                LabeledTextField(
                    label = s("识别出来的文字（可以手改）"),
                    value = recognizedText,
                    onValueChange = { recognizedText = it; if (isListening) userEditedDuringListening = true },
                    hint = s("也可以直接在这里打字"),
                    singleLine = false,
                    minLines = 2
                )
                Spacer(Modifier.height(12.dp))
                Text(text = s("记到哪一餐"), fontSize = 13.sp, color = TextSecondary)
                Spacer(Modifier.height(6.dp))
                MealSelector(selected = mealType, onSelect = { mealType = it })
                Spacer(Modifier.height(12.dp))
                RecordDateRow(date = recordDate, onClick = { showDatePicker = true })
                Spacer(Modifier.height(12.dp))
                PrimaryButton(
                    text = if (isLoading) s("提交中…") else s("用 AI 拆成食物条目"),
                    enabled = !isLoading && !busy && recognizedText.isNotBlank(),
                    onClick = {
                        if (!vm.beginRecognition()) return@PrimaryButton
                        val text = recognizedText.trim()
                        val date = recordDate
                        val meal = mealType
                        val requestId = java.util.UUID.randomUUID().toString()
                        isLoading = true
                        errorText = ""
                        scope.launch {
                            vm.submitTextTask(
                                kind = "VOICE",
                                text = text,
                                date = date,
                                mealType = meal,
                                requestId = requestId
                            ).fold(
                                onSuccess = { task ->
                                    isLoading = false
                                    vm.endRecognition()
                                    onSubmitted(date, task.id)
                                },
                                onFailure = { e ->
                                    isLoading = false
                                    vm.endRecognition()
                                    errorText = com.qingji.app.util.UserErrorMessage.ai(e, "提交识别失败，这次没有写入记录。稍后重试")
                                }
                            )
                        }
                    }
                )
                Spacer(Modifier.height(6.dp))
                Text(s("开始识别后先在本页等待，可先离开后台继续，完成后确认再保存"), fontSize = 11.sp, color = TextSecondary)
            }

            Spacer(Modifier.height(12.dp))


            if (errorText.isNotBlank()) {
                // 「这台手机不支持语音」不是错误，是设备能力问题——用中性提示别吓人
                HintBox(
                    text = errorText,
                    isError = !(noVoiceOnDevice || errorText.startsWith(sNow("当前手机没有可用的系统语音识别服务")))
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = s("去设置 AI 服务 →"),
                    fontSize = 13.sp,
                    color = QingJiGreen,
                    modifier = Modifier.clickable { onOpenAiConfig() }.padding(4.dp)
                )
            }

            // 断网 / 没配 AI 时的出口：拿着文字去手动搜索
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(SurfaceElevated)
                    .clickable { onFallback() }
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = s("不用 AI，去手动搜索记这一笔"),
                    fontSize = 13.sp,
                    color = QingJiGreenDark
                )
            }



            Spacer(Modifier.height(24.dp))
        }
    }

    // v3.5.0：日期/时/分三列滚轮（复用运动模块组件，最多回看最近 7 天）
    if (showDatePicker) {
        com.qingji.app.ui.components.ExerciseDateTimeWheelSheet(
            initial = recordDate.atTime(12, 0),
            onConfirm = { recordDate = it.toLocalDate() },
            onDismiss = { showDatePicker = false }
        )
    }
}
