package com.qingji.app.data.sticker

import android.graphics.Bitmap
import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    // Robolectric 影子 Canvas 不光栅化（drawBitmap 后 getPixel 恒 0），
    // 这里只断言尺寸/裁边几何；描边与圆角的实际像素效果真机验。

    @Test
    fun `抠图贴纸裁边后尺寸为主体加描边`() {
        // 100x80 全透明，中间 60x40 红色主体
        val fg = Bitmap.createBitmap(100, 80, Bitmap.Config.ARGB_8888)
        for (y in 20 until 60) for (x in 20 until 80) fg.setPixel(x, y, Color.RED)
        val sticker = FoodStickerGenerator.buildCutoutSticker(fg)
        assertNotNull(sticker)
        // 主体 60x40 不放大，两侧各加描边（至少 4px）
        assertTrue(sticker!!.width in 68..90)
        assertTrue(sticker.height in 48..70)
        assertEquals(60, sticker.width - (sticker.height - 40))
    }

    @Test
    fun `大主体抠图贴纸长边缩到512量级`() {
        val fg = Bitmap.createBitmap(1600, 1200, Bitmap.Config.ARGB_8888)
        fg.eraseColor(Color.RED)
        val sticker = FoodStickerGenerator.buildCutoutSticker(fg)
        assertNotNull(sticker)
        // 主体缩到长边 512，再加两侧描边
        assertTrue(sticker!!.width in 513..560)
        assertTrue(sticker.height in 380..430)
    }

    @Test
    fun `离线抠图去掉边框连通背景保留主体`() {
        // 200x160 白桌面，中间红色圆形主体（模拟苹果）
        val w = 200
        val h = 160
        val pixels = IntArray(w * h) { Color.WHITE }
        for (y in 0 until h) for (x in 0 until w) {
            val dx = x - 100
            val dy = y - 80
            if (dx * dx + dy * dy < 58 * 58) pixels[y * w + x] = Color.rgb(210, 40, 40)
        }
        val mask = FoodStickerGenerator.offlineForegroundMask(pixels, w, h)
        assertNull("不应拒绝：${mask.rejectReason}", mask.rejectReason)
        assertEquals(255, mask.alpha[80 * w + 100])
        assertEquals(0, mask.alpha[0])
        assertEquals(0, mask.alpha[(h - 1) * w + w - 1])
        assertTrue(mask.foregroundRatio in 0.25f..0.4f)
    }

    @Test
    fun `离线抠图渐变桌面也能去背景`() {
        // 桌面从左白渐变到右浅灰，中间深绿主体
        val w = 200
        val h = 160
        val pixels = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val v = 255 - x * 60 / w
            pixels[y * w + x] = Color.rgb(v, v, v)
        }
        for (y in 30 until 130) for (x in 50 until 150) {
            pixels[y * w + x] = Color.rgb(30, 110, 50)
        }
        val mask = FoodStickerGenerator.offlineForegroundMask(pixels, w, h)
        assertNull("不应拒绝：${mask.rejectReason}", mask.rejectReason)
        assertEquals(255, mask.alpha[80 * w + 100])
        assertEquals(0, mask.alpha[0])
    }

    @Test
    fun `质量门控拦截7%碎渣`() {
        val fg = BooleanArray(100 * 100)
        for (y in 40 until 47) for (x in 40 until 50) fg[y * 100 + x] = true
        val reason = FoodStickerGenerator.cutoutQualityRejectReason(fg, 100, 100)
        assertNotNull(reason)
        assertTrue(reason!!.contains("前景占比过低"))
    }

    @Test
    fun `质量门控拦截碎片化前景`() {
        // 四块分离主体合计 36%，最大块只占 25%
        val fg = BooleanArray(100 * 100)
        for (oy in listOf(5, 65)) for (ox in listOf(5, 65)) {
            for (y in oy until oy + 30) for (x in ox until ox + 30) fg[y * 100 + x] = true
        }
        val reason = FoodStickerGenerator.cutoutQualityRejectReason(fg, 100, 100)
        assertNotNull(reason)
        assertTrue(reason!!.contains("最大连通域"))
    }

    @Test
    fun `质量门控拦截偏离中心的主体`() {
        val fg = BooleanArray(100 * 100)
        for (y in 0 until 100) for (x in 0 until 40) fg[y * 100 + x] = true
        val reason = FoodStickerGenerator.cutoutQualityRejectReason(fg, 100, 100)
        assertNotNull(reason)
        assertTrue(reason!!.contains("中心区域"))
    }

    @Test
    fun `质量门控放行居中完整主体`() {
        val fg = BooleanArray(100 * 100)
        for (y in 15 until 85) for (x in 15 until 85) fg[y * 100 + x] = true
        assertNull(FoodStickerGenerator.cutoutQualityRejectReason(fg, 100, 100))
    }

    @Test
    fun `U2语义门控放行小占比包装主体`() {
        // 爆鸭腿包装在画面里约占两成：洪泛严格门控会拦，U2 语义门控放行
        val alpha = IntArray(100 * 100)
        for (y in 25 until 75) for (x in 35 until 65) alpha[y * 100 + x] = 255
        assertNotNull(FoodStickerGenerator.cutoutQualityRejectReason(alpha, 100, 100))
        assertNull(FoodStickerGenerator.u2QualityRejectReason(alpha, 100, 100))
    }

    @Test
    fun `清碎片去掉分离小块与远处雾气`() {
        val alpha = IntArray(100 * 100) { 80 }
        for (y in 20 until 80) for (x in 20 until 80) alpha[y * 100 + x] = 255
        for (y in 2 until 10) for (x in 2 until 10) alpha[y * 100 + x] = 255
        val cleaned = FoodStickerGenerator.cleanCutoutAlpha(alpha, 100, 100, 0.20f)
        assertEquals(255, cleaned[50 * 100 + 50])
        assertEquals(0, cleaned[5 * 100 + 5])
        assertEquals(0, cleaned[0])
        assertNull(FoodStickerGenerator.u2QualityRejectReason(cleaned, 100, 100))
    }

    @Test
    fun `离线抠图纯色图判不出主体拒绝`() {
        val pixels = IntArray(100 * 100) { Color.WHITE }
        val mask = FoodStickerGenerator.offlineForegroundMask(pixels, 100, 100)
        assertNotNull(mask.rejectReason)
    }

    @Test
    fun `方图靠文件名标记识别真抠图不误判`() {
        assertTrue(
            FoodStickerGenerator.isFallbackSquareFile("/data/stickers/sticker_sq_abc.png")
        )
        assertTrue(
            !FoodStickerGenerator.isFallbackSquareFile("/data/stickers/sticker_ml_abc.png")
        )
        assertTrue(
            !FoodStickerGenerator.isFallbackSquareFile("/data/stickers/sticker_off_abc.png")
        )
        assertTrue(!FoodStickerGenerator.isFallbackSquareFile(null))
        assertTrue(!FoodStickerGenerator.isFallbackSquareFile(""))
    }

    @Test
    fun `分件与共用回退靠kind列识别列空回退文件名`() {
        assertTrue(
            FoodStickerGenerator.isSplitFile("ML_KIT_PART", "/data/stickers/renamed.png")
        )
        assertTrue(
            FoodStickerGenerator.isSplitFile(null, "/data/stickers/sticker_sq_part_abc.png")
        )
        assertTrue(
            FoodStickerGenerator.isSharedFallbackFile(
                null, "/data/stickers/sticker_off_shared_abc.png"
            )
        )
        // 分件方图仍是降级方图（可升级真抠图），共用方图同理
        assertTrue(
            FoodStickerGenerator.isFallbackSquareFile(
                "/data/stickers/sticker_sq_part_abc.png"
            )
        )
        assertTrue(
            !FoodStickerGenerator.isSharedFallbackFile(
                "ML_KIT_PART", "/data/stickers/sticker_ml_shared_abc.png"
            )
        )
        assertTrue(!FoodStickerGenerator.isSplitFile(null, null))
        assertTrue(!FoodStickerGenerator.isSharedFallbackFile(null, ""))
    }

    @Test
    fun `bbox区域降级图保留区域比例不裁方`() {
        val src = Bitmap.createBitmap(800, 400, Bitmap.Config.ARGB_8888)
        src.eraseColor(Color.rgb(200, 120, 40))
        val crop = FoodStickerGenerator.buildFallbackCrop(src)
        // 拍立得卡：照片长边 440 量级 + 四边等宽白边，宽高比仍约横宽
        assertTrue(crop.width in 480..530)
        assertTrue(crop.height in 257..310)
        assertTrue(crop.width > crop.height)
    }

    @Test
    fun `降级方图是512方图`() {
        val src = Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888)
        src.eraseColor(Color.rgb(200, 120, 40))
        val square = FoodStickerGenerator.buildFallbackSquare(src)
        assertEquals(FoodStickerGenerator.OUTPUT_MAX_EDGE, square.width)
        assertEquals(FoodStickerGenerator.OUTPUT_MAX_EDGE, square.height)
    }

    @Test
    fun `拍立得兜底方图保持512画布`() {
        val src = Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888)
        src.eraseColor(Color.RED)
        val card = FoodStickerGenerator.buildFallbackSquare(src)
        assertEquals(512, card.width)
        assertEquals(512, card.height)
    }

    @Test
    fun `拍立得区域卡保留原比例并加白边`() {
        val src = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888)
        src.eraseColor(Color.RED)
        val card = FoodStickerGenerator.buildFallbackCrop(src)
        // 照片缩到长边 440 量级，四边白边使画布大于照片且仍横宽
        assertTrue(card.width > card.height)
        assertTrue(card.width in 441..560)
    }

    @Test
    fun `填洞修复把被掏空的主体内部填回前景`() {
        // 100x100 蒸笼边框（厚 8 的方框，前景占比 26% 过占比门），
        // 内部蒸饺被判成背景，包围盒填充率只有 32%
        val alpha = IntArray(100 * 100)
        for (y in 5 until 95) for (x in 5 until 95) {
            if (x < 13 || x >= 87 || y < 13 || y >= 87) alpha[y * 100 + x] = 255
        }
        // 未修复的掏空掩码被包围盒填充率门控拦下
        val hollowReason = FoodStickerGenerator.cutoutQualityRejectReason(alpha, 100, 100)
        assertNotNull(hollowReason)
        assertTrue(hollowReason!!.contains("包围盒填充"))
        val repaired = FoodStickerGenerator.repairCutoutAlpha(alpha, 100, 100)
        assertEquals(255, repaired[50 * 100 + 50])
        // 外部背景不被填，外轮廓不变
        assertEquals(0, repaired[0])
        assertEquals(0, repaired[2 * 100 + 50])
        // 修复后过门控
        assertNull(FoodStickerGenerator.cutoutQualityRejectReason(repaired, 100, 100))
    }

    @Test
    fun `填洞修复封住边框小缺口仍填回内部`() {
        // 边框上边留 4px 缺口（闭运算半径 3 可封），内部仍应填回
        val alpha = IntArray(100 * 100)
        for (y in 10 until 90) for (x in 10 until 90) {
            if (x < 18 || x >= 82 || y < 18 || y >= 82) alpha[y * 100 + x] = 255
        }
        for (y in 10 until 18) for (x in 48 until 52) alpha[y * 100 + x] = 0
        val repaired = FoodStickerGenerator.repairCutoutAlpha(alpha, 100, 100)
        assertEquals(255, repaired[50 * 100 + 50])
        assertEquals(0, repaired[2 * 100 + 50])
    }

    @Test
    fun `填洞修复不填主体外部凹口`() {
        // U 形主体：凹口与图边连通，不是洞，不能糊上桌布补丁
        val alpha = IntArray(100 * 100)
        for (y in 20 until 80) for (x in 20 until 80) {
            if (x < 35 || x >= 65 || y >= 65) alpha[y * 100 + x] = 255
        }
        val repaired = FoodStickerGenerator.repairCutoutAlpha(alpha, 100, 100)
        assertEquals(0, repaired[40 * 100 + 50])
        assertEquals(255, repaired[70 * 100 + 50])
    }

    @Test
    fun `浅色碗沿被判背景能回收且不漏进木桌`() {
        // 200x200 木桌，白碗外径 67、食物半径 45，前景只到内壁 55，
        // 外沿 55..67 被判背景（2026-12-28 牛肉盖浇饭白碗）
        val w = 200
        val pixels = IntArray(w * w) { Color.rgb(150, 105, 65) }
        val alpha = IntArray(w * w)
        for (y in 0 until w) for (x in 0 until w) {
            val dx = x - 100
            val dy = y - 100
            val d2 = dx * dx + dy * dy
            when {
                d2 <= 45 * 45 -> {
                    pixels[y * w + x] = Color.rgb(120, 70, 40)
                    alpha[y * w + x] = 255
                }
                d2 <= 67 * 67 -> {
                    pixels[y * w + x] = Color.rgb(245, 242, 238)
                    if (d2 <= 55 * 55) alpha[y * w + x] = 255
                }
            }
        }
        val recovered = FoodStickerGenerator.recoverLightRim(alpha, pixels, w, w)
        assertEquals(255, recovered[100 * w + 166]) // 右侧外沿补回
        assertEquals(255, recovered[100 * w + 34]) // 左侧外沿补回
        assertEquals(0, recovered[100 * w + 178]) // 木桌不吞
        assertEquals(0, recovered[0])
    }

    @Test
    fun `红搪瓷边能跨过白内壁回收`() {
        // 白内壁前景到 55，红边 55..63 被判背景，桌外木纹
        val w = 200
        val pixels = IntArray(w * w) { Color.rgb(150, 105, 65) }
        val alpha = IntArray(w * w)
        for (y in 0 until w) for (x in 0 until w) {
            val dx = x - 100
            val dy = y - 100
            val d2 = dx * dx + dy * dy
            when {
                d2 <= 45 * 45 -> {
                    pixels[y * w + x] = Color.rgb(90, 140, 60)
                    alpha[y * w + x] = 255
                }
                d2 <= 55 * 55 -> {
                    pixels[y * w + x] = Color.rgb(245, 242, 238)
                    alpha[y * w + x] = 255
                }
                d2 <= 63 * 63 -> pixels[y * w + x] = Color.rgb(210, 60, 45)
            }
        }
        val recovered = FoodStickerGenerator.recoverLightRim(alpha, pixels, w, w)
        assertEquals(255, recovered[100 * w + 161]) // 红边补回
        assertEquals(0, recovered[100 * w + 172]) // 木桌不吞
    }

    @Test
    fun `暖棕木桌不算红碗沿正红边算`() {
        // 2026-12-28 止血：木桌 RGB(180,115,80) 旧门槛误判红边，
        // 碗沿回收借它一路吃进桌面；收紧后必须为 false
        assertFalse(FoodStickerGenerator.isRedRimColor(Color.rgb(180, 115, 80)))
        assertFalse(FoodStickerGenerator.isRedRimColor(Color.rgb(190, 150, 110)))
        assertTrue(FoodStickerGenerator.isRedRimColor(Color.rgb(210, 60, 45)))
        assertTrue(FoodStickerGenerator.isRedRimColor(Color.rgb(230, 90, 50)))
    }

    @Test
    fun `深色碗配白桌布不误吞桌布`() {
        // 前景无浅色餐具像素，回收不启动
        val w = 200
        val pixels = IntArray(w * w) { Color.rgb(245, 242, 238) }
        val alpha = IntArray(w * w)
        for (y in 0 until w) for (x in 0 until w) {
            val dx = x - 100
            val dy = y - 100
            if (dx * dx + dy * dy <= 50 * 50) {
                pixels[y * w + x] = Color.rgb(60, 50, 45)
                alpha[y * w + x] = 255
            }
        }
        val recovered = FoodStickerGenerator.recoverLightRim(alpha, pixels, w, w)
        assertEquals(0, recovered[100 * w + 160])
        assertEquals(255, recovered[100 * w + 100])
    }

    /** 200x200 椭圆碗（rx=70, ry=62），可选右侧内凹缺口与左上勺柄。 */
    private fun ellipseBowl(notch: Boolean, spoon: Boolean): IntArray {
        val w = 200
        val alpha = IntArray(w * w)
        for (y in 0 until w) for (x in 0 until w) {
            val dx = x - 100
            val dy = y - 100
            val inBowl = dx * dx / (70.0 * 70.0) + dy * dy / (62.0 * 62.0) <= 1.0
            val inNotch = dx > 30 && dy in 6..44 &&
                (dx - 70) * (dx - 70) + (dy - 25) * (dy - 25) < 38 * 38
            if (inBowl && !(notch && inNotch)) alpha[y * w + x] = 255
            if (spoon && x in 18..52) {
                val spoonY = 78 - (x - 18) * 55 / 100
                if (kotlin.math.abs(y - spoonY) < 4) alpha[y * w + x] = 255
            }
        }
        return alpha
    }

    @Test
    fun `椭圆补全拉顺圆碗右侧内凹缺口`() {
        val w = 200
        val alpha = ellipseBowl(notch = true, spoon = false)
        assertEquals(0, alpha[120 * w + 155]) // 缺口内原为空
        val completed = FoodStickerGenerator.completeRoundBowlRim(alpha, whitePixels(w), w, w)
        assertEquals(255, completed[120 * w + 155]) // 缺口补齐
        assertEquals(0, completed[0]) // 桌面不吞
        // 完整椭圆（蒸笼式）填充量约 0，原样不变
        val full = ellipseBowl(notch = false, spoon = false)
        assertTrue(
            FoodStickerGenerator.completeRoundBowlRim(full, whitePixels(w), w, w)
                .contentEquals(full)
        )
    }

    @Test
    fun `椭圆补全保留伸出勺柄不裁切`() {
        val w = 200
        val alpha = ellipseBowl(notch = true, spoon = true)
        val completed = FoodStickerGenerator.completeRoundBowlRim(alpha, whitePixels(w), w, w)
        assertEquals(255, completed[120 * w + 155]) // 缺口仍补齐
        // 左上勺柄尖端在椭圆外，并集不裁剪
        assertEquals(255, completed[77 * w + 20])
        assertEquals(255, completed[70 * w + 35])
    }

    @Test
    fun `细长物体不触发椭圆补全`() {
        val w = 200
        val alpha = IntArray(w * w)
        // 长方形盘 160x40，长短轴比远超 1.45
        for (y in 80 until 120) for (x in 20 until 180) {
            alpha[y * w + x] = 255
        }
        val completed = FoodStickerGenerator.completeRoundBowlRim(alpha, whitePixels(w), w, w)
        assertTrue(completed.contentEquals(alpha))
    }

    private fun whitePixels(w: Int): IntArray =
        IntArray(w * w) { Color.rgb(245, 242, 238) }

    @Test
    fun `椭圆补全不填木桌色缺口`() {
        // 缺口处是木桌色（不是被吃掉的白碗沿），不许填成前景
        val w = 200
        val alpha = ellipseBowl(notch = true, spoon = false)
        val pixels = IntArray(w * w) { Color.rgb(190, 150, 110) }
        for (i in alpha.indices) {
            if (alpha[i] > 0) pixels[i] = Color.rgb(245, 242, 238)
        }
        val completed = FoodStickerGenerator.completeRoundBowlRim(alpha, pixels, w, w)
        assertEquals(0, completed[120 * w + 155])
    }

    @Test
    fun `木桌整片渗入能回收且碗沿食物勺柄保留`() {
        // 2026-12-28 真机：掩码是带直边的矩形，碗外一圈木桌全进贴纸
        val w = 200
        val pixels = IntArray(w * w) { Color.rgb(190, 150, 110) }
        val alpha = IntArray(w * w)
        for (y in 0 until w) for (x in 0 until w) {
            val dx = x - 100
            val dy = y - 100
            val inBowl = dx * dx / (70.0 * 70.0) + dy * dy / (62.0 * 62.0) <= 1.0
            val inFood = dx * dx / (50.0 * 50.0) + dy * dy / (42.0 * 42.0) <= 1.0
            when {
                inFood -> pixels[y * w + x] = Color.rgb(120, 70, 40)
                inBowl -> pixels[y * w + x] = Color.rgb(245, 242, 238)
            }
            if (x in 24..176 && y in 34..176) alpha[y * w + x] = 255
            // 左上金属勺柄伸出碗外
            if (x in 18..60 && kotlin.math.abs(y - (80 - (x - 18) * 55 / 100)) < 4) {
                pixels[y * w + x] = Color.rgb(160, 165, 170)
                alpha[y * w + x] = 255
            }
        }
        val completed = FoodStickerGenerator.completeRoundBowlRim(alpha, pixels, w, w)
        assertEquals(0, completed[170 * w + 100]) // 碗下木桌回收
        assertEquals(0, completed[170 * w + 30]) // 左下木桌角回收
        assertEquals(0, completed[100 * w + 175]) // 右侧木桌回收
        assertEquals(255, completed[100 * w + 168]) // 白碗沿保留
        assertEquals(255, completed[100 * w + 100]) // 食物保留
        assertEquals(255, completed[79 * w + 20]) // 勺柄保留
    }

    @Test
    fun `蒸笼竹壁不被桌布回收误伤`() {
        // 竹壁是木色，但图边背景是深色桌面、碗沿环门控也不成立
        val w = 200
        val pixels = IntArray(w * w) { Color.rgb(45, 38, 32) }
        val alpha = IntArray(w * w)
        for (y in 0 until w) for (x in 0 until w) {
            val dx = x - 100
            val dy = y - 100
            val q = dx * dx / (70.0 * 70.0) + dy * dy / (62.0 * 62.0)
            if (q <= 1.0) {
                alpha[y * w + x] = 255
                pixels[y * w + x] = if (q > 0.55) {
                    Color.rgb(190, 150, 95)
                } else {
                    Color.rgb(210, 200, 180)
                }
            }
        }
        val completed = FoodStickerGenerator.completeRoundBowlRim(alpha, pixels, w, w)
        assertTrue(completed.contentEquals(alpha))
    }

    @Test
    fun `浅米色桌面不被碗沿回收吞掉`() {
        // 2026-12-28 蒸饺真机：浅米色桌面本身算浅色餐具色，
        // 回收顺着白盘长进桌面，贴纸带一圈桌面光晕
        val w = 200
        val pixels = IntArray(w * w) { Color.rgb(215, 195, 175) }
        val alpha = IntArray(w * w)
        for (y in 0 until w) for (x in 0 until w) {
            val dx = x - 100
            val dy = y - 100
            val d2 = dx * dx + dy * dy
            when {
                d2 <= 45 * 45 -> {
                    pixels[y * w + x] = Color.rgb(190, 150, 95)
                    alpha[y * w + x] = 255
                }
                d2 <= 55 * 55 -> {
                    pixels[y * w + x] = Color.rgb(245, 242, 238)
                    alpha[y * w + x] = 255
                }
            }
        }
        val recovered = FoodStickerGenerator.recoverLightRim(alpha, pixels, w, w)
        assertEquals(255, recovered[100 * w + 152]) // 白盘保留
        assertEquals(0, recovered[100 * w + 162]) // 浅米桌面不吞
        assertEquals(0, recovered[100 * w + 185])
    }

    @Test
    fun `蒸笼浅米桌面光晕能回收且竹壁白盘保留`() {
        // 掩码把蒸笼外一圈浅米桌面也判成前景；竹壁不是浅色、
        // 白盘只占下半圈，旧 7 方位门控回收不掉
        val w = 200
        val pixels = IntArray(w * w) { Color.rgb(215, 195, 175) }
        val alpha = IntArray(w * w)
        for (y in 0 until w) for (x in 0 until w) {
            val dx = x - 100
            val dy = y - 100
            val qHalo = dx * dx / (85.0 * 85.0) + dy * dy / (70.0 * 70.0)
            val qSteamer = dx * dx / (70.0 * 70.0) + dy * dy / (62.0 * 62.0)
            if (qHalo <= 1.0) alpha[y * w + x] = 255
            when {
                qSteamer <= 0.45 -> pixels[y * w + x] = Color.rgb(210, 200, 180)
                qSteamer <= 1.0 && dy > 38 -> pixels[y * w + x] = Color.rgb(245, 242, 238)
                qSteamer <= 1.0 -> pixels[y * w + x] = Color.rgb(190, 150, 95)
            }
        }
        val completed = FoodStickerGenerator.completeRoundBowlRim(alpha, pixels, w, w)
        assertEquals(0, completed[100 * w + 182]) // 右侧桌面光晕回收
        assertEquals(0, completed[32 * w + 100]) // 上方桌面光晕回收
        assertEquals(255, completed[100 * w + 166]) // 竹壁保留
        assertEquals(255, completed[158 * w + 100]) // 白盘保留
        assertEquals(255, completed[100 * w + 100]) // 蒸饺保留
    }

    @Test
    fun `碗沿回收不顺渐变桌面爬行`() {
        // 2026-12-28 无 GMS 蒸饺光晕：桌面光照渐变，每步色距都
        // 很小，只看单步回收会顺渐变爬进桌面；锚点色闸必须停住
        val w = 200
        val pixels = IntArray(w * w)
        val alpha = IntArray(w * w)
        for (y in 0 until w) for (x in 0 until w) {
            val dx = x - 100
            val dy = y - 100
            val d = kotlin.math.sqrt((dx * dx + dy * dy).toDouble())
            val i = y * w + x
            when {
                d <= 45 -> {
                    pixels[i] = Color.rgb(245, 242, 238)
                    alpha[i] = 255
                }
                else -> {
                    // 半径越大桌面越暗越暖，逐像素渐变
                    val t = ((d - 45) / 55).coerceIn(0.0, 1.0)
                    pixels[i] = Color.rgb(
                        (240 - 35 * t).toInt(),
                        (235 - 50 * t).toInt(),
                        (225 - 65 * t).toInt()
                    )
                }
            }
        }
        val recovered = FoodStickerGenerator.recoverLightRim(alpha, pixels, w, w)
        assertEquals(255, recovered[100 * w + 140]) // 白盘保留
        assertEquals(0, recovered[100 * w + 185]) // 渐变桌面远端不吞
        assertEquals(0, recovered[100 * w + 175])
    }

    @Test
    fun `椭圆拟合失败时蒸笼光晕仍回收`() {
        // 蒸笼长短轴比超 1.45 拟合失败，旧链路整段跳过回收，
        // 无 GMS 时 U2 掩码带的一圈浅米桌面原样落卡
        val w = 240
        val h = 200
        val pixels = IntArray(w * h)
        val alpha = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val dx = x - 120
            val dy = y - 100
            val i = y * w + x
            // 桌面带横向光照渐变，图边色与主体边桌面色差大
            pixels[i] = Color.rgb(205 + x / 12, 188 + x / 16, 168 + x / 20)
            val qHalo = dx * dx / (100.0 * 100.0) + dy * dy / (62.0 * 62.0)
            val qSteamer = dx * dx / (86.0 * 86.0) + dy * dy / (52.0 * 52.0)
            if (qHalo <= 1.0) alpha[i] = 255
            when {
                qSteamer <= 0.4 -> pixels[i] = Color.rgb(210, 200, 180)
                qSteamer <= 1.0 && dy > 30 -> pixels[i] = Color.rgb(245, 242, 238)
                qSteamer <= 1.0 -> pixels[i] = Color.rgb(190, 150, 95)
            }
        }
        val completed = FoodStickerGenerator.completeRoundBowlRim(alpha, pixels, w, h)
        assertEquals(0, completed[100 * w + 216]) // 右侧光晕回收
        assertEquals(0, completed[44 * w + 120]) // 上方光晕回收
        assertEquals(255, completed[100 * w + 200]) // 竹壁保留
        assertEquals(255, completed[148 * w + 120]) // 白盘保留
        assertEquals(255, completed[100 * w + 120]) // 蒸饺保留
    }

    @Test
    fun `桌布回收关兜底时拟合失败不穿透光晕回收`() {
        // ML 路已摘掉桌布回收；防御开关关时早退分支必须原样返回，
        // 不能穿透进 trimBorderHalo 误裁前景（2026-12-28 真机日志
        // ML 成功后紧跟光晕回收移除前景 20%/34%）。
        val w = 240
        val h = 200
        val pixels = IntArray(w * h)
        val alpha = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val dx = x - 120
            val dy = y - 100
            val i = y * w + x
            pixels[i] = Color.rgb(205 + x / 12, 188 + x / 16, 168 + x / 20)
            val qHalo = dx * dx / (100.0 * 100.0) + dy * dy / (62.0 * 62.0)
            val qSteamer = dx * dx / (86.0 * 86.0) + dy * dy / (52.0 * 52.0)
            if (qHalo <= 1.0) alpha[i] = 255
            when {
                qSteamer <= 0.4 -> pixels[i] = Color.rgb(210, 200, 180)
                qSteamer <= 1.0 && dy > 30 -> pixels[i] = Color.rgb(245, 242, 238)
                qSteamer <= 1.0 -> pixels[i] = Color.rgb(190, 150, 95)
            }
        }
        // 默认（离线/U2 路）：拟合失败转光晕回收，光晕被拿掉
        val withFallback = FoodStickerGenerator.trimTableIngress(alpha, pixels, w, h)
        assertEquals(0, withFallback[100 * w + 216])
        // 关兜底：原样返回，光晕像素不动、前景一像素不裁
        val noFallback = FoodStickerGenerator.trimTableIngress(
            alpha, pixels, w, h, allowBorderHaloFallback = false
        )
        assertEquals(255, noFallback[100 * w + 216])
        assertEquals(alpha.count { it >= 128 }, noFallback.count { it >= 128 })
    }

    @Test
    fun `几何圆裁切同色碎渣与勺柄`() {
        // 圆盘主体 + 3 点钟粘连同色碎渣 + 12 点钟细勺柄：
        // 色差切不掉，几何椭圆硬裁必须清掉，圆盘完整保留
        val w = 200
        val alpha = IntArray(w * w)
        for (y in 0 until w) for (x in 0 until w) {
            val dx = x - 100
            val dy = y - 100
            if (dx * dx + dy * dy <= 60 * 60) alpha[y * w + x] = 255
            val bx = x - 162
            if (bx * bx + dy * dy <= 10 * 10) alpha[y * w + x] = 255
            if (x in 98..102 && y in 10..45) alpha[y * w + x] = 255
        }
        val cropped = com.qingji.app.data.sticker.geometricRoundCrop(alpha, w, w)
        assertEquals(0, cropped[100 * w + 170]) // 碎渣尖端清掉
        assertEquals(0, cropped[15 * w + 100]) // 勺柄清掉
        assertEquals(255, cropped[100 * w + 100]) // 圆盘中心保留
        assertEquals(255, cropped[100 * w + 155]) // 碗沿保留
        assertEquals(255, cropped[45 * w + 100])
    }

    @Test
    fun `非圆主体不触发几何硬裁`() {
        // 长椭圆（烤虾串/生菜叶类）长短轴比超门控，原样返回
        val w = 240
        val h = 160
        val alpha = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val dx = (x - 120) / 90.0
            val dy = (y - 80) / 35.0
            if (dx * dx + dy * dy <= 1.0) alpha[y * w + x] = 255
        }
        val cropped = com.qingji.app.data.sticker.geometricRoundCrop(alpha, w, h)
        assertEquals(alpha.count { it > 128 }, cropped.count { it > 128 })
        assertEquals(255, cropped[80 * w + 205])
    }

    @Test
    fun `描边前清理孤立碎点与浮空弧条`() {
        // 主圆盘 + 外圈 10 个 5x5 碎点 + 2 条脱离主体的弧条
        val w = 220
        val alpha = IntArray(w * w)
        for (y in 0 until w) for (x in 0 until w) {
            val dx = x - 110
            val dy = y - 110
            val d2 = dx * dx + dy * dy
            if (d2 <= 55 * 55) alpha[y * w + x] = 255
            // 浮空弧条：半径 68 的细环带右半
            if (d2 in 66 * 66..69 * 69 && x > 110 && y > 110) alpha[y * w + x] = 255
            if (d2 in 66 * 66..69 * 69 && x < 110 && y < 110) alpha[y * w + x] = 255
        }
        for (k in 0 until 10) {
            val cx = 15 + k * 21
            for (y in 8 until 13) for (x in cx until cx + 5) {
                alpha[y * w + x] = 255
            }
        }
        val pruned = com.qingji.app.data.sticker.pruneSmallComponents(alpha, w, w)
        assertEquals(255, pruned[110 * w + 110]) // 主圆盘保留
        assertEquals(0, pruned[10 * w + 17]) // 碎点清掉
        assertEquals(0, pruned[158 * w + 158]) // 右下弧条清掉
        assertEquals(0, pruned[62 * w + 62]) // 左上弧条清掉
    }

    @Test
    fun `完整白盘光晕回收不裂成多块`() {
        // 白盘 + 一圈浅米光晕：回收后主体仍是一整块，
        // 防碎闸门不许把盘沿咬断成孤立连通域
        val w = 200
        val pixels = IntArray(w * w) { Color.rgb(214, 196, 172) }
        val alpha = IntArray(w * w)
        for (y in 0 until w) for (x in 0 until w) {
            val dx = x - 100
            val dy = y - 100
            val d2 = dx * dx + dy * dy
            if (d2 <= 62 * 62) alpha[y * w + x] = 255
            if (d2 <= 52 * 52) pixels[y * w + x] = Color.rgb(246, 244, 240)
        }
        val trimmed = FoodStickerGenerator.trimBorderHalo(alpha, pixels, w, w)
        val labeling = com.qingji.app.data.sticker.connectedComponents(
            trimmed, w, w, 128
        )
        val largest = labeling.components.maxOf { it.areaPx }
        val significant = labeling.components.count { it.areaPx >= largest * 0.02f }
        assertEquals(1, significant)
        assertEquals(255, trimmed[100 * w + 100])
        assertEquals(255, trimmed[100 * w + 148]) // 白盘沿保留
    }

    @Test
    fun `离线深色砂锅竖椭圆粥面判质量不过降级完整图`() {
        // 砂锅虾粥真机形态：深色锅体被判背景，只剩占满画面的
        // 竖椭圆粥面，右侧勺子侵入留 notch。离线门控必须拒绝，
        // 降级拍立得保留砂锅，不能落蛋形贴纸。
        val w = 300
        val h = 400
        val alpha = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val dx = (x - 150) / 118.0
            val dy = (y - 200) / 150.0
            if (dx * dx + dy * dy <= 1.0) alpha[y * w + x] = 255
            // 右侧勺子侵入缺口
            val sx = (x - 282) / 34.0
            val sy = (y - 215) / 58.0
            if (sx * sx + sy * sy <= 1.0) alpha[y * w + x] = 0
        }
        assertNotNull(FoodStickerGenerator.offlineEggRejectReason(alpha, w, h))
        assertNotNull(FoodStickerGenerator.u2QualityRejectReason(alpha, w, h))
        // 离线严格几何裁不把竖椭圆再收成蛋形；原样交给质量门控
        val cropped = com.qingji.app.data.sticker.geometricRoundCrop(
            alpha, w, h, offlineStrict = true
        )
        assertEquals(alpha.count { it > 128 }, cropped.count { it > 128 })
    }

    @Test
    fun `横宽蒸笼与真圆碗不受离线竖蛋门控影响`() {
        // 蒸饺干净样板形态：横宽椭圆蒸笼/白盘，包围盒高宽比低
        val w = 320
        val h = 240
        val steamer = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val dx = (x - 160) / 128.0
            val dy = (y - 120) / 82.0
            if (dx * dx + dy * dy <= 1.0) steamer[y * w + x] = 255
        }
        assertNull(FoodStickerGenerator.offlineEggRejectReason(steamer, w, h))
        assertNull(FoodStickerGenerator.u2QualityRejectReason(steamer, w, h))

        // 真圆碗加勺柄碎渣：离线严格模式仍可几何硬裁
        val s = 200
        val bowl = IntArray(s * s)
        for (y in 0 until s) for (x in 0 until s) {
            val dx = x - 100
            val dy = y - 100
            if (dx * dx + dy * dy <= 60 * 60) bowl[y * s + x] = 255
            if (x in 98..102 && y in 10..45) bowl[y * s + x] = 255
        }
        val cropped = com.qingji.app.data.sticker.geometricRoundCrop(
            bowl, s, s, offlineStrict = true
        )
        assertEquals(0, cropped[15 * s + 100])
        assertEquals(255, cropped[100 * s + 155])
        assertNull(FoodStickerGenerator.offlineEggRejectReason(bowl, s, s))
    }
}
