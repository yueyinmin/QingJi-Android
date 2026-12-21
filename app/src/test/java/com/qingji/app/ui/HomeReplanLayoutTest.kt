package com.qingji.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 首页重排第一版回归（2026-12-21 mulin 定，分支 feat/home-persona-hero）：
 * 人格主角与 AI 页同一 PersonaHeader、日期无底色小字左上角（周条原形态）、
 * 连续天数进今日剩余、去口号行、悬浮列右下原位与其它页一致。
 * 沿用项目静态源码断言惯例，真机观感由人工验收覆盖。
 */
class HomeReplanLayoutTest {

    private fun sourceOf(relative: String): String {
        var dir = File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: return ""
        }
        return ""
    }

    private val home by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/screen/HomeScreen.kt")
    }
    private val hero by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/screen/home/HomePersonaHero.kt")
    }

    @Test
    fun `日期无底色小字左上角 周条原形态在主角区下方`() {
        // 日期 22sp 大字退役，小字 14sp；头像贴顶与日期同层叠放，
        // 日期不再独占一行把头像顶下去（2026-12-21 截图修正）
        assertFalse(home.contains("fontSize = 22.sp"))
        assertTrue(home.contains("monthDayLabel(state.date)"))
        assertTrue(home.contains("Alignment.TopStart"))
        assertTrue(home.contains("Modifier.padding(top = 2.dp)"))
        assertTrue(home.indexOf("HomePersonaHero(") < home.indexOf("DateStrip(state = state"))
        // 周条还是原组件原调用，没收窄居中改造
        assertTrue(home.contains("DateStrip(state = state, onSelect = vm::selectDate)"))
        // 连续天数不在首页顶部行了（进今日剩余卡，见 TodaySummaryCupSizeTest）
        assertFalse(home.contains("state.streakDays"))
    }

    @Test
    fun `主角区去口号 头像与AI页同一组件`() {
        assertFalse(hero.contains("本地记录 · AI 只出候选卡"))
        assertTrue(hero.contains("Alignment.CenterHorizontally"))
        assertTrue(hero.contains("homePersonaLine(state, isToday)"))
        // 复用 AI 页 PersonaHeader（92dp + 白胶囊压下半部），不自绘头像胶囊
        assertTrue(hero.contains("PersonaHeader("))
        assertFalse(hero.contains("PersonaAvatar("))
        assertFalse(hero.contains("QingJiGreenLight"))
    }

    @Test
    fun `悬浮列右下原位与其它页一致`() {
        assertFalse(home.contains("compact = true"))
        assertFalse(home.contains("maxColumnHeightDp = 176"))
        assertTrue(home.contains(".align(Alignment.BottomEnd)"))
        assertTrue(home.contains(".padding(end = 16.dp, bottom = 20.dp)"))
    }
}
