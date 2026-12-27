package com.qingji.app.ui.screen.record

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.qingji.app.data.local.entity.RecognitionTaskEntity
import com.qingji.app.data.local.entity.RecognitionTaskStatus
import com.qingji.app.data.recognition.RecognitionImagePaths
import com.qingji.app.data.sticker.FoodStickerGenerator
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.ScreenBackground
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 等待页胶囊/按钮压在强模糊原图上，深浅主题都用固定浅色保证可读
 * （与相机页同类覆盖层口径），不是页面容器白底。
 */
private val OverlayChipWhite = Color(0xFFFFFFFF)

/**
 * 等待阶段文案（中文原文为键，展示时走 s()）。
 * 排队是真实状态；运行中按已等待时长映射阶段，不编假进度百分比：
 * 模型一次请求返回前没有中间事件，阶段只是让用户知道还在推进。
 */
internal fun recognitionWaitingStageKey(executionStatus: String, elapsedSeconds: Long): String =
    when {
        executionStatus == RecognitionTaskStatus.QUEUED -> "排队中…"
        elapsedSeconds < 6 -> "食物识别中…"
        elapsedSeconds < 14 -> "营养分析中…"
        else -> "热量计算中…"
    }

/** 已等待秒数：从任务创建（或开始执行）起算，不为负。 */
internal fun recognitionElapsedSeconds(task: RecognitionTaskEntity, nowMs: Long): Long {
    val start = task.startedAt ?: task.createdAt
    return ((nowMs - start) / 1000).coerceAtLeast(0)
}

/**
 * v1.5.7 可退出识别等待页（C 版定版）。
 *
 * 没识别出来之前：原图强模糊打底（Android 12 以下 blur 不生效，靠压暗兜底，
 * 不引第三方模糊库）；抠图与识别并行跑，贴纸好了先浮现在模糊图上面，
 * 带一道光扫过。识别完成自动切回候选卡页（调用方按状态切换）。
 *
 * 这页是可选项不是锁：「先离开，后台继续识别」回首页，任务照常在后台跑，
 * 完成发通知、首页占位行待确认；「取消识别」走既有取消链路（代次保护）。
 * 等待贴纸是临时文件（cacheDir），离开本页即删，不进贴纸缓存、不进备份；
 * 正式贴纸仍在确认保存后由仓储生成，口径不变。
 */
@Composable
fun RecognitionWaitingView(
    task: RecognitionTaskEntity,
    onLeave: () -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    val imageFile = remember(task.imagePathsJson) {
        RecognitionImagePaths.decode(task.imagePathsJson).firstOrNull()?.let { ref ->
            File(ref.archivePath).takeIf { it.exists() }
                ?: File(ref.uploadPath).takeIf { it.exists() }
        }
    }

    var nowMs by remember(task.id) { mutableLongStateOf(System.currentTimeMillis()) }
    // 计时键带 startedAt：重新认领后立刻按新起点走秒，不沿用旧协程的节奏；
    // 先刷一次当前时间再进循环，回前台第一帧秒数就是真实值不冻结。
    LaunchedEffect(task.id, task.startedAt) {
        nowMs = System.currentTimeMillis()
        while (true) {
            delay(1000)
            nowMs = System.currentTimeMillis()
        }
    }
    val elapsed = recognitionElapsedSeconds(task, nowMs)
    val stageKey = recognitionWaitingStageKey(task.executionStatus, elapsed)

    // 并行抠图：失败/无 GMS 降级方图都不阻断等待，生成器已记可导出日志。
    var stickerFile by remember(task.id) { mutableStateOf<File?>(null) }
    LaunchedEffect(task.id, imageFile?.absolutePath) {
        val source = imageFile ?: return@LaunchedEffect
        val tempDir = File(context.cacheDir, "recognition_waiting_stickers")
        // 贴纸只是等待页装饰：20 秒没好就放弃，不与识别抢资源拖死页面；
        // 原图预览先行显示（见下方），没贴纸也不再只有一片模糊。
        stickerFile = withTimeoutOrNull(20_000) {
            FoodStickerGenerator
                .generate(context, source.absolutePath, outputDir = tempDir)
                .getOrNull()?.file
        }
    }
    DisposableEffect(task.id) {
        onDispose {
            // 临时贴纸离开即删；正式贴纸保存后另行生成，不留孤儿占缓存。
            runCatching { stickerFile?.delete() }
        }
    }

    val sweep = rememberInfiniteTransition(label = "stickerSweep")
    val sweepProgress by sweep.animateFloat(
        initialValue = -0.6f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(
            animation = tween(2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "stickerSweepProgress"
    )
    val breathe = rememberInfiniteTransition(label = "waitingBreathe")
    val breatheScale by breathe.animateFloat(
        initialValue = 1f,
        targetValue = 1.03f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400),
            repeatMode = RepeatMode.Reverse
        ),
        label = "waitingBreatheScale"
    )

    // 贴纸落位（2026-12-26 mulin 定）：抠图好了不是直接浮现，
    // 从上方带着纸面感落下来、spring 弹一下落稳，像贴到纸上。
    val landing = remember(task.id) { Animatable(0f) }
    LaunchedEffect(stickerFile?.absolutePath) {
        if (stickerFile != null && landing.value < 1f) {
            landing.animateTo(
                1f,
                spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessLow)
            )
        }
    }
    val density = LocalDensity.current
    val landingDropPx = with(density) { 130.dp.toPx() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ScreenBackground)
    ) {
        // 强模糊原图打底：放大一圈盖住模糊边缘的透明带。
        if (imageFile != null) {
            AsyncImage(
                // 模糊底图只解小图：全尺寸解码 + 56dp blur 是冷启动内存大户
                model = coil.request.ImageRequest.Builder(context)
                    .data(imageFile).size(512).build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { scaleX = 1.25f; scaleY = 1.25f }
                    .blur(56.dp)
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.28f))
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(OverlayChipWhite.copy(alpha = 0.88f))
                        .clickable { onLeave() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = s("先离开，后台继续识别"),
                        tint = Color(0xFF22301F),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Spacer(Modifier.weight(1f))

            // 贴纸先行：没好之前只见模糊原图，好了贴纸浮到上面。
            Box(
                modifier = Modifier.size(248.dp),
                contentAlignment = Alignment.Center
            ) {
                val sticker = stickerFile
                if (sticker != null) {
                    // 纸面感：白纸背卡 + 投影 + 微倾，贴纸贴在纸上；
                    // 落位动画驱动整张纸（位移/倾角/缩放/淡入），落稳后只剩呼吸。
                    Box(
                        modifier = Modifier
                            .size(248.dp)
                            .graphicsLayer {
                                val p = landing.value
                                translationY = (1f - p) * -landingDropPx
                                rotationZ = -2f + (1f - p) * -6f
                                val landScale = 1.12f - 0.12f * p
                                scaleX = landScale * breatheScale
                                scaleY = landScale * breatheScale
                                alpha = (p * 2.4f).coerceIn(0f, 1f)
                                shadowElevation = 18.dp.toPx()
                                shape = RoundedCornerShape(28.dp)
                                clip = false
                            }
                            .background(OverlayChipWhite, RoundedCornerShape(28.dp))
                            .padding(14.dp)
                    ) {
                        AsyncImage(
                            model = sticker,
                            contentDescription = s("食物贴纸"),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                        // 一道光扫过贴纸（只动绘制层，不重组整页）。
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(20.dp))
                                .graphicsLayer {
                                    translationX = (sweepProgress - 0.5f) * size.width
                                }
                                .rotate(18f)
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(
                                            Color.Transparent,
                                            Color.White.copy(alpha = 0.35f),
                                            Color.Transparent
                                        )
                                    )
                                )
                        )
                    }
                } else if (imageFile != null) {
                    // 贴纸没好（或抠图失败/超时）先显原图拍立得预览，
                    // 不让用户对着一片模糊猜任务死没死。
                    Box(
                        modifier = Modifier
                            .size(248.dp)
                            .background(OverlayChipWhite, RoundedCornerShape(28.dp))
                            .padding(14.dp)
                    ) {
                        AsyncImage(
                            model = coil.request.ImageRequest.Builder(context)
                                .data(imageFile).size(512).build(),
                            contentDescription = s("识别依据的照片"),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(20.dp))
                        )
                    }
                } else if (imageFile == null) {
                    // 文字/语音任务没有原图：原文当主角，不假装有照片。
                    Text(
                        text = task.textInput.orEmpty().ifBlank { s("识别中…") },
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color.Black.copy(alpha = 0.35f))
                            .padding(horizontal = 18.dp, vertical = 14.dp)
                    )
                }
            }

            Spacer(Modifier.height(28.dp))

            // 阶段胶囊 + 已等待时长
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(OverlayChipWhite.copy(alpha = 0.92f))
                    .padding(horizontal = 16.dp, vertical = 9.dp)
            ) {
                Box(
                    Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(QingJiGreen)
                        .graphicsLayer { alpha = 0.45f + (breatheScale - 1f) * 12f }
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = s(stageKey),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF22301F)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = s("已等待") + " ${elapsed}s",
                    fontSize = 12.sp,
                    color = Color(0xFF5A6B57)
                )
            }

            Spacer(Modifier.height(18.dp))
            Text(
                text = if (elapsed >= 90) {
                    s("识别比平时久，可以先离开，好了会通知你；一直没结果可取消后重试")
                } else {
                    s("可以先去忙，好了通知你")
                },
                fontSize = 14.sp,
                color = Color.White,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(16.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(RoundedCornerShape(50))
                    .background(OverlayChipWhite)
                    .clickable { onLeave() },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = s("先离开，后台继续识别"),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = QingJiGreen
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = s("取消识别"),
                fontSize = 14.sp,
                color = Color.White.copy(alpha = 0.85f),
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable { onCancel() }
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            )
            Spacer(Modifier.height(20.dp))
        }
    }
}
