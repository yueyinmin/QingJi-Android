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
}
