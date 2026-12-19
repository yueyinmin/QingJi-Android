package com.qingji.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 右下快捷列回归（2026-12-20 主人指定）：去掉「⋯」折叠、五颗常驻、
 * 最下面一颗进 AI 管家、滚动时变淡停稳恢复、图标放大。
 * 沿用项目惯例做静态源码断言，真机观感由人工验收覆盖。
 */
class QuickActionColumnTest {

    private fun sourceOf(relative: String): String {
        var dir = File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: return ""
        }
        return ""
    }

    private val fab by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/components/QuickActionFab.kt")
    }
    private val home by lazy { sourceOf("app/src/main/java/com/qingji/app/ui/screen/HomeScreen.kt") }
    private val progress by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/screen/ProgressScreen.kt")
    }
    private val diary by lazy { sourceOf("app/src/main/java/com/qingji/app/ui/screen/DiaryScreen.kt") }
    private val settingsScreen by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/screen/SettingsScreen.kt")
    }
    private val settingsStore by lazy {
        sourceOf("app/src/main/java/com/qingji/app/data/prefs/SettingsStore.kt")
    }

    @Test
    fun `不再折叠 五颗常驻含AI管家`() {
        assertFalse(fab.contains("MoreHoriz"))
        assertFalse(fab.contains("ExpandLess"))
        assertFalse(fab.contains("var expanded"))
        assertEquals(5, fab.split("QuickActionButton(").size - 2) // 减函数定义一处
        assertTrue(fab.contains("Icons.Outlined.SmartToy"))
        assertTrue(fab.contains("onClick = onOpenAiChat"))
    }

    @Test
    fun `滚动变淡不消失 图标放大`() {
        assertTrue(fab.contains("targetValue = if (scrolling) 0.35f else 1f"))
        assertTrue(fab.contains("graphicsLayer { alpha = columnAlpha }"))
        assertTrue(fab.contains("val buttonSize = if (compact) 50.dp else 56.dp"))
        assertTrue(fab.contains("val iconSize = if (compact) 24.dp else 28.dp"))
    }

    @Test
    fun `五颗逐颗可选 首页布局单独页`() {
        // 组件按隐藏集合逐颗画，五颗全关整列不占位
        listOf("WATER", "WEIGHT", "FOOD_LIBRARY", "PHOTO", "AI_CHAT").forEach { id ->
            assertTrue(fab.contains("QuickActionIds.$id !in hidden"))
        }
        assertTrue(fab.contains("if (hidden.size >= com.qingji.app.data.prefs.QuickActionIds.ALL.size) return"))
        // 存的是被关掉的 id，老用户没存过 = 全显示；单次 edit 改串防连点覆盖
        assertTrue(settingsStore.contains("quick_action_hidden"))
        assertTrue(settingsStore.contains("suspend fun setQuickActionVisible"))
        // 设置 → 首页布局里一行入口点进单独页，单独页五颗开关，返回回首页布局
        assertTrue(settingsScreen.contains("dialog = DialogKind.QUICK_ACTIONS"))
        assertTrue(settingsScreen.contains("DialogKind.QUICK_ACTIONS -> ToggleDetailPage("))
        assertTrue(settingsScreen.contains("onBack = { dialog = DialogKind.CAT_HOME_LAYOUT }"))
        assertEquals(5, settingsScreen.split("vm.setQuickActionVisible(").size - 1)
        assertFalse(settingsScreen.contains("三个圆按钮"))
    }

    @Test
    fun `三页都接AI管家与滚动状态`() {
        assertTrue(home.contains("onOpenAiChat = onOpenAiChat"))
        assertTrue(home.contains("scrolling = scrollState.isScrollInProgress"))
        assertTrue(progress.contains("onOpenAiChat = onOpenAiChat"))
        assertTrue(progress.contains("scrolling = scrollState.isScrollInProgress"))
        assertEquals(2, diary.split("onOpenAiChat = onOpenAiChat").size - 1)
        assertTrue(diary.contains("trainingScrollState.isScrollInProgress"))
    }
}
