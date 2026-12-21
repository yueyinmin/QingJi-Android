package com.qingji.app.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * 精致细线 chevron（2026-12-21 mulin：日期旁的粗 V 太丑）。
 * 圆头描边、两臂带弧度感，全应用下拉/展开箭头共用，不再用
 * Material Filled KeyboardArrowDown 的粗重 V，也不写 ⌄ 字符。
 */
@Composable
fun QingJiChevronDown(
    tint: Color,
    modifier: Modifier = Modifier,
    contentDescription: String? = null
) {
    Canvas(
        modifier = modifier.semantics {
            if (contentDescription != null) this.contentDescription = contentDescription
        }
    ) {
        val stroke = 1.8.dp.toPx()
        val w = size.width; val h = size.height
        val left = Offset(w * 0.22f, h * 0.36f)
        val mid = Offset(w * 0.5f, h * 0.64f)
        val right = Offset(w * 0.78f, h * 0.36f)
        drawLine(tint, left, mid, stroke, StrokeCap.Round)
        drawLine(tint, mid, right, stroke, StrokeCap.Round)
    }
}
