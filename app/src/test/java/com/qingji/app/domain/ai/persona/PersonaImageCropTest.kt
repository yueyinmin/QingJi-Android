package com.qingji.app.domain.ai.persona

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.5.6 B3：头像裁切几何——盖满、夹偏移、源图正方形区域。 */
class PersonaImageCropTest {

    @Test fun `初始盖满居中裁中间正方形`() {
        val t = PersonaImageCrop.initial(1000, 500, 280f)
        val rect = PersonaImageCrop.sourceRect(1000, 500, 280f, t)
        assertEquals(500, rect.size)
        assertEquals(250, rect.left)
        assertEquals(0, rect.top)
    }

    @Test fun `竖图初始裁中间正方形`() {
        val t = PersonaImageCrop.initial(500, 1000, 280f)
        val rect = PersonaImageCrop.sourceRect(500, 1000, 280f, t)
        assertEquals(500, rect.size)
        assertEquals(0, rect.left)
        assertEquals(250, rect.top)
    }

    @Test fun `平移被夹住不露白边`() {
        val cover = PersonaImageCrop.coverScale(1000, 500, 280f)
        val t = PersonaImageCrop.clamp(
            1000, 500, 280f,
            PersonaImageCrop.Transform(cover, offsetX = 99999f, offsetY = -99999f)
        )
        val rect = PersonaImageCrop.sourceRect(1000, 500, 280f, t)
        // 图片右移到底 = 裁最左一块；竖向盖满无平移余量
        assertEquals(0, rect.left)
        assertEquals(0, rect.top)
        assertTrue(rect.left + rect.size <= 1000)
    }

    @Test fun `缩放上下限`() {
        val cover = PersonaImageCrop.coverScale(800, 800, 280f)
        val tooSmall = PersonaImageCrop.clamp(
            800, 800, 280f, PersonaImageCrop.Transform(0.01f, 0f, 0f)
        )
        assertEquals(cover, tooSmall.scale, 0.0001f)
        val tooBig = PersonaImageCrop.clamp(
            800, 800, 280f, PersonaImageCrop.Transform(999f, 0f, 0f)
        )
        assertEquals(cover * PersonaImageCrop.MAX_ZOOM, tooBig.scale, 0.0001f)
        // 放大后裁切区变小且仍在源图内
        val rect = PersonaImageCrop.sourceRect(800, 800, 280f, tooBig)
        assertTrue(rect.size in 1..200)
        assertTrue(rect.left >= 0 && rect.left + rect.size <= 800)
    }

    @Test fun `放大后平移裁到角落`() {
        val cover = PersonaImageCrop.coverScale(1000, 1000, 280f)
        val t = PersonaImageCrop.clamp(
            1000, 1000, 280f,
            PersonaImageCrop.Transform(cover * 2, offsetX = -99999f, offsetY = -99999f)
        )
        val rect = PersonaImageCrop.sourceRect(1000, 1000, 280f, t)
        assertEquals(500, rect.size)
        assertEquals(500, rect.left)
        assertEquals(500, rect.top)
    }

    @Test fun `输出边长封顶小图不放大`() {
        assertEquals(512, PersonaImageCrop.outputEdge(1024))
        assertEquals(300, PersonaImageCrop.outputEdge(300))
        assertEquals(1, PersonaImageCrop.outputEdge(0))
    }
}
