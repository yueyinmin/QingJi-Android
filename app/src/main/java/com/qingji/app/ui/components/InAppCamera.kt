package com.qingji.app.ui.components

import android.util.Size
import android.view.Surface
import androidx.activity.compose.BackHandler
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.i18n.sNow
import java.io.File

/**
 * 应用内相机（拍照识别专用入口，组件本身可复用）。
 *
 * 为什么不用系统相机：跳出应用再回来，识别页状态和节奏都被打断；
 * 用户明确要求拍照留在应用内。现有组件里没有取景/拍摄能力，
 * 系统相机 Intent 也实现不了应用内取景，所以引进 CameraX
 * （官方生命周期感知相机库），只用 core/camera2/lifecycle/view 四件。
 *
 * 权限不在这里申请：调用方在用户点「拍照」时按需申请 CAMERA，
 * 授权后才显示本组件；不授权仍可从相册选图。
 * 拍好的文件交给调用方，走既有压缩（长边 1024、EXIF 方向校正）与识别管线。
 */
object InAppCameraRules {
    /** 扫描食物最多 3 张同餐多角度，饭前饭后固定 2 张。 */
    const val MAX_SCAN_PHOTOS = 3
    const val MAX_BEFORE_AFTER_PHOTOS = 2
    fun canAddPhoto(current: Int, beforeAfter: Boolean): Boolean =
        current < if (beforeAfter) MAX_BEFORE_AFTER_PHOTOS else MAX_SCAN_PHOTOS

    /** 闪光灯两档切换：关 -> 开 -> 关。 */
    fun nextFlashMode(current: Int): Int =
        if (current == ImageCapture.FLASH_MODE_ON) ImageCapture.FLASH_MODE_OFF
        else ImageCapture.FLASH_MODE_ON

    /** 翻转镜头：目标镜头不存在时保持当前，不绑一个不存在的镜头。 */
    fun toggledLens(current: Int, hasFront: Boolean, hasBack: Boolean): Int {
        val target = if (current == CameraSelector.LENS_FACING_BACK) {
            CameraSelector.LENS_FACING_FRONT
        } else {
            CameraSelector.LENS_FACING_BACK
        }
        val targetExists = if (target == CameraSelector.LENS_FACING_FRONT) hasFront else hasBack
        return if (targetExists) target else current
    }
}

@Composable
fun InAppCamera(
    createOutputFile: () -> File,
    onCaptured: (File) -> Unit,
    onClose: () -> Unit,
    onError: (String) -> Unit,
    // 扫描食物全屏相机 overlay：调用方画顶部餐次/时间、缩略图、模式与快门行；
    // 相机本体仍只管取景/对焦/闪光/拍摄，拍完不自动关闭，由调用方决定。
    overlay: (@Composable (
        takePhoto: () -> Unit,
        capturing: Boolean,
        flashOn: Boolean,
        hasFlash: Boolean,
        toggleFlash: () -> Unit
    ) -> Unit)? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var previewView by remember { mutableStateOf<PreviewView?>(null) }
    var cameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var lensFacing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var flashMode by remember { mutableIntStateOf(ImageCapture.FLASH_MODE_OFF) }
    var hasFront by remember { mutableStateOf(false) }
    var hasBack by remember { mutableStateOf(false) }
    var hasFlash by remember { mutableStateOf(false) }
    var capturing by remember { mutableStateOf(false) }

    BackHandler { onClose() }

    // 取景与拍摄同为 4:3、目标约 1920x1440：识别前还会压到长边 1024，
    // 不需要全传感器大图，文件小、压缩快；比例一致避免所见与所拍裁切不一致。
    val resolutionSelector = remember {
        ResolutionSelector.Builder()
            .setAspectRatioStrategy(
                AspectRatioStrategy(AspectRatio.RATIO_4_3, AspectRatioStrategy.FALLBACK_RULE_AUTO)
            )
            .setResolutionStrategy(
                ResolutionStrategy(
                    Size(1920, 1440),
                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                )
            )
            .build()
    }

    LaunchedEffect(previewView, lensFacing) {
        val view = previewView ?: return@LaunchedEffect
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            runCatching {
                val provider = future.get()
                cameraProvider = provider
                hasBack = provider.hasCamera(
                    CameraSelector.Builder().requireLensFacing(CameraSelector.LENS_FACING_BACK).build()
                )
                hasFront = provider.hasCamera(
                    CameraSelector.Builder().requireLensFacing(CameraSelector.LENS_FACING_FRONT).build()
                )
                // 选中的镜头不存在（无后摄设备等）时退到存在的那个，都没有就报错走相册。
                val facing = when {
                    lensFacing == CameraSelector.LENS_FACING_BACK && hasBack -> lensFacing
                    lensFacing == CameraSelector.LENS_FACING_FRONT && hasFront -> lensFacing
                    hasBack -> CameraSelector.LENS_FACING_BACK
                    hasFront -> CameraSelector.LENS_FACING_FRONT
                    else -> {
                        onError(sNow("这台设备没有可用相机，可以从相册选照片"))
                        onClose()
                        return@runCatching
                    }
                }
                if (facing != lensFacing) lensFacing = facing

                val preview = Preview.Builder()
                    .setResolutionSelector(resolutionSelector)
                    .build()
                    .also { it.surfaceProvider = view.surfaceProvider }
                val capture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setResolutionSelector(resolutionSelector)
                    .setFlashMode(flashMode)
                    .build()
                capture.targetRotation = view.display?.rotation ?: Surface.ROTATION_0
                provider.unbindAll()
                val bound = provider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.Builder().requireLensFacing(facing).build(),
                    preview,
                    capture
                )
                camera = bound
                imageCapture = capture
                hasFlash = bound.cameraInfo.hasFlashUnit()
            }.onFailure {
                onError(sNow("相机打开失败，可以从相册选照片"))
                onClose()
            }
        }, ContextCompat.getMainExecutor(context))
    }

    LaunchedEffect(flashMode) {
        imageCapture?.flashMode = flashMode
    }

    DisposableEffect(Unit) {
        onDispose { cameraProvider?.unbindAll() }
    }

    fun takePhoto() {
        val capture = imageCapture ?: return
        if (capturing) return
        capturing = true
        val file = createOutputFile()
        val options = ImageCapture.OutputFileOptions.Builder(file)
            .setMetadata(
                ImageCapture.Metadata().apply {
                    // 前摄默认镜像，拍食物/文字会左右翻；校正成所见方向。
                    isReversedHorizontal = lensFacing == CameraSelector.LENS_FACING_FRONT
                }
            )
            .build()
        capture.takePicture(
            options,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    capturing = false
                    onCaptured(file)
                }

                override fun onError(exception: ImageCaptureException) {
                    capturing = false
                    onError(sNow("拍照失败，再试一次或从相册选照片"))
                }
            }
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            factory = { ctx ->
                PreviewView(ctx).apply {
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                }.also { previewView = it }
            },
            modifier = Modifier.fillMaxSize()
        )
        // 点按对焦层：盖在取景上、按钮之下，坐标与 PreviewView 同尺寸。
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(camera) {
                    detectTapGestures { offset ->
                        val view = previewView ?: return@detectTapGestures
                        val point = view.meteringPointFactory.createPoint(offset.x, offset.y)
                        camera?.cameraControl?.startFocusAndMetering(
                            FocusMeteringAction.Builder(point).build()
                        )
                    }
                }
        )

        if (overlay != null) {
            overlay(
                { takePhoto() },
                capturing,
                flashMode == ImageCapture.FLASH_MODE_ON,
                hasFlash,
                { flashMode = InAppCameraRules.nextFlashMode(flashMode) }
            )
        } else {
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CameraRoundButton(text = s("关闭"), onClick = onClose)
            if (hasFlash) {
                CameraRoundButton(
                    text = if (flashMode == ImageCapture.FLASH_MODE_ON) s("闪光开") else s("闪光关"),
                    onClick = { flashMode = InAppCameraRules.nextFlashMode(flashMode) }
                )
            } else {
                Box(Modifier.size(52.dp))
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 28.dp, vertical = 22.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (hasFront && hasBack) {
                CameraRoundButton(
                    text = s("翻转"),
                    onClick = {
                        lensFacing = InAppCameraRules.toggledLens(lensFacing, hasFront, hasBack)
                    }
                )
            } else {
                Box(Modifier.size(52.dp))
            }
            // 快门：白圈 + 内芯，拍摄中变灰防连点。
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .border(4.dp, Color.White, CircleShape)
                    .clickable(enabled = !capturing && imageCapture != null) { takePhoto() }
                    .padding(6.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                        .background(if (capturing) Color.Gray else Color.White)
                )
            }
            Box(Modifier.size(52.dp))
        }
        }
    }
}

@Composable
private fun CameraRoundButton(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(52.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(text = text, color = Color.White, fontSize = 12.sp)
    }
}
