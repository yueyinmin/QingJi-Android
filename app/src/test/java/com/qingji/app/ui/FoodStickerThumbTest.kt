package com.qingji.app.ui

import com.qingji.app.ui.screen.foodEmojiFontDp
import com.qingji.app.ui.screen.foodSquarePhotoBorderDp
import com.qingji.app.ui.screen.foodSquarePhotoCornerDp
import com.qingji.app.ui.screen.foodStickerContentDp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 贴纸/emoji/方图混排统一规格：同一槽位里贴纸长边与方图边长
 * 同为槽位 90% 居中，emoji 字号 70%（字形实心满格，视觉量才相当，
 * 旧 88% 在首页时间轴 84dp 槽里显得巨大），方图白描边/圆角
 * 与生成器降级方图同口径。
 */
class FoodStickerThumbTest {

    @Test
    fun homeTimelineSlot84() {
        assertEquals(75.6f, foodStickerContentDp(84), 0.01f)
        assertEquals(58.8f, foodEmojiFontDp(84), 0.01f)
        assertEquals(3.40f, foodSquarePhotoBorderDp(84), 0.01f)
        assertEquals(13.61f, foodSquarePhotoCornerDp(84), 0.01f)
    }

    @Test
    fun emojiAlwaysSmallerThanStickerContent() {
        // 首页 84 / 日历 44·40·34·28 / 详情 220·48 / 小票 76·64·52·34
        listOf(84, 44, 40, 34, 28, 220, 48, 76, 64, 52).forEach { sizeDp ->
            assertTrue(
                "sizeDp=$sizeDp",
                foodEmojiFontDp(sizeDp) < foodStickerContentDp(sizeDp)
            )
            assertTrue(
                "sizeDp=$sizeDp",
                foodStickerContentDp(sizeDp) < sizeDp
            )
        }
    }

    @Test
    fun squareBorderFlooredAndCapped() {
        // 日历最小档 28：按比例只有 1.13dp，抬到 1.5dp 才看得见白边
        assertEquals(1.5f, foodSquarePhotoBorderDp(28), 0.01f)
        // 详情大图 220：按比例 8.9dp 太粗，封顶 4dp
        assertEquals(4f, foodSquarePhotoBorderDp(220), 0.01f)
    }
}
