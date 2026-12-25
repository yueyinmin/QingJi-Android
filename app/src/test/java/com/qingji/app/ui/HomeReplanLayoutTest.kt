package com.qingji.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 首页重排回归（2026-12-21 mulin 定 A 版，分支 feat/home-persona-hero）：
 * 平时数据版，顶部手柄/下拉拉出人格主角层（与 AI 页同一 PersonaHeader），
 * 日期无底色小字左上角（周条原形态）、连续天数进今日剩余、去口号行、
 * 悬浮列右下原位；下拉刷新取消，运动状态后台自动刷新。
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
    fun `日期无底色小字左上角 周条原形态在人格层下方`() {
        // 日期 22sp 大字退役，小字 14sp 左上角；大头像平时藏进下拉层，
        // 顶部只有日期 + 人格手柄，首屏先看数据（2026-12-21 A 版）
        assertFalse(home.contains("fontSize = 22.sp"))
        assertTrue(home.contains("monthDayLabel(state.date)"))
        assertTrue(home.contains("Alignment.TopStart"))
        assertTrue(home.contains("HomePersonaPullHandle("))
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
        assertEquals(1, hero.split("PersonaAvatar(").size - 1)
        assertFalse(hero.contains("QingJiGreenLight"))
    }

    @Test
    fun `悬浮列右下原位与其它页一致`() {
        // v1.5.7 B 版：快捷列改侧边小窗（默认右侧贴边、可长按拖动换边），
        // 不再是右下固定列；三页共用同一组件、底栏不动
        assertFalse(home.contains("compact = true"))
        assertFalse(home.contains("maxColumnHeightDp = 176"))
        assertTrue(home.contains("QuickActionColumn("))
        assertTrue(home.contains("Modifier.fillMaxSize()"))
    }

    @Test
    fun `下拉拉出人格层 上滑点手柄返回收起 无下拉刷新`() {
        // 手柄点按切换、拖动跟手；列表到顶下拉喂给人格层，展开上滑先收层
        assertTrue(home.contains("personaNestedScroll"))
        assertTrue(home.contains("onPostScroll"))
        assertTrue(home.contains("scrollState.value == 0"))
        assertTrue(home.contains("BackHandler(enabled = personaExpanded)"))
        assertTrue(home.contains("settlePersona(!personaExpanded)"))
        // 收起不组合主角层，呼吸动画随之停
        assertTrue(home.contains("if (personaFraction.value > 0f)"))
        // 下拉刷新退役，运动状态后台自动刷新
        assertFalse(home.contains("PullToRefreshBox"))
        assertTrue(home.contains("vm.syncHealthAuto()"))
        // 手柄带小头像+名字做发现性，拖动走竖向手势
        assertTrue(hero.contains("HomePersonaPullHandle"))
        assertTrue(hero.contains("detectVerticalDragGestures"))
        assertTrue(hero.contains("PersonaAvatar("))
    }
}
