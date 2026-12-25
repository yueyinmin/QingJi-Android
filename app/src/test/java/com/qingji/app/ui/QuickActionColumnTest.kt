package com.qingji.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 悬浮快捷列回归（2026-12-20 主人指定）：去掉「⋯」折叠、记一笔全部记录
 * 逐颗可选、图标同风格；2026-12-21 首页重排第一版默认改三颗
 * （饮水/食物库/拍照，AI 管家是首页主角区入口不重复，设置可加回）、
 * 滚动时变淡停稳恢复、图标放大。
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
    fun `不再折叠 记一笔全部可选含AI管家`() {
        assertFalse(fab.contains("MoreHoriz"))
        assertFalse(fab.contains("ExpandLess"))
        // v1.5.7 B 版侧边小窗：expanded 是小窗开合态（贴边把手），
        // 不是旧「⋯」折叠列；开合走官方 anchoredDraggable 吸附
        assertTrue(fab.contains("AnchoredDraggableState<QuickWindowState>"))
        assertTrue(fab.contains(".anchoredDraggable(windowState, Orientation.Horizontal)"))
        assertTrue(fab.contains("detectDragGesturesAfterLongPress"))
        // 候选 13 项 = 记一笔全部记录，列表驱动逐颗画
        assertEquals(13, fab.split("QuickActionItem(QuickActionIds.").size - 1)
        assertTrue(fab.contains("Icons.Outlined.SmartToy"))
        assertTrue(fab.contains("onOpenAiChat"))
        // 图标同风格：全部 Outlined，不用 emoji
        assertFalse(fab.contains("Icons.Filled."))
    }

    @Test
    fun `滚动变淡不消失 图标放大`() {
        // v1.5.7 B 版：收起态把手滚动淡到 35%，展开态不淡；
        // 面板 2 列网格，宽约屏宽 42% 夹 150–184dp，高封顶屏高 62%
        assertTrue(fab.contains("targetValue = if (scrolling && !expanded) 0.35f else 1f"))
        assertTrue(fab.contains("(maxWidth.value * 0.42f).coerceIn(150f, 184f)"))
        assertTrue(fab.contains("(maxHeight.value * 0.62f)"))
        // 位置/展开态记忆落 DataStore
        assertTrue(fab.contains("SettingsStore.setFloatingQuickWindow"))
    }

    @Test
    fun `逐颗可选 默认三颗 首页布局上方入口单独页`() {
        // 组件只画选中的，一颗没选整列不占位；选太多整列限高可滚
        assertTrue(fab.contains("val visible = settings.quickActionVisibleIds"))
        assertTrue(fab.contains("if (visible.isEmpty()) return"))
        assertTrue(fab.contains(".filter { it.id in visible }"))
        assertTrue(fab.contains("qingJiVerticalScrollWithEdgeFade()"))
        // 存显示的 id，没存过默认三颗；旧默认四颗存量迁移，用户自选不动
        assertTrue(settingsStore.contains("quick_action_visible"))
        assertTrue(settingsStore.contains("suspend fun setQuickActionVisible"))
        assertTrue(settingsStore.contains(
            "val DEFAULT_VISIBLE: List<String> = listOf(WATER, FOOD_LIBRARY, PHOTO)"))
        assertTrue(settingsStore.contains("LEGACY_DEFAULT_VISIBLE"))
        // 入口在首页布局页上方（topExtra），点进单独页 13 个开关，返回回首页布局
        assertTrue(settingsScreen.contains("topExtra = {"))
        assertTrue(settingsScreen.contains("dialog = DialogKind.QUICK_ACTIONS"))
        assertTrue(settingsScreen.contains("DialogKind.QUICK_ACTIONS -> ToggleDetailPage("))
        assertTrue(settingsScreen.contains("onBack = { dialog = DialogKind.CAT_HOME_LAYOUT }"))
        assertEquals(13, settingsScreen.split("vm.setQuickActionVisible(").size - 1)
        assertFalse(settingsScreen.contains("三个圆按钮"))
        assertFalse(settingsScreen.contains("quickActionHidden"))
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
    @Test
    fun `日记悬浮列压在Tab层之上`() {
        // 日记两个 Tab 层 zIndex 0/1，悬浮列没写 zIndex 默认 0
        // 会被选中层盖住；两处（隐私门内/外）都必须 zIndex(2f)。
        assertEquals(2, diary.split(".zIndex(2f)").size - 1)
    }
}
