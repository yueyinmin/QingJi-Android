package com.qingji.app.ui.screen.record

import com.qingji.app.util.logFailure

import com.qingji.app.domain.AppClock
import android.Manifest
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import com.qingji.app.ui.components.HintBox
import com.qingji.app.ui.components.InAppVoiceRecognizer
import com.qingji.app.ui.components.VoiceRecognitionRules
import com.qingji.app.ui.components.systemVoiceIntent
import com.qingji.app.ui.components.LabeledTextField
import com.qingji.app.ui.components.MealSelector
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.components.PermissionRationaleDialog
import com.qingji.app.ui.components.PrimaryButton
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.PageBackground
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
 * 用安卓系统自带的 SpeechRecognizer：把话转成文字这一步**完全免费、
 * 不花 API 额度、也不需要联网权限之外的东西**。转出来的文字再走
 * 文字 AI 的拆条流程（M3.1），或直接手动搜索（断网降级）。
 *
 * 系统语音识别在部分国产 ROM 上可能被裁掉，页面会给出中文提示，
 * 并保留「直接手打」的输入框，不会让人卡住。
 * ============================================================
 */
@Composable
fun VoiceRecordScreen(
    onBack: () -> Unit,
    onFallback: () -> Unit,
    onOpenAiConfig: () -> Unit,
    vm: TextAiViewModel = viewModel()
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var recognizedText by remember { mutableStateOf("") }
    var isListening by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    val busy by vm.busy.collectAsState()
    // 后台识别：退出本页也继续，回来消费结果（见 BackgroundRecognition）
    val bgState by com.qingji.app.notify.BackgroundRecognition.state.collectAsState()
    val bgRunning = bgState is com.qingji.app.notify.BackgroundRecognition.State.Running &&
        (bgState as com.qingji.app.notify.BackgroundRecognition.State.Running).kind ==
        com.qingji.app.notify.BackgroundRecognition.Kind.VOICE
    var errorText by remember { mutableStateOf("") }
    // AI 专项：以前语音页完全不接 advice，低置信度 / 异常说明在这儿是哑的。
    // 文字页和图片页都有，补齐同一套状态，仍只显示一条、不堆叠。
    var advice by remember { mutableStateOf("") }
    var needClarify by remember { mutableStateOf(false) }
    var mealType by remember { mutableStateOf(MealRules.guess()) }
    val items = remember { mutableStateListOf<EditableItem>() }
    // v3.5.0：记到哪一天可选（默认今天），复用日期/时/分三列滚轮
    var recordDate by remember { mutableStateOf(AppClock.today()) }
    var showDatePicker by remember { mutableStateOf(false) }

    androidx.compose.runtime.LaunchedEffect(bgState) {
        when (val done = com.qingji.app.notify.BackgroundRecognition.consume(
            com.qingji.app.notify.BackgroundRecognition.Kind.VOICE)) {
            is com.qingji.app.notify.BackgroundRecognition.State.Done -> {
                isLoading = false
                vm.endRecognition()
                items.clear()
                items.addAll(done.result.toEditableItems())
                mealType = done.result.mealType
                advice = done.result.advice
                needClarify = done.result.needClarify
            }
            is com.qingji.app.notify.BackgroundRecognition.State.Failed -> {
                isLoading = false
                vm.endRecognition()
                errorText = done.message
            }
            else -> Unit
        }
    }

    // 有些手机（尤其没装谷歌/厂商语音服务的）根本起不来 SpeechRecognizer。
    // 先问一句能不能用，不能用就走系统识别界面兜底。
    val canRecognize = remember { SpeechRecognizer.isRecognitionAvailable(context) }
    // 设备本身就不支持语音：进页面就明说，别让人点了按钮才看到红字
    val noVoiceOnDevice = !canRecognize
    // 应用内识别逐个尝试已注册服务：默认服务（如 Google）在国内连不上/
    // 不支持中文时会启动即报错，换厂商服务或去语言重试；全失败再兜底系统界面。
    var voiceRecognizer by remember { mutableStateOf<InAppVoiceRecognizer?>(null) }

    // 兜底：调系统的「语音输入」界面，它通常会弹一个对话框让你说话
    val systemVoiceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        isListening = false
        val text = result.data
            ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull()
        if (!text.isNullOrBlank()) {
            recognizedText = text
            errorText = ""
        } else if (VoiceRecognitionRules.isSystemUiErrorResult(result.resultCode)) {
            // 系统语音界面内部失败：明说并记日志，不再静默无反应
            com.qingji.app.util.AppErrorLog.record(
                "语音识别", "语音记录系统语音界面返回错误码 ${result.resultCode}", null
            )
            errorText = sNow("系统语音服务没识别成功，可以直接在下面手打")
        } else if (result.resultCode == android.app.Activity.RESULT_OK) {
            errorText = sNow("没听清，可以直接在下面手打")
        }
    }

    DisposableEffect(Unit) {
        onDispose { voiceRecognizer?.destroy() }
    }

    fun launchSystemVoice() {
        runCatching { systemVoiceLauncher.launch(systemVoiceIntent(sNow("说说你吃了什么"))) }
            .logFailure("语音记录").onFailure {
                isListening = false
                errorText = sNow("这台手机连系统的语音输入界面都没有，直接在下面打字就行，效果一样")
            }
    }

    fun startListening() {
        errorText = ""

        // 没有可用的语音服务 → 交给系统自带的识别界面
        if (!canRecognize) {
            launchSystemVoice()
            return
        }

        val recognizer = voiceRecognizer ?: InAppVoiceRecognizer(
            context = context,
            onReady = {
                isListening = true
                errorText = ""
            },
            onPartial = { recognizedText = it },
            onResult = { text ->
                isListening = false
                if (text.isNotBlank()) recognizedText = text
            },
            onError = { error ->
                isListening = false
                errorText = sNow(VoiceRecognitionRules.errorMessageKey(error))
            },
            onUnavailable = {
                // 全部已注册服务都启动失败：兜底系统语音界面，别直接判不可用
                isListening = false
                launchSystemVoice()
            }
        ).also { voiceRecognizer = it }
        recognizer.start(language = "zh-CN", partialResults = true)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startListening() else errorText = sNow("需要麦克风权限才能语音输入，也可以直接在下面手打")
    }
    // 麦克风按需申请：没授权时先说明用途，确认后才弹系统框；已授权直接开始听。
    var showMicRationale by remember { mutableStateOf(false) }
    val voiceContext = LocalContext.current
    if (showMicRationale) {
        PermissionRationaleDialog(
            title = "用麦克风说一句",
            body = "只在你点录音按钮说话时用麦克风，由手机系统转成文字，轻记不保存录音。不授权也可以直接在下面手打，效果一样。",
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
            .background(PageBackground)
    ) {
        PageTopBar(title = s("语音记录"), onBack = onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(14.dp))
            HintBox(
                text = if (noVoiceOnDevice) {
                    s("这台手机不支持语音转文字（系统没装语音服务）。直接在下面打字，一样能记、一样能用 AI 拆条。")
                } else {
                    s("说话转文字由手机系统完成，免费、不花 AI 额度；拆条才用 AI。")
                }
            )
            Spacer(Modifier.height(12.dp))

            SectionCard {
                Text(text = s("说一句吃了什么"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Spacer(Modifier.height(12.dp))

                // 一个大大的录音按钮，点一下就开始听
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(96.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isListening) QingJiGreenLight else PageBackground)
                        .clickable {
                            val granted = androidx.core.content.ContextCompat.checkSelfPermission(
                                voiceContext, Manifest.permission.RECORD_AUDIO
                            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                            if (granted) startListening() else showMicRationale = true
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = if (isListening) s("● 正在听…") else s("🎤 点一下开始说"),
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (isListening) QingJiGreenDark else TextPrimary
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (isListening) s("说完停顿一下会自动结束") else s("例如：中午吃了米饭、番茄炒蛋和一碗汤"),
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                LabeledTextField(
                    label = s("识别出来的文字（可以手改）"),
                    value = recognizedText,
                    onValueChange = { recognizedText = it },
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
                    text = if (isLoading || bgRunning) s("拆条中…") else s("用 AI 拆成食物条目"),
                    enabled = !isLoading && !busy && !bgRunning && recognizedText.isNotBlank(),
                    onClick = {
                        if (!vm.beginRecognition()) return@PrimaryButton
                        val perfId = com.qingji.app.data.remote.RecognitionPerf.start("voice")
                        val text = recognizedText.trim()
                        val date = recordDate
                        isLoading = true
                        errorText = ""
                        advice = ""
                        com.qingji.app.data.remote.RecognitionPerf.stage(perfId, "request")
                        // 挂应用级后台作用域：退出本页/切后台都继续，完成后通知+回来填候选
                        val started = com.qingji.app.notify.BackgroundRecognition.start(
                            context, com.qingji.app.notify.BackgroundRecognition.Kind.VOICE
                        ) {
                            vm.recognize(text, date, perfId).also { result ->
                                result.fold(
                                    onSuccess = { com.qingji.app.data.remote.RecognitionPerf.finish(perfId, it.items.size) },
                                    onFailure = { com.qingji.app.util.AppErrorLog.record("语音识别", it.message, it); com.qingji.app.data.remote.RecognitionPerf.finish(perfId, -1, "recognize_failed") }
                                )
                            }
                        }
                        if (!started) {
                            isLoading = false
                            vm.endRecognition()
                            errorText = sNow("已有识别在后台进行，等它完成再试")
                        }
                    }
                )
                if (busy || bgRunning) {
                    Spacer(Modifier.height(6.dp))
                    Text(s("取消"), fontSize = 12.sp, color = QingJiGreenDark,
                        modifier = Modifier.clickable {
                            com.qingji.app.notify.BackgroundRecognition.cancel()
                            vm.cancelRecognition(); isLoading = false
                        })
                    Text(s("退出本页也会继续识别，完成后通知你"), fontSize = 11.sp, color = TextSecondary)
                }
            }

            Spacer(Modifier.height(12.dp))

            if (advice.isNotBlank()) {
                HintBox(text = (if (needClarify) s("⚠ 信息不足：") else "") + advice, isError = needClarify)
                Spacer(Modifier.height(8.dp))
            }
            if (errorText.isNotBlank()) {
                // 「这台手机不支持语音」不是错误，是设备能力问题——用中性提示别吓人
                HintBox(
                    text = errorText,
                    isError = !(noVoiceOnDevice || errorText.startsWith(sNow("这台手机连系统的语音输入界面")))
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

            if (items.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                FoodRefinePanel(
                    items = items,
                    refine = { text ->
                        QingJiRepository(context).refineFoodRecognition(
                            correctionText = text,
                            currentItems = items.toRefineRequestItems(),
                            baseRevision = items.refineBaseRevision(),
                            date = recordDate
                        )
                    },
                    onApply = { updated ->
                        items.clear()
                        items.addAll(updated)
                    },
                    refineGuard = vm.refineGuard
                )
                Spacer(Modifier.height(12.dp))
                EditableFoodList(
                    items = items,
                    onUpdate = { index, value -> items[index] = value },
                    onDelete = { index -> items.removeAt(index) },
                    onScale = { index, multiplier -> items[index] = items[index].withMultiplier(multiplier) }
                )
                Spacer(Modifier.height(6.dp))
                ConfirmSaveBar(
                    items = items,
                    onSave = {
                        scope.launch {
                            val logs = items.toFoodLogs(mealType, "voice", date = recordDate)
                            if (logs.isEmpty()) {
                                errorText = sNow("每条都要有名字，克数要大于 0")
                            } else {
                                vm.save(logs, items.nameCorrections())
                                onBack()
                            }
                        }
                    }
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
