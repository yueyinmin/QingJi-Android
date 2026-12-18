package com.qingji.app.ui.components

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * QJ-PROGRESS-V2 + v1.5.3：十一种进度条绘制纯计算测试。
 * 覆盖低进度准确性、循环接缝、气泡生命周期、样式 key 容错。
 */
class StyledProgressBarMathTest {

    // ---------- 样式 key ----------
    @Test
    fun `十一种样式 key 唯一且默认 simple`() {
        val keys = ProgressBarStyle.entries.map { it.key }
        assertEquals(11, keys.size)
        assertEquals(11, keys.toSet().size)
        // v1.5.3 新增两种走同一持久化/回退路径：新 key 可解析，未知仍回落
        assertEquals(ProgressBarStyle.DOT_CAPSULE, ProgressBarStyle.fromKey("dot_capsule"))
        assertEquals(ProgressBarStyle.GOAL_PARTICLE, ProgressBarStyle.fromKey("goal_particle"))
        assertEquals("simple", ProgressBarStyle.DEFAULT_KEY)
        assertEquals(ProgressBarStyle.SIMPLE, ProgressBarStyle.fromKey(null))
        assertEquals(ProgressBarStyle.SIMPLE, ProgressBarStyle.fromKey("unknown"))
        ProgressBarStyle.entries.forEach { style ->
            assertEquals(style, ProgressBarStyle.fromKey(style.key))
        }
    }

    // ---------- 低进度准确性 ----------
    @Test
    fun `五档进度填充宽度与真实值一致`() {
        val w = 200f
        assertEquals(0f, fillWidth(0f, w), 0.01f)
        assertEquals(1f, fillWidth(0.0001f, w), 0.01f) // 极低进度只给 1px 可见，不放大成 barHeight
        assertEquals(100f, fillWidth(0.5f, w), 0.01f)
        assertEquals(198f, fillWidth(0.99f, w), 0.01f)
        assertEquals(w, fillWidth(1f, w), 0.01f)
    }

    @Test
    fun `越界进度夹紧不越轨道`() {
        assertEquals(0f, fillWidth(-0.3f, 200f), 0.01f)
        assertEquals(200f, fillWidth(1.5f, 200f), 0.01f)
        assertEquals(null, fillRect(0f, 200f, 6f))
        assertEquals(200f, fillRect(1.4f, 200f, 6f)!!.right, 0.01f)
    }

    @Test
    fun `弹簧过冲值不导致绘制越界`() {
        assertEquals(0f, safeProgress(-0.2f))
        assertEquals(1f, safeProgress(1.2f))
        assertEquals(100f, fillWidth(1.2f, 100f), 0.01f)
    }

    // ---------- COMET ----------
    @Test
    fun `彗星短进度下光点数量受限`() {
        assertEquals(0, cometCount(0f, 200f, 10f))
        assertEquals(0, cometCount(0.01f, 200f, 10f))
        assertTrue(cometCount(0.5f, 200f, 10f) >= 1)
        assertEquals(3, cometCount(1f, 200f, 10f))
    }

    // ---------- SHIMMER / STRIPE / AURORA 接缝 ----------
    @Test
    fun `循环相位 0 与 1 等价`() {
        assertEquals(0f, loopPhase(0f), 0.01f)
        assertEquals(0f, loopPhase(1f), 0.01f)
        assertEquals(0.5f, loopPhase(2.5f), 0.01f)
    }

    @Test
    fun `扫描高光接缝在轨道外`() {
        val w = 200f
        assertEquals(-w, shimmerX(0f, w), 0.01f)
        assertEquals(-w, shimmerX(1f, w), 0.01f) // 回到轨道外，不跳色
    }

    @Test
    fun `斜纹偏移循环连续`() {
        val spacing = 20f
        assertEquals(-spacing, stripeOffset(0f, spacing), 0.01f)
        assertEquals(-spacing, stripeOffset(1f, spacing), 0.01f)
    }

    @Test
    fun `极光渐变首尾同色不跳色`() {
        val theme = Color(0xFF4CAF50)
        val first = auroraColor(0f, theme)
        val last = auroraColor(1f, theme)
        assertTrue(abs(first.red - last.red) < 0.001f)
        assertTrue(abs(first.green - last.green) < 0.001f)
        assertTrue(abs(first.blue - last.blue) < 0.001f)
    }

    // ---------- LIQUID 气泡 ----------
    @Test
    fun `气泡固定种子可复现且数量正确`() {
        assertEquals(0, buildProgressBubbles(0).size)
        val a = buildProgressBubbles(12)
        assertEquals(a, buildProgressBubbles(12))
        assertTrue(a.all { it.speed == 1 })
        assertTrue(a.all { it.radiusRatio in 0.10f..0.20f })
    }

    @Test
    fun `气泡整数倍率周期连续`() {
        val spec = buildProgressBubbles(4).first()
        val w = 200f; val h = 10f
        val at0 = progressBubbleFrame(spec, 0f, w, h, 0f)!!
        val at1 = progressBubbleFrame(spec, 1f, w, h, 0f)!!
        assertEquals(at0.x, at1.x, 0.5f)
        assertEquals(at0.y, at1.y, 0.5f)
        assertEquals(at0.alpha, at1.alpha, 0.01f)
    }

    @Test
    fun `气泡不越界且接近液面淡出`() {
        val spec = buildProgressBubbles(4).first()
        val w = 200f; val h = 10f
        listOf(0.1f, 0.3f, 0.6f, 0.9f).forEach { phase ->
            val f = progressBubbleFrame(spec, phase, w, h, 0f) ?: return@forEach
            assertTrue(f.x >= f.radius - 0.1f)
            assertTrue(f.x <= w - f.radius + 0.1f)
            assertTrue(f.y in 0f..h)
            assertTrue(f.alpha in 0f..1f)
        }
        val late = spec.copy(birth = 0.99f)
        val alpha = progressBubbleFrame(late, 0f, w, h, 0f)!!.alpha
        assertTrue("接近液面应淡出", alpha < 0.3f)
    }

    @Test
    fun `液体气泡在极窄填充下不闪退`() {
        // 首页营养素进度很低时填充只有几像素，宽度小于气泡直径；
        // 旧实现 coerceIn 下限大于上限抛 IllegalArgumentException，
        // 样式持久化后每次打开首页都会闪退。
        buildProgressBubbles(3).forEach { spec ->
            listOf(0f, 0.25f, 0.5f, 0.9f).forEach { phase ->
                val frame = progressBubbleFrame(spec, phase, width = 1f, height = 18f, fillLeft = 0f)
                assertTrue(frame != null)
                assertTrue(frame!!.radius <= 0.5f)
                assertTrue(frame.x in frame.radius..(1f - frame.radius))
            }
        }
        assertEquals(null, progressBubbleFrame(buildProgressBubbles(1).first(), 0f, Float.NaN, 18f, 0f))
    }

    // ---------- PULSE ----------
    @Test
    fun `双光环相位错开且透明度低`() {
        val rings = pulseRings(0f, 20f)
        assertEquals(2, rings.size)
        assertTrue(rings.all { it.alpha <= 0.3f })
        assertTrue(abs(rings[0].radius - rings[1].radius) > 0.01f)
    }
    @Test
    fun safeProgress_handlesNonFiniteValues() {
        assertEquals(0f, safeProgress(Float.NaN), 0f)
        assertEquals(1f, safeProgress(Float.POSITIVE_INFINITY), 0f)
        assertEquals(0f, safeProgress(Float.NEGATIVE_INFINITY), 0f)
        assertEquals(0.5f, safeProgress(0.5f), 0f)
    }


    @Test
    fun `星尘接缝连续与分段刻度等分`() {
        assertEquals(sparkleDots(0f).size, sparkleDots(1f).size)
        sparkleDots(0f).zip(sparkleDots(1f)).forEach { (a, b) ->
            assertEquals(a.alpha, b.alpha, 0.001f)
        }
        assertTrue(sparkleDots(0.3f).all { it.alpha in 0f..1f })
        // 分段 A 版：刻度按整条轨道等分，不随进度漂移
        assertEquals(9, segmentTickXs(200f).size)
        assertEquals(20f, segmentTickXs(200f).first(), 0.001f)
        assertEquals(180f, segmentTickXs(200f).last(), 0.001f)
        assertTrue(segmentTickXs(0f).isEmpty())
    }

    @Test
    fun `彗星拖尾只亮最后四分之一且液体波幅压低`() {
        assertEquals(0f, cometTailLength(0f), 0.001f)
        assertEquals(50f, cometTailLength(200f), 0.001f)
        assertEquals(0f, liquidAmplitude(0f), 0.001f)
        assertTrue(liquidAmplitude(10f) < 2f)
        assertEquals(1.8f, liquidAmplitude(10f), 0.001f)
    }

    // ---------- DOT_CAPSULE 圆点胶囊 ----------
    @Test
    fun `圆点胶囊按覆盖点亮且数量有界`() {
        val dots = dotCapsuleDots(trackWidth = 340f, fillWidthPx = 170f, barHeight = 20f)
        assertTrue(dots.isNotEmpty() && dots.size <= 48)
        assertTrue(dots.all { it.centerX in it.radius..(340f - it.radius) })
        assertTrue(dots.first().fillFraction == 1f)
        assertTrue(dots.last().fillFraction == 0f)
        // 点亮比例单调不增，填充端附近是过渡点而非整排跳变
        assertTrue(dots.zipWithNext().all { (a, b) -> a.fillFraction >= b.fillFraction })
        // 0% 仍有未点亮圆点；满格全部点亮
        assertTrue(dotCapsuleDots(340f, 0f, 20f).all { it.fillFraction == 0f })
        assertTrue(dotCapsuleDots(340f, 340f, 20f).all { it.fillFraction == 1f })
        // 窄营养素条（小宽小高）也不越界不抛错
        val narrow = dotCapsuleDots(trackWidth = 60f, fillWidthPx = 1f, barHeight = 12f)
        assertTrue(narrow.isNotEmpty())
        assertTrue(narrow.all { it.centerX in it.radius..(60f - it.radius) })
    }

    @Test
    fun `圆点胶囊非法尺寸回空不闪退`() {
        assertTrue(dotCapsuleDots(0f, 0f, 20f).isEmpty())
        assertTrue(dotCapsuleDots(Float.NaN, 10f, 20f).isEmpty())
        assertTrue(dotCapsuleDots(100f, Float.NaN, 20f).all { it.fillFraction == 0f })
        assertTrue(dotCapsuleDots(100f, 50f, 0f).isEmpty())
    }

    // ---------- GOAL_PARTICLE 达标粒子 ----------
    @Test
    fun `达标判定只在基本满格`() {
        assertTrue(!isGoalReached(0f))
        assertTrue(!isGoalReached(0.68f))
        assertTrue(!isGoalReached(0.99f))
        assertTrue(isGoalReached(1f))
        assertTrue(isGoalReached(1.5f))
        assertTrue(!isGoalReached(Float.NaN))
    }

    @Test
    fun `达标粒子绽放后淡出不常驻`() {
        // 绽放前与结束后 alpha 全 0：平时/达标后都是简洁填充
        assertTrue(goalParticles(0f).all { it.alpha == 0f })
        assertTrue(goalParticles(1f).all { it.alpha == 0f })
        // 静态帧与绽放中段粒子可见，且纵坐标/半径收在条高比例内
        val mid = goalParticles(GOAL_PARTICLE_STATIC_PHASE)
        assertTrue(mid.any { it.alpha > 0.3f })
        assertTrue(mid.all { it.yRatio in 0.1f..0.9f && it.radiusRatio <= 0.2f })
        assertTrue(mid.all { it.xRatio in 0f..1f && it.alpha in 0f..1f })
        assertTrue(goalParticles(Float.NaN).isEmpty())
    }
}
