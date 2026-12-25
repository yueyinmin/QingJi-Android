package com.qingji.app.data.sticker

import android.graphics.Bitmap
import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** v1.5.7 贴纸生成纯逻辑：裁边、白描边、降级方图（ML Kit 本体真机验）。 */
@RunWith(RobolectricTestRunner::class)
class FoodStickerGeneratorTest {

    @Test
    fun `全透明前景裁不出包围盒`() {
        val pixels = IntArray(10 * 10) { Color.TRANSPARENT }
        assertNull(FoodStickerGenerator.alphaBounds(pixels, 10, 10))
    }

    @Test
    fun `包围盒只包不透明像素`() {
        val pixels = IntArray(10 * 10) { Color.TRANSPARENT }
        pixels[2 * 10 + 3] = Color.RED
        pixels[5 * 10 + 7] = Color.RED
        val bounds = FoodStickerGenerator.alphaBounds(pixels, 10, 10)
        assertNotNull(bounds)
        assertEquals(3, bounds!!.left)
        assertEquals(2, bounds.top)
        assertEquals(8, bounds.right)
        assertEquals(6, bounds.bottom)
    }

    @Test
    fun `抠图贴纸裁边缩长边并带白描边`() {
        // 100x80 全透明，中间 60x40 红色主体
        val fg = Bitmap.createBitmap(100, 80, Bitmap.Config.ARGB_8888)
        for (y in 20 until 60) for (x in 20 until 80) fg.setPixel(x, y, Color.RED)
        val sticker = FoodStickerGenerator.buildCutoutSticker(fg)
        assertNotNull(sticker)
        // 主体 60x40 不放大，长边仍 60 + 两侧描边
        assertTrue(sticker!!.width in 61..90)
        assertTrue(sticker.height in 41..70)
        // 主体中心仍是红色
        assertEquals(Color.RED, sticker.getPixel(sticker.width / 2, sticker.height / 2))
        // 描边带里有白色像素（主体左边缘外侧）
        val border = (sticker.width - 60) / 2
        assertTrue(border >= 4)
        assertEquals(Color.WHITE, sticker.getPixel(border - 2, sticker.height / 2))
        // 四角保持透明
        assertEquals(0, Color.alpha(sticker.getPixel(0, 0)))
    }

    @Test
    fun `降级方图是512圆角白描边`() {
        val src = Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888)
        src.eraseColor(Color.rgb(200, 120, 40))
        val square = FoodStickerGenerator.buildFallbackSquare(src)
        assertEquals(FoodStickerGenerator.OUTPUT_MAX_EDGE, square.width)
        assertEquals(FoodStickerGenerator.OUTPUT_MAX_EDGE, square.height)
        // 中心是原图颜色
        assertEquals(
            Color.rgb(200, 120, 40),
            square.getPixel(square.width / 2, square.height / 2)
        )
        // 顶边中点是白描边
        val topMid = square.getPixel(square.width / 2, 4)
        assertTrue(Color.red(topMid) > 240 && Color.green(topMid) > 240)
        // 圆角外是透明
        assertEquals(0, Color.alpha(square.getPixel(0, 0)))
    }
}
