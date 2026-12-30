package com.qingji.app.ui

import com.qingji.app.ui.theme.floatingTabColors

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import com.qingji.app.ui.components.quickActionClampAnchor
import com.qingji.app.ui.components.quickActionDockSideOnRelease
import com.qingji.app.ui.components.quickActionPercent
import com.qingji.app.ui.components.quickActionPxFromPercent
import org.junit.Test
import java.io.File

/**
 * 悬浮快捷列回归（2026-12-20 主人指定）：记一笔全部记录
 * 逐颗可选、图标同风格；2026-12-21 首页重排第一版默认改三颗
 * （饮水/食物库/拍照，AI 管家是首页主角区入口不重复，设置可加回）、
 * 滚动时变淡停稳恢复、图标放大。
 * 2026-12-25/26 mulin 真机反馈：手动拖到左/右边缘松手收成贴边竖条
 * （不是小球/小方块），竖条点按/向内拖出展开、沿边上下拖换高度；
 * 下滑浏览自动飞向最近边缘收竖条，停稳飞回原位展开，官方动画。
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
        assertTrue(fab.contains("if (scrolling && !collapsed && pendingAutoSide == 0) 0.35f else 1f"))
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
    fun `手动拖贴边收竖条 点按拖出展开 上下左右自由拖`() {
        // 展开列长按拖、竖条直接拖，都是官方二维拖动手势；不带箭头
        assertTrue(fab.contains("detectDragGesturesAfterLongPress"))
        assertTrue(fab.contains("detectDragGestures("))
        assertFalse(fab.contains("Icons.Outlined.Add"))
        // 竖条配色按深浅适配（2026-12-30 mulin：浅色固定中灰块怪），
        // 不再固定中灰；形态不变、无白点箭头
        assertFalse(fab.contains("Color(0xB36E7681)"))
        assertTrue(fab.contains("SurfaceFloatingTab"))
        assertTrue(fab.contains("tabColors.background"))
        assertTrue(fab.contains("tabColors.border"))
        assertTrue(fab.contains("tabColors.groove"))
        assertTrue(fab.contains("tabPull.snapTo(pullTarget)"))
        assertFalse(fab.contains("anchoredDraggable"))
        assertFalse(fab.contains("Orientation.Horizontal"))
        assertFalse(fab.contains("‹"))
        assertFalse(fab.contains("›"))
        // 收起是侧边栏竖条：可见 14x72dp 齐边、触摸区 36dp；
        // 触摸区登记官方 systemGestureExclusion 排除系统返回
        // （竖向在系统 200dp 上限内）
        assertTrue(fab.contains("val tabVisibleWidth = if (compact) 12.dp else 14.dp"))
        assertTrue(fab.contains("val tabTouchWidth = if (compact) 32.dp else 36.dp"))
        assertTrue(fab.contains("val tabHeight = if (compact) 64.dp else 72.dp"))
        assertTrue(fab.contains("val tabEdgeGap = 0.dp"))
        assertTrue(fab.contains(".systemGestureExclusion()"))
        assertTrue(fab.contains("containerWidthPx - tabEdgeGapPx"))
        assertTrue(fab.contains("tabTouchWidthPx + tabEdgeGapPx"))
        assertFalse(fab.contains("CircleShape")) // 不再用白点把手
        // 松手判定贴边收竖条、点按/向内拖出展开、沿边上下拖
        assertTrue(fab.contains("quickActionDockSideOnRelease("))
        assertTrue(fab.contains("dockToEdge(side, auto = false)"))
        assertTrue(fab.contains("if (!clickSuppressed()) expandAtEdge()"))
        assertTrue(fab.contains("inwardTotalPx > 16.dp.toPx()"))
        // 位移 x/y 原样累加到右下角锚点，只在屏边夹取
        assertTrue(fab.contains("currentAnchorRightPx() + amount.x"))
        assertTrue(fab.contains("currentAnchorBottomPx() + amount.y"))
        // 三页都传滚动偏移，下滑自动贴边收竖条、停稳飞回展开
        assertTrue(home.contains("scrollOffsetPx = { scrollState.value }"))
        assertTrue(progress.contains("scrollOffsetPx = { scrollState.value }"))
        assertEquals(2, diary.split("scrollOffsetPx = {").size - 1)
    }

    @Test
    fun `下滑自动贴边收竖条 停稳飞回 官方动画`() {
        // 2026-12-26 mulin：下滑吸附不要，只长按拖贴边；切页不消失
        assertFalse(fab.contains("fun startAutoDock()"))
        assertFalse(fab.contains("quickActionShouldAutoDock"))
        assertTrue(fab.contains("dockToEdge(side, auto = false)"))
        // 官方动画：位置 spring、形态 AnimatedContent 缩放淡入，不手搓
        assertTrue(fab.contains("animateFloatAsState("))
        // 位置走官方 Animatable：拖动 snapTo 只重排不重组整列
        assertTrue(fab.contains("Animatable(0f)"))
        assertTrue(fab.contains("animRight.snapTo(targetRight)"))
        assertTrue(fab.contains("animRight.animateTo("))
        assertTrue(fab.contains("AnimatedContent("))
        assertTrue(fab.contains("scaleIn("))
        assertTrue(fab.contains("fadeIn("))
        // 吸附不跳位：外层宽高与位置同 spring 动画、临界阻尼不冲过屏边
        assertTrue(fab.contains("animatedWidthPx"))
        assertTrue(fab.contains("animatedHeightPx"))
        assertTrue(fab.contains("spring(dampingRatio = 1f, stiffness = 700f)"))
        assertFalse(fab.contains("initialScale = 0.55f"))
    }

    @Test
    fun `贴边判定与锚点夹取`() {
        // 手动拖：贴右缘松手收右、贴左缘收左
        assertEquals(1, quickActionDockSideOnRelease(300f, 392f, 56f, 400f, 12f, 32f, 24f))
        assertEquals(-1, quickActionDockSideOnRelease(200f, 64f, 56f, 400f, 12f, 32f, 24f))
        // 明显朝右拖且结束靠边（间隙 20）也收
        assertEquals(1, quickActionDockSideOnRelease(200f, 380f, 56f, 400f, 12f, 32f, 24f))
        // 默认右下位置只上下拖（间隙 16、横向没使劲）不误收
        assertEquals(0, quickActionDockSideOnRelease(384f, 384f, 56f, 400f, 12f, 32f, 24f))
        // 拖到中间松手不收
        assertEquals(0, quickActionDockSideOnRelease(384f, 250f, 56f, 400f, 12f, 32f, 24f))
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

    @Test
    fun `悬浮位置落盘恢复`() {
        // 百分比往返：锚点像素存百分比、恢复按容器比例还原
        assertEquals(50, quickActionPercent(500f, 1000f))
        assertEquals(0, quickActionPercent(10f, 0f))
        assertEquals(100, quickActionPercent(1200f, 1000f))
        assertEquals(500f, quickActionPxFromPercent(50, 1000f), 0.01f)
        assertEquals(0f, quickActionPxFromPercent(-1, 1000f), 0.01f)
        // 落盘接线：拖完/贴边/展开/竖条拖高都写 SettingsStore，
        // xPercent=-1 表示从未拖过保持默认右下
        assertTrue(fab.contains("SettingsStore.setFloatingQuickWindow"))
        assertTrue(fab.contains("settings.floatingQuickXPercent >= 0"))
        assertTrue(settingsStore.contains("FLOATING_QUICK_X_PERCENT"))
        assertTrue(settingsStore.contains("floatingQuickXPercent: Int = -1"))
    }

    @Test
    fun `竖条配色浅色白系深色深色系`() {
        val light = floatingTabColors(dark = false)
        // 浅色：白系半透底、深色细边与凹槽，壁纸下可读
        assertTrue(light.background.red > 0.95f)
        assertTrue(light.background.alpha in 0.85f..1f)
        assertTrue(light.border.red < 0.3f)
        assertTrue(light.groove.red < 0.3f)
        val dark = floatingTabColors(dark = true)
        // 深色：深色系底、浅细边与凹槽
        assertTrue(dark.background.red < 0.25f)
        assertTrue(dark.background.alpha in 0.85f..1f)
        assertTrue(dark.border.red > 0.9f)
        assertTrue(dark.groove.red > 0.9f)
        // 不再是固定中灰
        assertFalse(light.background.red in 0.35f..0.55f)
    }
}
