package com.qingji.app.ui.components

import androidx.compose.ui.unit.Density
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * QJ-WATERCUP-REFACTOR-V2：WaterCup 纯计算逻辑测试。
 * 覆盖水位边界、气泡生命周期/周期连续性、杯壁约束、文字自适应、小尺寸约束。
 */
class WaterCupMathTest {

    private val density = Density(2f, 1f)
    private val geometry = cupGeometry(78f * 2, 190f * 2, density) // px

    // ---------- 水位 ----------
    @Test
    fun `安全水位 clamp 越界值`() {
        assertEquals(0f, safeLevel(-0.5f))
        assertEquals(0f, safeLevel(0f))
        assertEquals(0.5f, safeLevel(0.5f))
        assertEquals(1f, safeLevel(1f))
        assertEquals(1f, safeLevel(1.5f), 0f)
    }

    @Test
    fun `五档水位的水面 Y 单调上升且在杯内`() {
        val ys = listOf(0f, 0.01f, 0.5f, 0.99f, 1f).map { waterTopY(geometry, it) }
        assertTrue(ys.zipWithNext().all { (a, b) -> b <= a })
        assertTrue(ys.all { it >= geometry.top - 1f && it <= geometry.bottom + 1f })
        assertEquals(geometry.bottom, ys.first(), 0.01f)
        assertEquals(geometry.top, ys.last(), 0.01f)
    }

    @Test
    fun `振幅 clamp 不超杯高八分之一`() {
        val maxAmp = (geometry.bottom - geometry.top) * 0.08f
        assertEquals(maxAmp, safeAmplitude(9999f, geometry), 0.01f)
        assertEquals(0f, safeAmplitude(-1f, geometry), 0.01f)
    }

    // ---------- 气泡 ----------
    @Test
    fun `四档气泡数量正确且关闭时为空`() {
        assertEquals(0, buildBubbleSpecs(0).size)
        assertEquals(4, buildBubbleSpecs(1).size)
        assertEquals(9, buildBubbleSpecs(2).size)
        assertEquals(16, buildBubbleSpecs(3).size)
    }

    @Test
    fun `气泡固定种子可复现`() {
        val a = buildBubbleSpecs(2)
        val b = buildBubbleSpecs(2)
        assertEquals(a, b)
    }

    @Test
    fun `气泡采样周期连续没有接缝跳变`() {
        // phase=0 与 phase=1 在数学上等价（cycle 取模 1），
        // 因此任何倍率下气泡位置/透明度应连续。
        val spec = buildBubbleSpecs(2).first()
        val waterTop = waterTopY(geometry, 0.5f)
        val at0 = bubbleFrameAt(spec, 0f, geometry, waterTop, density)!!
        val at1 = bubbleFrameAt(spec, 1f, geometry, waterTop, density)!!
        assertEquals(at0.x, at1.x, 0.5f)
        assertEquals(at0.y, at1.y, 0.5f)
        assertEquals(at0.alpha, at1.alpha, 0.01f)
    }

    @Test
    fun `气泡始终在杯壁内且不穿出水面`() {
        val waterTop = waterTopY(geometry, 0.35f)
        listOf(0.1f, 0.3f, 0.5f, 0.7f, 0.9f).forEach { phase ->
            buildBubbleSpecs(2).take(4).forEach { spec ->
                val frame = bubbleFrameAt(spec, phase, geometry, waterTop, density) ?: return@forEach
                assertTrue("气泡 x 越界: ${frame.x}", frame.x >= geometry.centerX - geometry.topHalf - 1f)
                assertTrue("气泡 x 越界: ${frame.x}", frame.x <= geometry.centerX + geometry.topHalf + 1f)
                assertTrue("气泡穿出水面: ${frame.y} < $waterTop", frame.y >= waterTop - frame.radius)
                assertTrue(frame.alpha in 0f..1f)
            }
        }
    }

    @Test
    fun `接近水面时气泡淡出`() {
        val spec = BubbleSpec(0.5f, 2f, 1, 0f, 0f, 0.9f)
        val waterTop = waterTopY(geometry, 0.5f)
        // 相位推进使 cycle 接近 1：构造 birth=0.99 + phase 小步进
        val alphaHigh = bubbleFrameAt(spec, 0f, geometry, waterTop, density)!!.alpha
        val late = spec.copy(birth = 0.995f)
        val alphaLow = bubbleFrameAt(late, 0f, geometry, waterTop, density)!!.alpha
        assertTrue("接近水面应更透明", alphaLow < alphaHigh)
        assertTrue(alphaLow < 0.2f)
    }

    @Test
    fun `低水位气泡行程被压缩不越界`() {
        val waterTop = waterTopY(geometry, 0.01f)
        val frame = bubbleFrameAt(buildBubbleSpecs(2).first(), 0.5f, geometry, waterTop, density)
        // 极低水位时可用行程 <= 半径，允许返回 null（不画气泡）
        if (frame != null) {
            assertTrue(frame.y in waterTop..geometry.bottom)
        }
    }

    // ---------- 杯底高光 ----------
    @Test
    fun `小尺寸下高光宽度与长度自动收窄`() {
        val big = footHighlight(cupGeometry(200f, 400f, density))
        val small = footHighlight(cupGeometry(30f, 60f, density))
        assertTrue(small.width <= big.width)
        assertTrue(small.endX - small.startX < big.endX - big.startX)
        assertTrue(small.alpha in 0f..1f)
    }

    // ---------- 几何/文字 ----------
    @Test
    fun `几何参数对称且默认梯形成立`() {
        assertEquals(geometry.width / 2f, geometry.centerX, 0.01f)
        // 默认梯形（旧版）：底宽 0.68×顶宽
        assertEquals(geometry.topHalf * 0.68f, geometry.bottomHalf, 0.01f)
        // 直筒可选：上下同宽
        val straight = cupGeometry(156f, 380f, density, WaterCupStyle.STRAIGHT)
        assertEquals(straight.topHalf, straight.bottomHalf, 0.01f)
        assertEquals(WaterCupStyle.TRAPEZOID, WaterCupStyle.fromKey(null))
        assertEquals(WaterCupStyle.TRAPEZOID, WaterCupStyle.fromKey("unknown"))
        assertTrue(geometry.waterInset > 0f)
        // 椭圆杯口高度约为杯宽两成
        assertTrue(geometry.mouth > geometry.width * 0.15f)
        assertTrue(geometry.top < geometry.bottom)
        assertTrue(geometry.textAvailable > 0f)
    }

    // ---------- QJ-WATER-CUP-ANIMATION-V2 无缝循环 ----------
    @Test
    fun `两层波浪每周期平移整数个波长`() {
        val frontLen = geometry.waveLen
        val backLen = geometry.waveLen * BACK_WAVE_LEN_RATIO
        val frontDelta = waveShift(1f, frontLen, FRONT_WAVE_CYCLES_PER_LOOP) -
            waveShift(0f, frontLen, FRONT_WAVE_CYCLES_PER_LOOP)
        val backDelta = waveShift(1f, backLen, BACK_WAVE_CYCLES_PER_LOOP, BACK_WAVE_OFFSET_CYCLES) -
            waveShift(0f, backLen, BACK_WAVE_CYCLES_PER_LOOP, BACK_WAVE_OFFSET_CYCLES)
        assertEquals(FRONT_WAVE_CYCLES_PER_LOOP.toFloat(), frontDelta / frontLen, 0.001f)
        assertEquals(BACK_WAVE_CYCLES_PER_LOOP.toFloat(), backDelta / backLen, 0.001f)
    }

    @Test
    fun `波浪循环首尾逐点一致且边界连续`() {
        val amp = 10f
        val yTop = waterTopY(geometry, 0.5f)
        val layers = listOf(
            geometry.waveLen to waveShift(0f, geometry.waveLen, FRONT_WAVE_CYCLES_PER_LOOP),
            geometry.waveLen * BACK_WAVE_LEN_RATIO to
                waveShift(0f, geometry.waveLen * BACK_WAVE_LEN_RATIO, BACK_WAVE_CYCLES_PER_LOOP, BACK_WAVE_OFFSET_CYCLES)
        )
        val cycles = listOf(FRONT_WAVE_CYCLES_PER_LOOP, BACK_WAVE_CYCLES_PER_LOOP)
        layers.forEachIndexed { index, (len, shift0) ->
            val offset = if (index == 0) 0f else BACK_WAVE_OFFSET_CYCLES
            val shift1 = waveShift(1f, len, cycles[index], offset)
            val shiftNearEnd = waveShift(0.999f, len, cycles[index], offset)
            val shiftNearStart = waveShift(0.001f, len, cycles[index], offset)
            var x = geometry.centerX - geometry.topHalf
            while (x <= geometry.centerX + geometry.topHalf) {
                // 首尾完全一致：phase 归零不跳变
                assertEquals(waveY(yTop, amp, x, shift0, len), waveY(yTop, amp, x, shift1, len), 0.01f)
                // 边界两侧相邻帧只差两小步的正常推进量，不出现断层
                val jump = kotlin.math.abs(
                    waveY(yTop, amp, x, shiftNearEnd, len) - waveY(yTop, amp, x, shiftNearStart, len)
                )
                assertTrue("循环边界跳变过大: $jump", jump < amp * 0.05f)
                x += 4f
            }
        }
    }

    @Test
    fun `气泡生命周期两端透明度为零且错峰`() {
        val waterTop = waterTopY(geometry, 0.5f)
        val spec = BubbleSpec(0.5f, 2f, 1, 0f, 0f, 0f)
        assertEquals(0f, bubbleFrameAt(spec, 0f, geometry, waterTop, density)!!.alpha, 0.001f)
        assertTrue(bubbleFrameAt(spec, 0.999f, geometry, waterTop, density)!!.alpha < 0.05f)
        // 各气泡 birth 错开，循环边界不会同时 pop-in
        val births = buildBubbleSpecs(3).map { it.birth }
        assertTrue(births.distinct().size > births.size / 2)
    }

    @Test
    fun `水位只由进度决定不随相位变化`() {
        // 水面 Y 的输入只有几何与水位；波浪相位推进不改变水位高度。
        assertEquals(waterTopY(geometry, 0.5f), waterTopY(geometry, 0.5f), 0f)
        assertTrue(waterTopY(geometry, 0.6f) < waterTopY(geometry, 0.5f))
    }

    // ---------- 直筒杯身 / 刻度 / 反光 / 百分比胶囊 ----------
    @Test
    fun `刻度在左壁内侧等长短横线`() {
        val ticks = cupTicks(geometry)
        assertEquals(5, ticks.size)
        ticks.forEach { tick ->
            assertTrue(tick.startX < tick.endX)
            // 全部贴左壁，不再右壁贴斜边
            assertTrue(tick.endX < geometry.centerX)
            assertTrue(tick.y in geometry.top..geometry.bottom)
        }
        val lengths = ticks.map { it.endX - it.startX }
        assertTrue(lengths.all { kotlin.math.abs(it - lengths.first()) < 0.01f })
        // 梯形斜壁：刻度起点随高度贴左壁，越靠下越靠中
        ticks.forEach { tick ->
            assertEquals(geometry.centerX - cupHalfAt(geometry, tick.y) + geometry.stroke * 2.2f, tick.startX, 0.01f)
        }
    }

    @Test
    fun `反光带竖直上下同宽`() {
        val refl = glassReflection(geometry)
        assertTrue(refl.topOuterX < refl.topInnerX)
        // 直筒：反光带上下端 x 完全一致，不斜
        assertEquals(refl.topOuterX, refl.bottomOuterX, 0.01f)
        assertEquals(refl.topInnerX, refl.bottomInnerX, 0.01f)
        assertTrue(refl.topY < refl.bottomY)
        assertEquals(geometry.topHalf * 0.68f, geometry.bottomHalf, 0.01f)
        assertTrue(geometry.cornerRadius > 0f)
    }

    @Test
    fun `百分比胶囊浮在水面上方且满水盖杯口`() {
        fun capsule(level: Float) = percentCapsule(geometry, level, 60f, 36f, density)
        val low = capsule(0.07f)
        val mid = capsule(0.44f)
        val full = capsule(1f)
        // 胶囊底 + 尖角贴近水面，整体在水面上方
        listOf(0.07f to low, 0.44f to mid).forEach { (level, cap) ->
            val tipY = cap.centerY + cap.height / 2f + cap.pointerHeight
            assertTrue("尖角应贴近水面", kotlin.math.abs(tipY - waterTopY(geometry, level)) < 4f)
            assertTrue(cap.centerY < waterTopY(geometry, level))
        }
        // 水位升高胶囊整体上移
        assertTrue(low.centerY > mid.centerY)
        assertTrue(mid.centerY > full.centerY)
        // 满水胶囊回到上一版位置：落在杯内上部压住杯口，不整颗在杯口上方
        val fullTipY = full.centerY + full.height / 2f + full.pointerHeight
        assertTrue("满水胶囊中心应在杯口下方（杯内）", full.centerY > geometry.top)
        assertTrue("满水尖角应在杯内水面下", fullTipY > geometry.top)
        assertTrue(full.centerY - full.height / 2f >= 0f)
        // 超量（131%）与满水同位，不继续上移
        val over = capsule(1.31f)
        assertEquals(full.centerY, over.centerY, 0.01f)
        // 空杯胶囊整颗在杯内
        val empty = capsule(0f)
        assertTrue(empty.centerY + empty.height / 2f <= geometry.bottom + 0.01f)
        assertTrue(mid.width <= geometry.width)
    }

    @Test
    fun `百分比浮动正弦首尾同值无缝`() {
        assertEquals(percentBobPx(0f, 10f), percentBobPx(1f, 10f), 0.001f)
        assertTrue(kotlin.math.abs(percentBobPx(0.25f, 10f) - 10f) < 0.01f)
    }

    @Test
    fun `气泡不均匀分布`() {
        val specs = buildBubbleSpecs(3)
        // 气泡规格保持原样（数量/大小/速度不改），只在绘制层变浅
        assertTrue(specs.minOf { it.xRatio } < 0.32f)
        assertTrue(specs.maxOf { it.xRatio } > 0.72f)
        assertTrue(specs.maxOf { it.radiusDp } - specs.minOf { it.radiusDp } > 1.5f)
        assertTrue(specs.map { it.alphaFactor }.distinct().size > specs.size / 2)
        assertTrue(specs.all { it.alphaFactor in 0.4f..1f })
    }
}
