package com.qingji.app.ui.navigation

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 再点当前底部导航回页面顶部：经典款与悬浮款共用 onBarTabSelected 入口，
 * 四个 Tab 的滚动状态都在 Root 持有；日记训练层单独一份同样提在 Root。
 * 沿用项目惯例做静态源码断言；实际滚动手感由真机验收覆盖。
 */
class TabReselectScrollTopTest {

    private fun sourceOf(relative: String): String {
        var dir = File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: return ""
        }
        return ""
    }

    private val root by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/navigation/QingJiAppRoot.kt")
    }

    @Test
    fun `再点当前导航平滑滚回顶部而非无操作`() {
        val start = root.indexOf("val onBarTabSelected")
        assertTrue(start >= 0)
        val body = root.substring(start, start + 1200)
        assertTrue(body.contains("if (tab.route == currentRoute)"))
        assertTrue(body.contains("target.animateScrollTo(0)"))
        // 切到别的 Tab 仍走原导航，不被回顶逻辑吞掉。
        assertTrue(body.contains("goToTab(tab,"))
    }

    @Test
    fun `日记训练层滚动状态由Root持有并传入`() {
        assertTrue(root.contains("val diaryTrainingScrollState = remember { ScrollState(0) }"))
        assertTrue(root.contains("trainingScrollState = diaryTrainingScrollState"))
        val diary = sourceOf("app/src/main/java/com/qingji/app/ui/screen/DiaryScreen.kt")
        assertTrue(diary.contains("trainingScrollState: ScrollState = rememberScrollState()"))
        // 内部不再自建一份，否则 Root 滚的不是页面实际用的状态。
        assertTrue(!diary.contains("val trainingScrollState = rememberScrollState()"))
    }
}
