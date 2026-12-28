package com.qingji.app.data.sticker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 一图多道菜贴纸分件纯逻辑：bbox 清洗、连通域、按面积/位置分配。
 * 掩码用手造 alpha 数组模拟主体分割结果（ML Kit/离线掩码本体真机验）。
 */
class StickerSplitTest {

    /** 在 alpha 里画一块实心矩形前景。 */
    private fun rect(
        alpha: IntArray, width: Int,
        left: Int, top: Int, right: Int, bottom: Int
    ) {
        for (y in top until bottom) for (x in left until right) {
            alpha[y * width + x] = 255
        }
    }

    // ---------- bbox 清洗 ----------

    @Test
    fun `bbox千分比与归一化都收`() {
        val milli = NormalizedRegion.sanitize(100.0, 200.0, 450.0, 600.0)
        assertNotNull(milli)
        assertEquals(0.1f, milli!!.left, 0.001f)
        assertEquals(0.6f, milli.bottom, 0.001f)
        val norm = NormalizedRegion.sanitize(0.1, 0.2, 0.45, 0.6)
        assertEquals(milli, norm)
    }

    @Test
    fun `bbox整图太小倒置都判无效`() {
        assertNull(NormalizedRegion.sanitize(0.0, 0.0, 1000.0, 1000.0))
        assertNull(NormalizedRegion.sanitize(0.5, 0.5, 0.51, 0.9))
        assertNull(NormalizedRegion.sanitize(0.8, 0.1, 0.2, 0.9))
        assertNull(NormalizedRegion.sanitize(0.0, 0.0, 0.0, 0.0))
        assertNull(NormalizedRegion.sanitize(Double.NaN, 0.0, 0.5, 0.5))
    }

    @Test
    fun `bbox编解码往返`() {
        val region = NormalizedRegion(0.1f, 0.2f, 0.45f, 0.6f)
        assertEquals(region, NormalizedRegion.decode(region.encode()))
        assertNull(NormalizedRegion.decode(null))
        assertNull(NormalizedRegion.decode(""))
        assertNull(NormalizedRegion.decode("1,2,3"))
    }

    @Test
    fun `bbox重叠复制不可用分开可用`() {
        val left = NormalizedRegion(0.05f, 0.1f, 0.45f, 0.9f)
        val right = NormalizedRegion(0.55f, 0.1f, 0.95f, 0.9f)
        assertTrue(NormalizedRegion.usableForSplit(listOf(left, right)))
        // 模型把同一框复制给两道菜：裁出来还是同图，不可用
        assertFalse(NormalizedRegion.usableForSplit(listOf(left, left)))
        assertFalse(NormalizedRegion.usableForSplit(listOf(left, null)))
        assertFalse(NormalizedRegion.usableForSplit(listOf(left)))
    }

    // ---------- 连通域 ----------

    @Test
    fun `连通域分开两盘菜`() {
        val w = 200
        val h = 100
        val alpha = IntArray(w * h)
        rect(alpha, w, 10, 20, 80, 80)
        rect(alpha, w, 120, 20, 190, 80)
        val labeling = connectedComponents(alpha, w, h)
        assertEquals(2, labeling.components.size)
        assertEquals(70 * 60, labeling.components[0].areaPx)
    }

    @Test
    fun `对角相接不算连通`() {
        val w = 20
        val h = 20
        val alpha = IntArray(w * h)
        rect(alpha, w, 0, 0, 10, 10)
        rect(alpha, w, 10, 10, 20, 20)
        assertEquals(2, connectedComponents(alpha, w, h).components.size)
    }

    // ---------- 分配 ----------

    @Test
    fun `克数接近按阅读顺序分配左右两道菜`() {
        val w = 200
        val h = 100
        val alpha = IntArray(w * h)
        rect(alpha, w, 10, 20, 80, 80)   // 左
        rect(alpha, w, 120, 20, 190, 80) // 右
        val labeling = connectedComponents(alpha, w, h)
        val leftId = labeling.label[50 * w + 40]
        val rightId = labeling.label[50 * w + 150]
        val assignment = assignComponentsToDishes(labeling, listOf(200.0, 210.0))
        assertNotNull(assignment)
        assertEquals(setOf(leftId), assignment!![0])
        assertEquals(setOf(rightId), assignment[1])
    }

    @Test
    fun `上下两道菜按阅读顺序先上后下`() {
        val w = 100
        val h = 200
        val alpha = IntArray(w * h)
        rect(alpha, w, 20, 120, 80, 190) // 下（先画，id 靠前也不能抢第一道）
        rect(alpha, w, 20, 10, 80, 80)   // 上
        val labeling = connectedComponents(alpha, w, h)
        val topId = labeling.label[40 * w + 50]
        val bottomId = labeling.label[150 * w + 50]
        val assignment = assignComponentsToDishes(labeling, listOf(150.0, 160.0))
        assertNotNull(assignment)
        assertEquals(setOf(topId), assignment!![0])
        assertEquals(setOf(bottomId), assignment[1])
    }

    @Test
    fun `克数差异明显按面积排名分配`() {
        val w = 300
        val h = 100
        val alpha = IntArray(w * h)
        rect(alpha, w, 10, 10, 70, 70)    // 小块在左
        rect(alpha, w, 150, 10, 290, 90)  // 大块在右
        val labeling = connectedComponents(alpha, w, h)
        val smallId = labeling.label[40 * w + 40]
        val bigId = labeling.label[50 * w + 200]
        // 第一道菜克数大得多 → 分到大块，哪怕它在右边
        val assignment = assignComponentsToDishes(labeling, listOf(450.0, 100.0))
        assertNotNull(assignment)
        assertEquals(setOf(bigId), assignment!![0])
        assertEquals(setOf(smallId), assignment[1])
    }

    @Test
    fun `碎块并入最近的菜噪点被滤掉`() {
        val w = 300
        val h = 100
        val alpha = IntArray(w * h)
        rect(alpha, w, 10, 20, 90, 80)    // 左菜主体
        rect(alpha, w, 100, 30, 130, 60)  // 左菜散落的一块（离左近）
        rect(alpha, w, 200, 20, 290, 80)  // 右菜
        alpha[5 * w + 150] = 255          // 单像素噪点
        val labeling = connectedComponents(alpha, w, h)
        val leftId = labeling.label[50 * w + 50]
        val scatterId = labeling.label[45 * w + 115]
        val rightId = labeling.label[50 * w + 240]
        val noiseId = labeling.label[5 * w + 150]
        val assignment = assignComponentsToDishes(labeling, listOf(200.0, 200.0))
        assertNotNull(assignment)
        assertEquals(setOf(leftId, scatterId), assignment!![0])
        assertEquals(setOf(rightId), assignment[1])
        assertTrue(assignment.none { noiseId in it })
    }

    @Test
    fun `三道菜三块各分一份互不重叠`() {
        val w = 300
        val h = 100
        val alpha = IntArray(w * h)
        rect(alpha, w, 10, 20, 80, 80)
        rect(alpha, w, 110, 20, 180, 80)
        rect(alpha, w, 210, 20, 280, 80)
        val labeling = connectedComponents(alpha, w, h)
        val assignment = assignComponentsToDishes(labeling, listOf(100.0, 100.0, 100.0))
        assertNotNull(assignment)
        assertEquals(3, assignment!!.size)
        val all = assignment.flatten()
        assertEquals(all.size, all.distinct().size)
        assertEquals(labeling.label[50 * w + 40], assignment[0].single())
        assertEquals(labeling.label[50 * w + 140], assignment[1].single())
        assertEquals(labeling.label[50 * w + 240], assignment[2].single())
    }

    @Test
    fun `菜连成一片分不开返回空`() {
        val w = 200
        val h = 100
        val alpha = IntArray(w * h)
        rect(alpha, w, 10, 10, 190, 90) // 一整块主体，三道菜分不开
        val labeling = connectedComponents(alpha, w, h)
        assertNull(assignComponentsToDishes(labeling, listOf(100.0, 100.0, 100.0)))
        assertNull(assignComponentsToDishes(labeling, listOf(100.0, 100.0)))
    }

    // ---------- bbox 切菜自检（2026-12-27 牛肉炊饭贴纸竖切一半） ----------

    @Test
    fun `前景贴住右缘判贴边不贴边不误判`() {
        val w = 200
        val h = 200
        val cut = IntArray(w * h)
        rect(cut, w, 20, 30, w, 170) // 右半被框切掉，前景顶满右缘
        val touch = foregroundEdgeTouch(cut, w, h)
        assertTrue(touch.right)
        assertFalse(touch.left)
        assertFalse(touch.top)
        assertFalse(touch.bottom)

        val whole = IntArray(w * h)
        rect(whole, w, 30, 30, 170, 170) // 整盘在框内，四边留白
        assertFalse(foregroundEdgeTouch(whole, w, h).any)

        val sliver = IntArray(w * h)
        rect(sliver, w, 30, 30, 170, 170)
        rect(sliver, w, 190, 90, w, 110) // 邻菜探进右缘一小条（10%）
        assertFalse(foregroundEdgeTouch(sliver, w, h).any)

        // 浅色碗沿被判背景时贴边段只剩食物（15%），也要触发扩框
        val lightRimCut = IntArray(w * h)
        rect(lightRimCut, w, 30, 30, 170, 170)
        rect(lightRimCut, w, 0, 70, 60, 100)
        assertTrue(foregroundEdgeTouch(lightRimCut, w, h).left)
    }

    @Test
    fun `扩框只朝贴边侧扩到原图边界为止`() {
        val region = NormalizedRegion(0.1f, 0.2f, 0.5f, 0.8f)
        val expanded = region.expandedForEdgeTouch(EdgeTouch(right = true))
        assertEquals(0.1f, expanded.left, 0.001f)
        assertEquals(0.66f, expanded.right, 0.001f)
        // 已贴原图右边界扩不动，返回相等让调用方接受现状
        val atEdge = NormalizedRegion(0.5f, 0.2f, 1.0f, 0.8f)
        assertEquals(atEdge, atEdge.expandedForEdgeTouch(EdgeTouch(right = true)))
        val padded = region.padded(0.12f)
        assertTrue(padded.left < region.left && padded.right > region.right)
    }

    @Test
    fun `单侧直边切口能识别圆盘和矩形盒不误判`() {
        val w = 200
        val h = 200
        // 半个圆盘：左半圆 + 右侧笔直竖切
        val half = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val dx = x - 100
            val dy = y - 100
            if (dx * dx + dy * dy <= 80 * 80 && x <= 100) half[y * w + x] = 255
        }
        assertEquals(StickerSide.RIGHT, straightCutSide(half, w, h))

        // 完整圆盘：四边都是弧线
        val round = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val dx = x - 100
            val dy = y - 100
            if (dx * dx + dy * dy <= 80 * 80) round[y * w + x] = 255
        }
        assertNull(straightCutSide(round, w, h))

        // 矩形包装盒：多侧笔直，不当切口
        val box = IntArray(w * h)
        rect(box, w, 40, 50, 160, 150)
        assertNull(straightCutSide(box, w, h))

        // 带勺子的碗被竖切：直边只占 45% 的行，也要识别（旧 62% 漏判）
        val spoonBowl = IntArray(w * h)
        for (y in 20..180) {
            val left = if (y in 55..144) 30 else 30 + kotlin.math.abs(y - 100)
            val right = 170 - kotlin.math.abs(y - 100) / 2
            for (x in left..right) spoonBowl[y * w + x] = 255
        }
        assertEquals(StickerSide.LEFT, straightCutSide(spoonBowl, w, h))
    }

    @Test
    fun `无前景或只有一道菜不分件`() {
        val labeling = connectedComponents(IntArray(100 * 100), 100, 100)
        assertNull(assignComponentsToDishes(labeling, listOf(100.0, 100.0)))
        val alpha = IntArray(100 * 100)
        rect(alpha, 100, 10, 10, 50, 50)
        rect(alpha, 100, 60, 10, 90, 50)
        assertNull(
            assignComponentsToDishes(connectedComponents(alpha, 100, 100), listOf(100.0))
        )
    }

    @Test
    fun `整图mask裁件按中心选主体不带邻菜半边`() {
        // 蘸料小碟在框中心，邻菜蒸笼被竖切一半探进框左侧：
        // 选主体必须取小碟，不把半个蒸笼带进贴纸
        val w = 200
        val alpha = IntArray(w * w)
        rect(alpha, w, 0, 40, 55, 160)
        rect(alpha, w, 85, 85, 125, 125)
        val labeling = connectedComponents(alpha, w, w, 128)
        val ids = selectDishComponentIds(
            labeling,
            centerX = 105f, centerY = 105f,
            boxLeft = 60f, boxTop = 60f, boxRight = 150f, boxBottom = 150f
        )
        assertEquals(1, ids.size)
        val kept = labeling.components.single { it.id in ids }
        assertEquals(85, kept.left)
    }
}
