package com.qingji.app.ui.screen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 详情光晕 C 阶段（2026-12-27 mulin 确认）：星点粒子、背景/光晕
 * 分开时序、减少动画静态落位。粒子布局与动效开关走纯函数断言，
 * 接线走静态源码断言，真机观感由人工验收覆盖。
 */
class FoodDetailImmersiveOverlayTest {

    private fun sourceOf(relative: String): String {
        var dir = File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: return ""
        }
        return ""
    }

    private val overlay by lazy {
        sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/FoodDetailImmersiveOverlay.kt"
        )
    }

    @Test
    fun `粒子确定性布局在光晕外圈`() {
        val particles = foodGlowParticles()
        assertEquals(18, particles.size)
        // 确定性：两次生成完全一致，进详情不重排
        assertEquals(particles, foodGlowParticles())
        assertTrue(particles.all { it.radiusFraction in 0.58f..0.92f })
        assertTrue(particles.all { it.sizeFraction > 0f })
        assertTrue(particles.all { it.phase in 0f..1f })
        assertEquals(0, foodGlowParticles(0).size)
    }

    @Test
    fun `减少动画静态落位`() {
        assertTrue(foodGlowMotionEnabled(pageTransition = true, animatorDurationScale = 1f))
        assertFalse(foodGlowMotionEnabled(pageTransition = false, animatorDurationScale = 1f))
        assertFalse(foodGlowMotionEnabled(pageTransition = true, animatorDurationScale = 0f))
        // 接线：读应用内页面动画开关与系统动画缩放，关时不播呼吸/闪烁
        assertTrue(overlay.contains("settings.pageTransition"))
        assertTrue(overlay.contains("ANIMATOR_DURATION_SCALE"))
        assertTrue(overlay.contains("if (motionEnabled) 0f else 1f"))
    }

    @Test
    fun `背景光晕分开时序`() {
        // 背景 0-350ms、光晕延迟 180ms 后 470ms 展开（180-650ms）
        assertTrue(overlay.contains("bgEnter.animateTo(1f, tween(durationMillis = 350))"))
        assertTrue(overlay.contains("delay(180)"))
        assertTrue(overlay.contains("glowEnter.animateTo(1f, tween(durationMillis = 470))"))
    }
}
