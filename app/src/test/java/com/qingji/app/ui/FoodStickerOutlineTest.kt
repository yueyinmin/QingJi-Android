package com.qingji.app.ui

import com.qingji.app.ui.components.StickerOutlineStyle
import com.qingji.app.ui.components.isNearWhitePixel
import com.qingji.app.ui.components.smoothStickerSilhouette
import com.qingji.app.ui.components.stickerAlphaBounds
import com.qingji.app.ui.components.stickerOutlineWidthPx
import com.qingji.app.ui.components.stickerSquareBorderDp
import com.qingji.app.ui.components.stripBakedWhiteOutline
import com.qingji.app.ui.screen.shouldRotateStickerHorizontal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 贴纸描边 5 档：烘焙细白边渲染时剥除再重描的纯像素逻辑。
 * 关键不变量：旧贴纸（烘焙白边）切任何档都生效；无烘焙图不误剥；
 * 白色食物连着白边也只被啃掉深度封顶那一点。
 */
class FoodStickerOutlineTest {

    private val transparent = 0
    private val white = 0xFFFFFFFF.toInt()
    private val orange = 0xFFF2994A.toInt()

    /** 抠图贴纸同构：透明底 + 白环 + 主体。 */
    private fun cutout(size: Int = 100, ring: Int = 3, subject: Int = orange): IntArray {
        val px = IntArray(size * size) { transparent }
        for (y in 10 until size - 10) for (x in 10 until size - 10) {
            px[y * size + x] = white
        }
        for (y in 10 + ring until size - 10 - ring) {
            for (x in 10 + ring until size - 10 - ring) {
                px[y * size + x] = subject
            }
        }
        return px
    }

    @Test
    fun fromKeyFallsBackToThinWhite() {
        assertEquals(StickerOutlineStyle.THIN_WHITE, StickerOutlineStyle.fromKey(null))
        assertEquals(StickerOutlineStyle.THIN_WHITE, StickerOutlineStyle.fromKey("bogus"))
        assertEquals(StickerOutlineStyle.NONE, StickerOutlineStyle.fromKey("none"))
        assertEquals(StickerOutlineStyle.SHADOW, StickerOutlineStyle.fromKey("shadow"))
        assertEquals(5, StickerOutlineStyle.entries.size)
    }

    @Test
    fun outlineWidthsScaleWithStyle() {
        assertEquals(0, stickerOutlineWidthPx(StickerOutlineStyle.NONE, 512))
        assertEquals(0, stickerOutlineWidthPx(StickerOutlineStyle.SHADOW, 512))
        assertEquals(16, stickerOutlineWidthPx(StickerOutlineStyle.THIN_WHITE, 512))
        assertTrue(
            stickerOutlineWidthPx(StickerOutlineStyle.THICK_WHITE, 512) >
                stickerOutlineWidthPx(StickerOutlineStyle.THEME, 512)
        )
        assertTrue(
            stickerOutlineWidthPx(StickerOutlineStyle.THEME, 512) >
                stickerOutlineWidthPx(StickerOutlineStyle.THIN_WHITE, 512)
        )
    }

    @Test
    fun squareBorderDpPerStyle() {
        assertEquals(0f, stickerSquareBorderDp(StickerOutlineStyle.NONE, 75.6f), 0.01f)
        assertEquals(0f, stickerSquareBorderDp(StickerOutlineStyle.SHADOW, 75.6f), 0.01f)
        // 细白与旧口径一致：84dp 槽内容 75.6dp → 3.40dp
        assertEquals(3.40f, stickerSquareBorderDp(StickerOutlineStyle.THIN_WHITE, 75.6f), 0.01f)
        assertTrue(
            stickerSquareBorderDp(StickerOutlineStyle.THICK_WHITE, 75.6f) >
                stickerSquareBorderDp(StickerOutlineStyle.THIN_WHITE, 75.6f)
        )
    }

    @Test
    fun stripsBakedWhiteRingFromCutout() {
        val px = cutout()
        val out = stripBakedWhiteOutline(px, 100, 100)
        // 白环全剥、主体原样
        assertEquals(transparent, out[10 * 100 + 50])
        assertEquals(transparent, out[12 * 100 + 50])
        assertEquals(orange, out[50 * 100 + 50])
        val bounds = stickerAlphaBounds(out, 100, 100)!!
        assertEquals(13, bounds[0])
        assertEquals(87, bounds[2])
    }

    @Test
    fun stripsWhiteRingFromFallbackSquare() {
        // 降级方图同构：几乎全图不透明，白环贴满画布边，内是照片
        val size = 200
        val px = IntArray(size * size) { white }
        for (y in 12 until size - 12) for (x in 12 until size - 12) {
            px[y * size + x] = orange
        }
        val out = stripBakedWhiteOutline(px, size, size)
        assertEquals(transparent, out[0])
        assertEquals(transparent, out[6 * size + 100])
        assertEquals(orange, out[100 * size + 100])
    }

    @Test
    fun noBakedOutlineIsLeftUntouched() {
        // 主体直接贴透明边（无烘焙）：边界非白，原样返回不误剥
        val px = cutout(ring = 0)
        assertSame(px, stripBakedWhiteOutline(px, 100, 100))
    }

    @Test
    fun whiteFoodOnlyEatenUpToDepthCap() {
        // 白色食物（米饭）连着白环：深度封顶 2.5% 长边，
        // 100px 图最多剥 5px，白环 3px 之外只啃 2px，主体大部保留
        val px = cutout(subject = 0xFFFDFDF8.toInt())
        val out = stripBakedWhiteOutline(px, 100, 100)
        assertEquals(transparent, out[14 * 100 + 50])
        assertEquals(0xFFFDFDF8.toInt(), out[16 * 100 + 50])
        assertEquals(0xFFFDFDF8.toInt(), out[50 * 100 + 50])
    }

    /** 圆盘 alpha：中心 (100,100) 半径 60，200×200。 */
    private fun discAlpha(size: Int = 200, radius: Int = 60): IntArray {
        val c = size / 2
        return IntArray(size * size) { i ->
            val x = i % size
            val y = i / size
            val dx = x - c
            val dy = y - c
            if (dx * dx + dy * dy <= radius * radius) 255 else 0
        }
    }

    @Test
    fun smoothSilhouetteRemovesIsolatedSpecksAndBurrs() {
        val size = 200
        val alpha = discAlpha(size)
        // 孤立 5×5 碎点（主体外）和 4px 宽凸毛刺（右缘伸出 10px）
        for (y in 28 until 33) for (x in 178 until 183) alpha[y * size + x] = 255
        for (y in 98 until 102) for (x in 160 until 170) alpha[y * size + x] = 255
        val smooth = smoothStickerSilhouette(alpha, size, size, radius = 4)
        // 碎点归零、毛刺尖端切掉，主体核心仍满 alpha
        assertEquals(0, smooth[30 * size + 180])
        assertEquals(0, smooth[100 * size + 165])
        assertEquals(255, smooth[100 * size + 100])
        assertEquals(255, smooth[100 * size + 157])
    }

    @Test
    fun smoothSilhouetteKeepsCleanDiscShape() {
        val size = 200
        val alpha = discAlpha(size)
        val smooth = smoothStickerSilhouette(alpha, size, size, radius = 4)
        val before = alpha.count { it >= 128 }
        val after = smooth.count { it >= 128 }
        // 完整圆盘平滑后面积不明显缩水/膨胀，中心与边缘位置不漂移
        assertTrue(after.toFloat() / before in 0.97f..1.03f)
        assertEquals(255, smooth[100 * size + 100])
        assertEquals(255, smooth[100 * size + 157])
        assertEquals(0, smooth[100 * size + 163])
    }

    @Test
    fun verticalEllipseBowlRotatesLongStripStaysVertical() {
        // 砂锅竖椭圆横置；糖葫芦长条保持竖；近方形不转
        assertTrue(shouldRotateStickerHorizontal("砂锅虾粥", 300, 420))
        assertTrue(!shouldRotateStickerHorizontal("糖葫芦", 200, 300))
        assertTrue(!shouldRotateStickerHorizontal("羊肉串", 200, 500))
        assertTrue(!shouldRotateStickerHorizontal("砂锅虾粥", 400, 420))
        assertTrue(!shouldRotateStickerHorizontal("苹果", 300, 420))
    }

    @Test
    fun nearWhiteDetection() {
        assertTrue(isNearWhitePixel(white))
        assertTrue(isNearWhitePixel(0xFFF5F5F5.toInt()))
        assertTrue(!isNearWhitePixel(orange))
        assertTrue(!isNearWhitePixel(0xFFF2E3C6.toInt())) // 浅黄食物不算白边
    }
}
