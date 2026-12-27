package com.qingji.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 2026-12-27 全量审计 P1：符号图标走矢量 Icon、虚线走 dp，不回退裸像素/Unicode。 */
class UnicodeIconAuditTest {
    private val iconFiles = listOf(
        "components/MonthPickerSheet.kt",
        "screen/SleepScreen.kt",
        "screen/SettingsScreen.kt",
        "screen/SettingsReminderPages.kt",
        "screen/HomeCards.kt",
        "screen/training/TrainingDiaryContent.kt",
        "screen/training/MoodDiaryContent.kt",
        "screen/progress/ProgressCardRenderer.kt",
        "screen/cycle/CycleScreen.kt"
    )

    @Test
    fun `审计文件不再用Unicode文本充当图标`() {
        iconFiles.forEach { rel ->
            val src = File("src/main/java/com/qingji/app/ui/$rel").readText()
            listOf("Text(\"›\"", "Text(\"‹\"", "Text(\"✓\"", "Text(\"✕\"", "\" ›\"", "\"‹ \"")
                .forEach { bad -> assertFalse("$rel 仍有 $bad", src.contains(bad)) }
        }
    }

    @Test
    fun `虚线间隔走dp不走裸像素`() {
        listOf(
            "components/LedgerDecor.kt",
            "screen/ProgressChartCards.kt",
            "screen/cycle/CycleScreen.kt",
            "screen/HomeSheets.kt",
            "screen/food/FoodReceiptScreen.kt"
        ).forEach { rel ->
            val src = File("src/main/java/com/qingji/app/ui/$rel").readText()
            assertFalse(
                "$rel 虚线仍是裸像素",
                Regex("""dashPathEffect\(\s*floatArrayOf\(\d+f""").containsMatchIn(src)
            )
            assertTrue("$rel 虚线应走 dp", src.contains(".dp.toPx()"))
        }
    }

    @Test
    fun `首页时间轴分组remember且时间格式提常量`() {
        val src = File(
            "src/main/java/com/qingji/app/ui/screen/home/HomeFoodTimeline.kt"
        ).readText()
        assertTrue(src.contains("remember(logs) { homeTimelineGroups(logs) }"))
        assertTrue(src.contains("HOME_TIME_FMT"))
        assertFalse(src.contains("DateTimeFormatter.ofPattern(\"HH:mm\").format"))
    }
}
