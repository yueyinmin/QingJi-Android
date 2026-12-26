package com.qingji.app.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonaSharedTransitionTest {
    @Test fun enabledWhenPageTransitionOnAndSystemAnimates() {
        assertTrue(personaSharedTransitionEnabled(pageTransition = true, animatorDurationScale = 1f))
        assertTrue(personaSharedTransitionEnabled(pageTransition = true, animatorDurationScale = 0.5f))
    }

    @Test fun degradedToFadeWhenPageTransitionOff() {
        assertFalse(personaSharedTransitionEnabled(pageTransition = false, animatorDurationScale = 1f))
    }

    @Test fun degradedToFadeWhenSystemAnimationsOff() {
        assertFalse(personaSharedTransitionEnabled(pageTransition = true, animatorDurationScale = 0f))
    }

    @Test fun morphDurationInStandardRange() {
        // 400–500ms 减速档：太短像硬切，太长拖沓
        assertTrue(PERSONA_SHARED_DURATION_MS in 400..500)
        assertEquals("persona-header", PERSONA_HEADER_SHARED_KEY)
    }

    @Test fun sharedPageFadeAlignedWithMorph() {
        // 进 AI 页/餐详情：新页延迟淡入、总长对齐 morph，旧页先淡出。
        // 无延迟交叉淡变会让 AI 页聊天卡的实心食物图在首页未退完时
        // 透出来一闪而过（2026-12-27 mulin 录屏煲仔饭图）。
        assertEquals(
            PERSONA_SHARED_DURATION_MS,
            SHARED_PAGE_ENTER_DELAY_MS + SHARED_PAGE_ENTER_MS
        )
        assertTrue(SHARED_PAGE_ENTER_DELAY_MS > 0)
        assertTrue(SHARED_PAGE_EXIT_MS < SHARED_PAGE_ENTER_DELAY_MS + SHARED_PAGE_ENTER_MS)
        // 返回镜像：来源页等 morph 接近落位才淡入，总长同样对齐。
        assertEquals(
            PERSONA_SHARED_DURATION_MS,
            SHARED_PAGE_POP_ENTER_DELAY_MS + SHARED_PAGE_POP_ENTER_MS
        )
        assertTrue(SHARED_PAGE_POP_ENTER_DELAY_MS > SHARED_PAGE_ENTER_DELAY_MS)
        // 贴纸 morph 与头像 morph 同档，页面时序对两条链路都成立。
        assertEquals(PERSONA_SHARED_DURATION_MS, FOOD_STICKER_SHARED_DURATION_MS)
    }
}
