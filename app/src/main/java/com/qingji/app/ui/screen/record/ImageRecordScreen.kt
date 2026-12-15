package com.qingji.app.ui.screen.record

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.Switch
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
import com.qingji.app.ui.components.InAppCameraRules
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
    onBarcode: (String, String, java.time.LocalDate) -> Unit = { _, _, _ -> },
    vm: ImageRecordViewModel = viewModel()
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // 扫描食物直进全屏相机：已授权直接开相机，未授权先说明用途；拒绝才落回原页面选相册。
    val initiallyGranted = remember {
        androidx.core.content.ContextCompat.checkSelfPermission(
            context, android.Manifest.permission.CAMERA
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }
    var showCamera by remember { mutableStateOf(initiallyGranted) }
    var showCameraRationale by remember { mutableStateOf(!initiallyGranted) }
    var cameraFromPage by remember { mutableStateOf(false) }
    var scanMode by remember { mutableStateOf(ScanMode.PHOTO) }
    val photos = remember { mutableStateListOf<ImageRecorder.ImageResult>() }
    var pendingPhotos by remember { mutableStateOf(0) }
    var cameraError by remember { mutableStateOf("") }
    var showHistory by remember { mutableStateOf(false) }
    // 识别设置抽屉：参数拼进补充描述带入识别，深度识别升推理档。
    var recSettings by remember {
        mutableStateOf(com.qingji.app.domain.RecognitionRequestBuilder.RecognitionSettings())
    }
    var draftSettings by remember {
        mutableStateOf(com.qingji.app.domain.RecognitionRequestBuilder.RecognitionSettings())
    }
    var showRecSettings by remember { mutableStateOf(false) }
    var historyPaths by remember { mutableStateOf<List<String>>(emptyList()) }
    val selectedHistory = remember { mutableStateListOf<String>() }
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
        // 相册原图/相机原图压缩完即删（以前从未删，一张几 MB 永久泄漏）；
        // 历史照片是已保存餐食的留档图，绝不能删。
        deleteSourceAfter: Boolean = true,
        loadSource: suspend () -> Result<java.io.File>
    ) {
        if (!InAppCameraRules.canAddPhoto(photos.size + pendingPhotos, scanMode == ScanMode.BEFORE_AFTER)) {
            cameraError = sNow("最多拍 3 张，先删掉一张再拍")
            return
        }
        previewUri = preview
        errorText = ""
        cameraError = ""
        perfId = com.qingji.app.data.remote.RecognitionPerf.start("image")
        pendingPhotos++
        isLoading = true
        scope.launch {
            com.qingji.app.data.remote.RecognitionPerf.stage(perfId, "copy_source")
            loadSource().fold(
                onSuccess = { source ->
                    com.qingji.app.data.remote.RecognitionPerf.stage(perfId, "decode_compress", "bytes=${source.length()}")
                    ImageRecorder.compressFileToBase64(context, source).fold(
                        onSuccess = { result ->
                            if (InAppCameraRules.canAddPhoto(photos.size, scanMode == ScanMode.BEFORE_AFTER)) {
                                photos.add(result)
                                imageInfo = photos.firstOrNull()
                            } else {
                                runCatching { java.io.File(result.path).delete() }
                            }
                        },
                        onFailure = { e ->
                            com.qingji.app.util.AppErrorLog.record("图片识别/处理图片", e.message, e)
                            errorText = e.message ?: sNow("处理图片失败")
                            cameraError = errorText
                        }
                    )
                    if (deleteSourceAfter) runCatching { source.delete() }
                },
                onFailure = { e ->
                    com.qingji.app.util.AppErrorLog.record("图片识别/打开图片", e.message, e)
                    errorText = e.message ?: sNow("打不开这张图片")
                    cameraError = errorText
                }
            )
            pendingPhotos = (pendingPhotos - 1).coerceAtLeast(0)
            if (pendingPhotos == 0 && !busy) isLoading = false
        }
    }

    fun handleUri(uri: android.net.Uri) {
        processImage(uri) { ImageRecorder.copyToStable(context, uri) }
    }

    // 应用内相机拍好的本来就是本地文件：直接走文件，不再绕 FileProvider Uri
    // 复制一遍（绕行曾让相机图报「打不开这张图片」、预览却能显示）。
    // 读之前等文件落盘完整，防回调时文件未写完读到截断 JPEG。
    fun handleFile(file: java.io.File, deleteSourceAfter: Boolean = true) {
        processImage(android.net.Uri.fromFile(file), deleteSourceAfter) {
            if (ImageRecorder.awaitStableFile(file)) Result.success(file)
            else Result.failure(IllegalStateException(sNow("拍照失败，再试一次或从相册选照片")))
        }
    }

    fun startRecognition(reSplit: Boolean) {
        val info = photos.firstOrNull() ?: imageInfo ?: return
        val images = if (photos.isNotEmpty()) photos.map { it.base64 } else listOf(info.base64)
        val beforeAfter = scanMode == ScanMode.BEFORE_AFTER && images.size >= 2
        if (!vm.beginRecognition()) return
        val rid = if (reSplit) {
            com.qingji.app.data.remote.RecognitionPerf.start("image_resplit")
        } else {
            perfId.ifBlank { com.qingji.app.data.remote.RecognitionPerf.start("image_recognize") }
        }
        if (taskId.isBlank()) taskId = rid
        com.qingji.app.data.remote.RecognitionPerf.stage(rid, "request")
        val date = recordDate
        val hint = listOf(recSettings.toHint(), userHint.trim()).filter { it.isNotBlank() }.joinToString("")
        val meal = mealType
        val tid = taskId
        isLoading = true
        errorText = ""
        // 挂应用级后台作用域：退出本页/切后台都继续，完成后通知+回来填候选
        val started = com.qingji.app.notify.BackgroundRecognition.start(
            context, com.qingji.app.notify.BackgroundRecognition.Kind.IMAGE,
            imagePath = info.path
        ) {
            vm.recognize(images, date, rid, hint, meal, tid, reSplit, beforeAfter, recSettings.deep).also { result ->
                result.fold(
                    onSuccess = { com.qingji.app.data.remote.RecognitionPerf.finish(rid, it.items.size) },
                    onFailure = { e ->
                        com.qingji.app.util.AppErrorLog.record("图片识别", e.message, e)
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
        cameraFromPage = true
        val granted = androidx.core.content.ContextCompat.checkSelfPermission(
            context, android.Manifest.permission.CAMERA
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (granted) showCamera = true else showCameraRationale = true
    }

    val pickImage = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            if (scanMode == ScanMode.BARCODE) {
                scope.launch {
                    val raw = ImageRecorder.decodeBarcode(context, uri)
                    if (raw.isNullOrBlank()) cameraError = sNow("照片里没认出条码，对准一点再拍，或者直接手动输入数字")
                    else onBarcode(com.qingji.app.domain.BarcodeRules.normalize(raw), mealType, recordDate)
                }
            } else handleUri(uri)
        }
    }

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
        // 全屏 Dialog 盖住 Scaffold 的状态栏内边距：竞品式三段取景，
        // 状态栏与顶部黑区同为黑色、白字，取景是中间的圆角卡片。
        Dialog(
            onDismissRequest = { if (cameraFromPage) showCamera = false else onBack() },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
        ) {
            val dialogView = androidx.compose.ui.platform.LocalView.current
            androidx.compose.runtime.DisposableEffect(dialogView) {
                val window = (dialogView.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
                window?.let {
                    // 根因：只设 MATCH_PARENT + statusBarColor 没用。Dialog 窗口
                    // 仍被系统按状态栏高度顶偏（顶部露白、底部等高溢出裁快门），
                    // 且 targetSdk 35 下 statusBarColor 被忽略，颜色靠内容铺到
                    // 状态栏底下。必须 FLAG_LAYOUT_IN_SCREEN 让窗口真正占满
                    // 含状态栏的整屏，黑底内容才与状态栏同色；宽高/位置/标志
                    // 一次原子写入 attributes，避免 setLayout 后再改 attributes
                    // 把尺寸覆盖回去。只在进入时设一次，不随重组反复改窗口。
                    androidx.core.view.WindowCompat.setDecorFitsSystemWindows(it, false)
                    it.clearFlags(
                        android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND or
                            android.view.WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS or
                            android.view.WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION
                    )
                    it.addFlags(
                        android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                            android.view.WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS
                    )
                    it.setDimAmount(0f)
                    it.setBackgroundDrawableResource(android.R.color.black)
                    it.statusBarColor = android.graphics.Color.BLACK
                    it.navigationBarColor = android.graphics.Color.BLACK
                    it.attributes = it.attributes.apply {
                        width = android.view.WindowManager.LayoutParams.MATCH_PARENT
                        height = android.view.WindowManager.LayoutParams.MATCH_PARENT
                        gravity = android.view.Gravity.TOP or android.view.Gravity.START
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                            layoutInDisplayCutoutMode =
                                android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                        }
                    }
                    androidx.core.view.WindowInsetsControllerCompat(it, it.decorView).apply {
                        isAppearanceLightStatusBars = false
                        isAppearanceLightNavigationBars = false
                    }
                }
                onDispose { }
            }
        InAppCamera(
            createOutputFile = { ImageRecorder.createTempFile(context) },
            // 条码本地实时解码（ZXing 扫预览帧），不用 AI、不用按快门。
            barcodeMode = scanMode == ScanMode.BARCODE,
            onBarcodeDetected = { raw ->
                showCamera = false
                onBarcode(com.qingji.app.domain.BarcodeRules.normalize(raw), mealType, recordDate)
            },
            onCaptured = { file ->
                if (scanMode == ScanMode.BARCODE) {
                    scope.launch {
                        val raw = ImageRecorder.decodeBarcode(context, android.net.Uri.fromFile(file))
                        runCatching { file.delete() }
                        if (raw.isNullOrBlank()) {
                            cameraError = sNow("照片里没认出条码，对准一点再拍，或者直接手动输入数字")
                        } else {
                            showCamera = false
                            onBarcode(com.qingji.app.domain.BarcodeRules.normalize(raw), mealType, recordDate)
                        }
                    }
                } else {
                    // 拍完留在相机里可继续拍下一张，缩略图在底部预览、可删。
                    handleFile(file)
                }
            },
            onClose = { if (cameraFromPage) showCamera = false else onBack() },
            onError = { message -> errorText = message; cameraError = message; showCamera = false },
            overlay = { takePhoto, capturing, flashOn, hasFlash, toggleFlash ->
                Box(Modifier.fillMaxSize()) {
                    // 顶部：关闭 + 餐次 + 日期时间（记到哪餐/哪天在相机里选好，不回页面再选）
                    Column(
                        Modifier.align(Alignment.TopCenter).fillMaxWidth()
                            .background(Color.Black)
                            .statusBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            ScanIconButton(Icons.Filled.Close, s("关闭")) {
                                if (cameraFromPage) showCamera = false else onBack()
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                ScanIconButton(Icons.Filled.History, s("拍照历史")) {
                                    scope.launch { historyPaths = vm.historyPhotos() }
                                    selectedHistory.clear()
                                    showHistory = true
                                }
                                ScanIconButton(Icons.Filled.Settings, s("识别设置")) {
                                    draftSettings = recSettings
                                    showRecSettings = true
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            MealRules.ALL.forEach { type ->
                                val selected = mealType == type
                                Box(
                                    Modifier.clip(RoundedCornerShape(10.dp))
                                        .background(if (selected) QingJiGreen else Color.Black.copy(alpha = 0.55f))
                                        .clickable { mealType = type }
                                        .padding(horizontal = 11.dp, vertical = 6.dp)
                                ) {
                                    Text(s(MealRules.label(type)).take(1), color = Color.White, fontSize = 13.sp)
                                }
                            }
                            val timeText = remember(recordDate) {
                                val now = com.qingji.app.domain.AppClock.now()
                                val day = if (recordDate == com.qingji.app.domain.AppClock.today()) sNow("今日")
                                    else "${recordDate.monthValue}/${recordDate.dayOfMonth}"
                                "$day ${"%02d:%02d".format(now.hour, now.minute)} ▾"
                            }
                            Box(
                                Modifier.clip(RoundedCornerShape(10.dp))
                                    .background(Color.Black.copy(alpha = 0.55f))
                                    .clickable { showDatePicker = true }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) { Text(timeText, color = Color.White, fontSize = 13.sp) }
                        }
                    }

                    // 条码取景框：告诉用户把码放哪，实时解码对准即出。
                    if (scanMode == ScanMode.BARCODE) {
                        Box(
                            Modifier.align(Alignment.Center).offset(y = (-32).dp)
                                .fillMaxWidth(0.78f).height(170.dp)
                                .border(2.dp, Color.White, RoundedCornerShape(16.dp))
                        )
                    }

                    // 底部：缩略图/开始识别 + 模式 + 闪光/快门/相册
                    Column(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            .navigationBarsPadding().padding(horizontal = 14.dp, vertical = 14.dp)
                    ) {
                        if (cameraError.isNotBlank()) {
                            Text(cameraError, color = Color.White, fontSize = 13.sp,
                                modifier = Modifier.clip(RoundedCornerShape(8.dp))
                                    .background(Color.Black.copy(alpha = 0.65f)).padding(8.dp))
                            Spacer(Modifier.height(8.dp))
                        }
                        if (scanMode == ScanMode.BARCODE) {
                            Text(s("将条码对准取景框，自动识别"), color = Color.White, fontSize = 14.sp,
                                modifier = Modifier.align(Alignment.CenterHorizontally))
                            Spacer(Modifier.height(10.dp))
                        } else if (photos.isNotEmpty() || pendingPhotos > 0 || scanMode == ScanMode.BEFORE_AFTER) {
                            // 没照片时整条托盘隐藏：不摆空框、不摆灰掉的开始识别。
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                    .background(Color.Black.copy(alpha = 0.45f)).padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val limit = if (scanMode == ScanMode.BEFORE_AFTER)
                                    InAppCameraRules.MAX_BEFORE_AFTER_PHOTOS else photos.size
                                for (index in 0 until limit) {
                                    val photo = photos.getOrNull(index)
                                    Box(Modifier.size(56.dp)) {
                                        if (photo != null) {
                                            AsyncImage(
                                                model = java.io.File(photo.path),
                                                contentDescription = s("待识别的食物照片"),
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp))
                                            )
                                            Box(
                                                Modifier.align(Alignment.TopEnd).size(20.dp).clip(CircleShape)
                                                    .background(Color(0xFFE5484D))
                                                    .clickable {
                                                        runCatching { java.io.File(photo.path).delete() }
                                                        photos.removeAt(index)
                                                        imageInfo = photos.firstOrNull()
                                                    },
                                                contentAlignment = Alignment.Center
                                            ) { Text("×", color = Color.White, fontSize = 13.sp) }
                                            if (scanMode == ScanMode.BEFORE_AFTER) {
                                                Text(
                                                    if (index == 0) s("饭前") else s("饭后"),
                                                    color = Color.White, fontSize = 11.sp,
                                                    modifier = Modifier.align(Alignment.BottomCenter)
                                                        .background(Color.Black.copy(alpha = 0.55f))
                                                        .padding(horizontal = 4.dp)
                                                )
                                            }
                                        } else {
                                            Box(
                                                Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp))
                                                    .border(1.dp, Color.White.copy(alpha = 0.7f), RoundedCornerShape(10.dp)),
                                                contentAlignment = Alignment.BottomCenter
                                            ) {
                                                if (scanMode == ScanMode.BEFORE_AFTER) {
                                                    Text(if (index == 0) s("饭前") else s("饭后"),
                                                        color = Color.White, fontSize = 11.sp)
                                                }
                                            }
                                        }
                                    }
                                    Spacer(Modifier.width(8.dp))
                                }
                                if (scanMode == ScanMode.PHOTO) {
                                    Text(
                                        s("已拍 ") + photos.size + s(" 张 · 还可拍 ") +
                                            (InAppCameraRules.MAX_SCAN_PHOTOS - photos.size) + s(" 张"),
                                        color = Color.White, fontSize = 12.sp
                                    )
                                }
                                Spacer(Modifier.weight(1f))
                                val canStart = photos.isNotEmpty() && pendingPhotos == 0 &&
                                    (scanMode != ScanMode.BEFORE_AFTER || photos.size >= 2)
                                Box(
                                    Modifier.clip(RoundedCornerShape(12.dp))
                                        .background(if (canStart) Color.White else Color.White.copy(alpha = 0.45f))
                                        .clickable(enabled = canStart) {
                                            showCamera = false
                                            startRecognition(false)
                                        }
                                        .padding(horizontal = 16.dp, vertical = 13.dp)
                                ) {
                                    Text(
                                        if (pendingPhotos > 0) s("处理中…") else s("开始识别"),
                                        color = QingJiGreenDark, fontSize = 15.sp, fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                        }
                        Row(
                            Modifier.align(Alignment.CenterHorizontally).clip(RoundedCornerShape(24.dp))
                                .background(Color.Black.copy(alpha = 0.55f)).padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            listOf(
                                ScanMode.PHOTO to s("拍照"),
                                ScanMode.BEFORE_AFTER to s("饭前饭后"),
                                ScanMode.BARCODE to s("条码")
                            ).forEach { (mode, label) ->
                                Box(
                                    Modifier.clip(RoundedCornerShape(20.dp))
                                        .background(if (scanMode == mode) QingJiGreen else Color.Transparent)
                                        .clickable {
                                            scanMode = mode
                                            cameraError = ""
                                            if (mode == ScanMode.BEFORE_AFTER) {
                                                while (photos.size > InAppCameraRules.MAX_BEFORE_AFTER_PHOTOS) {
                                                    runCatching {
                                                        java.io.File(photos.last().path).delete()
                                                    }
                                                    photos.removeAt(photos.lastIndex)
                                                }
                                                imageInfo = photos.firstOrNull()
                                            }
                                        }
                                        .padding(horizontal = 16.dp, vertical = 9.dp)
                                ) { Text(label, color = Color.White, fontSize = 14.sp) }
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (hasFlash) {
                                ScanIconButton(
                                    if (flashOn) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                                    if (flashOn) s("闪光开") else s("闪光关")
                                ) { toggleFlash() }
                            } else Box(Modifier.size(44.dp))
                            Box(
                                Modifier.size(76.dp).clip(CircleShape)
                                    .border(4.dp, Color.White, CircleShape)
                                    .clickable(enabled = !capturing) {
                                        if (scanMode != ScanMode.BARCODE &&
                                            !InAppCameraRules.canAddPhoto(photos.size + pendingPhotos, scanMode == ScanMode.BEFORE_AFTER)
                                        ) {
                                            cameraError = sNow("最多拍 3 张，先删掉一张再拍")
                                        } else takePhoto()
                                    }
                                    .padding(6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(Modifier.fillMaxSize().clip(CircleShape)
                                    .background(if (capturing) Color.Gray else Color.White))
                            }
                            ScanIconButton(Icons.Filled.PhotoLibrary, s("相册")) { pickImage.launch("image/*") }
                        }
                    }

                    // 识别设置抽屉：特殊说明/深度/糖油盐/烹饪/酱料/状态，
                    // 保存后参数拼进补充描述带入识别（深度识别升推理档）。
                    if (showRecSettings) {
                        Column(
                            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                                .background(CardWhite)
                                .navigationBarsPadding().padding(horizontal = 20.dp, vertical = 18.dp)
                                .verticalScroll(rememberScrollState())
                        ) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically) {
                                Text(s("取消"), fontSize = 14.sp, color = TextSecondary,
                                    modifier = Modifier.clickable { showRecSettings = false }.padding(6.dp))
                                Text(s("识别设置"), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                                Text(s("保存"), fontSize = 14.sp, color = QingJiGreenDark, fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.clickable {
                                        recSettings = draftSettings
                                        showRecSettings = false
                                    }.padding(6.dp))
                            }
                            Spacer(Modifier.height(18.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(s("特殊说明（可选）"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                                Text("${draftSettings.note.length}/100", fontSize = 12.sp, color = TextSecondary)
                            }
                            Spacer(Modifier.height(10.dp))
                            OutlinedTextField(
                                value = draftSettings.note,
                                onValueChange = { draftSettings = draftSettings.copy(note = it.take(100)) },
                                placeholder = { Text(s("输入特殊说明，帮助 AI 更准确地识别（最多100字）"), fontSize = 13.sp) },
                                modifier = Modifier.fillMaxWidth(),
                                minLines = 3
                            )
                            Spacer(Modifier.height(20.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically) {
                                Column {
                                    Text(s("深度识别"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                                    Text(s("更准确但识别更慢"), fontSize = 12.sp, color = TextSecondary)
                                }
                                Switch(checked = draftSettings.deep,
                                    onCheckedChange = { draftSettings = draftSettings.copy(deep = it) })
                            }
                            Spacer(Modifier.height(16.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                RecSettingChip(s("不吃配菜"), draftSettings.noSideDishes, Modifier.weight(1f)) {
                                    draftSettings = draftSettings.copy(noSideDishes = !draftSettings.noSideDishes)
                                }
                                RecSettingChip(s("已过水"), draftSettings.rinsed, Modifier.weight(1f)) {
                                    draftSettings = draftSettings.copy(rinsed = !draftSettings.rinsed)
                                }
                            }
                            RecSettingGroup(s("含糖量"), listOf("偏高", "正常", "偏低"), draftSettings.sugar) {
                                draftSettings = draftSettings.copy(sugar = it)
                            }
                            RecSettingGroup(s("含油量"), listOf("偏高", "正常", "偏低"), draftSettings.oil) {
                                draftSettings = draftSettings.copy(oil = it)
                            }
                            RecSettingGroup(s("含盐量"), listOf("偏高", "正常", "偏低"), draftSettings.salt) {
                                draftSettings = draftSettings.copy(salt = it)
                            }
                            RecSettingGroup(s("烹饪方式"), listOf("炸", "炒", "蒸", "煮", "烤", "生食", "其他"), draftSettings.cooking) {
                                draftSettings = draftSettings.copy(cooking = it)
                            }
                            RecSettingGroup(
                                s("是否添加酱料"), listOf("是", "否"),
                                when (draftSettings.sauce) { true -> "是"; false -> "否"; null -> null }
                            ) { draftSettings = draftSettings.copy(sauce = when (it) { "是" -> true; "否" -> false; else -> null }) }
                            RecSettingGroup(s("食物状态"), listOf("生的", "熟的"), draftSettings.state) {
                                draftSettings = draftSettings.copy(state = it)
                            }
                        }
                    }

                    // 历史抽屉：已保存餐食照片，只选不删（删照片去对应记录，免得记录缺图）。
                    if (showHistory) {
                        Column(
                            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                                .background(CardWhite)
                                .navigationBarsPadding().padding(16.dp)
                        ) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically) {
                                Text(s("拍照历史"), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                                Text(s("完成"), fontSize = 14.sp, color = QingJiGreenDark,
                                    modifier = Modifier.clickable { showHistory = false }.padding(6.dp))
                            }
                            Spacer(Modifier.height(10.dp))
                            if (historyPaths.isEmpty()) {
                                Text(s("还没有保存过的餐食照片"), fontSize = 13.sp, color = TextSecondary)
                            } else {
                                val limit = if (scanMode == ScanMode.BEFORE_AFTER)
                                    InAppCameraRules.MAX_BEFORE_AFTER_PHOTOS else InAppCameraRules.MAX_SCAN_PHOTOS
                                historyPaths.chunked(3).take(4).forEach { rowPaths ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        rowPaths.forEach { path ->
                                            val selected = path in selectedHistory
                                            Box(
                                                Modifier.weight(1f).height(84.dp).clip(RoundedCornerShape(10.dp))
                                                    .clickable {
                                                        if (selected) selectedHistory.remove(path)
                                                        else if (photos.size + selectedHistory.size < limit) {
                                                            selectedHistory.add(path)
                                                        }
                                                    }
                                            ) {
                                                AsyncImage(
                                                    model = java.io.File(path),
                                                    contentDescription = s("拍照历史"),
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                                if (selected) {
                                                    Text(
                                                        s("已选"), color = Color.White, fontSize = 11.sp,
                                                        modifier = Modifier.align(Alignment.TopEnd)
                                                            .background(QingJiGreen, RoundedCornerShape(8.dp))
                                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                        }
                                        repeat(3 - rowPaths.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                    Spacer(Modifier.height(8.dp))
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Box(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                    .background(if (selectedHistory.isEmpty()) QingJiGreenLight else QingJiGreen)
                                    .clickable(enabled = selectedHistory.isNotEmpty()) {
                                        selectedHistory.toList().forEach { handleFile(java.io.File(it), deleteSourceAfter = false) }
                                        selectedHistory.clear()
                                        showHistory = false
                                    }
                                    .padding(vertical = 13.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(s("添加到本次"), color = Color.White, fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        )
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

/** 扫描相机模式：拍照（最多3张）/ 饭前饭后（2张）/ 条码。 */
private enum class ScanMode { PHOTO, BEFORE_AFTER, BARCODE }

@androidx.compose.runtime.Composable
private fun ScanIconButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier.size(44.dp).clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.55f)).clickable { onClick() },
        contentAlignment = Alignment.Center
    ) { Icon(icon, contentDescription = description, tint = Color.White, modifier = Modifier.size(22.dp)) }
}

/** 识别设置单选组：与重新识别共用 RecognitionOptionGroup，只多一个「不选」。 */
@androidx.compose.runtime.Composable
private fun RecSettingGroup(
    title: String,
    options: List<String>,
    selected: String?,
    onSelect: (String?) -> Unit
) {
    Spacer(Modifier.height(22.dp))
    com.qingji.app.ui.components.RecognitionOptionGroup(
        title = title, options = options, selected = selected,
        includeNone = true, onSelect = onSelect
    )
}

@androidx.compose.runtime.Composable
private fun RecSettingChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    com.qingji.app.ui.components.RecognitionToggleChip(label, selected, modifier, onClick)
}
