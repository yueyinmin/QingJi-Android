package com.qingji.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 底部悬浮菜单连点卡顿真机回归（2026-12-23 mulin 录屏）：
 * 快速点首页/进展/日记/我的，切换瞬间两页叠影，进展页减重进度
 * 百分比在 0/2/4/5% 间跳、体重走势线重绘。
 * 根因三处：Tab 转场总长 300ms（延迟 90 + 淡入 210 + 整页缩放）
 * 而连点锁只有 200ms，入层没淡完就再 navigate，三页同屏半透明
 * 整页重绘；进展页减重进度与体重曲线每次进页从 0 重播 900ms；
 * 日记页训练/心情两层每次进页全量组合。
 * 修复口径：转场无整页缩放、锁与转场同长、连点只记最后
 * 一击排队；进展入场动画进程内只播一次；日记未打开过的层不组合。
 * 2026-12-26 竞品动画链路：Tab 改方向感知横滑（入 72dp/出 40dp
 * shared-axis，非整页全宽）；同日录屏点击卡顿没满足要求，入层
 * 260→180ms、出层先淡完防双影，锁同步 180ms；关动效降级 fade-through。
 */
class TabSwitchLagRegressionTest {

    private fun sourceOf(relative: String): String {
        var dir = java.io.File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = java.io.File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: throw AssertionError("找不到 $relative")
        }
        throw AssertionError("向上 6 层仍找不到 $relative")
    }

    @Test
    fun tabTransitionLockMatchesDurationAndQueuesLastTap() {
        val src = sourceOf(
            "app/src/main/java/com/qingji/app/ui/navigation/QingJiAppRoot.kt"
        )
        assertTrue("转场总长常量 180ms（横滑缩短防卡顿双影）", src.contains("TAB_TRANSITION_MS = 180L"))
        assertTrue(
            "Tab 横滑入层方向感知（navDirection 定向）",
            src.contains("navDirection * tabSlideEnterPx")
        )
        assertTrue(
            "二级页横滑右进左出、返回镜像",
            src.contains("pageSlideEnterPx") && src.contains("slideOutHorizontally")
        )
        assertTrue(
            "连点锁与转场同长，不再 200ms 提前解锁",
            src.contains("kotlinx.coroutines.delay(TAB_TRANSITION_MS)")
        )
        assertFalse("旧的 200ms 提前解锁不能回来", src.contains("delay(200)"))
        assertTrue("转场中连点记最后一击排队", src.contains("pendingTab = tab"))
        assertTrue(
            "入层淡入用新时长常量（enter/popEnter 两处）",
            src.split("fadeIn(tween(TAB_ENTER_MS, delayMillis = TAB_ENTER_DELAY_MS))").size - 1 >= 2
        )
        assertFalse("整页缩放不能回来，半透明卡片整层重绘", src.contains("scaleIn("))
    }

    @Test
    fun progressEntryAnimationsPlayOncePerProcess() {
        val body = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/ProgressBodyCards.kt"
        )
        val chart = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/ProgressChartCards.kt"
        )
        assertTrue("减重进度播过首帧直达", body.contains("ProgressEntryAnim.bodyPlayed"))
        assertTrue("体重曲线播过首帧直达", chart.contains("ProgressEntryAnim.chartPlayed"))
        assertFalse("减重进度不再每次 900ms 从 0 长", body.contains("durationMillis = 900"))
        assertFalse("体重曲线不再每次 900ms 重描", chart.contains("durationMillis = 900"))
    }

    @Test
    fun transitionMicroTuneKeepsEffectWithoutOffscreenStack() {
        val fade = sourceOf("app/src/main/java/com/qingji/app/ui/components/ScrollEdgeFade.kt")
        assertTrue("Offscreen 按滚动强度开关", fade.contains("CompositingStrategy.Auto"))
        val bar = sourceOf("app/src/main/java/com/qingji/app/ui/navigation/BottomBar.kt")
        assertTrue("底栏指示器跟 Tab 转场同长", bar.contains("SelectMotionMs = TAB_SLIDE_MS"))
        val dialogs = sourceOf("app/src/main/java/com/qingji/app/ui/components/AppDialogs.kt")
        assertFalse("顶部面板不再 320ms 慢滑", dialogs.contains("tween(Motion.Slow"))
    }

    @Test
    fun diaryUnvisitedLayerNotComposed() {
        val src = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/DiaryScreen.kt"
        )
        assertTrue(
            "训练层未打开过不组合（隐私锁/无锁两条分支）",
            src.split("if (trainingVisited) TrainingDiaryContent(").size - 1 >= 2
        )
        assertTrue(
            "心情层未打开过不组合（隐私锁/无锁两条分支）",
            src.split("if (moodVisited) MoodDiaryContent(").size - 1 >= 2
        )
    }

    @Test
    fun indicatorAlignedAndContainerClippedAndFirstFrameDeferred() {
        val root = sourceOf(
            "app/src/main/java/com/qingji/app/ui/navigation/QingJiAppRoot.kt"
        )
        val bar = sourceOf(
            "app/src/main/java/com/qingji/app/ui/navigation/BottomBar.kt"
        )
        val home = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/HomeScreen.kt"
        )
        val progress = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/ProgressScreen.kt"
        )
        assertTrue("内容容器裁剪防横滑边缘残影", root.contains(".clipToBounds()"))
        assertTrue(
            "悬浮指示器与内容转场共用时长常量",
            bar.contains("SelectMotionMs = TAB_SLIDE_MS")
        )
        assertTrue(
            "经典指示器同长同缓动，不再弹簧自走",
            bar.contains("tween(TAB_SLIDE_MS, easing = FastOutSlowInEasing)")
        )
        assertFalse(
            "经典指示器旧弹簧不能回来",
            bar.contains("spring(dampingRatio = 0.85f, stiffness = 900f)")
        )
        assertTrue(
            "首页非首屏次要卡转场后组合",
            home.contains("DeferredTabSection(")
        )
        assertTrue(
            "进展全量记录过滤排序 remember 缓存",
            progress.contains("remember(allLogs, rangeDays)")
        )
    }
}
