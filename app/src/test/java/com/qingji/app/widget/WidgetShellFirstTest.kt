package com.qingji.app.widget

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 壳先行回归：首帧不等 Room/DataStore，initialLayout 不再是转圈。 */
class WidgetShellFirstTest {
    private fun src(path: String): String {
        val candidates = listOf(File(path), File("app/$path"), File("../$path"))
        return candidates.first { it.exists() }.readText()
    }

    @Test
    fun `五个小组件初始布局都是静态壳不是加载转圈`() {
        listOf("quick_record", "overview", "weight", "body", "calendar").forEach { name ->
            val xml = src("src/main/res/xml/${name}_widget_info.xml")
            assertTrue(name, xml.contains("@layout/widget_initial_layout"))
            assertFalse(name, xml.contains("glance_default_loading_layout"))
        }
    }

    @Test
    fun `provideGlance先画快照后台现查`() {
        val widgets = src("src/main/java/com/qingji/app/widget/QingJiWidgets.kt")
        assertTrue(widgets.contains("loadTodaySnapshotOnly(context)"))
        assertTrue(widgets.contains("loadSnapshotOnly(context)"))
        assertTrue(widgets.contains("loadBodySnapshotOnly(context)"))
        assertTrue(widgets.contains("widgetAppearanceShell"))
        assertFalse(widgets.contains("widgetLoadWithTimeout(\"overview\")"))
        val calendar = src("src/main/java/com/qingji/app/widget/CalendarWidget.kt")
        assertTrue(calendar.contains("CalendarWidgetCache.peek"))
        assertFalse(calendar.contains("widgetLoadWithTimeout(\"calendar\")"))
    }

    @Test
    fun `外观与胶囊首帧读同步镜像不回退不透明默认`() {
        val cache = src("src/main/java/com/qingji/app/widget/WidgetSettingsCache.kt")
        assertTrue(cache.contains("widget_appearance_mirror"))
        assertTrue(cache.contains("readMirror(context)"))
        val widgets = src("src/main/java/com/qingji/app/widget/QingJiWidgets.kt")
        assertTrue(widgets.contains("WidgetSettingsCache.peek(context)"))
        assertFalse(widgets.contains("数据较旧"))
        assertTrue(widgets.contains("val withWater = appearance.showWater"))
        assertTrue(widgets.contains("appearance.showMacro"))
        val calendar = src("src/main/java/com/qingji/app/widget/CalendarWidget.kt")
        assertTrue(calendar.contains("widget_calendar_mirror"))
        val preview = src("src/main/java/com/qingji/app/ui/screen/WidgetSettingsScreen.kt")
        assertTrue(preview.contains("CALENDAR_BG.copy(alpha"))
    }

    @Test
    fun `后台现查节流窗口`() {
        assertTrue(WidgetShellRefresh.shouldSchedule(null, 1_000L, 30_000L))
        assertFalse(WidgetShellRefresh.shouldSchedule(1_000L, 20_000L, 30_000L))
        assertTrue(WidgetShellRefresh.shouldSchedule(1_000L, 31_000L, 30_000L))
    }
}
