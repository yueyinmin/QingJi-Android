package com.qingji.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 进度条特效独立页：逐行选择、预览固定进度，不再三列挤压或反复增长消失。 */
class ProgressBarStylePageTest {
    private val screen = File(
        "src/main/java/com/qingji/app/ui/screen/SettingsScreen.kt"
    ).readText()
    private val picker = File(
        "src/main/java/com/qingji/app/ui/components/ProgressBarStylePicker.kt"
    ).readText()

    @Test
    fun motionPageOnlyHasEntryAndStylePageIsSeparate() {
        assertTrue(screen.contains("DialogKind.PROGRESS_STYLE"))
        assertTrue(screen.contains("clickableNoRipple { dialog = DialogKind.PROGRESS_STYLE }"))
        // 动效页入口只画当前样式固定预览；选择器只出现在独立页分支
        assertTrue(screen.indexOf("ProgressBarStylePicker") >
            screen.indexOf("DialogKind.PROGRESS_STYLE ->"))
        // 子页返回先回动效页
        assertTrue(screen.contains(
            "if (dialog == DialogKind.PROGRESS_STYLE) dialog = DialogKind.CAT_MOTION"))
        // 搜索直达独立页
        assertTrue(screen.contains("motion_progress_style"))
    }

    @Test
    fun pickerIsOnePerRowWithFixedPreviewProgress() {
        assertFalse(picker.contains("chunked(3)"))
        assertFalse(picker.contains("rememberInfiniteTransition"))
        assertFalse(picker.contains("previewProgress"))
        assertFalse(picker.contains("RepeatMode.Reverse"))
        assertTrue(picker.contains("PROGRESS_STYLE_PREVIEW_PROGRESS = 0.68f"))
        assertTrue(picker.contains("progress = PROGRESS_STYLE_PREVIEW_PROGRESS"))
        // 只有选中项播放内部特效，十一条不同时动
        assertTrue(picker.contains("animationEnabled = animationEnabled && selected"))
        // 每行整宽并带说明，不再三列小格
        assertTrue(picker.contains("s(style.description)"))
    }

    @Test
    fun pickerHasElevenStylesAndGoalParticlePreview() {
        val style = java.io.File(
            "src/main/java/com/qingji/app/ui/components/ProgressBarStyle.kt"
        ).readText()
        // 选择页按 entries 逐行渲染：枚举 11 种即 11 行，新增两种自动入列
        assertTrue(picker.contains("ProgressBarStyle.entries.forEachIndexed"))
        assertTrue(style.contains("DOT_CAPSULE(\"dot_capsule\""))
        assertTrue(style.contains("GOAL_PARTICLE(\"goal_particle\""))
        // 达标粒子预览固定 68% 强制达标态看粒子，真实条不传开关
        assertTrue(picker.contains("previewGoalReached = style == ProgressBarStyle.GOAL_PARTICLE"))
        val bar = java.io.File(
            "src/main/java/com/qingji/app/ui/components/StyledProgressBar.kt"
        ).readText()
        assertTrue(bar.contains("previewGoalReached: Boolean = false"))
        assertTrue(bar.contains("isGoalReached(safe)"))
    }
}
