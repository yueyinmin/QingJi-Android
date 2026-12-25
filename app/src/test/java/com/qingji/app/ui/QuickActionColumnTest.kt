package com.qingji.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import com.qingji.app.ui.components.quickActionClampAnchor
import com.qingji.app.ui.components.quickActionNextCollapsed
import org.junit.Test
import java.io.File

/**
 * 悬浮快捷列回归（2026-12-20 主人指定）：记一笔全部记录
 * 逐颗可选、图标同风格；2026-12-21 首页重排第一版默认改三颗
 * （饮水/食物库/拍照，AI 管家是首页主角区入口不重复，设置可加回）、
 * 滚动时变淡停稳恢复、图标放大。
 * 2026-12-25 mulin 真机反馈：收起成加号小球后只能左右移不能上下移，
 * 改为展开列长按、小球直接拖都可上下左右自由移动，且小球不带箭头。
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
    fun `记一笔全部可选含AI管家`() {
        assertFalse(fab.contains("MoreHoriz"))
        assertFalse(fab.contains("ExpandLess"))
        // 候选 13 项 = 记一笔全部记录，列表驱动逐颗画
        assertEquals(13, fab.split("QuickActionItem(QuickActionIds.").size - 1)
        assertTrue(fab.contains("Icons.Outlined.SmartToy"))
        assertTrue(fab.contains("onOpenAiChat"))
        // 图标同风格：全部 Outlined，不用 emoji
        assertFalse(fab.contains("Icons.Filled."))
    }

    @Test
    fun `滚动变淡不消失 图标放大`() {
        assertTrue(fab.contains("targetValue = if (scrolling) 0.35f else 1f"))
        assertTrue(fab.contains("alpha = columnAlpha"))
        // 常规 56/28、小屏 50/24、首页主角区紧凑 44/22（热区下限）
        assertTrue(fab.contains("compact -> 44.dp"))
        assertTrue(fab.contains("narrow -> 50.dp"))
        assertTrue(fab.contains("else -> 56.dp"))
        assertTrue(fab.contains("compact -> 22.dp"))
        assertTrue(fab.contains("narrow -> 24.dp"))
        assertTrue(fab.contains("else -> 28.dp"))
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
    fun `加号小球与展开列上下左右自由拖动 无箭头`() {
        // 展开列长按拖、小球直接拖，都是官方二维拖动手势；
        // 不再用只能横向的 anchoredDraggable/吸边，小球上不画箭头
        assertTrue(fab.contains("detectDragGesturesAfterLongPress"))
        assertTrue(fab.contains("detectDragGestures("))
        assertTrue(fab.contains("Icons.Outlined.Add"))
        assertFalse(fab.contains("anchoredDraggable"))
        assertFalse(fab.contains("Orientation.Horizontal"))
        assertFalse(fab.contains("‹"))
        assertFalse(fab.contains("›"))
        // 位移 x/y 原样累加到右下角锚点，只在屏边夹取
        assertTrue(fab.contains("baseRight + amount.x"))
        assertTrue(fab.contains("baseBottom + amount.y"))
        // 三页都传滚动偏移，下滑收起成小球、上滑唤出
        assertTrue(home.contains("scrollOffsetPx = { scrollState.value }"))
        assertTrue(progress.contains("scrollOffsetPx = { scrollState.value }"))
        assertEquals(2, diary.split("scrollOffsetPx = {").size - 1)
    }

    @Test
    fun `收起唤出阈值与锚点夹取`() {
        assertTrue(quickActionNextCollapsed(collapsed = false, accumulatedDeltaPx = 49f))
        assertFalse(quickActionNextCollapsed(collapsed = true, accumulatedDeltaPx = -49f))
        assertFalse(quickActionNextCollapsed(collapsed = false, accumulatedDeltaPx = 48f))
        assertTrue(quickActionNextCollapsed(collapsed = true, accumulatedDeltaPx = -48f))
        assertEquals(60f, quickActionClampAnchor(10f, 60f, 400f), 0f)
        assertEquals(400f, quickActionClampAnchor(999f, 60f, 400f), 0f)
        assertEquals(200f, quickActionClampAnchor(200f, 60f, 400f), 0f)
        // 容器比按钮还小时下限优先，不抛 coerceIn 区间为空
        assertEquals(60f, quickActionClampAnchor(200f, 60f, 50f), 0f)
    }

    @Test
    fun `日记悬浮列压在Tab层之上`() {
        // 日记两个 Tab 层 zIndex 0/1，悬浮列没写 zIndex 默认 0
        // 会被选中层盖住；两处（隐私门内/外）都必须 zIndex(2f)。
        assertEquals(2, diary.split(".zIndex(2f)").size - 1)
    }
}
