package com.qingji.app.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 日记两个月历放页面上方、汇总之前（2026-12-13 mulin 反馈）：
 * 训练日记月历在每日汇总/本月训练之前，心情日记月历（含图例）在本月心情之前，
 * 不再沉到汇总下面要滚到底才够得着。沿用项目静态源码断言惯例。
 */
class DiaryCalendarOrderTest {

    private fun sourceOf(relative: String): String {
        var dir = File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: return ""
        }
        return ""
    }

    private val training by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/screen/training/TrainingDiaryContent.kt")
    }
    private val mood by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/screen/training/MoodDiaryContent.kt")
    }

    @Test
    fun `训练日记月历在每日汇总与本月总结之前`() {
        val calendar = training.indexOf("TrainingCalendarCard(")
        assertTrue("训练日记应有月历", calendar >= 0)
        assertTrue("月历应在开始/补记主按钮之后",
            calendar > training.indexOf("补记一次（昨天忘了记？点这里）"))
        assertTrue("月历应在每日汇总之前",
            calendar < training.indexOf("DailyHealthSummaryCard("))
        assertTrue("月历应在本月训练总结之前",
            calendar < training.indexOf("s(\"本月训练\")"))
    }

    @Test
    fun `心情日记月历与图例在本月总结之前`() {
        val calendar = mood.indexOf("TrainingCalendarCard(")
        assertTrue("心情日记应有月历", calendar >= 0)
        assertTrue("记录心情应在月历下方",
            mood.indexOf("s(\"今天心情\")") > calendar)
        assertTrue("写一篇日记应在最上方、月历之前",
            mood.indexOf("DiaryPrimaryButton(s(\"写一篇日记\"))") in 0 until calendar)
        assertTrue("月历应在本月心情总结之前",
            calendar < mood.indexOf("s(\"本月心情\")"))
        assertTrue("今日心情轻量一行无重复保存按钮",
            mood.contains("今日心情轻量一行") && !mood.contains("已记下今天心情"))
        assertTrue("五色图例应随月历一起在总结之前",
            mood.indexOf("MoodLegend(s(") in (calendar + 1) until mood.indexOf("s(\"本月心情\")"))
    }
}
