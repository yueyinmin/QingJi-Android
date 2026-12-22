package com.qingji.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 生理周期真机反馈四处：
 * 引导出血/感受芯片长得像按钮就必须能点；上次经期开始日要能点开月历选，
 * 不能只有 -7/-1/+1/+7 微调；月历选中是对应阶段色圆角方块、未选中是虚线圆（跟首页日期条一致）；出血/感受芯片等宽三列对齐，不按内容宽度错位。
 */
class CycleGuideInteractionTest {

    private fun sourceOf(relative: String): String {
        var dir = java.io.File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = java.io.File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: throw AssertionError("找不到 $relative")
        }
        throw AssertionError("向上 6 层仍找不到 $relative")
    }

    private val cycle by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/screen/cycle/CycleScreen.kt")
    }

    @Test
    fun guideFlowAndFeelingChipsAreClickable() {
        val guide = cycle.substringAfter("记录出血与感受").substringBefore("了解周期规律")
        assertFalse("引导芯片不能是空回调", guide.contains("selected = setOf(2)) {}"))
        assertTrue("出血单选应回写状态", guide.contains("guideFlow = it"))
        assertTrue("感受多选应回写状态", guide.contains("guideFeelings"))
    }

    @Test
    fun lastPeriodStartOpensCalendarPicker() {
        assertTrue("日期应可点开月历", cycle.contains("showDatePicker = true"))
        assertTrue("复用首页月历选日组件", cycle.contains("MonthPickerSheet("))
        assertTrue("点选日期文案", cycle.contains("点选日期"))
    }

    @Test
    fun selectedDayIsRoundedSquareAndChipsAreEqualGrid() {
        val cell = cycle.substringAfter("private fun CycleDayCell")
            .substringBefore("private fun CycleAnalysisTab")
        assertTrue(
            "选中应变圆角方形",
            cell.contains("if (selected) RoundedCornerShape(12.dp) else CircleShape")
        )
        assertTrue(
            "选中应是对应阶段色块",
            cell.contains("selected -> blockColor")
        )
        assertTrue(
            "未选中应是虚线圆，跟首页日期条一致",
            cell.contains("PathEffect.dashPathEffect")
        )
        assertTrue(
            "经期应靠底部小点区分实际/预测（B 版，与首页月历一致）",
            cell.contains("CyclePeriodDot(periodMark")
        )
        assertFalse(
            "实际经期不应再靠更粗虚线区分",
            cell.contains("if (actual) 2.dp")
        )
        assertFalse(
            "未选中不应再是实线空心圈边框",
            cell.contains(".border(")
        )
        assertFalse("今日小字不应再塞进格子挤日期", cell.contains("s(\"今日\")"))
        val chipRow = cycle.substringAfter("private fun ChipRow")
            .substringBefore("private fun CycleCalendarTab")
        assertTrue("芯片应等宽网格", chipRow.contains("Modifier.weight(1f).height(38.dp)"))
    }
}
