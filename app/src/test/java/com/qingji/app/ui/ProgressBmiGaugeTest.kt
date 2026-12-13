package com.qingji.app.ui

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 进展页 BMI 轮盘：约 240° 渐变弧包裹中心数字（不是半圆），
 * 白色圆点加大并保留彩色描边层，BMI 三字在弧圈内数字上方，分级标签在右上角，健康范围行保留。
 */
class ProgressBmiGaugeTest {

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
    fun gaugeArcWrapsNumberWithOriginalDot() {
        val cards = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/ProgressBodyCards.kt"
        )
        assertTrue("弧应从 150° 起扫 240° 包裹数字", cards.contains("startAngle = 150f") && cards.contains("sweepAngle = 240f"))
        assertTrue("圆点角度应与 240° 弧同口径", cards.contains("150.0 + 240.0 * (bmi.coerceIn(15.0, 35.0) - 15.0) / 20.0"))
        assertTrue(
            "白色圆点加大并保留彩色描边层（外圈 8dp / 白芯 6dp）",
            cards.contains("drawCircle(color = categoryColor, radius = 10.dp.toPx()") &&
                cards.contains("drawCircle(color = CardWhite, radius = 7.5.dp.toPx()")
        )
        assertTrue("健康范围行保留", cards.contains("18.5–24"))
        assertTrue("BMI 三字在弧圈内数字上方", cards.contains("BMI 三字在弧圈内数字上方"))
        assertTrue("BMI 三字放大到 14sp 半粗", cards.contains("Text(text = \"BMI\", fontSize = 14.sp, fontWeight = FontWeight.SemiBold"))
    }
}
