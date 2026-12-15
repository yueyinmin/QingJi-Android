package com.qingji.app.ui.components

import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.sin

/**
 * QJ-WATERCUP-REFACTOR-V2：WaterCup 纯计算/测量逻辑。
 *
 * 从 Canvas 高频绘制路径里抽出来的无副作用函数，便于：
 *  1. 在 Composable 层一次性算好几何与文字布局（真正缓存）；
 *  2. JVM 单测直接验证水位边界、气泡周期连续性、文字自适应。
 * 这里不依赖 Compose UI 树，只依赖 [Density] / [TextMeasurer]。
 */

/** 水杯几何：所有像素值在尺寸变化时算一次，绘制帧直接复用。 */
internal data class CupGeometry(
    val width: Float,
    val height: Float,
    val stroke: Float,
    val mouth: Float,
    val top: Float,
    val bottom: Float,
    val centerX: Float,
    val topHalf: Float,
    val bottomHalf: Float,
    val waveLen: Float,
    /** 文字基线 Y（原逻辑固定在杯高 62% 处）。 */
    val textY: Float,
    /** 文字可用宽度（杯内壁在该高度的宽度 × 0.86）。 */
    val textAvailable: Float,
    /** 杯底玻璃高光可用的最大描边宽度（小尺寸自动收窄）。 */
    val footHighlightWidth: Float,
    /** 杯底圆角半径：梯形杯身底部不再是尖角，贴近真实玻璃杯。 */
    val cornerRadius: Float = 0f
)

internal fun cupGeometry(width: Float, height: Float, density: Density): CupGeometry = with(density) {
    val stroke = 1.5.dp.toPx()
    val mouth = (width * 0.2f).coerceAtMost(10.dp.toPx())
    val top = mouth / 2 + stroke
    val bottom = height - stroke * 2
    val centerX = width / 2f
    val topHalf = width / 2f - stroke
    val bottomHalf = topHalf * 0.68f
    val tText = 0.62f
    val textY = top + (bottom - top) * tText
    val textAvailable = (topHalf + (bottomHalf - topHalf) * tText) * 2 * 0.86f
    CupGeometry(
        width = width, height = height, stroke = stroke, mouth = mouth, top = top, bottom = bottom,
        centerX = centerX, topHalf = topHalf, bottomHalf = bottomHalf, waveLen = width * 0.7f,
        textY = textY, textAvailable = textAvailable,
        footHighlightWidth = minOf(stroke * 1.4f, 3.dp.toPx()),
        cornerRadius = minOf(width * 0.16f, 12.dp.toPx(), (bottom - top) * 0.08f)
    )
}

/** 文字测量+自适应字号的最终结果，仅在内容/尺寸/样式变化时重算。 */
internal data class CupTextLayout(
    val layout: androidx.compose.ui.text.TextLayoutResult,
    val fontSizeSp: Float,
    val available: Float
)

/**
 * 容量文字测量：从 Canvas 绘制路径里移出。
 * 保留原字号自适应：10sp 起、每档 -1sp、最低 >7f、最多 6 次。
 */
internal fun measureCupText(
    measurer: TextMeasurer,
    capacityText: String?,
    g: CupGeometry,
    density: Density,
    startSp: Float = 10f,
    weight: FontWeight = FontWeight.Medium
): CupTextLayout? {
    if (capacityText.isNullOrBlank()) return null
    // sp 起点必须是 sp，不能用 dp.toSp()（后者会随字体缩放策略失真）。
    var fontSize: TextUnit = startSp.sp
    var layout = measurer.measure(
        capacityText,
        style = TextStyle(fontSize = fontSize, fontWeight = weight)
    )
    var guard = 0
    // guard 从原实现的 6 扩到 12：极长容量文字（如带单位的多段文本）在 7sp 前
    // 有更多档位可收敛；绘制端另有 clipPath 兜底，保证任何情况下都不越杯壁。
    while (layout.size.width > g.textAvailable && fontSize.value > 7f && guard < 12) {
        fontSize = (fontSize.value - 1f).sp
        layout = measurer.measure(
            capacityText,
            style = TextStyle(fontSize = fontSize, fontWeight = weight)
        )
        guard++
    }
    return CupTextLayout(layout, fontSize.value, g.textAvailable)
}


/** 安全水位：绘制与气泡计算一律用这个值，绝不直接使用可能超调的动画原始值。 */
internal fun safeLevel(raw: Float): Float = raw.coerceIn(0f, 1f)

/** 水体振幅上限：不超过杯体高度的 8%，防止弹簧超调画出杯壁。 */
internal fun safeAmplitude(raw: Float, geometry: CupGeometry): Float =
    raw.coerceIn(0f, (geometry.bottom - geometry.top) * 0.08f)

/** 水面 Y：从杯底往上，随水位上升。 */
internal fun waterTopY(geometry: CupGeometry, level: Float): Float =
    geometry.bottom - (geometry.bottom - geometry.top) * safeLevel(level)

/**
 * QJ-WATER-CUP-ANIMATION-V2：波浪层参数。
 * 无缝循环的充要条件：一个 phase 周期（0→1）内波浪平移量必须是波长的整数倍，
 * 否则 phase 归零瞬间波峰相位跳变。旧后层平移 1.18*waveLen、波长 0.85*waveLen，
 * 比值 1.388 非整数，归零时跳约 0.39 个周期——这就是循环断点的根因。
 * 前层旧参数（平移 1*waveLen / 波长 waveLen）恰为 1 周期，本来无缝。
 * 后层改为每周期平移自身一个波长（略慢于前层，形成景深视差），
 * 初始相位偏移保留旧值 0.35*waveLen = 0.35/0.85 个后层波长，视觉不变。
 */
internal const val FRONT_WAVE_CYCLES_PER_LOOP = 1
internal const val BACK_WAVE_CYCLES_PER_LOOP = 1
internal const val BACK_WAVE_LEN_RATIO = 0.85f
internal const val BACK_WAVE_OFFSET_CYCLES = 0.35f / BACK_WAVE_LEN_RATIO

/** 波浪平移量：phase∈[0,1] 时平移 cyclesPerLoop 个整波长，首尾视觉完全一致。 */
internal fun waveShift(phase: Float, len: Float, cyclesPerLoop: Int, offsetCycles: Float = 0f): Float {
    require(cyclesPerLoop > 0) { "cyclesPerLoop 必须为正整数，否则循环接缝跳变" }
    return len * (phase * cyclesPerLoop + offsetCycles)
}

/** 正弦波上某点的 Y（与旧实现同一公式，供单测与绘制共用）。 */
internal fun waveY(yTop: Float, amplitude: Float, x: Float, shift: Float, len: Float): Float {
    // 先对周期取模再算 sin，避免 shift 累积时浮点精度劣化。
    val cycles = (x + shift) / len
    val fraction = cycles - kotlin.math.floor(cycles)
    return yTop + amplitude * sin(fraction * 2.0 * PI).toFloat()
}

/** 气泡规格：种子固定、生命周期参数确定，可预生成一次复用。 */
internal data class BubbleSpec(
    val xRatio: Float,       // 0..1，映射到杯内壁宽度
    val radiusDp: Float,
    val speed: Int,          // 上浮速度倍率（整数 1~3，保证 phase 0→1 周期接缝连续）
    val swayPhase: Float,    // 水平摆动相位
    val swayAmp: Float,      // 摆动幅度（归一化）
    val birth: Float,        // 出生相位偏移，避免所有气泡同排出现
    val alphaFactor: Float = 1f // 每颗气泡浓淡不同，避免整齐划一的圆点阵
)

/** 固定种子生成气泡规格；只在 bubbleLevel 变化时调用。 */
internal fun buildBubbleSpecs(level: Int, seed: Long = 20261108L): List<BubbleSpec> {
    val count = when (level) {
        0 -> 0
        1 -> 4
        2 -> 9
        3 -> 16
        else -> 9
    }
    if (count == 0) return emptyList()
    val random = kotlin.random.Random(seed = seed)
    return List(count) {
        // 不均匀分布：横向铺满杯宽但疏密不一，半径以小气泡为主、偶有大气泡，
        // 速度慢的多快得少，浓淡各异——贴近真实水里气泡，而不是均匀圆点阵。
        val radiusRoll = random.nextFloat()
        BubbleSpec(
            xRatio = 0.10f + 0.80f * random.nextFloat(),
            radiusDp = 1.1f + radiusRoll * radiusRoll * 4.2f,
            // 整数倍率：phase 从 0 推进到 1 时 cycle 恰好走完整数个周期，无接缝跳变。
            speed = when (random.nextFloat()) {
                in 0f..0.55f -> 1
                in 0.55f..0.88f -> 2
                else -> 3
            },
            swayPhase = random.nextFloat(),
            swayAmp = 0.06f + random.nextFloat() * 0.30f,
            birth = random.nextFloat(),
            alphaFactor = 0.45f + random.nextFloat() * 0.55f
        )
    }
}

/** 单个气泡在相位 phase∈[0,1) 下的完整状态。 */
internal data class BubbleFrame(
    val x: Float,
    val y: Float,
    val radius: Float,
    val alpha: Float
)

/**
 * 气泡一帧：从杯底上浮到水面，接近水面淡出；水平摆动限制在杯壁内。
 * 周期用 (phase * speed + birth) % 1，phase 回到 0 时同一 bubble 的相位连续，
 * 不会产生接缝跳变（速度只改变相位推进倍率，不改变周期起止点）。
 */
internal fun bubbleFrameAt(
    spec: BubbleSpec,
    phase: Float,
    geometry: CupGeometry,
    waterTop: Float,
    density: Density
): BubbleFrame? = with(density) {
    val radius = spec.radiusDp.dp.toPx()
    val cycle = ((phase * spec.speed.toFloat() + spec.birth) % 1f + 1f) % 1f
    // 水面之上不留气泡：把行程上限压到水面下方一个半径处
    val travel = (geometry.bottom - waterTop - radius).coerceAtLeast(0f)
    if (travel <= 0f) return null
    val y = geometry.bottom - cycle * travel
    // 生命周期两端都淡入/淡出：杯底生成时不突然 pop-in，水面消失时不硬切。
    // 气泡各自 birth 错开，不会在循环边界同时出现/消失。
    val alpha = minOf(cycle / 0.10f, (1f - cycle) / 0.14f).coerceIn(0f, 1f) * spec.alphaFactor
    // 杯壁内半宽随高度线性收窄；摆幅再留出一个半径 + 描边余量
    val t = ((geometry.bottom - y) / (geometry.bottom - geometry.top)).coerceIn(0f, 1f)
    val innerHalf = geometry.bottomHalf + (geometry.topHalf - geometry.bottomHalf) * t
    val maxOffset = (innerHalf - radius - geometry.stroke * 2f).coerceAtLeast(0f)
    val swayPhase = 2.0 * PI * (cycle + spec.swayPhase)
    val sway = sin(swayPhase).toFloat() * spec.swayAmp * maxOffset
    val baseX = geometry.centerX + (spec.xRatio - 0.5f) * 2f * maxOffset
    val x = (baseX + sway).coerceIn(
        geometry.centerX - maxOffset,
        geometry.centerX + maxOffset
    )
    // 上浮中略微长大（水压变小），更自然；杯壁裁剪兜底不越界。
    BubbleFrame(x = x, y = y, radius = radius * (0.82f + 0.36f * cycle), alpha = alpha)
}

/** 杯底玻璃高光的两个端点与透明度；小尺寸自动收窄，不画白色粗线。 */
internal data class FootHighlight(
    val startX: Float, val startY: Float,
    val endX: Float, val endY: Float,
    val width: Float, val alpha: Float
)

internal fun footHighlight(
    g: CupGeometry,
    tintAlpha: Float = 0.32f
): FootHighlight {
    val y = g.bottom - g.stroke * 3f
    val half = (g.bottomHalf * 0.62f).coerceAtLeast(0f)
    return FootHighlight(
        startX = g.centerX - half, startY = y,
        endX = g.centerX + half, endY = y,
        width = g.footHighlightWidth,
        alpha = tintAlpha
    )
}

/** 杯壁刻度：一根刻度线（右壁内侧，沿梯形斜壁定位）。 */
internal data class CupTick(
    val fraction: Float,
    val startX: Float,
    val endX: Float,
    val y: Float,
    val major: Boolean
)

/**
 * 刻度：1/4、1/2、3/4 为长刻度，其间八分之一为短刻度。
 * 刻度右端贴右壁内侧（随梯形斜壁收窄），向内延伸，不画数字避免窄杯拥挤。
 */
internal fun cupTicks(g: CupGeometry): List<CupTick> {
    val fractions = listOf(0.125f, 0.25f, 0.375f, 0.5f, 0.625f, 0.75f, 0.875f)
    return fractions.map { fraction ->
        val y = g.bottom - (g.bottom - g.top) * fraction
        val half = g.bottomHalf + (g.topHalf - g.bottomHalf) * fraction
        val major = fraction == 0.25f || fraction == 0.5f || fraction == 0.75f
        val endX = g.centerX + half - g.stroke * 2f
        val length = g.width * if (major) 0.17f else 0.10f
        CupTick(fraction, endX - length, endX, y, major)
    }
}

/** 左侧玻璃反光带：四边形，左右边都顺着梯形斜壁走。 */
internal data class GlassReflection(
    val topOuterX: Float, val topInnerX: Float,
    val bottomInnerX: Float, val bottomOuterX: Float,
    val topY: Float, val bottomY: Float
)

internal fun glassReflection(g: CupGeometry): GlassReflection {
    val inset = g.stroke * 2.2f
    return GlassReflection(
        topOuterX = g.centerX - g.topHalf + inset,
        topInnerX = g.centerX - g.topHalf + inset + g.width * 0.15f,
        bottomInnerX = g.centerX - g.bottomHalf + inset + g.width * 0.13f,
        bottomOuterX = g.centerX - g.bottomHalf + inset,
        topY = g.top + g.mouth * 0.6f,
        bottomY = g.bottom - g.cornerRadius * 0.7f
    )
}

/**
 * 百分比浮动位置：跟着水面走。低水位时浮在水面上方（杯内空白处，深色字），
 * 水位升高后沉到水面下方（水中白字），中间平滑过渡不跳变；始终夹在杯内。
 */
internal fun percentFloatY(g: CupGeometry, level: Float): Float {
    val safe = safeLevel(level)
    val height = g.bottom - g.top
    val t = ((safe - 0.12f) / 0.20f).coerceIn(0f, 1f)
    val smooth = t * t * (3f - 2f * t)
    val offset = (-0.075f + 0.165f * smooth) * height
    return (waterTopY(g, safe) + offset).coerceIn(g.top + height * 0.09f, g.bottom - height * 0.07f)
}

/** 百分比轻微上下浮动：正弦一周期，phase 0 与 1 同值，无缝循环不跳。 */
internal fun percentBobPx(phase: Float, amplitudePx: Float): Float =
    sin(phase * 2.0 * PI).toFloat() * amplitudePx
