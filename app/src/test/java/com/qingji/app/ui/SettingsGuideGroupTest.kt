package com.qingji.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 引导归类：设置页只留「引导设置」一个入口（无分组小字），四项收进引导列表页。 */
class SettingsGuideGroupTest {
    private val screen = File(
        "src/main/java/com/qingji/app/ui/screen/SettingsScreen.kt"
    ).readText()

    @Test
    fun singleGuideEntryOpensGuideListWithFourEntries() {
        // 设置页顶部只有一个入口，且在设置分类之前；不再有「新手引导」分组标题挤占位置。
        val entry = screen.indexOf("引导设置")
        val categories = screen.indexOf("设置分类")
        assertTrue(entry in 0 until categories)
        assertFalse(screen.contains("新手引导"))
        assertTrue(screen.contains("DialogKind.GUIDE_LIST"))
        // 四项都在引导列表页里。
        val list = screen.indexOf("DialogKind.GUIDE_LIST ->")
        assertTrue(list > categories)
        val listBlock = screen.substring(list, screen.indexOf("DialogKind.GUIDE ->"))
        assertTrue(listBlock.contains("首次引导重看"))
        assertTrue(listBlock.contains("API 填写引导"))
        assertTrue(listBlock.contains("健康同步说明"))
        assertTrue(listBlock.contains("记录方式"))
        assertTrue(screen.contains("Guide3StepCard"))
        // Spotlight：API 引导清单条完成标记，另有重看全部页面引导入口。
        assertTrue(listBlock.contains("重看全部页面引导"))
        assertTrue(screen.contains("resetGuide(context, \"ai_config\")"))
        assertTrue(screen.contains("resetGuides(context)"))
        assertFalse(screen.contains("使用指南"))
    }
}
