package com.qingji.app.ui.components

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import kotlin.math.PI
import kotlin.math.sin

/**
 * QJ-PROGRESS-V2：进度条绘制纯计算。
 * 从 Canvas 高频路径抽离，便于单测与复用，避免绘制帧创建临时复杂对象。
 */

/** 动画值/进度值一律夹紧，弹簧过冲不会画出轨道。 */
internal fun safeProgress(raw: Float): Float = when {
    raw.isNaN() -> 0f
    raw == Float.POSITIVE_INFINITY -> 1f
    raw == Float.NEGATIVE_INFINITY -> 0f
    else -> raw.coerceIn(0f, 1f)
}

/**
 * 低进度填充宽度：真实比例，不强制扩大到 barHeight。
 * 极低但 >0 时返回最小 1px 保证可见，绝不放大成整根高度。
 */
internal fun fillWidth(progress: Float, width: Float, minVisiblePx: Float = 1f): Float {
    val p = safeProgress(progress)
    if (p <= 0f) return 0f
    if (p >= 1f) return width
    val raw = width * p
    return if (raw < minVisiblePx) minVisiblePx.coerceAtMost(width) else raw
}

/** 填充矩形（带圆角端点由调用方 clip）；返回 null 表示不绘制。 */
internal fun fillRect(progress: Float, width: Float, height: Float): Rect? {
    val w = fillWidth(progress, width)
    if (w <= 0f) return null
    return Rect(0f, 0f, w, height)
}

/** 彗星：短进度下限制光点数量，避免拥挤。 */
internal fun cometCount(progress: Float, fullWidth: Float, barHeight: Float): Int {
    if (progress <= 0f || fullWidth <= 0f) return 0
    val tailLength = floatArrayOf(barHeight * 1.2f, barHeight * 2.2f, barHeight * 3.2f)
    val available = fillWidth(progress, fullWidth)
    return tailLength.count { it <= available }.coerceIn(0, 3)
}

/**
 * 彗星 A 版：整条填充常驻，拖尾高光只亮最后 1/4。
 * 短填充时整段都是尾巴，长填充时尾巴不随进度无限变长。
 */
internal fun cometTailLength(fillWidth: Float): Float =
    if (fillWidth <= 0f) 0f else fillWidth * 0.25f

/** 液体 A 版波幅：只动水面，压到条高的 18% 以内，小条上不翻浪。 */
internal fun liquidAmplitude(barHeight: Float): Float =
    if (barHeight <= 0f) 0f else barHeight * 0.18f

/** 循环相位 0..1，保证 phase=0 与 phase=1 等价（接缝连续）。 */
internal fun loopPhase(raw: Float): Float = ((raw % 1f) + 1f) % 1f

/** 扫描高光位置：-width..2width 之间循环，接缝在轨道外，不会跳色。 */
internal fun shimmerX(phase: Float, width: Float): Float = -width + loopPhase(phase) * 3f * width

/** 斜纹相位：步长固定，循环接缝连续。 */
internal fun stripeOffset(phase: Float, spacing: Float): Float =
    (loopPhase(phase) * spacing) - spacing

/** 极光色带：基于主题色与青蓝色按相位混合，首尾同色无跳变。 */
internal fun auroraColor(phase: Float, theme: Color): Color {
    val p = loopPhase(phase)
    // 3 段连续混合：theme → 青蓝 → 绿 → theme，首尾回到 theme
    val cyan = Color(0xFF4FC3F7)
    val green = Color(0xFF66BB6A)
    return when {
        p < 1f / 3f -> lerpColor(theme, cyan, p * 3f)
        p < 2f / 3f -> lerpColor(cyan, green, (p - 1f / 3f) * 3f)
        else -> lerpColor(green, theme, (p - 2f / 3f) * 3f)
    }
}

internal fun lerpColor(a: Color, b: Color, t: Float): Color {
    val k = t.coerceIn(0f, 1f)
    return Color(
        alpha = a.alpha + (b.alpha - a.alpha) * k,
        red = a.red + (b.red - a.red) * k,
        green = a.green + (b.green - a.green) * k,
        blue = a.blue + (b.blue - a.blue) * k
    )
}

/** 气泡规格：固定种子生成，只生成一次。 */
internal data class ProgressBubble(
    val xRatio: Float,
    val radiusRatio: Float,
    val speed: Int,
    val birth: Float,
    val sway: Float
)

internal fun buildProgressBubbles(count: Int, seed: Long = 20261124L): List<ProgressBubble> {
    if (count <= 0) return emptyList()
    val random = kotlin.random.Random(seed)
    return List(count) {
        ProgressBubble(
            xRatio = 0.15f + random.nextFloat() * 0.7f,
            // A 版小泡：半径只占条高 10%–20%，不再顶满整条
            radiusRatio = 0.10f + random.nextFloat() * 0.10f,
            speed = 1, // 慢速单倍率，整数倍率保证 phase 0→1 接缝连续
            birth = random.nextFloat(),
            sway = 0.02f + random.nextFloat() * 0.04f
        )
    }
}

/** 液体气泡单帧：杯内底→液面，接近液面淡出，左右摆动限制在填充宽度内。 */
internal data class ProgressBubbleFrame(
    val x: Float, val y: Float, val radius: Float, val alpha: Float
)

internal fun progressBubbleFrame(
    spec: ProgressBubble,
    phase: Float,
    width: Float,
    height: Float,
    fillLeft: Float
): ProgressBubbleFrame? {
    if (!width.isFinite() || !height.isFinite() || width <= 0f || height <= 0f) return null
    // 首页营养素条进度很低时填充只有几像素，宽度可能小于气泡直径。
    // 此时把半径压到填充宽度的一半以内；否则 coerceIn 的下限大于上限，
    // 会抛 IllegalArgumentException，样式已持久化后每次进首页都会闪退。
    val radius = (height * spec.radiusRatio).coerceAtMost(width / 2f)
    if (radius <= 0f) return null
    val travel = (height - radius).coerceAtLeast(0f)
    if (travel <= 0f) return null
    val cycle = loopPhase(phase * spec.speed.toFloat() + spec.birth)
    val y = height - cycle * travel
    val alpha = if (cycle > 0.85f) ((1f - cycle) / 0.15f).coerceIn(0f, 1f) else 1f
    val centerX = fillLeft + width * spec.xRatio
    val swayPx = sin(2.0 * PI * (cycle + spec.birth)).toFloat() * spec.sway * width
    val x = (centerX + swayPx).coerceIn(fillLeft + radius, fillLeft + width - radius)
    return ProgressBubbleFrame(x, y, radius, alpha)
}

/** 双光环呼吸：相位错开半周期，透明度低，避免长时间吸睛。 */
internal data class PulseRing(val radius: Float, val alpha: Float)

internal fun pulseRings(phase: Float, maxRadius: Float): List<PulseRing> =
    listOf(0f, 0.5f).map { offset ->
        val p = loopPhase(phase + offset)
        PulseRing(
            radius = maxRadius * (0.3f + 0.7f * p),
            alpha = 0.28f * (1f - p)
        )
    }

/** 星尘光点：固定位置比例与相位错开，alpha 随正弦明暗，接缝连续。 */
internal data class SparkleDot(val xRatio: Float, val yRatio: Float, val alpha: Float)

internal fun sparkleDots(phase: Float, count: Int = 14): List<SparkleDot> {
    if (count <= 0) return emptyList()
    return (0 until count).map { i ->
        val x = (i + 0.5f) / count
        val tw = 0.5f + 0.5f * sin(2.0 * PI * (loopPhase(phase) + i * 0.37f)).toFloat()
        SparkleDot(xRatio = x, yRatio = if (i % 2 == 0) 0.35f else 0.65f, alpha = 0.15f + 0.75f * tw)
    }
}

/**
 * 分段刻度 A 版：连续填充 + 细刻度。
 * 刻度按整条轨道等分（10 段、9 条内刻度），只切分不打断填充，
 * 位置不随进度漂移，也没有半段整格变浅。
 */
internal fun segmentTickXs(trackWidth: Float, segments: Int = 10): List<Float> {
    if (trackWidth <= 0f || segments <= 1) return emptyList()
    return (1 until segments).map { trackWidth * it / segments }
}

/**
 * 圆点胶囊 E 版：胶囊内一排等距圆点，按填充覆盖比例点亮。
 * 圆点数有上界（宽条/小条高也不会画出几百个点）；填充为 0 时仍返回
 * 未点亮圆点，让 0% 时也能看出这是圆点胶囊。非法尺寸返回空，绝不抛异常——
 * 样式已持久化时绘制抛错会变成每次进首页都闪退（液体气泡的旧教训）。
 */
internal data class DotCapsuleDot(val centerX: Float, val radius: Float, val fillFraction: Float)

internal fun dotCapsuleDots(trackWidth: Float, fillWidthPx: Float, barHeight: Float): List<DotCapsuleDot> {
    if (!trackWidth.isFinite() || !barHeight.isFinite() || trackWidth <= 0f || barHeight <= 0f) {
        return emptyList()
    }
    val radius = (barHeight * 0.30f).coerceAtMost(trackWidth / 2f)
    if (radius <= 0f) return emptyList()
    val spacing = (barHeight * 1.7f).coerceAtLeast(radius * 2.4f)
    val usable = (trackWidth - radius * 2f).coerceAtLeast(0f)
    val count = ((usable / spacing).toInt() + 1).coerceIn(1, 48)
    val fill = if (fillWidthPx.isFinite()) fillWidthPx.coerceIn(0f, trackWidth) else 0f
    return (0 until count).map { i ->
        val centerX = if (count == 1) trackWidth / 2f
            else radius + usable * i / (count - 1)
        val fraction = ((fill - (centerX - radius)) / (radius * 2f)).coerceIn(0f, 1f)
        DotCapsuleDot(centerX, radius, fraction)
    }
}

/** 达标判定：进度基本满格才算达标，99% 不提前放粒子。 */
internal fun isGoalReached(progress: Float): Boolean = safeProgress(progress) >= 0.999f

/** 达标粒子静态呈现相位：关动效/未选中预览时停在这一帧，粒子可见但不动。 */
internal const val GOAL_PARTICLE_STATIC_PHASE = 0.35f

/**
 * 达标粒子 G 版单帧：粒子沿填充散布、从中线向上下绽放后淡出。
 * phase 0 与 1 时 alpha 均为 0（绽放前/结束后都是简洁填充，不常驻）；
 * 位置/半径只用比例，绘制时再乘条宽条高，粒子始终收在条高内不被裁。
 */
internal data class GoalParticle(
    val xRatio: Float, val yRatio: Float, val radiusRatio: Float, val alpha: Float
)

internal fun goalParticles(phase: Float, count: Int = 18): List<GoalParticle> {
    if (count <= 0 || !phase.isFinite()) return emptyList()
    val p = phase.coerceIn(0f, 1f)
    return (0 until count).map { i ->
        // 每颗错开一点出生时间，绽放有层次；整数错位保证确定性可测。
        val lag = (i % 5) * 0.06f
        val local = ((p - lag) / (1f - lag)).coerceIn(0f, 1f)
        // 0→1→0，首尾都收回中线且透明；端点显式归零，sin(π) 浮点残差不算可见粒子
        val burst = if (local <= 0f || local >= 1f) 0f else sin(PI * local).toFloat()
        val direction = if (i % 2 == 0) -1f else 1f
        val amplitude = 0.22f + (i % 3) * 0.08f
        GoalParticle(
            xRatio = (i + 0.5f) / count,
            yRatio = 0.5f + direction * amplitude * burst,
            radiusRatio = 0.10f + (i % 3) * 0.035f,
            alpha = burst
        )
    }
}
