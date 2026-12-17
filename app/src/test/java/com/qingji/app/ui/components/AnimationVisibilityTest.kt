package com.qingji.app.ui.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 离页/离屏关动效：水杯波浪与进度条特效共用可见性闸门，
 * 滚出屏幕、切 Tab、退后台都停，约 30fps 封顶不逐帧重绘。
 */
class AnimationVisibilityTest {

    @Test
    fun boundsVisibleOnlyWhenIntersectingWindow() {
        // 完全在窗口内 / 部分露出
        assertTrue(isBoundsVisible(0f, 100f, 200f, 300f, 1080f, 2400f))
        assertTrue(isBoundsVisible(0f, 2300f, 200f, 2600f, 1080f, 2400f))
        assertTrue(isBoundsVisible(0f, -100f, 200f, 50f, 1080f, 2400f))
        // 滚出屏幕下方 / 上方 / 左右
        assertFalse(isBoundsVisible(0f, 2400f, 200f, 2700f, 1080f, 2400f))
        assertFalse(isBoundsVisible(0f, -300f, 200f, 0f, 1080f, 2400f))
        assertFalse(isBoundsVisible(1080f, 100f, 1280f, 300f, 1080f, 2400f))
        // 窗口尺寸未知时不动画，避免离屏空转
        assertFalse(isBoundsVisible(0f, 0f, 200f, 300f, 0f, 0f))
    }

    @Test
    fun waterCupAndProgressBarShareVisibilityGate() {
        val cup = File(
            "src/main/java/com/qingji/app/ui/components/WaterCup.kt"
        ).readText()
        val bar = File(
            "src/main/java/com/qingji/app/ui/components/StyledProgressBar.kt"
        ).readText()
        assertTrue(cup.contains("rememberAnimationActive(animationEnabled)"))
        assertTrue(bar.contains("rememberAnimationActive(animationEnabled)"))
        // 循环相位约 30fps 封顶，不再 Animatable tween 跟刷新率逐帧跑
        assertTrue(cup.contains("runCappedPhaseLoop"))
        assertTrue(bar.contains("runCappedPhaseLoop"))
        // 水杯绘制 Path 复用，逐帧不新建
        assertTrue(cup.contains("val cupPath = remember { Path() }"))
        assertFalse(cup.contains("val cupPath = Path()"))
    }

    @Test
    fun gateStopsOffPageAndOffScreen() {
        val gate = File(
            "src/main/java/com/qingji/app/ui/components/AnimationVisibility.kt"
        ).readText()
        // 切 Tab/退后台：生命周期非 RESUMED 即停
        assertTrue(gate.contains("Lifecycle.Event.ON_PAUSE"))
        assertTrue(gate.contains("enabled && resumed && onScreen"))
        // 滚出屏幕：与窗口无交集即停
        assertTrue(gate.contains("boundsInRoot()"))
        assertTrue(gate.contains("PHASE_FRAME_INTERVAL_MS = 33L"))
    }
}
