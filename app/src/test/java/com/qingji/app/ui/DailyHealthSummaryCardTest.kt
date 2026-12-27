package com.qingji.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 每日健康汇总四宫格等高（2026-12-20 mulin 截图）：饮食副文案
 * 「蛋白·碳水·脂肪」换两行、其他格一行时，饮食格不能比同行大一圈。
 */
class DailyHealthSummaryCardTest {

    private fun sourceOf(relative: String): String {
        var dir = File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: return ""
        }
        return ""
    }

    @Test
    fun fourTilesEqualHeightAndSubReservesTwoLines() {
        val card = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/training/DailyHealthSummaryCard.kt"
        )
        // 不用 IntrinsicSize 内在测量（子级 SubcomposeLayout 会崩）：
        // 四格靠 heightIn(min=84dp)+副文案预留两行等高，fillMaxHeight 填满
        assertEquals(0, Regex("height\\(IntrinsicSize").findAll(card).count())
        assertTrue(card.contains("heightIn(min = 84.dp)"))
        assertEquals(4, Regex("weight\\(1f\\)\\.fillMaxHeight\\(\\)").findAll(card).count())
        // 副文案统一预留两行，大字档换行不截断
        assertTrue(card.contains("minLines = 2, maxLines = 2"))
    }
}
