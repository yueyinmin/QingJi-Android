package com.qingji.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

/**
 * ============================================================
 * 十一种进度条特效（QJ-PROGRESS-V2 九种 + v1.5.3 圆点胶囊/达标粒子）
 * ------------------------------------------------------------
 * 统一动画管理 + 十一种独立绘制策略，单文件实现，避免过度抽象。
 *
 * 生命周期规则：
 *  - SIMPLE / SEGMENT / DOT_CAPSULE 静态，不启动无限动画；
 *  - GOAL_PARTICLE 平时简洁填充，只在达标时绽放一次后停住，不常驻循环
 *    （选择页预览例外：选中项循环绽放方便看效果，仍受可见性闸门管）；
 *  - 无可见填充（progress<=0）不启动无限动画；
 *  - animationEnabled=false 停止正在运行的循环；重新开启恢复；
 *  - style 切换时复位相位，不会叠加多个循环协程。
 * ============================================================
 */
@Composable
fun StyledProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    color: Color = com.qingji.app.ui.theme.QingJiGreen,
    // 轨道半透明跟卡片融合（ProgressTrackColor 带 trackAlpha），不再用实心分隔线灰
    trackColor: Color = com.qingji.app.ui.theme.ProgressTrackColor,
    barHeight: Dp = 6.dp,
    style: ProgressBarStyle = ProgressBarStyle.SIMPLE,
    animationEnabled: Boolean = true,
    /** 进度值补间：默认关，由调用方（如首页 kcal 进度条）自行控制动画。 */
    animateProgress: Boolean = false,
    /**
     * 仅供选择页/设置入口预览达标粒子：预览固定 68% 不达标，不开这个开关
     * 就看不到粒子长什么样。真实进度条不传，粒子只由真实达标触发。
     */
    previewGoalReached: Boolean = false
) {
    // 可见性闸门：离页（切 Tab 生命周期降级）/滚出屏幕/退后台都停循环，
    // 回到可见处从冻结相位续跑。与水杯共用同一套判断。
    val (animationActive, visibilityModifier) = rememberAnimationActive(animationEnabled)
    val target = safeProgress(progress)
    val shown by animateFloatAsState(
        targetValue = target,
        animationSpec = if (animateProgress && animationActive) {
            tween(400, easing = FastOutSlowInEasing)
        } else snap(),
        label = "styledProgressValue"
    )
    val safe = safeProgress(shown)

    // ---------- 统一无限相位：单一 Animatable owner ----------
    // 分段/圆点胶囊是静态形态，和简洁细条一样不启动循环；
    // 达标粒子也不走无限循环（下方单独一次性绽放），避免达标后常驻耗电。
    val animatedStyles = style != ProgressBarStyle.SIMPLE &&
        style != ProgressBarStyle.SEGMENT &&
        style != ProgressBarStyle.DOT_CAPSULE &&
        style != ProgressBarStyle.GOAL_PARTICLE
    val needLoop = animationActive && animatedStyles && safe > 0f
    val phaseAnim = remember { Animatable(0f) }
    // 只在换样式时复位相位；离页/离屏暂停再回来不跳回起点。
    LaunchedEffect(style) { phaseAnim.snapTo(0f) }
    LaunchedEffect(needLoop) {
        if (needLoop) {
            // 约 30fps 封顶：慢速特效不跟高刷新率逐帧重绘。
            runCappedPhaseLoop(
                periodMillis = 2800L,
                currentPhase = { phaseAnim.value },
                setPhase = { phaseAnim.snapTo(it) }
            )
        } else if (style != ProgressBarStyle.GOAL_PARTICLE) {
            phaseAnim.stop()
        }
    }

    // ---------- 达标粒子：达标触发一次，绽放完停在简洁填充 ----------
    val goalReached = previewGoalReached || isGoalReached(safe)
    var goalBurstDone by remember(style) { mutableStateOf(false) }
    LaunchedEffect(style, goalReached, animationActive, previewGoalReached) {
        if (style != ProgressBarStyle.GOAL_PARTICLE) return@LaunchedEffect
        if (!goalReached) {
            goalBurstDone = false
            phaseAnim.snapTo(0f)
            return@LaunchedEffect
        }
        if (!animationActive) {
            // 关动效/离屏/未选中预览：停在静态帧，粒子可见但不动画、不耗电。
            phaseAnim.snapTo(GOAL_PARTICLE_STATIC_PHASE)
            return@LaunchedEffect
        }
        if (previewGoalReached) {
            // 选择页选中项循环绽放看效果；约 30fps 封顶 + 可见性闸门同其它特效。
            runCappedPhaseLoop(
                periodMillis = 1800L,
                currentPhase = { phaseAnim.value },
                setPhase = { phaseAnim.snapTo(it) }
            )
            return@LaunchedEffect
        }
        if (goalBurstDone) {
            phaseAnim.snapTo(1f) // 已绽放过：回到页面不再重放，停在简洁填充
            return@LaunchedEffect
        }
        // 一次性绽放约 1.6 秒，同样约 30fps 封顶；中途离页被取消则不标记完成，
        // 回到可见处重新绽放，不会冻在半空。
        phaseAnim.snapTo(0f)
        var startFrame = 0L
        var lastUpdate = 0L
        while (phaseAnim.value < 1f) {
            val frame = withFrameMillis { it }
            if (startFrame == 0L) {
                startFrame = frame
                lastUpdate = frame
            } else if (frame - lastUpdate >= PHASE_FRAME_INTERVAL_MS) {
                lastUpdate = frame
                phaseAnim.snapTo(
                    ((frame - startFrame).toFloat() / 1600f).coerceIn(0f, 1f)
                )
            }
        }
        goalBurstDone = true
    }

    // ---------- 绘制资源：尺寸无关的颜色/对象池只建一次 ----------
    val bubbles = remember(style) {
        // A 版液体只留 3 个慢速小泡
        if (style == ProgressBarStyle.LIQUID) buildProgressBubbles(3) else emptyList()
    }
    val reusablePath = remember { Path() }
    val stripePath = remember { Path() }
    val wavePath = remember { Path() }

    // barHeight 必须落到 Canvas 自身尺寸：Compose 的 Canvas 无显式尺寸时会测成 0×0，
    // 触发 h<=0 的 return，进度条整条消失（1.4.5 首页/营养素/减重条全没的根因）。
    // 默认 fillMaxWidth+barHeight 兜底「调用方未指定尺寸」；调用方 modifier 放链尾
    // （Compose 链尾=外层，约束优先），设置页预览传 height(10.dp).fillMaxWidth(0.42f)，
    // 会盖掉默认值，保持 0.42 宽 / 10dp 高不变。
    Canvas(Modifier.fillMaxWidth().height(barHeight).then(visibilityModifier).then(modifier)) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        val radius = h / 2f
        val trackPath = reusablePath.apply {
            rewind()
            addRoundRect(
                androidx.compose.ui.geometry.RoundRect(
                    0f, 0f, w, h,
                    androidx.compose.ui.geometry.CornerRadius(radius, radius)
                )
            )
        }
        drawPath(trackPath, trackColor)

        val fw = fillWidth(safe, w)
        if (fw <= 0f) {
            // 圆点胶囊 0% 也要露未点亮圆点，否则和简洁细条看不出区别。
            if (style == ProgressBarStyle.DOT_CAPSULE) drawDotCapsule(w, 0f, h, color)
            return@Canvas
        }
        val fillPath = reusablePath.apply {
            rewind()
            addRoundRect(
                androidx.compose.ui.geometry.RoundRect(
                    0f, 0f, fw, h,
                    androidx.compose.ui.geometry.CornerRadius(
                        radius.coerceAtMost(fw / 2f),
                        radius.coerceAtMost(fw / 2f)
                    )
                )
            )
        }

        when (style) {
            ProgressBarStyle.SIMPLE -> drawPath(fillPath, color)
            ProgressBarStyle.COMET -> drawComet(fillPath, fw, h, phaseAnim.value, color)
            ProgressBarStyle.SHIMMER -> drawShimmer(fillPath, fw, h, phaseAnim.value, color)
            ProgressBarStyle.LIQUID -> drawLiquid(fillPath, fw, h, phaseAnim.value, bubbles, color, wavePath)
            ProgressBarStyle.STRIPE -> drawStripe(fillPath, fw, h, phaseAnim.value, color, stripePath)
            ProgressBarStyle.AURORA -> drawAurora(fillPath, fw, h, phaseAnim.value, color)
            ProgressBarStyle.PULSE -> drawPulse(fw, h, phaseAnim.value, color, wavePath)
            ProgressBarStyle.SPARKLE -> drawSparkle(fillPath, fw, h, phaseAnim.value, color)
            ProgressBarStyle.SEGMENT -> drawSegment(fillPath, fw, w, h, color, trackColor)
            ProgressBarStyle.DOT_CAPSULE -> drawDotCapsule(w, fw, h, color)
            ProgressBarStyle.GOAL_PARTICLE -> drawGoalParticle(
                fillPath, fw, h, phaseAnim.value, color,
                showParticles = goalReached
            )
        }
    }
}

// ---------------- 十一种绘制策略 ----------------

private fun DrawScope.drawComet(path: Path, w: Float, h: Float, phase: Float, color: Color) {
    // A 版：整条填充常驻（旧版只画尾段，前段填充直接消失），
    // 拖尾高光只亮最后 1/4，小光核 + 收进轨道内的光晕，呼吸只变透明度不放大。
    clipPath(path) {
        drawRect(color)
        val tailLen = cometTailLength(w)
        val headX = (w - h / 2f).coerceAtLeast(w / 2f)
        if (tailLen > 0f) {
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(Color.Transparent, brighten(color).copy(alpha = 0.55f)),
                    start = Offset(w - tailLen, h / 2f),
                    end = Offset(w, h / 2f)
                ),
                topLeft = Offset(w - tailLen, 0f),
                size = Size(tailLen, h)
            )
        }
        val pulse = 0.85f + 0.15f * sin(phase * 2.0 * PI).toFloat()
        // 光晕半径不超过半个条高，clip 在填充内，不溢出轨道
        drawCircle(
            color = brighten(color).copy(alpha = 0.30f * pulse),
            radius = h * 0.48f, center = Offset(headX, h / 2f)
        )
        drawCircle(color = brighten(color), radius = h * 0.22f, center = Offset(headX, h / 2f))
    }
}

private fun DrawScope.drawShimmer(path: Path, w: Float, h: Float, phase: Float, color: Color) {
    clipPath(path) {
        drawRect(color)
        val x = shimmerX(phase, w)
        // 高光只覆盖 1/3 宽度，透明度压低，避免刺眼
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(Color.Transparent, brighten(color).copy(alpha = 0.4f), Color.Transparent),
                start = Offset(x, 0f), end = Offset(x + w / 3f, 0f)
            ),
            topLeft = Offset(x, 0f), size = Size(w / 3f, h)
        )
    }
}

private fun DrawScope.drawLiquid(
    path: Path, w: Float, h: Float, phase: Float,
    bubbles: List<ProgressBubble>, color: Color, reusableWave: Path
) {
    // A 版：低波幅双层水面，只动水面；颜色回归主题色；
    // 填充端圆角由 fillPath clip 保证，气泡只留 3 个慢速小泡。
    clipPath(path) {
        drawRect(color.copy(alpha = 0.88f))
        val amplitude = liquidAmplitude(h).coerceAtMost(3.dp.toPx())
        for (layer in 0..1) {
            val baseY = h * (0.34f + layer * 0.16f)
            val wavePath = reusableWave.apply { rewind()
                val shift = loopPhase(phase + layer * 0.37f) * w
                moveTo(0f, baseY + amplitude * sin(shift / w * 2.0 * PI).toFloat())
                // 固定步数而非 while 累加：填充只有 1px 时步长极小，
                // 累加浮点误差也不能让绘制循环失去上界。
                for (step in 0..24) {
                    val x = w * step / 24f
                    val y = baseY + amplitude * sin((x + shift) / w * 2.0 * PI).toFloat()
                    lineTo(x, y)
                }
                lineTo(w, h); lineTo(0f, h); close()
            }
            drawPath(wavePath, brighten(color).copy(alpha = if (layer == 0) 0.28f else 0.16f))
        }
        bubbles.forEach { spec ->
            val frame = progressBubbleFrame(spec, phase, w, h, 0f) ?: return@forEach
            drawCircle(
                color = brighten(color).copy(alpha = 0.45f * frame.alpha),
                radius = frame.radius, center = Offset(frame.x, frame.y)
            )
        }
    }
}

private fun DrawScope.drawStripe(path: Path, w: Float, h: Float, phase: Float, color: Color, reusable: Path) {
    clipPath(path) {
        drawRect(color)
        // 条纹间距随高度缩放；小尺寸下加大间距，避免密集噪声
        val spacing = (h * 2.2f).coerceAtLeast(8.dp.toPx())
        val off = stripeOffset(phase, spacing)
        val strokeW = (h * 0.28f).coerceAtMost(spacing * 0.35f)
        reusable.rewind()
        var x = off - spacing
        while (x < w + spacing) {
            reusable.moveTo(x, h)
            reusable.lineTo(x + h, 0f)
            x += spacing
        }
        drawPath(reusable, brighten(color).copy(alpha = 0.35f), style = Stroke(width = strokeW, cap = StrokeCap.Round))
    }
}

private fun DrawScope.drawAurora(path: Path, w: Float, h: Float, phase: Float, color: Color) {
    clipPath(path) {
        // 5 段渐变覆盖整条，色首尾同色，phase 循环不跳色
        val brush = Brush.horizontalGradient(
            colors = (0..4).map { auroraColor(phase + it / 4f, color) }
        )
        drawRect(brush)
    }
}

private fun DrawScope.drawPulse(w: Float, h: Float, phase: Float, color: Color, ringPath: Path) {
    drawRoundRect(
        color = color,
        topLeft = Offset.Zero, size = Size(w, h),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(h / 2f, h / 2f)
    )
    ringPath.rewind()
    ringPath.addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, w, h, androidx.compose.ui.geometry.CornerRadius(h / 2f, h / 2f)))
    clipPath(ringPath) {
        pulseRings(phase, h * 2f).forEach { ring ->
            drawCircle(
                color = brighten(color).copy(alpha = ring.alpha),
                radius = ring.radius,
                center = Offset(w / 2f, h / 2f),
                style = Stroke(width = h * 0.16f)
            )
        }
    }
}

/** 由主题色派生高光色：提亮 + 去饱和一点，避免纯白刺眼、深浅主题都协调。 */
private fun brighten(color: Color): Color = Color(
    alpha = 1f,
    red = (color.red + (1f - color.red) * 0.55f),
    green = (color.green + (1f - color.green) * 0.55f),
    blue = (color.blue + (1f - color.blue) * 0.55f)
)

private fun DrawScope.drawSparkle(path: Path, w: Float, h: Float, phase: Float, color: Color) {
    clipPath(path) {
        drawRect(color)
        sparkleDots(phase).forEach { dot ->
            drawCircle(
                color = brighten(color).copy(alpha = dot.alpha),
                radius = h * 0.14f,
                center = Offset(w * dot.xRatio, h * dot.yRatio)
            )
        }
    }
}

private fun DrawScope.drawSegment(
    path: Path, fillW: Float, trackW: Float, h: Float, color: Color, trackColor: Color
) {
    // A 版：连续条 + 细刻度。刻度按整条轨道等分，只切分不打断填充，
    // 端点完整，不再有 12 段药丸和半段整格变浅。
    clipPath(path) {
        drawRect(color)
        val tickW = 1.dp.toPx().coerceAtMost(h * 0.2f)
        segmentTickXs(trackW).forEach { x ->
            if (x < fillW) {
                drawRect(
                    color = trackColor.copy(alpha = 0.65f),
                    topLeft = Offset(x - tickW / 2f, 0f),
                    size = Size(tickW, h)
                )
            }
        }
    }
}

private fun DrawScope.drawDotCapsule(trackW: Float, fillW: Float, h: Float, color: Color) {
    // E 版：连续淡填充保真实比例（数值不被圆点量化误导），圆点按覆盖比例
    // 依次点亮；未点亮圆点用主题色淡影压在轨道上，四周不溢出胶囊。
    if (fillW > 0f) {
        drawRoundRect(
            color = color.copy(alpha = 0.28f),
            topLeft = Offset.Zero, size = Size(fillW, h),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(
                (h / 2f).coerceAtMost(fillW / 2f), (h / 2f).coerceAtMost(fillW / 2f)
            )
        )
    }
    dotCapsuleDots(trackW, fillW, h).forEach { dot ->
        drawCircle(
            color = color.copy(alpha = 0.16f + 0.84f * dot.fillFraction),
            radius = dot.radius,
            center = Offset(dot.centerX, h / 2f)
        )
    }
}

private fun DrawScope.drawGoalParticle(
    path: Path, w: Float, h: Float, phase: Float, color: Color, showParticles: Boolean
) {
    // G 版：平时就是简洁填充；达标后粒子在填充内绽放一次并淡出，
    // 粒子半径/纵坐标都收在条高内，不溢出轨道、不遮挡条外数值。
    clipPath(path) {
        drawRect(color)
        if (!showParticles) return@clipPath
        goalParticles(phase).forEachIndexed { index, particle ->
            if (particle.alpha <= 0f) return@forEachIndexed
            val radius = (h * particle.radiusRatio).coerceAtMost(h / 2f)
            val centerY = (h * particle.yRatio).coerceIn(radius, (h - radius).coerceAtLeast(radius))
            drawCircle(
                color = (if (index % 3 == 0) Color.White else brighten(color))
                    .copy(alpha = 0.85f * particle.alpha),
                radius = radius,
                center = Offset(w * particle.xRatio, centerY)
            )
        }
    }
}
