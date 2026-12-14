package com.qingji.app.domain.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewTextFormatterTest {

    @Test
    fun splitsTitledSectionsAndNumberedPoints() {
        val sections = ReviewTextFormatter.parse(
            "【综合评估】今天超预算。【数据】差距：①脂肪超标；②碳水偏低。【小行动】①补水；②散步。"
        )
        assertEquals(listOf("综合评估", "数据", "小行动"), sections.map { it.title })
        assertEquals("今天超预算。", sections[0].lines.single())
        assertTrue(sections[1].lines.any { it.startsWith("①") })
        assertTrue(sections[1].lines.any { it.startsWith("②") })
        assertEquals(2, sections[2].lines.size)
    }

    @Test
    fun plainTextStaysOneSection() {
        val sections = ReviewTextFormatter.parse("普通解读，没有标题。")
        assertEquals(1, sections.size)
        assertEquals(null, sections[0].title)
    }

    @Test
    fun weeklyReviewScreenshotSplitsIntoSectionsAndLists() {
        // 真机截图同款：六节连排、编号要点挤在一段里，排版后必须分节成列表。
        val sections = ReviewTextFormatter.parse(
            "【综合评估】本周记录偏少、趋势难判。【数据】只挑 3 个关键数字：①饮食仅 3/7 天有记录；" +
                "②12-13 脂肪 213g 偏高；③饮水仅 2/7 天有记录。【配餐】午餐 = 瘦肉约 150g。" +
                "【小行动】①每天早晨空腹称重；②每天三餐都记；③每周 3 次 30 分钟快走。"
        )
        assertEquals(listOf("综合评估", "数据", "配餐", "小行动"), sections.map { it.title })
        assertEquals(3, sections[3].lines.size)
        assertTrue(sections.flatMap { it.lines }.none { it.contains("【") })
    }

    @Test
    fun markdownHeadingsBulletsAndTablesAreCleaned() {
        val sections = ReviewTextFormatter.parse(
            "## 结论\n先说重点。\n\n**建议**\n- 多喝水\n- 早点睡\n\n| 项目 | 数值 |\n|---|---|\n| 蛋白 | 163g |\n\n---\n1. 第一步\n2、第二步"
        )
        assertEquals(listOf("结论", "建议"), sections.map { it.title })
        val lines = sections.flatMap { it.lines }
        assertTrue(lines.contains("• 多喝水"))
        assertTrue(lines.contains("项目 · 数值"))
        assertTrue(lines.contains("蛋白 · 163g"))
        assertTrue(lines.none { it.contains("|") || it == "---" })
        assertTrue(lines.contains("1. 第一步"))
        assertTrue(lines.contains("2. 第二步"))
    }

    @Test
    fun decimalAtLineStartIsNotAList() {
        val sections = ReviewTextFormatter.parse("85.0kg 是当前体重。\n3.5 小时睡眠偏少。")
        assertEquals(
            listOf("85.0kg 是当前体重。", "3.5 小时睡眠偏少。"),
            sections.single().lines
        )
    }

    @Test
    fun chatBubbleAndFoodExplanationShareFormattedText() {
        fun source(path: String): String {
            val f = listOf(java.io.File(path), java.io.File("app/$path"))
                .firstOrNull { it.exists() } ?: error("missing $path")
            return f.readText()
        }
        val bubble = source("src/main/java/com/qingji/app/ui/screen/aichat/ChatBubble.kt")
        val rich = source("src/main/java/com/qingji/app/ui/screen/aichat/RichMessageRenderer.kt")
        assertTrue(bubble.contains("FormattedAiText(text = message.text)"))
        assertTrue(rich.contains("FormattedAiText(text = payload.aiExplanation)"))
    }
}
