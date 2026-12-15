package com.qingji.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenLight
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * ============================================================
 * 饮水计量杯（QJ-WATERCUP-REFACTOR-V2 安全重构）
 * ------------------------------------------------------------
 * 竞品直筒杯身（上下同宽、杯壁竖直、杯底圆角、单圈椭圆杯口）+
 * 左壁短刻度 + 水内竖直反光 + 不均匀气泡 + 浮在水面上方的百分比胶囊；
 * 保留双层正弦波无限循环
 * （整数波长平移、相位归零无缝，当前页常驻、离屏/退后台暂停）与全部参数签名。
 * 本次按工单修正 5 类问题：
 *  1. P0 容量文字测量移出 Canvas 绘制帧，仅在文字/尺寸变化时重测；
 *  2. P0 animationEnabled 控制无限波浪/脉冲/按压的启停与恢复，默认 true 兼容老调用；
 *     注意：不复用 progressAnimation（设置里是「进度条动效」，语义仅覆盖进度条）。
 *  3. P1 气泡：固定种子对象池 + 完整底→面生命周期 + 速度/摆动周期连续 + 杯壁约束 + 水面淡出；
 *  4. P1 水位弹簧：动画原始值与绘制安全值分离，超调/越界都走 clamp；
 *  5. P2 杯底玻璃高光：用轮廓色半透明绘制，深浅主题自适应、小尺寸自动收窄。
 *
 * 点击反馈：整体水面振幅脉冲（非局部涟漪）+ 按压缩放 + 触觉反馈。
 * ============================================================
 */
@Composable
fun WaterCup(
    /** 当前完成度 0～1 */
    ratio: Float,
    /** 气泡量：0 关 / 1 少 / 2 标准 / 3 多 */
    bubbleLevel: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
    /** 传 null = 跟主题色；传固定色 = 用多彩语义色（首页传一套水蓝） */
    fillColor: Color? = null,
    surfaceColor: Color? = null,
    outlineColor: Color? = null,
    bubbleTint: Color? = null,
    /** 刻度颜色，null 跟杯壁轮廓色 */
    tickTint: Color? = null,
    /** 杯内容量文字（如 "1000/2500 ml"），null 不显示 */
    capacityText: String? = null,
    /**
     * QJ-WATERCUP-REFACTOR-V2：动效总开关，默认 true（旧调用行为不变）。
     * 关闭时：停止无限波浪、取消脉冲、停止按压缩放；水位直接 snap 到目标。
     * 与设置项 progressAnimation（进度条动效）语义不同，二者互不覆盖。
     */
    animationEnabled: Boolean = true
) {
    val safe = safeLevel(ratio)

    val outline = outlineColor ?: QingJiGreen.copy(alpha = 0.42f)
    val waterFill = fillColor ?: QingJiGreenLight
    val surface = surfaceColor ?: QingJiGreen.copy(alpha = 0.5f)
    val bubbleColor = bubbleTint ?: QingJiGreen.copy(alpha = 0.28f)
    val textNormal = outlineColor ?: Color(0xFF8A8F98)

    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val textMeasurer = rememberTextMeasurer()

    // ---------- 几何：尺寸变化才算一次，绘制帧只读 ----------
    var cupWidth by remember { mutableStateOf(0f) }
    var cupHeight by remember { mutableStateOf(0f) }
    val geometry = remember(cupWidth, cupHeight, density) {
        cupGeometry(cupWidth, cupHeight, density)
    }

    // ---------- 容量文字：真正缓存（P0） ----------
    // key 含文字内容、几何（含可用宽度）、density；动画帧变化不会触发重新测量。
    val textLayout = remember(capacityText, geometry, density, textMeasurer) {
        measureCupText(textMeasurer, capacityText, geometry, density)
    }

    // ---------- 百分比文字：只在整数百分比/几何变化时重测，绘制帧不 measure ----------
    val percentInt = (ratio.coerceAtLeast(0f) * 100f).roundToInt().coerceAtMost(999)
    val percentLayout = remember(percentInt, geometry, density, textMeasurer) {
        measureCupText(
            textMeasurer, "$percentInt%", geometry, density,
            startSp = 15f, weight = androidx.compose.ui.text.font.FontWeight.Bold
        )
    }

    // ---------- 气泡对象池：bubbleLevel 变化才重建 ----------
    val bubbleSpecs = remember(bubbleLevel) { buildBubbleSpecs(bubbleLevel) }

    // ---------- 水位弹簧（P1） ----------
    // levelReady：首帧 snap 落在当前水位，避免切 Tab 回来从 0 涨一遍。
    var levelReady by remember { mutableStateOf(false) }
    // 只持有 State 本体，水位值在 Canvas 绘制阶段读取，避免逐帧重组整个组件。
    val levelRawState = animateFloatAsState(
        targetValue = safe,
        animationSpec = if (!animationEnabled || !levelReady) {
            snap()
        } else {
            spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMedium
            )
        },
        label = "waterLevelRaw"
    )
    LaunchedEffect(Unit) { levelReady = true }

    // ---------- 整体水面振幅脉冲（P1，非局部涟漪） ----------
    val pulse = remember { Animatable(0f) }
    var lastTarget by remember { mutableStateOf(safe) }
    LaunchedEffect(safe) {
        if (safe != lastTarget) {
            lastTarget = safe
            if (animationEnabled) {
                pulse.snapTo(1f)
                pulse.animateTo(0f, tween(durationMillis = 1100, easing = FastOutSlowInEasing))
            } else {
                pulse.snapTo(0f)
            }
        }
    }
    // 关闭动效：立刻取消进行中的脉冲，避免继续逐帧重绘。
    LaunchedEffect(animationEnabled) {
        if (!animationEnabled) {
            pulse.stop()
            pulse.snapTo(0f)
        }
    }
    // ---------- 无限波浪相位：用 Animatable 手动驱动，关闭时真正 stop ----------
    // 不用 rememberInfiniteTransition：那个在开关关闭后仍持续推进 state，
    // 会造成无意义的逐帧重组。Animatable 关闭后停住，绘制帧才真正静止。
    // 相位只存 Animatable 本体，值在 Canvas 绘制阶段读取（见下方 phase），
    // 逐帧推进只失效绘制、不重组。phase 0→1 为一个完整周期：
    // 两层波浪每周期都平移整数个波长、气泡速度为整数倍，
    // 因此 snap 回 0 时首尾视觉完全一致，无缝衔接（不用 Reverse 掩盖）。
    val wavePhase = remember { Animatable(0f) }
    // 波浪在当前界面常驻流动；离开界面时组合销毁自然停止，
    // App 退到后台（生命周期非 RESUMED）也暂停，不空转耗电。
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var resumed by remember {
        mutableStateOf(
            lifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
        )
    }
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> resumed = true
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE,
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> resumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val waveActive = animationEnabled && resumed
    LaunchedEffect(waveActive) {
        if (waveActive) {
            while (isActive) {
                val remaining = (1f - bubblePhase.value).coerceIn(0f, 1f)
                bubblePhase.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(
                        durationMillis = (12000 * remaining).toInt().coerceAtLeast(1),
                        easing = LinearEasing
                    )
                )
                bubblePhase.snapTo(0f)
            }
        } else {
            bubblePhase.stop()
        }
    }
    LaunchedEffect(waveActive) {
        if (waveActive) {
            while (isActive) {
                // 暂停后从冻结相位续跑到 1，不跳回起点；归零靠整数周期保证无缝。
                val remaining = (1f - wavePhase.value).coerceIn(0f, 1f)
                wavePhase.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(
                        durationMillis = (2800 * remaining).toInt().coerceAtLeast(1),
                        easing = LinearEasing
                    )
                )
                wavePhase.snapTo(0f)
            }
        } else {
            wavePhase.stop()
        }
    }

    // ---------- 点击反馈：按压缩放 + 触觉 ----------
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScaleState = animateFloatAsState(
        targetValue = if (pressed && animationEnabled) 0.96f else 1f,
        animationSpec = if (animationEnabled) spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessHigh
        ) else snap(),
        label = "waterCupPress"
    )

    Canvas(
        modifier = modifier
            .graphicsLayer {
                scaleX = pressScaleState.value
                scaleY = pressScaleState.value
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onClick()
                }
            )
            // 尺寸回写（px）：只在这里更新，触发几何与文字测量缓存失效。
            .then(Modifier.onSizeChanged { size ->
                if (size.width != cupWidth.toInt() || size.height != cupHeight.toInt()) {
                    cupWidth = size.width.toFloat()
                    cupHeight = size.height.toFloat()
                }
            })
    ) {
        // 尺寸首帧还未回写时，Canvas 已有实际 size，直接用它画，避免空白一帧。
        val g = if (geometry.width > 0f && geometry.height > 0f) {
            geometry
        } else {
            cupGeometry(size.width, size.height, density)
        }

        // 竞品直筒杯身：杯壁竖直、上下同宽，杯底圆角；不再斜收成梯形。
        val r = g.cornerRadius
        val cupPath = Path().apply {
            moveTo(g.centerX - g.topHalf, g.top)
            lineTo(g.centerX + g.topHalf, g.top)
            lineTo(g.centerX + g.topHalf, g.bottom - r)
            quadraticBezierTo(g.centerX + g.topHalf, g.bottom, g.centerX + g.topHalf - r, g.bottom)
            lineTo(g.centerX - g.topHalf + r, g.bottom)
            quadraticBezierTo(g.centerX - g.topHalf, g.bottom, g.centerX - g.topHalf, g.bottom - r)
            close()
        }
        // 水体内缩一圈：竞品水体与杯壁之间留玻璃白边，水不贴壁。
        val innerHalf = g.topHalf - g.waterInset
        val innerBottom = g.bottom - g.waterInset * 0.8f
        val innerR = (r - g.waterInset * 0.5f).coerceAtLeast(2.dp.toPx())
        val waterClipPath = Path().apply {
            moveTo(g.centerX - innerHalf, g.top)
            lineTo(g.centerX + innerHalf, g.top)
            lineTo(g.centerX + innerHalf, innerBottom - innerR)
            quadraticBezierTo(g.centerX + innerHalf, innerBottom, g.centerX + innerHalf - innerR, innerBottom)
            lineTo(g.centerX - innerHalf + innerR, innerBottom)
            quadraticBezierTo(g.centerX - innerHalf, innerBottom, g.centerX - innerHalf, innerBottom - innerR)
            close()
        }

        // 绘制阶段读取动画状态：水位由饮水进度弹簧决定（有限动画，不随波浪周期重置），
        // 相位只驱动波浪平移与气泡生命周期，三层互不带动。
        val levelSafe = safeLevel(levelRawState.value)
        val phase = wavePhase.value
        val waterTop = waterTopY(g, levelSafe)
        val amp = safeAmplitude(5.0.dp.toPx() * (1f + 3.2f * pulse.value), g)
        val shift = waveShift(phase, g.waveLen, FRONT_WAVE_CYCLES_PER_LOOP)
        val backWaveLen = g.waveLen * BACK_WAVE_LEN_RATIO
        val backShift = waveShift(phase, backWaveLen, BACK_WAVE_CYCLES_PER_LOOP, BACK_WAVE_OFFSET_CYCLES)

        fun wavePath(yTop: Float, amplitude: Float, sh: Float, len: Float, closeBottom: Boolean): Path {
            val p = Path()
            val n = 24
            p.moveTo(g.centerX - innerHalf, waveY(yTop, amplitude, g.centerX - innerHalf, sh, len))
            for (i in 1..n) {
                val x = g.centerX - innerHalf + (innerHalf * 2) * i / n
                p.lineTo(x, waveY(yTop, amplitude, x, sh, len))
            }
            if (closeBottom) {
                p.lineTo(g.centerX + innerHalf, innerBottom)
                p.lineTo(g.centerX - innerHalf, innerBottom)
                p.close()
            }
            return p
        }

        // ---- 杯内：水体/气泡裁进内缩水区，留出玻璃白边 ----
        clipPath(waterClipPath) {
            if (levelSafe > 0.02f) {
                drawPath(
                    wavePath(waterTop - 2.5.dp.toPx(), amp * 1.15f, backShift, backWaveLen, true),
                    waterFill.copy(alpha = 0.5f)
                )
                // 水体纵向渐变：水面浅、杯底深，不同水位深浅自然过渡。
                drawPath(
                    wavePath(waterTop, amp, shift, g.waveLen, true),
                    brush = Brush.verticalGradient(
                        colors = listOf(surface.copy(alpha = 0.72f), waterFill, waterFill.copy(alpha = 0.94f)),
                        startY = waterTop,
                        endY = innerBottom
                    )
                )
                drawPath(
                    wavePath(waterTop, amp, shift, g.waveLen, false),
                    surface,
                    style = Stroke(width = g.stroke)
                )
            }

            // 气泡：完整底→面生命周期，接近水面淡出；level=0 时 count=0 直接不进循环。
            if (bubbleSpecs.isNotEmpty() && levelSafe > 0f) {
                // 水位越高气泡越多（低水位也保留两颗），数量随水位自然增减。
                val count = if (levelSafe > 0.03f) {
                    maxOf(2, (bubbleSpecs.size * levelSafe).toInt()).coerceAtMost(bubbleSpecs.size)
                } else 0
                repeat(count) { index ->
                    val frame = bubbleFrameAt(bubbleSpecs[index], phase, g, waterTop, density) ?: return@repeat
                    // 气泡改回原画法（半透明填充 + 细边 + 左上小高光），
                    // 只把三层颜色整体变浅，与直筒杯身更和谐。
                    drawCircle(
                        color = bubbleColor.copy(alpha = bubbleColor.alpha * frame.alpha * 0.32f),
                        radius = frame.radius,
                        center = Offset(frame.x, frame.y)
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = 0.20f * frame.alpha),
                        radius = frame.radius,
                        center = Offset(frame.x, frame.y),
                        style = Stroke(width = g.stroke * 0.55f)
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = 0.38f * frame.alpha),
                        radius = frame.radius * 0.32f,
                        center = Offset(frame.x - frame.radius * 0.35f, frame.y - frame.radius * 0.35f)
                    )
                }
            }

            // 左侧玻璃反光：水内竖直圆头高光条（竞品式），只在水里出现；
            // 水位低时随水面缩短，不再整杯贴一条斜白带。
            if (levelSafe > 0.02f) {
                val refl = glassReflection(g)
                val reflTop = maxOf(refl.topY, waterTop + 6.dp.toPx())
                val reflBottom = minOf(refl.bottomY, innerBottom - 4.dp.toPx())
                if (reflBottom > reflTop + 8.dp.toPx()) {
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.30f),
                        topLeft = Offset(refl.topOuterX, reflTop),
                        size = Size(refl.topInnerX - refl.topOuterX, reflBottom - reflTop),
                        cornerRadius = CornerRadius((refl.topInnerX - refl.topOuterX) / 2f)
                    )
                }
            }
        }

        // 左壁短刻度：画在玻璃白边上（水区之外），竞品式等长短横线。
        val tickColor = tickTint ?: outline
        cupTicks(g).forEach { tick ->
            drawLine(
                color = tickColor.copy(alpha = 0.45f),
                start = Offset(tick.startX, tick.y),
                end = Offset(tick.endX, tick.y),
                strokeWidth = g.stroke * 0.85f,
                cap = StrokeCap.Round
            )
        }

        // ---- 杯口：单圈浅椭圆（不要内圈） + 直筒杯壁描边 ----
        drawOval(
            color = outline.copy(alpha = 0.55f),
            topLeft = Offset(g.centerX - g.topHalf, g.top - g.mouth / 2),
            size = Size(g.topHalf * 2, g.mouth),
            style = Stroke(width = g.stroke)
        )
        val wallPath = Path().apply {
            moveTo(g.centerX - g.topHalf, g.top)
            lineTo(g.centerX - g.topHalf, g.bottom - r)
            quadraticBezierTo(g.centerX - g.topHalf, g.bottom, g.centerX - g.topHalf + r, g.bottom)
            lineTo(g.centerX + g.topHalf - r, g.bottom)
            quadraticBezierTo(g.centerX + g.topHalf, g.bottom, g.centerX + g.topHalf, g.bottom - r)
            lineTo(g.centerX + g.topHalf, g.top)
        }
        drawPath(wallPath, color = outline.copy(alpha = 0.65f), style = Stroke(width = g.stroke))

        // ---- 百分比胶囊：浅蓝圆角胶囊 + 底部小尖角，浮在水面上方，
        // 随波浪相位轻微上下浮（正弦一周期首尾同值，无缝不跳）。
        // 满水时胶囊上探盖住杯口，与竞品 100% 一致，所以不裁进杯身。
        val percent = percentLayout
        if (percent != null) {
            val bob = if (animationEnabled) percentBobPx(phase, 1.2.dp.toPx()) else 0f
            val capsule = percentCapsule(
                g, levelSafe,
                percent.layout.size.width.toFloat(),
                percent.layout.size.height.toFloat(),
                density
            )
            val centerY = capsule.centerY + bob
            val left = g.centerX - capsule.width / 2f
            val topY = centerY - capsule.height / 2f
            val capsuleFill = Color.White.copy(alpha = 0.88f)
            val capsuleStroke = surface.copy(alpha = 0.85f)
            // 小尖角：胶囊底边中心向下的小三角，尖端指向水面。
            val pointerPath = Path().apply {
                moveTo(g.centerX - 5.dp.toPx(), topY + capsule.height - 1.dp.toPx())
                lineTo(g.centerX + 5.dp.toPx(), topY + capsule.height - 1.dp.toPx())
                lineTo(g.centerX, topY + capsule.height + capsule.pointerHeight)
                close()
            }
            drawPath(pointerPath, color = capsuleFill)
            drawRoundRect(
                color = capsuleFill,
                topLeft = Offset(left, topY),
                size = Size(capsule.width, capsule.height),
                cornerRadius = CornerRadius(capsule.height * 0.38f)
            )
            drawRoundRect(
                color = capsuleStroke,
                topLeft = Offset(left, topY),
                size = Size(capsule.width, capsule.height),
                cornerRadius = CornerRadius(capsule.height * 0.38f),
                style = Stroke(width = g.stroke)
            )
            drawText(
                textLayoutResult = percent.layout,
                color = waterFill.copy(alpha = 0.95f),
                topLeft = Offset(
                    g.centerX - percent.layout.size.width / 2f,
                    centerY - percent.layout.size.height / 2f
                )
            )
        }

        // ---- 容量文字：用缓存好的布局，绘制帧不做任何 measure ----
        val cached = textLayout
        if (cached != null && levelSafe > 0.1f) {
            val inWater = g.textY > waterTop
            val color = if (inWater) Color.White.copy(alpha = 0.92f) else textNormal.copy(alpha = 0.85f)
            // 7sp 下限仍放不下的极长文字由 clip 兜底，绝不越出杯壁。
            clipPath(cupPath) {
                drawText(
                    textLayoutResult = cached.layout,
                    color = color,
                    topLeft = Offset(g.centerX - cached.layout.size.width / 2f, g.textY - cached.layout.size.height / 2f)
                )
            }
        }
    }
}
