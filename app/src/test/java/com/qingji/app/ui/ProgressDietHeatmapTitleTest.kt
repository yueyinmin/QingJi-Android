package com.qingji.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 进展页饮食近 30 天：热力图卡常显，标题只留卡内一份。
 * 不再套外层折叠标题行，避免「饮食 · 近 30 天」重复出现且带收起/展开。
 */
class ProgressDietHeatmapTitleTest {

    private fun sourceOf(relative: String): String {
        var dir = java.io.File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = java.io.File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: throw AssertionError("找不到 $relative")
        }
        throw AssertionError("向上 6 层仍找不到 $relative")
    }

    @Test
    fun dietHeatmapRendersDirectlyWithoutCollapseRowOrDuplicateTitle() {
        val renderer = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/progress/ProgressCardRenderer.kt"
        )
        val block = renderer
            .substringAfter("ProgressCardCatalog.DIET_HEATMAP")
            .substringBefore("ProgressCardCatalog.MEASURE")
        assertTrue(
            "饮食热力图应直接常显",
            block.contains("DietHeatmapCard(") &&
                block.contains("logs = data.foodMonth") &&
                block.contains("dailyGoal = data.dailyKcalGoal")
        )
        assertFalse("不应再有收起/展开折叠行", block.contains("收起") || block.contains("展开"))
        assertFalse("渲染器不应再重复卡内标题", block.contains("饮食 · 近 30 天"))

        val chartCards = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/ProgressChartCards.kt"
        )
        assertEquals(
            "标题只保留热力图卡内一份",
            1,
            chartCards.split("s(\"饮食 · 近 30 天\")").size - 1
        )
    }
}
