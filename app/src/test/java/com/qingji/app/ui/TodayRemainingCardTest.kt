package com.qingji.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 今日剩余卡层级回归：已吃大字、目标小字，超出只在主数字说一次，
 * 运动消耗只留一行小字。沿用项目静态源码断言惯例。
 */
class TodayRemainingCardTest {

    private fun sourceOf(relative: String): String {
        var dir = File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: return ""
        }
        return ""
    }

    private val cards by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/screen/HomeCards.kt")
    }

    @Test
    fun `营养素大字是已吃 目标退到小字`() {
        val column = cards.substringAfter("internal fun NutrientColumn(")
            .substringBefore("/** 一餐的卡片")
        assertTrue(column.contains("formatHomeMacroGrams(current)"))
        assertTrue(column.contains("s(\"约 \") + \"1\""))
        assertFalse(column.contains("if (goal > 0) goal else current"))
        // 小字原式 163/132，吃超标红；不再写「目标 · 超」窄列截断
        assertTrue(column.contains("\"$homeText/$goal\""))
        assertFalse(column.contains("· 超"))
        assertTrue(column.contains("s(\"暂无目标\")"))
    }

    @Test
    fun `进度条下方只写已吃与目标 不重复反超`() {
        assertTrue(cards.contains("s(\"已吃 \") + eatenKcal + s(\" / 目标 \") + goalKcal"))
        assertFalse(cards.contains("s(\"反超 \")"))
        assertFalse(cards.contains("s(\"预期缺口：\")"))
    }

    @Test
    fun `运动消耗只留一行小字 不写比例解释`() {
        assertTrue(cards.contains("s(\" 千卡 · 额度 +\") + exerciseBonus"))
        assertFalse(cards.contains("s(\"% 加回额度 +\")"))
        assertFalse(cards.contains("s(\" 千卡 · 未加回额度\")"))
    }
}
