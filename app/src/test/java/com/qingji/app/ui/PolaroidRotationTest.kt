package com.qingji.app.ui

import com.qingji.app.ui.screen.food.polaroidRotationDeg
import org.junit.Assert.assertEquals
import org.junit.Test

/** 拍立得 C 版：小票页只有兜底白边卡交替 ±2°，真抠图不转。 */
class PolaroidRotationTest {

    @Test
    fun `兜底卡交替旋转`() {
        assertEquals(-2f, polaroidRotationDeg("/x/sticker_sq_a.png", 0), 0f)
        assertEquals(2f, polaroidRotationDeg("/x/sticker_sq_a.png", 1), 0f)
        assertEquals(-2f, polaroidRotationDeg("sticker_sq_part_b.png", 2), 0f)
    }

    @Test
    fun `真抠图与无贴纸不转`() {
        assertEquals(0f, polaroidRotationDeg("/x/sticker_ml_a.png", 0), 0f)
        assertEquals(0f, polaroidRotationDeg("/x/sticker_u2_a.png", 1), 0f)
        assertEquals(0f, polaroidRotationDeg("/x/sticker_off_a.png", 0), 0f)
        assertEquals(0f, polaroidRotationDeg(null, 0), 0f)
    }
}
