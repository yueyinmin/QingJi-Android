package com.qingji.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

/** 大字版列数：正常字号不变，大字收列，特大字两列。 */
class AdaptiveLayoutTest {
    @Test fun normalFontKeepsColumns() {
        assertEquals(4, adaptiveColumns(1.0f, 4, 3, 2))
        assertEquals(5, adaptiveColumns(1.1f, 5, 5, 3))
    }
    @Test fun largeFontReducesColumns() {
        assertEquals(3, adaptiveColumns(1.2f, 4, 3, 2))
    }
    @Test fun appFontScaleStepsTriggerAdaptation() {
        // 轻记字号档正好 1.15/1.3，阈值用 > 时两档永远不触发自适应
        assertEquals(3, adaptiveColumns(1.15f, 4, 3, 2))
        assertEquals(2, adaptiveColumns(1.3f, 4, 3, 2))
        assertEquals(4, adaptiveColumns(1.0f, 4, 3, 2))
    }
    @Test fun hugeFontTwoColumns() {
        assertEquals(2, adaptiveColumns(1.6f, 4, 3, 2))
        assertEquals(3, adaptiveColumns(1.6f, 5, 5, 3))
    }

    // 2026-12-26 mulin 截图：目标与热量算法四胶囊正常字号被截断。
    // 容器宽取 360dp 屏减页边距与卡内边距后的约 296dp。
    @Test fun longAlgorithmLabelsWrapToTwoByTwo() {
        val zh = listOf("固定缺口/盈余", "按目标时长", "按每周速度", "自定义")
            .maxOf { estimateChoiceCellWidthDp(it) }
        assertEquals(2, choiceRowColumns(4, 296f, zh))
        val en = listOf("Fixed gap", "By timeframe", "Weekly pace", "Custom")
            .maxOf { estimateChoiceCellWidthDp(it) }
        assertEquals(2, choiceRowColumns(4, 296f, en))
    }

    @Test fun weeklyPaceLabelsWrapWhenTooNarrow() {
        // 每周减多少四档：中文 0.25 kg/周、英文 0.25 kg/week 都放不下一行
        assertEquals(
            2,
            choiceRowColumns(4, 296f, estimateChoiceCellWidthDp("0.25 kg/周"))
        )
        assertEquals(
            2,
            choiceRowColumns(4, 296f, estimateChoiceCellWidthDp("0.25 kg/week"))
        )
        // 宽屏（412dp，容器约 348dp）中文四档一行放得下，不误换行
        assertEquals(
            4,
            choiceRowColumns(4, 348f, estimateChoiceCellWidthDp("0.25 kg/周"))
        )
    }

    @Test fun shortLabelsStayOneRow() {
        // 目标模式三档、餐次中文四档、计划单位两档形态不变
        assertEquals(
            3,
            choiceRowColumns(3, 296f, estimateChoiceCellWidthDp("减脂"))
        )
        assertEquals(
            3,
            choiceRowColumns(3, 296f, estimateChoiceCellWidthDp("Gain"))
        )
        assertEquals(
            4,
            choiceRowColumns(4, 296f, estimateChoiceCellWidthDp("早餐"))
        )
        // 英文 Breakfast 窄屏放不下一行，2x2 全显；宽屏仍一行
        assertEquals(
            2,
            choiceRowColumns(4, 296f, estimateChoiceCellWidthDp("Breakfast"))
        )
        assertEquals(
            4,
            choiceRowColumns(4, 348f, estimateChoiceCellWidthDp("Breakfast"))
        )
        assertEquals(
            2,
            choiceRowColumns(2, 144f, estimateChoiceCellWidthDp("Months"))
        )
    }

    @Test fun largeFontStillCapsColumns() {
        // 大字/特大字不因估宽反弹回更多列
        val zh = estimateChoiceCellWidthDp("固定缺口/盈余", fontScale = 1.2f)
        assertEquals(2, choiceRowColumns(4, 296f, zh, fontScale = 1.2f))
        val huge = estimateChoiceCellWidthDp("固定缺口/盈余", fontScale = 1.6f)
        assertEquals(2, choiceRowColumns(4, 296f, huge, fontScale = 1.6f))
    }
}
