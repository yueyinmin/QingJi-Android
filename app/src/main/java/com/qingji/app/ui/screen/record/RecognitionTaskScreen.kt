package com.qingji.app.ui.screen.record

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.qingji.app.data.local.entity.RecognitionCandidateStatus
import com.qingji.app.data.local.entity.RecognitionReviewStatus
import com.qingji.app.data.local.entity.RecognitionTaskStatus
import com.qingji.app.data.recognition.RecognitionCandidatePayload
import com.qingji.app.data.recognition.RecognitionImagePaths
import com.qingji.app.data.recognition.RecognitionSettingsJson
import com.qingji.app.domain.RecognitionRequestBuilder
import com.qingji.app.domain.RecognitionRequestBuilder.RecognitionSettings
import com.qingji.app.ui.components.ExportLogButton
import com.qingji.app.ui.components.HintBox
import com.qingji.app.ui.components.MealSelector
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.components.PrimaryButton
import com.qingji.app.ui.components.RecognitionOptionGroup
import com.qingji.app.ui.components.RecognitionToggleChip
import com.qingji.app.ui.components.SecondaryButton
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.DangerRed
import com.qingji.app.ui.theme.DividerColor
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.SurfaceInput
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.viewmodel.RecognitionTaskViewModel
import java.io.File

/**
 * 识别占位链路阶段 1：任务页。首页占位行点进来：
 * 识别中看原图/参数/取消，待确认逐张改/确认/放弃，失败看原因/重试/导出日志。
 * 候选编辑复用 EditableFoodList，识别参数复用 RecognitionOptionGroup，
 * 与相机识别设置、餐食详情重新识别同一套组件。
 */
@Composable
fun RecognitionTaskScreen(
    taskId: String,
    onBack: () -> Unit,
    onOpenAiConfig: () -> Unit = {}
) {
    val context = LocalContext.current
    val vm: RecognitionTaskViewModel = viewModel(
        factory = RecognitionTaskViewModel.Factory(
            context.applicationContext as android.app.Application, taskId
        )
    )
    val task by vm.task.collectAsState()
    val candidates by vm.candidates.collectAsState()
    val message by vm.message.collectAsState()

    var settings by remember { mutableStateOf(RecognitionSettings()) }
    // 只有一个文字入口：旧的特殊说明（settings.note）与补充一句（userHint）合并回显
    var note by remember { mutableStateOf("") }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var settingsLoaded by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showDismissConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(task?.id) {
        val current = task ?: return@LaunchedEffect
        if (!settingsLoaded) {
            val decoded = RecognitionSettingsJson.decode(current.settingsJson)
            settings = decoded
            note = RecognitionRequestBuilder.mergeNote(decoded.note, current.userHint)
            settingsLoaded = true
        }
    }

    // 待确认候选的本地编辑列表：id 集合或代次变化才重建，
    // 打字编辑只更新本地 + 落库，不被 Flow 回声覆盖。
    val pending = candidates.filter { it.reviewStatus == RecognitionCandidateStatus.PENDING }
    val handled = candidates.filter { it.reviewStatus != RecognitionCandidateStatus.PENDING }
    val items = remember { mutableStateListOf<EditableItem>() }
    val pendingSignature = pending.joinToString(",") { "${it.id}:${it.generation}" }
    LaunchedEffect(pendingSignature) {
        val currentIds = items.map { it.clientId }
        if (currentIds != pending.map { it.id }) {
            items.clear()
            items.addAll(
                pending.map {
                    RecognitionCandidatePayload.fromJson(it.editableJson).toEditableItem()
                }
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PageBackground)
    ) {
        PageTopBar(title = s("识别任务"), onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(14.dp))
            val current = task
            if (current == null) {
                Text(s("任务不存在或已被删除"), fontSize = 14.sp, color = TextSecondary)
                Spacer(Modifier.height(24.dp))
                return@Column
            }

            // 状态小字（占位行 v2 同口径：弱化、无彩色胶囊，失败才标红）
            val statusText = when (current.executionStatus) {
                RecognitionTaskStatus.QUEUED -> s("排队中")
                RecognitionTaskStatus.RUNNING -> s("识别中…")
                RecognitionTaskStatus.FAILED -> s("识别失败")
                RecognitionTaskStatus.CANCELLED -> s("已取消")
                else -> when (current.reviewStatus) {
                    RecognitionReviewStatus.PARTIAL -> s("部分待确认")
                    RecognitionReviewStatus.COMPLETED -> s("已全部处理")
                    RecognitionReviewStatus.DISMISSED -> s("已放弃")
                    else -> s("待确认")
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = when (current.kind) {
                        "TEXT" -> s("文字识别")
                        "VOICE" -> s("语音识别")
                        else -> s("图片识别") + if (current.photoCount > 1) {
                            " · ${current.photoCount} " + s("张")
                        } else ""
                    },
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = statusText,
                    fontSize = 12.sp,
                    color = if (current.executionStatus == RecognitionTaskStatus.FAILED) {
                        DangerRed
                    } else {
                        TextSecondary
                    }
                )
            }
            Spacer(Modifier.height(12.dp))

            // 原图（留档图优先，上传图兜底）
            val refs = RecognitionImagePaths.decode(current.imagePathsJson)
            if (refs.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    refs.forEach { ref ->
                        val model = File(ref.archivePath).takeIf { it.exists() }
                            ?: File(ref.uploadPath).takeIf { it.exists() }
                        if (model != null) {
                            AsyncImage(
                                model = model,
                                contentDescription = s("识别依据的照片"),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(150.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(PageBackground)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }

            // 文字原文 / 语音转写：完整回显，确认/重试都以这份输入为准
            if ((current.kind == "TEXT" || current.kind == "VOICE") &&
                !current.textInput.isNullOrBlank()
            ) {
                SectionCard {
                    Text(
                        text = if (current.kind == "VOICE") s("语音转写") else s("识别原文"),
                        fontSize = 13.sp,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = current.textInput.orEmpty(),
                        fontSize = 14.sp,
                        color = TextPrimary
                    )
                }
                Spacer(Modifier.height(12.dp))
            }

            if (message.isNotBlank()) {
                HintBox(text = message)
                Spacer(Modifier.height(12.dp))
            }

            when (current.executionStatus) {
                RecognitionTaskStatus.QUEUED, RecognitionTaskStatus.RUNNING -> {
                    HintBox(text = s("退出本页也会继续识别，完成后在首页确认"))
                    Spacer(Modifier.height(12.dp))
                    SecondaryButton(text = s("取消识别"), onClick = { vm.cancelTask() })
                    Spacer(Modifier.height(12.dp))
                }
                RecognitionTaskStatus.FAILED -> {
                    HintBox(
                        text = current.lastErrorMessage ?: s("识别失败，请重试"),
                        isError = true
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text(
                            text = s("去设置 AI 服务 →"),
                            fontSize = 13.sp,
                            color = QingJiGreen,
                            modifier = Modifier.clickable { onOpenAiConfig() }.padding(4.dp)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    ExportLogButton()
                    Spacer(Modifier.height(12.dp))
                }
                RecognitionTaskStatus.CANCELLED -> {
                    HintBox(text = s("已取消，输入还在，可以重新识别"))
                    Spacer(Modifier.height(12.dp))
                }
                else -> Unit
            }

            if (current.advice.isNotBlank()) {
                HintBox(
                    text = (if (current.needClarify && items.isEmpty()) s("⚠ 信息不足：") else s("AI 说明：")) +
                        current.advice,
                    isError = current.needClarify && items.isEmpty()
                )
                Spacer(Modifier.height(12.dp))
            }

            // 待确认候选：逐张编辑/确认/放弃；已处理只留一行记录
            if (items.isNotEmpty()) {
                EditableFoodList(
                    items = items,
                    onUpdate = { index, value ->
                        items[index] = value
                        vm.updateCandidate(value)
                    },
                    onDelete = { index -> vm.discardCandidate(items[index].clientId) },
                    onScale = { index, multiplier ->
                        val updated = items[index].withMultiplier(multiplier)
                        items[index] = updated
                        vm.updateCandidate(updated)
                    }
                )
                Spacer(Modifier.height(4.dp))
                items.forEach { item ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = item.name.ifBlank { s("未命名食物") },
                            fontSize = 13.sp,
                            color = TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = s("放弃"),
                            fontSize = 13.sp,
                            color = TextSecondary,
                            modifier = Modifier
                                .clickable { vm.discardCandidate(item.clientId) }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                        Text(
                            text = s("确认记录"),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = QingJiGreenDark,
                            modifier = Modifier
                                .clickable { vm.confirmCandidate(item.clientId) }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                ConfirmSaveBar(
                    items = items,
                    onSave = { vm.confirmAll() },
                    hint = s("确认后才写入记录，未确认不计入统计")
                )
                Spacer(Modifier.height(12.dp))
            }

            if (handled.isNotEmpty()) {
                SectionCard {
                    handled.forEachIndexed { index, candidate ->
                        if (index > 0) {
                            Box(
                                Modifier.fillMaxWidth().height(1.dp).background(DividerColor)
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                        val payload = RecognitionCandidatePayload.fromJson(candidate.editableJson)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = payload.name.ifBlank { s("未命名食物") },
                                fontSize = 13.sp,
                                color = TextSecondary,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = if (candidate.reviewStatus ==
                                    RecognitionCandidateStatus.CONFIRMED
                                ) s("已记录") else s("已放弃"),
                                fontSize = 12.sp,
                                color = TextSecondary
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
                Spacer(Modifier.height(12.dp))
            }

            // 餐次/日期：确认时以当前值为准，识别中也可改
            SectionCard {
                Text(s("记到哪一餐"), fontSize = 13.sp, color = TextSecondary)
                Spacer(Modifier.height(6.dp))
                MealSelector(
                    selected = current.mealType,
                    onSelect = { vm.updateMealSlot(it, current.mealDate) }
                )
                Spacer(Modifier.height(12.dp))
                RecordDateRow(date = current.mealDate, onClick = { showDatePicker = true })
            }
            Spacer(Modifier.height(12.dp))

            // 识别参数收进底部弹窗（与相机识别设置同一套参数组件）：
            // 任务页只留入口行 + 已选摘要，确认流程一屏看完，不再滚两屏。
            if (current.executionStatus != RecognitionTaskStatus.RUNNING &&
                current.executionStatus != RecognitionTaskStatus.QUEUED
            ) {
                val retryLabel = when (current.executionStatus) {
                    RecognitionTaskStatus.FAILED -> s("重试识别")
                    RecognitionTaskStatus.CANCELLED -> s("重新识别")
                    else -> s("按新参数重新识别")
                }
                val summary = recognitionSettingsSummary(settings, note)
                SectionCard(modifier = Modifier.clickable { showSettingsSheet = true }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                s("识别设置"),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = summary.ifBlank {
                                    s("默认参数 · 点开调整口味偏好")
                                },
                                fontSize = 13.sp,
                                color = if (summary.isBlank()) {
                                    TextSecondary
                                } else {
                                    QingJiGreenDark
                                }
                            )
                        }
                        Text("›", fontSize = 18.sp, color = TextSecondary)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.dp, QingJiGreen, RoundedCornerShape(12.dp))
                        .clickable {
                            vm.retry(settings.copy(note = ""), note.trim())
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        retryLabel,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = QingJiGreenDark
                    )
                }
                // 重新拆分是多道菜才用的次要入口：文字入口，不再占整宽按钮。
                if (current.kind == "IMAGE" &&
                    current.executionStatus == RecognitionTaskStatus.SUCCEEDED
                ) {
                    Text(
                        text = s("多道菜才用：重新拆分"),
                        fontSize = 13.sp,
                        color = TextSecondary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                vm.retry(
                                    settings.copy(note = ""), note.trim(),
                                    reSplit = true
                                )
                            }
                            .padding(vertical = 10.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
                if (items.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        s("重新识别只替换尚未确认的候选，已记录的不受影响"),
                        fontSize = 11.sp,
                        color = TextSecondary,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
                Spacer(Modifier.height(12.dp))

                if (showSettingsSheet) {
                    RecognitionSettingsSheet(
                        settings = settings,
                        note = note,
                        retryLabel = retryLabel,
                        onSettingsChange = { settings = it },
                        onNoteChange = { note = it },
                        onReset = {
                            settings = RecognitionSettings()
                            note = ""
                        },
                        onRetry = {
                            showSettingsSheet = false
                            vm.retry(settings.copy(note = ""), note.trim())
                        },
                        onDismiss = { showSettingsSheet = false }
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                if (items.isNotEmpty()) {
                    Text(
                        text = s("放弃未确认"),
                        fontSize = 13.sp,
                        color = TextSecondary,
                        modifier = Modifier
                            .clickable { showDismissConfirm = true }
                            .padding(4.dp)
                    )
                }
                Text(
                    text = s("删除任务"),
                    fontSize = 13.sp,
                    color = DangerRed,
                    modifier = Modifier
                        .clickable { showDeleteConfirm = true }
                        .padding(4.dp)
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showDatePicker) {
        val current = task
        if (current != null) {
            com.qingji.app.ui.components.ExerciseDateTimeWheelSheet(
                initial = current.mealDate.atTime(12, 0),
                onConfirm = { vm.updateMealSlot(current.mealType, it.toLocalDate()) },
                onDismiss = { showDatePicker = false }
            )
        }
    }
    if (showDismissConfirm) {
        AlertDialog(
            onDismissRequest = { showDismissConfirm = false },
            title = { Text(s("放弃未确认的候选？")) },
            text = { Text(s("已记录的餐食不受影响，未确认的候选将不再显示。")) },
            confirmButton = {
                TextButton(onClick = {
                    showDismissConfirm = false
                    vm.dismissTask(onBack)
                }) { Text(s("放弃")) }
            },
            dismissButton = {
                TextButton(onClick = { showDismissConfirm = false }) { Text(s("取消")) }
            }
        )
    }
    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(s("删除这个识别任务？")) },
            text = { Text(s("任务和未确认候选会被删除，已记录的餐食不受影响。")) },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    vm.deleteTask(onBack)
                }) { Text(s("删除")) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text(s("取消")) }
            }
        )
    }
}


/** 入口行摘要：已选参数一眼可见，没选返回空串由入口行显示默认文案。 */
@Composable
private fun recognitionSettingsSummary(
    settings: RecognitionSettings,
    note: String
): String {
    val parts = mutableListOf<String>()
    if (settings.deep) parts += s("深度识别")
    settings.sugar?.let { parts += s("含糖量") + s(it) }
    settings.oil?.let { parts += s("含油量") + s(it) }
    settings.salt?.let { parts += s("含盐量") + s(it) }
    settings.cooking?.let { parts += s(it) }
    settings.sauce?.let { parts += if (it) s("加酱料") else s("不加酱料") }
    settings.state?.let { parts += s(it) }
    if (settings.noSideDishes) parts += s("不吃配菜")
    if (settings.rinsed) parts += s("已过水")
    if (note.isNotBlank()) parts += s("有补充说明")
    return parts.joinToString(" · ")
}

/**
 * 识别设置底部弹窗：一个补充说明 + 全部口味偏好，底部重置/重新识别常驻。
 * 关弹窗不触发识别，改动只留在任务页状态里，点重新识别才生效；
 * 已确认记录不受重新识别影响（现有代次规则不变）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecognitionSettingsSheet(
    settings: RecognitionSettings,
    note: String,
    retryLabel: String,
    onSettingsChange: (RecognitionSettings) -> Unit,
    onNoteChange: (String) -> Unit,
    onReset: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = CardWhite,
        contentColor = TextPrimary,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 10.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(DividerColor)
            )
        }
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.85f)
                .padding(horizontal = 20.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    s("识别设置"),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = s("关闭"),
                    tint = TextSecondary,
                    modifier = Modifier
                        .size(36.dp)
                        .clickable { onDismiss() }
                        .padding(6.dp)
                )
            }
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
            ) {
                Spacer(Modifier.height(14.dp))
                Text(
                    s("补充说明（可选）"),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = note,
                    onValueChange = onNoteChange,
                    placeholder = {
                        Text(s("如：不吃配菜、已过水…"), fontSize = 13.sp)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    shape = RoundedCornerShape(8.dp),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = SurfaceInput,
                        unfocusedContainerColor = SurfaceInput,
                        focusedIndicatorColor = QingJiGreen,
                        unfocusedIndicatorColor = DividerColor,
                        cursorColor = QingJiGreen
                    )
                )
                Spacer(Modifier.height(12.dp))
                // 快捷词点一下填入补充说明（可再改），不再与开关重复表达同一件事；
                // 旧任务已开的开关点一次即关掉并清掉文字。
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf("不吃配菜", "已过水", "少饭").forEach { word ->
                        val switchOn = when (word) {
                            "不吃配菜" -> settings.noSideDishes
                            "已过水" -> settings.rinsed
                            else -> false
                        }
                        RecognitionToggleChip(
                            s(word),
                            note.contains(word) || switchOn,
                            Modifier.weight(1f)
                        ) {
                            if (switchOn) {
                                onSettingsChange(
                                    when (word) {
                                        "不吃配菜" -> settings.copy(noSideDishes = false)
                                        else -> settings.copy(rinsed = false)
                                    }
                                )
                            }
                            onNoteChange(
                                RecognitionRequestBuilder.toggleQuickWord(note, word)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            s("深度识别"),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Text(s("更准确但识别更慢"), fontSize = 12.sp, color = TextSecondary)
                    }
                    Switch(
                        checked = settings.deep,
                        onCheckedChange = { onSettingsChange(settings.copy(deep = it)) }
                    )
                }
                TaskSettingGroup(s("含糖量"), listOf("偏高", "正常", "偏低"), settings.sugar) {
                    onSettingsChange(settings.copy(sugar = it))
                }
                TaskSettingGroup(s("含油量"), listOf("偏高", "正常", "偏低"), settings.oil) {
                    onSettingsChange(settings.copy(oil = it))
                }
                TaskSettingGroup(s("含盐量"), listOf("偏高", "正常", "偏低"), settings.salt) {
                    onSettingsChange(settings.copy(salt = it))
                }
                TaskSettingGroup(
                    s("烹饪方式"),
                    listOf("炸", "炒", "蒸", "煮", "烤", "生食", "其他"),
                    settings.cooking
                ) { onSettingsChange(settings.copy(cooking = it)) }
                TaskSettingGroup(
                    s("是否添加酱料"), listOf("是", "否"),
                    when (settings.sauce) { true -> "是"; false -> "否"; null -> null }
                ) {
                    onSettingsChange(
                        settings.copy(
                            sauce = when (it) { "是" -> true; "否" -> false; else -> null }
                        )
                    )
                }
                TaskSettingGroup(s("食物状态"), listOf("生的", "熟的"), settings.state) {
                    onSettingsChange(settings.copy(state = it))
                }
                Spacer(Modifier.height(16.dp))
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SecondaryButton(
                    text = s("重置"),
                    onClick = onReset,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(10.dp))
                PrimaryButton(
                    text = retryLabel,
                    onClick = onRetry,
                    modifier = Modifier.weight(2f)
                )
            }
        }
    }
}

@Composable
private fun TaskSettingGroup(
    title: String,
    options: List<String>,
    selected: String?,
    onSelect: (String?) -> Unit
) {
    Spacer(Modifier.height(22.dp))
    RecognitionOptionGroup(
        title = title, options = options, selected = selected,
        includeNone = true, onSelect = onSelect
    )
}
