package com.qingji.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 首页重排第一版回归（2026-12-21 mulin 定，分支 feat/home-persona-hero）：
 * 人格主角居中、日期小字右上角（周条原形态不居中改造）、
 * 连续天数进今日剩余、去口号行、悬浮列在主角区右侧不挡水杯。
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
    fun `日期小字右上角 周条原形态在主角区下方`() {
        // 日期 22sp 大字退役，小胶囊 14sp；顶部行先日期、后主角、再周条
        assertFalse(home.contains("fontSize = 22.sp"))
        assertTrue(home.contains("monthDayLabel(state.date)"))
        assertTrue(home.indexOf("monthDayLabel") < home.indexOf("HomePersonaHero("))
        assertTrue(home.indexOf("HomePersonaHero(") < home.indexOf("DateStrip(state = state"))
        // 周条还是原组件原调用，没收窄居中改造
        assertTrue(home.contains("DateStrip(state = state, onSelect = vm::selectDate)"))
        // 连续天数不在首页顶部行了（进今日剩余卡，见 TodaySummaryCupSizeTest）
        assertFalse(home.contains("state.streakDays"))
    }

    @Test
    fun `主角区去口号 头像居中`() {
        assertFalse(hero.contains("本地记录 · AI 只出候选卡"))
        assertTrue(hero.contains("Alignment.CenterHorizontally"))
        assertTrue(hero.contains("homePersonaLine(state, isToday)"))
    }

    @Test
    fun `悬浮列主角区右侧紧凑排不挡水杯`() {
        assertTrue(home.contains("compact = true"))
        assertTrue(home.contains("maxColumnHeightDp = 176"))
        assertTrue(home.contains(".align(Alignment.TopEnd)"))
        assertFalse(home.contains(".align(Alignment.BottomEnd)"))
    }
}
