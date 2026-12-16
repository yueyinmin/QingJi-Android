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

/** 水杯样式：梯形为旧版默认（底宽 0.68×顶宽），直筒为竞品式上下同宽。 */
enum class WaterCupStyle(val key: String, val label: String) {
    TRAPEZOID("trapezoid", "梯形"),
    STRAIGHT("straight", "直筒");
    companion object {
        fun fromKey(key: String?): WaterCupStyle =
            entries.firstOrNull { it.key == key } ?: TRAPEZOID
    }
}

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
    /** 杯底圆角半径：直筒杯身底部圆角，贴近竞品玻璃杯。 */
    val cornerRadius: Float = 0f,
    /** 水体相对杯壁的内缩：竞品水体与杯壁之间留一圈玻璃白边。 */
    val waterInset: Float = 0f
)

internal fun cupGeometry(width: Float, height: Float, density: Density, style: WaterCupStyle = WaterCupStyle.TRAPEZOID): CupGeometry = with(density) {
    val stroke = 1.1.dp.toPx()
    // 竞品椭圆杯口：高度约为杯宽 19%，只画一圈浅椭圆，不做双层厚边。
    val mouth = minOf(width * 0.19f, 13.dp.toPx())
    // 不预留胶囊头顶空间：满水/超量时胶囊回到上一版位置，落在杯内上部压住杯口，
    // 不整颗抬到杯口上方（mulin 真机反馈上一版更好）。
    val top = mouth / 2 + stroke
    val bottom = height - stroke * 2
    val centerX = width / 2f
    val topHalf = width / 2f - stroke
    // 梯形（旧版默认）：底宽 0.68×顶宽；直筒：上下同宽、杯壁竖直。
    val bottomHalf = if (style == WaterCupStyle.TRAPEZOID) topHalf * 0.68f else topHalf
    val waterInset = minOf(3.dp.toPx(), width * 0.045f)
    val tText = 0.62f
    val textY = top + (bottom - top) * tText
    val halfAtText = topHalf + (bottomHalf - topHalf) * tText
    val textAvailable = (halfAtText - waterInset) * 2 * 0.92f
    CupGeometry(
        width = width, height = height, stroke = stroke, mouth = mouth, top = top, bottom = bottom,
        centerX = centerX, topHalf = topHalf, bottomHalf = bottomHalf, waveLen = width * 0.7f,
        textY = textY, textAvailable = textAvailable,
        footHighlightWidth = minOf(stroke * 1.4f, 3.dp.toPx()),
        cornerRadius = minOf(width * 0.15f, 11.dp.toPx(), (bottom - top) * 0.07f),
        waterInset = waterInset
    )
}

/** 某高度处杯身半宽（梯形线性收窄，直筒恒定）。 */
internal fun cupHalfAt(g: CupGeometry, y: Float): Float {
    val t = ((y - g.top) / (g.bottom - g.top).coerceAtLeast(1f)).coerceIn(0f, 1f)
    return g.topHalf + (g.bottomHalf - g.topHalf) * t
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
    // 气泡数量与规格保持原样，只在绘制层把颜色变浅。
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
        // 原气泡规格：不均匀分布、半径以小为主偶有大、速度慢多快少、浓淡各异。
        val radiusRoll = random.nextFloat()
        BubbleSpec(
            xRatio = 0.10f + 0.80f * random.nextFloat(),
            radiusDp = 1.1f + radiusRoll * radiusRoll * 4.2f,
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
    // 气泡只在内缩后的水体内活动；梯形按所在高度的杯宽约束，不贴玻璃白边。
    val innerHalf = cupHalfAt(geometry, y) - geometry.waterInset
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

/** 杯壁刻度：一根刻度线（左壁内侧，竞品式短横线）。 */
internal data class CupTick(
    val fraction: Float,
    val startX: Float,
    val endX: Float,
    val y: Float,
    val major: Boolean
)

/**
 * 刻度：竞品左壁内侧 5 根等长短横线（20/35/50/65/80%），
 * 不画数字、不分长短，避免窄杯里显得像量筒。
 */
internal fun cupTicks(g: CupGeometry): List<CupTick> {
    val fractions = listOf(0.20f, 0.35f, 0.50f, 0.65f, 0.80f)
    return fractions.map { fraction ->
        val y = g.bottom - (g.bottom - g.top) * fraction
        val startX = g.centerX - cupHalfAt(g, y) + g.stroke * 2.2f
        val length = g.width * 0.09f
        CupTick(fraction, startX, startX + length, y, major = false)
    }
}

/** 左侧玻璃反光带：直筒内竖直的圆头高光条，上下同宽、不斜。 */
internal data class GlassReflection(
    val topOuterX: Float, val topInnerX: Float,
    val bottomInnerX: Float, val bottomOuterX: Float,
    val topY: Float, val bottomY: Float
)

internal fun glassReflection(g: CupGeometry): GlassReflection {
    val outerX = g.centerX - g.topHalf + g.waterInset + g.width * 0.10f
    val innerX = outerX + g.width * 0.11f
    return GlassReflection(
        topOuterX = outerX,
        topInnerX = innerX,
        bottomInnerX = innerX,
        bottomOuterX = outerX,
        topY = g.top + g.mouth * 0.55f,
        bottomY = g.bottom - g.cornerRadius * 0.9f
    )
}

/** 百分比胶囊：竞品式浅蓝圆角胶囊 + 底部小尖角，浮在水面上方。 */
internal data class PercentCapsule(
    val centerY: Float,
    val width: Float,
    val height: Float,
    val pointerHeight: Float
)

/**
 * 胶囊定位：尖角尖端按水位比例贴近水面（留 1dp），胶囊整体在水面上方；
 * 超过 100% 时水位钳制在杯口，胶囊被画布顶钳住落在杯内上部压住杯口（上一版位置），
 * 不随超量比例继续上移，也不整颗抬到杯口上方；
 * 空杯时整颗落在杯底上方，不越出画布。
 */
internal fun percentCapsule(
    g: CupGeometry,
    level: Float,
    textWidthPx: Float,
    textHeightPx: Float,
    density: Density
): PercentCapsule = with(density) {
    val height = textHeightPx + 10.dp.toPx()
    val pointer = 5.dp.toPx()
    val width = (textWidthPx + 18.dp.toPx()).coerceAtMost(g.width * 0.96f)
    val desired = waterTopY(g, level) - 1.dp.toPx() - pointer - height / 2f
    val centerY = desired.coerceIn(height / 2f, g.bottom - height / 2f)
    PercentCapsule(centerY = centerY, width = width, height = height, pointerHeight = pointer)
}

/** 百分比轻微上下浮动：正弦一周期，phase 0 与 1 同值，无缝循环不跳。 */
internal fun percentBobPx(phase: Float, amplitudePx: Float): Float =
    sin(phase * 2.0 * PI).toFloat() * amplitudePx
