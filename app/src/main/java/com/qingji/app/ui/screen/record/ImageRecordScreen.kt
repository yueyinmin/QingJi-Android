package com.qingji.app.ui.screen.record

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.qingji.app.data.remote.ImageRecorder
import com.qingji.app.data.repository.QingJiRepository
import com.qingji.app.domain.AppClock
import com.qingji.app.domain.MealRules
import com.qingji.app.ui.components.HintBox
import com.qingji.app.ui.components.InAppCamera
import com.qingji.app.ui.components.PermissionRationaleDialog
import com.qingji.app.ui.components.MealSelector
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.components.PrimaryButton
import com.qingji.app.ui.components.SecondaryButton
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.SurfaceInput
import com.qingji.app.ui.theme.DividerColor
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.viewmodel.ImageRecordViewModel
import kotlinx.coroutines.launch
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.i18n.sNow

/**
 * ============================================================
 * 拍照识别（M3.2）
 * ------------------------------------------------------------
 * 流程：拍照 / 相册选图 → 压缩到长边 1024 → 视觉模型 → 可编辑列表 → 保存。
 * 三条硬规矩（需求 M3.2 / 1.4）：
 * 1. 页面常驻「AI 估算，仅供参考」提示条；
 * 2. 结果必须能一条条改份量；
 * 3. 识别失败自动给「改用手动搜索」的降级出口，绝不把人卡死。
 * ============================================================
 */
@Composable
fun ImageRecordScreen(
    onBack: () -> Unit,
    onFallback: () -> Unit,
    onOpenAiConfig: () -> Unit,
    vm: ImageRecordViewModel = viewModel()
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showCamera by remember { mutableStateOf(false) }
    var showCameraRationale by remember { mutableStateOf(false) }
    var previewUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var imageInfo by remember { mutableStateOf<ImageRecorder.ImageResult?>(null) }
    var isLoading by remember { mutableStateOf(false) }
    var perfId by remember { mutableStateOf("") }
    val compressionGuard = remember { com.qingji.app.ui.viewmodel.RecognitionRequestGuard() }
    val busy by vm.busy.collectAsState()
    var errorText by remember { mutableStateOf("") }
    var advice by remember { mutableStateOf("") }
    var needClarify by remember { mutableStateOf(false) }
    var userHint by remember { mutableStateOf("") }
    var taskId by remember { mutableStateOf("") }
    var recognized by remember { mutableStateOf(false) }
    var mealType by remember { mutableStateOf(MealRules.guess()) }
    val items = remember { mutableStateListOf<EditableItem>() }
    // v3.5.0：记到哪一天可选（默认今天），复用日期/时/分三列滚轮
    var recordDate by remember { mutableStateOf(AppClock.today()) }
    var showDatePicker by remember { mutableStateOf(false) }
    // 后台识别：退出本页也继续，回来消费结果（见 BackgroundRecognition）
    val bgState by com.qingji.app.notify.BackgroundRecognition.state.collectAsState()
    val bgRunning = bgState is com.qingji.app.notify.BackgroundRecognition.State.Running &&
        (bgState as com.qingji.app.notify.BackgroundRecognition.State.Running).kind ==
        com.qingji.app.notify.BackgroundRecognition.Kind.IMAGE
    // 离开页面后回来，imageInfo 已丢；后台结果带回原图路径，保存时仍绑照片
    var restoredImagePath by remember { mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(bgState) {
        when (val done = com.qingji.app.notify.BackgroundRecognition.consume(
            com.qingji.app.notify.BackgroundRecognition.Kind.IMAGE)) {
            is com.qingji.app.notify.BackgroundRecognition.State.Done -> {
                isLoading = false
                vm.endRecognition()
                items.clear()
                items.addAll(done.result.toEditableItems())
                mealType = done.result.mealType
                advice = done.result.advice
                needClarify = done.result.needClarify
                recognized = true
                restoredImagePath = done.imagePath
            }
            is com.qingji.app.notify.BackgroundRecognition.State.Failed -> {
                isLoading = false
                vm.endRecognition()
                errorText = done.message
            }
            else -> Unit
        }
    }

    // 图片选好后统一走这里。
    // v2.3.2 修：以前压缩和预览各自读一遍 uri，相册给的 uri 有时只能读一次
    // 或者干脆读不了，就报「打不开这张图片」。
    // 现在只读 uri 一次，先抢成本地文件；压缩、预览、留档全部走文件。
    fun processImage(
        preview: android.net.Uri,
        loadSource: suspend () -> Result<java.io.File>
    ) {
        compressionGuard.cancel()
        previewUri = preview
        imageInfo = null
        errorText = ""
        perfId = com.qingji.app.data.remote.RecognitionPerf.start("image")
        val job = scope.launch {
            if (!compressionGuard.begin()) return@launch
            isLoading = true
            com.qingji.app.data.remote.RecognitionPerf.stage(perfId, "copy_source")
            loadSource().fold(
                onSuccess = { source ->
                    com.qingji.app.data.remote.RecognitionPerf.stage(perfId, "decode_compress", "bytes=${source.length()}")
                    ImageRecorder.compressFileToBase64(context, source).fold(
                        onSuccess = { imageInfo = it },
                        onFailure = { e -> errorText = e.message ?: sNow("处理图片失败") }
                    )
                },
                onFailure = { e -> errorText = e.message ?: sNow("打不开这张图片") }
            )
            isLoading = false
            compressionGuard.end()
        }
        compressionGuard.attach(job)
    }

    fun handleUri(uri: android.net.Uri) {
        processImage(uri) { ImageRecorder.copyToStable(context, uri) }
    }

    // 应用内相机拍好的本来就是本地文件：直接走文件，不再绕 FileProvider Uri
    // 复制一遍（绕行曾让相机图报「打不开这张图片」、预览却能显示）。
    // 读之前等文件落盘完整，防回调时文件未写完读到截断 JPEG。
    fun handleFile(file: java.io.File) {
        processImage(android.net.Uri.fromFile(file)) {
            if (ImageRecorder.awaitStableFile(file)) Result.success(file)
            else Result.failure(IllegalStateException(sNow("拍照失败，再试一次或从相册选照片")))
        }
    }

    fun startRecognition(reSplit: Boolean) {
        val info = imageInfo ?: return
        if (!vm.beginRecognition()) return
        val rid = if (reSplit) {
            com.qingji.app.data.remote.RecognitionPerf.start("image_resplit")
        } else {
            perfId.ifBlank { com.qingji.app.data.remote.RecognitionPerf.start("image_recognize") }
        }
        if (taskId.isBlank()) taskId = rid
        com.qingji.app.data.remote.RecognitionPerf.stage(rid, "request")
        val date = recordDate
        val hint = userHint
        val meal = mealType
        val tid = taskId
        isLoading = true
        errorText = ""
        // 挂应用级后台作用域：退出本页/切后台都继续，完成后通知+回来填候选
        val started = com.qingji.app.notify.BackgroundRecognition.start(
            context, com.qingji.app.notify.BackgroundRecognition.Kind.IMAGE,
            imagePath = info.path
        ) {
            vm.recognize(info.base64, date, rid, hint, meal, tid, reSplit).also { result ->
                result.fold(
                    onSuccess = { com.qingji.app.data.remote.RecognitionPerf.finish(rid, it.items.size) },
                    onFailure = { e ->
                        val kind = when {
                            e.message?.contains("JSON") == true -> "parse_failed"
                            e.message?.contains("额度") == true -> "quota_exceeded"
                            e.message?.contains("网络") == true -> "network_failed"
                            else -> "recognize_failed"
                        }
                        com.qingji.app.data.remote.RecognitionPerf.finish(rid, -1, kind)
                    }
                )
            }
        }
        if (!started) {
            isLoading = false
            vm.endRecognition()
            errorText = sNow("已有识别在后台进行，等它完成再试")
        }
    }

    // 应用内相机：点「拍照」才按需申请 CAMERA，先说明用途；不授权可从相册选。
    // 不再跳系统相机，拍完直接回本页走既有压缩/识别管线。
    val cameraPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) showCamera = true
        else errorText = sNow("需要相机权限才能拍照，也可以从相册选照片")
    }
    fun openCamera() {
        val granted = androidx.core.content.ContextCompat.checkSelfPermission(
            context, android.Manifest.permission.CAMERA
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (granted) showCamera = true else showCameraRationale = true
    }

    val pickImage = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri -> if (uri != null) handleUri(uri) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PageBackground)
    ) {
        PageTopBar(title = s("拍照识别"), onBack = onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(14.dp))

            HintBox(text = s("AI 估算，仅供参考。识别完请逐条核对份量，不准就手改。"))
            Spacer(Modifier.height(12.dp))

            SectionCard {
                Text(text = s("选一张饭菜照片"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Spacer(Modifier.height(10.dp))

                // 预览优先用压缩后落盘的文件（File），最稳；
                // 压缩还没完成时退回原始 uri。以前直接喂 uri，
                // 相册给的 content:// 有时读不到，就会显示「打不开该图片」。
                val previewModel: Any? = imageInfo?.path?.let { java.io.File(it) } ?: previewUri
                if (previewModel != null) {
                    AsyncImage(
                        model = previewModel,
                        contentDescription = s("待识别的食物照片"),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(190.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(QingJiGreenLight)
                    )
                    Spacer(Modifier.height(8.dp))
                    imageInfo?.let {
                        Text(
                            text = s("已压缩到 ") + (it.width).toString() + "×" + (it.height).toString() + s("，约 ") + (it.bytes / 1024).toString() + s(" KB（省 token）"),
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(PageBackground),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(text = s("还没选照片"), fontSize = 13.sp, color = TextSecondary)
                    }
                    Spacer(Modifier.height(10.dp))
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(QingJiGreen)
                            .clickable { openCamera() }
                            .padding(vertical = 11.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(s("拍照"), color = Color.White, fontSize = 14.sp)
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(QingJiGreenLight)
                            .clickable { pickImage.launch("image/*") }
                            .padding(vertical = 11.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(s("从相册选"), color = QingJiGreenDark, fontSize = 14.sp)
                    }
                }

                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = userHint,
                    onValueChange = { userHint = it },
                    label = { Text(s("补充一句（可选）"), fontSize = 11.sp) },
                    placeholder = { Text(s("例如：上面是奥尔良烤鸡肉，下面是黑豆花煮蘑菇"), fontSize = 11.sp) },
                    minLines = 2,
                    maxLines = 3,
                    shape = RoundedCornerShape(8.dp),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = SurfaceInput,
                        unfocusedContainerColor = SurfaceInput,
                        focusedIndicatorColor = QingJiGreen,
                        unfocusedIndicatorColor = DividerColor,
                        cursorColor = QingJiGreen
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(4.dp))
                Text(s("看不清或多道菜混在一起时，补一句通常比反复拍照更有效。"), fontSize = 11.sp, color = TextSecondary)
                Spacer(Modifier.height(12.dp))
                Text(text = s("记到哪一餐"), fontSize = 13.sp, color = TextSecondary)
                Spacer(Modifier.height(6.dp))
                MealSelector(selected = mealType, onSelect = { mealType = it })
                Spacer(Modifier.height(12.dp))
                RecordDateRow(date = recordDate, onClick = { showDatePicker = true })
                Spacer(Modifier.height(12.dp))
                PrimaryButton(
                    text = if (isLoading || bgRunning) s("处理中…") else s("开始识别"),
                    enabled = !isLoading && !busy && !bgRunning && imageInfo != null,
                    onClick = { startRecognition(false) }
                )
                if (recognized && (needClarify || items.size <= 1)) {
                    Spacer(Modifier.height(8.dp))
                    SecondaryButton(
                        text = s("多道菜才用：重新拆分"),
                        enabled = !isLoading && !busy && imageInfo != null,
                        onClick = { startRecognition(true) }
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(s("整份菜不用点。只有画面里确实有多道独立菜时才用；会复用原图和原补充文字，不用重新拍照。"),
                        fontSize = 11.sp, color = TextSecondary)
                }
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

            if (errorText.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                HintBox(text = errorText, isError = true)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(
                        text = s("改用手动搜索 →"),
                        fontSize = 13.sp,
                        color = QingJiGreen,
                        modifier = Modifier.clickable { onFallback() }.padding(4.dp)
                    )
                    Text(
                        text = s("去设置 AI 服务 →"),
                        fontSize = 13.sp,
                        color = QingJiGreen,
                        modifier = Modifier.clickable { onOpenAiConfig() }.padding(4.dp)
                    )
                }
            }

            if (advice.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                HintBox(text = (if (needClarify) s("⚠ 信息不足：") else s("AI 说明：")) + advice, isError = needClarify)
            }

            if (items.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))

                // 识别结果上方留一枚缩略图：滚下来看结果时，
                // 也能一眼确认「刚才估的是这张照片」，不会跟上一张搞混。
                val thumbModel: Any? = imageInfo?.path?.let { java.io.File(it) } ?: previewUri
                if (thumbModel != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(PageBackground)
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(
                            model = thumbModel,
                            contentDescription = s("识别依据的照片"),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(52.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                        Spacer(Modifier.size(10.dp))
                        Column {
                            Text(
                                text = s("识别依据：这张照片"),
                                fontSize = 12.sp,
                                color = TextPrimary
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = s("不满意可以点上面的「重新拍」换一张"),
                                fontSize = 10.sp,
                                color = TextSecondary
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }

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
                            val logs = items.toFoodLogs(
                                mealType = mealType,
                                source = "image",
                                date = recordDate,
                                imagePath = imageInfo?.path ?: restoredImagePath
                            )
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

    if (showCameraRationale) {
        PermissionRationaleDialog(
            title = "用相机拍饭菜",
            body = "只在你点拍照时打开应用内相机，照片先存在本机，识别时才发给你自己配置的 AI 服务商。不授权也可以从相册选照片，效果一样。",
            onDismiss = { showCameraRationale = false },
            onConfirm = {
                showCameraRationale = false
                cameraPermission.launch(android.Manifest.permission.CAMERA)
            }
        )
    }

    if (showCamera) {
        InAppCamera(
            createOutputFile = { ImageRecorder.createTempFile(context) },
            onCaptured = { file ->
                showCamera = false
                handleFile(file)
            },
            onClose = { showCamera = false },
            onError = { message -> errorText = message }
        )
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
