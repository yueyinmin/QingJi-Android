package com.qingji.app.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionTransitionTest {
    @Test fun staggerTotalWithinBudget() {
        // 冷启动错峰总长：最多错开 140ms + 单卡 260ms，400ms 内收尾不拖尾。
        assertEquals(35L, Motion.StaggerStep)
        assertTrue(Motion.MaxStaggerIndex * Motion.StaggerStep + Motion.AppearDuration <= 400)
    }

    @Test fun cardRiseAndScaleStaySubtle() {
        // 上移只做小位移、缩放只做轻呼吸：整页大位移/大缩放是双影与卡顿旧坑。
        assertTrue(Motion.CardRiseDp in 6f..14f)
        assertTrue(Motion.CardAppearScale in 0.97f..0.995f)
    }

    @Test fun numberRollDurationScalesWithDeltaAndCaps() {
        assertEquals(0, Motion.numberRollDurationMs(0))
        assertTrue(Motion.numberRollDurationMs(5) < Motion.numberRollDurationMs(50))
        assertTrue(Motion.numberRollDurationMs(50) < Motion.numberRollDurationMs(300))
        assertEquals(600, Motion.numberRollDurationMs(5000))
    }
}
