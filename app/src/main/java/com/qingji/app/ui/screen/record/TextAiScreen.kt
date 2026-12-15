package com.qingji.app.ui.screen.record

import com.qingji.app.domain.AppClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qingji.app.data.repository.QingJiRepository
import com.qingji.app.data.remote.RecognitionPerf
import com.qingji.app.domain.MealRules
import com.qingji.app.ui.components.HintBox
import com.qingji.app.ui.components.LabeledTextField
import com.qingji.app.ui.components.MealSelector
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.components.PrimaryButton
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.viewmodel.TextAiViewModel
import kotlinx.coroutines.launch
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.i18n.sNow

/**
 * ============================================================
 * 文字 AI 记录（M3.1）
 * ------------------------------------------------------------
 * 识别结果的编辑区抽到了 RecordConfirm.kt，和图片、语音共用一套。
 * 这里只负责：收输入 → 发请求 → 把结果交给公共列表 → 保存。
 * ============================================================
 */
@Composable
fun TextAiScreen(
    onBack: () -> Unit,
    onOpenAiConfig: () -> Unit,
    /** 阶段 D：AI 管家「去记一笔」深链带入的原始描述；只预填输入框，不直接写库。 */
    initialInput: String = "",
    prefillToken: String = "",
    /** P1-4：餐次卡带入的日期/餐次（空 = 今天+按钟点猜，旧入口行为不变） */
    initialDate: java.time.LocalDate? = null,
    initialMealType: String = "",
    vm: TextAiViewModel = viewModel()
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var input by remember { mutableStateOf(initialInput) }
    var mealType by remember { mutableStateOf(initialMealType.takeIf { MealRules.isValid(it) } ?: MealRules.guess()) }
    var isLoading by remember { mutableStateOf(false) }
    val busy by vm.busy.collectAsState()
    // 后台识别：退出本页也继续，回来消费结果（见 BackgroundRecognition）
    val bgState by com.qingji.app.notify.BackgroundRecognition.state.collectAsState()
    val bgRunning = bgState is com.qingji.app.notify.BackgroundRecognition.State.Running &&
        (bgState as com.qingji.app.notify.BackgroundRecognition.State.Running).kind ==
        com.qingji.app.notify.BackgroundRecognition.Kind.TEXT
    var errorText by remember { mutableStateOf("") }
    var advice by remember { mutableStateOf("") }
    var needClarify by remember { mutableStateOf(false) }
    val items = remember { mutableStateListOf<EditableItem>() }
    // v3.5.0：记到哪一天可选（默认今天），复用运动模块那套日期/时/分三列滚轮
    var recordDate by remember { mutableStateOf(initialDate ?: AppClock.today()) }
    var showDatePicker by remember { mutableStateOf(false) }

    // 后台识别完成（可能是在别的界面/后台跑完的）：回来就把候选条目填上
    androidx.compose.runtime.LaunchedEffect(bgState) {
        when (val done = com.qingji.app.notify.BackgroundRecognition.consume(
            com.qingji.app.notify.BackgroundRecognition.Kind.TEXT)) {
            is com.qingji.app.notify.BackgroundRecognition.State.Done -> {
                isLoading = false
                vm.endRecognition()
                items.clear()
                items.addAll(done.result.toEditableItems())
                if (!MealRules.isValid(initialMealType)) mealType = done.result.mealType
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

    androidx.compose.runtime.LaunchedEffect(prefillToken) {
        if (prefillToken.isBlank()) return@LaunchedEffect
        val prefill = com.qingji.app.domain.ai.AiRecordPrefillStore.take(prefillToken) ?: return@LaunchedEffect
        items.clear()
        items.addAll(prefillEditableItems(prefill.items))
        mealType = prefill.mealType
        runCatching { java.time.LocalDate.parse(prefill.date) }.getOrNull()?.let { recordDate = it }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PageBackground)
    ) {
        PageTopBar(title = s("文字 AI 记录"), onBack = onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(14.dp))

            SectionCard {
                Text(
                    text = s("说说你吃了什么"),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Spacer(Modifier.height(8.dp))
                LabeledTextField(
                    label = "",
                    value = input,
                    onValueChange = { input = it },
                    hint = s("例如：早上一碗白粥、一个水煮蛋、一杯牛奶"),
                    singleLine = false,
                    minLines = 3
                )
                Spacer(Modifier.height(12.dp))
                Text(text = s("记到哪一餐"), fontSize = 13.sp, color = TextSecondary)
                Spacer(Modifier.height(6.dp))
                MealSelector(selected = mealType, onSelect = { mealType = it })
                Spacer(Modifier.height(12.dp))
                RecordDateRow(date = recordDate, onClick = { showDatePicker = true })
                Spacer(Modifier.height(12.dp))
                PrimaryButton(
                    text = if (isLoading || bgRunning) s("识别中…") else s("开始识别"),
                    enabled = !isLoading && !busy && !bgRunning && input.isNotBlank(),
                    onClick = {
                        if (!vm.beginRecognition()) return@PrimaryButton
                        val perfId = com.qingji.app.data.remote.RecognitionPerf.start("text")
                        val text = input.trim()
                        val date = recordDate
                        isLoading = true
                        errorText = ""
                        com.qingji.app.data.remote.RecognitionPerf.stage(perfId, "request")
                        // 挂应用级后台作用域：退出本页/切后台都继续，完成后通知+回来填候选
                        val started = com.qingji.app.notify.BackgroundRecognition.start(
                            context, com.qingji.app.notify.BackgroundRecognition.Kind.TEXT
                        ) {
                            vm.recognize(text, date, perfId).also { result ->
                                result.fold(
                                    onSuccess = { com.qingji.app.data.remote.RecognitionPerf.finish(perfId, it.items.size) },
                                    onFailure = { com.qingji.app.util.AppErrorLog.record("文字识别", it.message, it); com.qingji.app.data.remote.RecognitionPerf.finish(perfId, -1, "recognize_failed") }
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
                    Text(s("取消"), fontSize = 12.sp, color = com.qingji.app.ui.theme.QingJiGreen,
                        modifier = Modifier.clickable {
                            com.qingji.app.notify.BackgroundRecognition.cancel()
                            vm.cancelRecognition(); isLoading = false
                        })
                    Text(s("退出本页也会继续识别，完成后通知你"), fontSize = 11.sp, color = TextSecondary)
                }
            }

            Spacer(Modifier.height(12.dp))

            if (errorText.isNotBlank()) {
                HintBox(text = errorText, isError = true)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = s("去设置 AI 服务 →"),
                    fontSize = 13.sp,
                    color = QingJiGreen,
                    modifier = Modifier
                        .clickable { onOpenAiConfig() }
                        .padding(4.dp)
                )
                Spacer(Modifier.height(8.dp))
            }

            if (advice.isNotBlank()) {
                HintBox(
                    text = (if (needClarify) s("⚠ 信息不足：") else s("AI 建议：")) + advice,
                    isError = needClarify
                )
                Spacer(Modifier.height(12.dp))
            }

            if (items.isNotEmpty()) {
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
                            val logs = items.toFoodLogs(mealType, "text", date = recordDate)
                            if (logs.isEmpty()) {
                                errorText = sNow("每条都要有名字，克数要大于 0")
                            } else {
                                vm.save(logs, items.nameCorrections())
                                onBack()
                            }
                        }
                    }
                )
            } else {
                HintBox(text = s("识别出来的每一条都能改名称、改克数、删掉，确认无误再保存。"))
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
