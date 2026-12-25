package com.qingji.app.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 日记两个月历放页面上方、汇总之前（2026-12-13 mulin 反馈）：
 * 训练日记月历在每日汇总/本月训练之前，心情日记月历（emoji 脸）在本月心情之前，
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
    private val diaryScreen by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/screen/DiaryScreen.kt")
    }
    private val shared by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/screen/training/DiarySharedComponents.kt")
    }
    private val components by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/screen/training/TrainingComponents.kt")
    }
    private val mood by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/screen/training/MoodDiaryContent.kt")
    }
    private val foodCalendar by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/screen/FoodCalendarContent.kt")
    }

    @Test
    fun `训练日记月历在每日汇总与本月总结之前`() {
        val calendar = training.indexOf("TrainingCalendarCard(")
        assertTrue("训练日记应有月历", calendar >= 0)
        assertTrue("全屏页开始/补记按钮仍在月历之前",
            calendar > training.indexOf("补记一次（昨天忘了记？点这里）"))
        assertTrue("开始训练回顶部整宽主按钮、右上角加号直达补记、无下拉无顶部本月汇总行",
            diaryScreen.contains("Icons.Filled.Add") &&
                !diaryScreen.contains("showTrainingMenu") &&
                diaryScreen.contains("contentDescription = s(\"补记训练\")") &&
                diaryScreen.contains("trainingVm.startBackfill()") &&
                diaryScreen.split("showStartActions = false").size - 1 == 2 &&
                training.contains("DiaryPrimaryButton(s(\"开始训练\"), onStartTraining)") &&
                training.indexOf("DiaryPrimaryButton(s(\"开始训练\"), onStartTraining)") <
                    training.indexOf("TrainingCalendarCard(") &&
                !training.contains("height(DiaryHeaderRowHeight)"))
        assertTrue("月历应在每日汇总之前",
            calendar < training.indexOf("DailyHealthSummaryCard("))
        assertTrue("月历应在本月训练总结之前",
            calendar < training.lastIndexOf("s(\"本月训练\")"))
    }

    @Test
    fun `心情日记emoji月历与此刻心情在本月总结之前`() {
        val calendar = mood.indexOf("TrainingCalendarCard(")
        assertTrue("心情日记应有月历", calendar >= 0)
        assertTrue("此刻的心情应在月历下方",
            mood.indexOf("s(\"此刻的心情是？\")") > calendar)
        assertTrue("写一篇日记应在最上方、月历之前",
            mood.indexOf("DiaryPrimaryButton(s(\"写一篇日记\"))") in 0 until calendar)
        assertTrue("月历应在本月心情总结之前",
            calendar < mood.indexOf("s(\"本月心情\")"))
        assertTrue("A版emoji月历传dateEmojis且无五色图例",
            mood.contains("dateEmojis = dateEmojis") && !mood.contains("MoodLegend"))
        assertTrue("紧凑5快捷加更多12emoji点选即存无重复保存按钮",
            mood.contains("quickMoods") && mood.contains("MOOD_CHOICES.chunked(com.qingji.app.ui.components.adaptiveColumns") && !mood.contains("已记下今天心情"))
        assertTrue("双Tab顶部同为整宽主按钮同高，日历同Y开始不上下跳",
            training.contains("DiaryPrimaryButton(s(\"开始训练\"), onStartTraining)") &&
                mood.contains("DiaryPrimaryButton(s(\"写一篇日记\"))") &&
                shared.contains("fun DiaryPrimaryButton"))
        assertTrue("双Tab月历格同高，日历卡总高一致",
            shared.contains("val DiaryCalendarCellHeight = 56.dp") &&
                components.contains("cellHeight: androidx.compose.ui.unit.Dp = DiaryCalendarCellHeight") &&
                components.contains(".height(cellHeight)"))
        // v1.5.3 修心情 emoji 裁切：32dp 定尺寸槽 + 表情按 dp 定尺寸不随
        // 系统字体缩放变大，日期行高封顶缩放，总高小于 56dp 格高留呼吸余量
        assertTrue("心情emoji定尺寸槽留余量不裁切",
            components.contains("Box(Modifier.size(32.dp)") &&
                components.contains("21.dp.toSp()") &&
                components.contains("24.dp.toSp()") &&
                !components.contains("Text(emoji, fontSize = 22.sp)"))
    }

    @Test
    fun `饮食日历月历卡贴纸堆统计卡顺序`() {
        // 2026-12-25 mulin 定：月历卡 → 贴纸堆 → 本月/日均统计卡，
        // 统计卡不再夹在月历与贴纸堆之间。
        val calendar = foodCalendar.indexOf("FoodCalendarCell(")
        val pile = foodCalendar.indexOf("gravityPile()")
        val stats = foodCalendar.indexOf("s(\"本月\")")
        assertTrue("饮食日历应有月历格", calendar >= 0)
        assertTrue("贴纸堆应在月历卡之后", pile > calendar)
        assertTrue("本月/日均统计卡应在贴纸堆之后", stats > pile)
    }
}
