package com.qingji.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.TextSecondary

/**
 * P2 界面特色化第一步：「本地生活账本 + 叶脉生长」装饰件。
 * 只用在首页 / AI 候选卡 / 底栏，不全局换肤：
 * - [LedgerDashedDivider] 账本凭证的虚线撕口；
 * - [LeafVeinMark] 叶片章：主脉 + 侧脉的小线条；
 * - [LedgerSectionLabel] 账本式小节标签（叶脉章 + 文字 + 虚线）。
 */

@Composable
fun LedgerDashedDivider(
    modifier: Modifier = Modifier,
    color: Color = QingJiGreen.copy(alpha = 0.35f)
) {
    Canvas(modifier = modifier.fillMaxWidth().height(1.dp)) {
        drawLine(
            color = color,
            start = Offset(0f, size.height / 2),
            end = Offset(size.width, size.height / 2),
            strokeWidth = size.height.coerceAtLeast(1f),
            cap = StrokeCap.Round,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
        )
    }
}

@Composable
fun LeafVeinMark(
    modifier: Modifier = Modifier,
    color: Color = QingJiGreenDark
) {
    Canvas(modifier = modifier.size(18.dp)) {
        val w = size.width
        val h = size.height
        // 主脉：左下到右上的斜线（叶尖方向）
        drawLine(color, Offset(w * 0.15f, h * 0.85f), Offset(w * 0.88f, h * 0.12f),
            strokeWidth = w * 0.09f, cap = StrokeCap.Round)
        // 侧脉：沿主脉三对短斜线
        listOf(0.32f, 0.52f, 0.70f).forEach { t ->
            val cx = w * (0.15f + 0.73f * t)
            val cy = h * (0.85f - 0.73f * t)
            drawLine(color, Offset(cx, cy), Offset(cx - w * 0.22f, cy - h * 0.10f),
                strokeWidth = w * 0.06f, cap = StrokeCap.Round)
            drawLine(color, Offset(cx, cy), Offset(cx + w * 0.10f, cy + h * 0.24f),
                strokeWidth = w * 0.06f, cap = StrokeCap.Round)
        }
    }
}

@Composable
fun LedgerSectionLabel(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LeafVeinMark()
        Spacer(Modifier.width(6.dp))
        Text(text, fontSize = 13.sp, color = TextSecondary)
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f)) { LedgerDashedDivider() }
    }
}
