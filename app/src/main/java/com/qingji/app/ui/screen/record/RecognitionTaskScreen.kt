package com.qingji.app.ui.screen.record

import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import com.qingji.app.ui.components.AppDropdownMenu
import com.qingji.app.ui.components.AppDropdownMenuItem
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.components.ExportLogButton
import com.qingji.app.ui.components.MealSelector
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.components.PrimaryButton
import com.qingji.app.ui.components.RecognitionSettingsSheet
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.DangerRed
import com.qingji.app.ui.theme.DividerColor
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.viewmodel.RecognitionTaskViewModel
import com.qingji.app.ui.navigation.QingJiFloatingDockShell
import java.io.File

/**
 * 识别任务页（A 紧凑版）：一眼看结果，底部固定保存。
 * 顺序：图片+状态 → 候选卡 → 餐次/日期 → 备注重新识别 → 底部保存。
 * 确认只剩底部一处；取消/放弃/删除收进右上角菜单；
 * 重新识别期间上一轮结果变灰只读，不能误存。
 * 重新识别只留备注（+深度识别），糖/油/盐等参数组已下线。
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
    val taskLoaded by vm.taskLoaded.collectAsState()
    val candidates by vm.candidates.collectAsState()
    val message by vm.message.collectAsState()

    var settings by remember { mutableStateOf(RecognitionSettings()) }
    var note by remember { mutableStateOf("") }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var settingsLoaded by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showDismissConfirm by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var adviceExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(task?.id) {
        val current = task ?: return@LaunchedEffect
        if (!settingsLoaded) {
            // 旧任务存的糖/油/盐等参数不再回显、不再带入，只留备注与深度识别
            val decoded = RecognitionSettingsJson.decode(current.settingsJson)
            settings = decoded.withoutTasteParams().copy(note = "")
            note = RecognitionRequestBuilder.mergeNote(decoded.note, current.userHint)
            settingsLoaded = true
        }
    }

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

    val current = task
    // 打开页面复活孤儿任务（提交丢失/进程被杀后没人执行时等待页不再干等）
    LaunchedEffect(current?.id, current?.executionStatus, current?.generation) {
        current?.let { vm.ensureRunning(it) }
    }
    val running = current?.executionStatus == RecognitionTaskStatus.RUNNING ||
        current?.executionStatus == RecognitionTaskStatus.QUEUED

    // v1.5.7 可退出等待页：首轮识别中（还没有候选）整页等待形态；
    // 重新识别且上一轮候选还在时不进等待页，旧结果灰着可看（原口径）。
    if (current != null && running && items.isEmpty() && handled.isEmpty()) {
        RecognitionWaitingView(
            task = current,
            onLeave = onBack,
            onCancel = { vm.cancelTask() }
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ScreenBackground)
    ) {
        PageTopBar(
            title = s("识别任务"),
            onBack = onBack,
            actionContent = if (current == null) null else {
                {
                    Box {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = s("更多"),
                            tint = TextPrimary,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .clickable { menuOpen = true }
                                .padding(8.dp)
                        )
                        AppDropdownMenu(
                            expanded = menuOpen,
                            onDismissRequest = { menuOpen = false }
                        ) {
                            if (running) {
                                AppDropdownMenuItem(
                                    text = { Text(s("取消识别")) },
                                    onClick = {
                                        menuOpen = false
                                        vm.cancelTask()
                                    }
                                )
                            }
                            if (current.kind == "IMAGE" &&
                                current.executionStatus == RecognitionTaskStatus.SUCCEEDED
                            ) {
                                AppDropdownMenuItem(
                                    text = { Text(s("多道菜才用：重新拆分")) },
                                    onClick = {
                                        menuOpen = false
                                        vm.retry(
                                            settings.copy(note = ""), note.trim(),
                                            reSplit = true
                                        )
                                    }
                                )
                            }
                            if (items.isNotEmpty()) {
                                AppDropdownMenuItem(
                                    text = { Text(s("放弃未确认")) },
                                    onClick = {
                                        menuOpen = false
                                        showDismissConfirm = true
                                    }
                                )
                            }
                            AppDropdownMenuItem(
                                text = { Text(s("删除任务"), color = DangerRed) },
                                onClick = {
                                    menuOpen = false
                                    showDeleteConfirm = true
                                }
                            )
                        }
                    }
                }
            }
        )

        if (current == null) {
            // 首个真实值还没到是加载中，不能误报不存在；真不存在给明确返回，
            // 不把用户卡在只有一行灰字的死页面上。
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    s(if (taskLoaded) "任务不存在或已被删除" else "识别中…"),
                    fontSize = 14.sp,
                    color = TextSecondary
                )
                if (taskLoaded) {
                    Spacer(Modifier.height(12.dp))
                    PrimaryButton(
                        text = s("返回首页"),
                        enabled = true,
                        onClick = onBack,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            return@Column
        }

        val statusText = when (current.executionStatus) {
            RecognitionTaskStatus.QUEUED -> s("排队中")
            RecognitionTaskStatus.RUNNING -> s("识别中…")
            RecognitionTaskStatus.FAILED -> s("识别失败")
            RecognitionTaskStatus.CANCELLED -> s("已取消")
            else -> when (current.reviewStatus) {
                RecognitionReviewStatus.PARTIAL -> s("部分待确认")
                RecognitionReviewStatus.COMPLETED -> s("已全部处理")
                RecognitionReviewStatus.DISMISSED -> s("已放弃")
                else -> s("识别完成")
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .qingJiVerticalScrollWithEdgeFade()
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(10.dp))

            // 图片压矮成横幅，状态胶囊压在图上；无图时状态单独一行
            val refs = RecognitionImagePaths.decode(current.imagePathsJson)
            val models = refs.mapNotNull { ref ->
                File(ref.archivePath).takeIf { it.exists() }
                    ?: File(ref.uploadPath).takeIf { it.exists() }
            }
            if (models.isNotEmpty()) {
                Box {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        models.forEach { model ->
                            AsyncImage(
                                model = model,
                                contentDescription = s("识别依据的照片"),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(110.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(PageBackground)
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(10.dp)
                            .clip(RoundedCornerShape(50))
                            .background(CardWhite.copy(alpha = 0.92f))
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Box(
                            Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(
                                    if (current.executionStatus ==
                                        RecognitionTaskStatus.FAILED
                                    ) DangerRed else QingJiGreen
                                )
                        )
                        Spacer(Modifier.size(6.dp))
                        Text(
                            text = statusText,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = when (current.kind) {
                            "TEXT" -> s("文字识别")
                            "VOICE" -> s("语音识别")
                            else -> s("图片识别")
                        },
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = statusText,
                        fontSize = 12.sp,
                        color = if (current.executionStatus ==
                            RecognitionTaskStatus.FAILED
                        ) DangerRed else TextSecondary
                    )
                }
                Spacer(Modifier.height(12.dp))
            }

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

            if (running) {
                Text(
                    text = if (items.isNotEmpty()) {
                        s("正在重新识别，下面是上一轮结果，暂不可保存")
                    } else {
                        s("退出本页也会继续识别，完成后在首页确认")
                    },
                    fontSize = 13.sp,
                    color = TextSecondary
                )
                Spacer(Modifier.height(12.dp))
            }
            if (current.executionStatus == RecognitionTaskStatus.FAILED) {
                Text(
                    text = s(current.lastErrorMessage ?: "识别失败，请重试"),
                    fontSize = 13.sp,
                    color = DangerRed
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(
                        text = s("去设置 AI 服务 →"),
                        fontSize = 13.sp,
                        color = QingJiGreenDark,
                        modifier = Modifier.clickable { onOpenAiConfig() }.padding(4.dp)
                    )
                    ExportLogButton()
                }
                Spacer(Modifier.height(12.dp))
            }
            if (current.executionStatus == RecognitionTaskStatus.CANCELLED) {
                Text(
                    s("已取消，输入还在，可以重新识别"),
                    fontSize = 13.sp,
                    color = TextSecondary
                )
                Spacer(Modifier.height(12.dp))
            }
            if (message.isNotBlank()) {
                Text(s(message), fontSize = 13.sp, color = TextSecondary)
                Spacer(Modifier.height(12.dp))
            }

            // 本轮失败但旧候选还在：明确标注是上一轮结果，
            // 免得「识别失败」和一排候选卡同时出现看着自相矛盾。
            if (current.executionStatus == RecognitionTaskStatus.FAILED && items.isNotEmpty()) {
                Text(
                    text = s("下面是上一轮识别结果，本轮失败没有更新；核对无误仍可保存"),
                    fontSize = 13.sp,
                    color = TextSecondary
                )
                Spacer(Modifier.height(12.dp))
            }

            // 候选卡：确认只剩底部固定保存一处，不再有重复名单
            if (items.isNotEmpty()) {
                EditableFoodList(
                    items = items,
                    enabled = !running,
                    deleteLabel = s("放弃这条"),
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

            // 餐次/日期在保存前选好，不再排在保存按钮后面
            SectionCard {
                Text(s("记到"), fontSize = 13.sp, color = TextSecondary)
                Spacer(Modifier.height(6.dp))
                MealSelector(
                    selected = current.mealType,
                    onSelect = { vm.updateMealSlot(it, current.mealDate) }
                )
                Spacer(Modifier.height(10.dp))
                RecordDateRow(date = current.mealDate, onClick = { showDatePicker = true })
            }
            Spacer(Modifier.height(12.dp))

            // 结果不对：只留备注入口，不再堆糖/油/盐等参数
            if (!running) {
                val retryLabel = when (current.executionStatus) {
                    RecognitionTaskStatus.FAILED -> s("重试识别")
                    RecognitionTaskStatus.CANCELLED -> s("重新识别")
                    else -> s("备注后重新识别")
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(CardWhite)
                        .clickable { showSettingsSheet = true },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = when {
                            note.isNotBlank() -> s("备注：") + note
                            settings.deep -> s("深度识别 · ") + retryLabel
                            else -> s("结果不对，") + retryLabel
                        },
                        fontSize = 14.sp,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
                if (showSettingsSheet) {
                    RecognitionSettingsSheet(
                        settings = settings,
                        note = note,
                        retryLabel = retryLabel,
                        onSettingsChange = { settings = it.withoutTasteParams() },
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
                Spacer(Modifier.height(12.dp))
            }

            // AI 说明压成一行灰字，可展开，不再整块绿底
            if (current.advice.isNotBlank()) {
                val prefix = if (current.needClarify && items.isEmpty()) {
                    s("信息不足：")
                } else {
                    s("AI 说明：")
                }
                Text(
                    text = prefix + current.advice,
                    fontSize = 12.sp,
                    color = if (current.needClarify && items.isEmpty()) {
                        DangerRed
                    } else {
                        TextSecondary
                    },
                    maxLines = if (adviceExpanded) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (adviceExpanded) s("收起") else s("展开"),
                    fontSize = 12.sp,
                    color = QingJiGreenDark,
                    modifier = Modifier
                        .clickable { adviceExpanded = !adviceExpanded }
                        .padding(vertical = 4.dp)
                )
            }
            Spacer(Modifier.height(16.dp))
        }

        // 底部固定保存栏：滚动到哪都知道下一步，识别中禁用防误存旧结果
        if (items.isNotEmpty()) {
            val verdict = items.verdict()
            QingJiFloatingDockShell {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            // 条数记左侧，按钮只留四字不换行（mulin 2026-12-19）
                            text = s("共 ") + items.size.toString() + s(" 条 · ") +
                                items.sumOf { it.kcal.toDoubleOrNull() ?: 0.0 }
                                    .toInt().toString() + s(" 千卡"),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Text(
                            text = when {
                                running -> s("重新识别中，上一轮结果暂不可保存")
                                current.executionStatus == RecognitionTaskStatus.FAILED ->
                                    s("上一轮结果，本轮失败未更新")
                                !verdict.canSave -> verdict.summary
                                else -> s("确认后才写入记录")
                            },
                            fontSize = 11.sp,
                            color = if (!verdict.canSave && !running) {
                                DangerRed
                            } else {
                                TextSecondary
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.size(12.dp))
                    PrimaryButton(
                        text = s("全部保存"),
                        enabled = !running && verdict.canSave,
                        onClick = { vm.confirmAll() },
                        modifier = Modifier.width(132.dp)
                    )
                }
            }
            }
        }
    }

    if (showDatePicker && current != null) {
        com.qingji.app.ui.components.ExerciseDateTimeWheelSheet(
            initial = current.mealDate.atTime(12, 0),
            onConfirm = { vm.updateMealSlot(current.mealType, it.toLocalDate()) },
            onDismiss = { showDatePicker = false }
        )
    }
    if (showDismissConfirm) {
        AlertDialog(
            containerColor = com.qingji.app.ui.theme.SurfaceDialog,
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
            containerColor = com.qingji.app.ui.theme.SurfaceDialog,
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
