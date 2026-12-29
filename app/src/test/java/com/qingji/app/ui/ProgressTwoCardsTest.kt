package com.qingji.app.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 进展两卡：围度空态折叠单行、周期对比短标签固定列。 */
class ProgressTwoCardsTest {

    private fun src(path: String): String = listOf(
        File("app/src/main/java/$path"),
        File("src/main/java/$path")
    ).first { it.exists() }.readText()

    @Test
    fun measureEmptyStateFoldsToSingleRow() {
        val renderer = src("com/qingji/app/ui/screen/progress/ProgressCardRenderer.kt")
        assertTrue(renderer.contains("hasMeasurementOrPhoto"))
        assertTrue(renderer.contains("rememberSaveable(cardId)"))
        assertTrue(renderer.contains("围度与进度照片·暂无记录"))
        // 卡 ID 与回调不变
        assertTrue(renderer.contains("ProgressCardCatalog.MEASURE"))
        assertTrue(renderer.contains("actions.onAddMeasure"))
    }

    @Test
    fun periodCompareUsesShortLabelsAndFixedColumns() {
        val card = src("com/qingji/app/ui/screen/progress/PeriodComparisonCard.kt")
        assertTrue(card.contains("label = s(\"日均摄入\")"))
        assertTrue(card.contains("hint = s(\"记录日\")"))
        assertTrue(card.contains("TextOverflow.Ellipsis"))
        assertTrue(card.contains("width(72.dp)"))
        assertTrue(card.contains("width(88.dp)"))
        assertTrue(card.contains("width(84.dp)"))
    }
}
