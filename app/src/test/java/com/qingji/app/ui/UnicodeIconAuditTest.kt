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

    @Test
    fun `界面不再用IntrinsicSize内在测量`() {
        // 2026-12-26 连崩3次：IntrinsicSize 行内出现 SubcomposeLayout
        // (BoxWithConstraints) 内在测量抛 IllegalStateException。
        // 等高改固定高/叠层/最小高，全仓禁用回退。
        // 2026-12-27 C线核查：扫描范围从 ui/ 扩到全仓 main（注释里
        // 「不用 IntrinsicSize.Min」不带右括号，不误报；真用法必带）。
        val root = File("src/main/java")
        root.walkTopDown().filter { it.extension == "kt" }.forEach { file ->
            val src = file.readText()
            assertFalse(
                "${file.path} 仍用 IntrinsicSize",
                Regex(
                    """(height|width)\s*\(\s*IntrinsicSize|""" +
                        """IntrinsicSize\.(Min|Max)\s*\)|import\s+[\w.]*IntrinsicSize"""
                ).containsMatchIn(src)
            )
        }
    }

    @Test
    fun `界面符号图标清零食物心情星级评分保留`() {
        // 2026-12-29 UI 审计 P1：✓✏⚠✅🎉♡♥🎤 等符号不再充当图标，
        // 换矢量 Icon 或删前缀；食物 emoji 兜底、心情 emoji、星级评分 ★
        // （DiaryEdit/MoodDiary 评分内容）与小组件预览的 ‹ › 是定版保留。
        val banned = listOf("✓", "✏", "⚠", "✅", "🎉", "♡", "♥", "🎤", "🎙", "❌", "✦", "▾", "⋮", "⌄", "＋")
        val allow = setOf("WidgetSettingsScreen.kt")
        File("src/main/java/com/qingji/app/ui").walkTopDown()
            .filter { it.extension == "kt" && it.name !in allow }
            .forEach { file ->
                file.readLines().forEach { line ->
                    val t = line.trim()
                    if (t.startsWith("//") || t.startsWith("*") || t.startsWith("/*")) return@forEach
                    banned.forEach { bad ->
                        assertFalse("${file.name} 仍有符号图标 $bad: $t", line.contains(bad))
                    }
                }
            }
    }
}
