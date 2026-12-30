package com.qingji.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 引导归类：只留聚光重看（全部 + API 单条），三步引导与静态说明页已删。 */
class SettingsGuideGroupTest {
    private val screen = File(
        "src/main/java/com/qingji/app/ui/screen/SettingsScreen.kt"
    ).readText()

    @Test
    fun singleGuideEntryOpensGuideListWithOnlySpotlightReplay() {
        val entry = screen.indexOf("引导设置")
        val categories = screen.indexOf("设置分类")
        assertTrue(entry in 0 until categories)
        assertFalse(screen.contains("新手引导"))
        assertTrue(screen.contains("DialogKind.GUIDE_LIST"))
        val list = screen.indexOf("DialogKind.GUIDE_LIST ->")
        assertTrue(list > categories)
        val listBlock = screen.substring(list, screen.indexOf("else -> Unit", list))
        assertTrue(listBlock.contains("API 填写引导"))
        assertTrue(listBlock.contains("重看全部页面引导"))
        // 三步引导、健康同步说明、记录方式静态页入口全删
        assertFalse(listBlock.contains("首次引导重看"))
        assertFalse(listBlock.contains("健康同步说明"))
        assertFalse(screen.contains("Guide3StepCard"))
        assertFalse(screen.contains("DialogKind.GUIDE_HEALTH"))
        assertFalse(screen.contains("DialogKind.GUIDE_RECORD"))
        assertFalse(screen.contains("DialogKind.GUIDE ->"))
        // API 重播走显式 nonce + 清标记，不靠标记竞态
        assertTrue(listBlock.contains("GuideReplayRequests.request"))
        assertTrue(screen.contains("resetGuide(context, \"ai_config\")"))
        assertTrue(screen.contains("resetGuides(context)"))
        assertFalse(screen.contains("使用指南"))
        // 健康同步内容压缩并入同步开关说明，健康数据中心入口保留
        assertTrue(screen.contains("打开 App 自动同步一次"))
        assertTrue(screen.contains("健康数据中心"))
    }
}
