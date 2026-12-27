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
import com.qingji.app.ui.theme.TextSecondary

/**
 * P2 界面特色化第一步：「本地生活账本 + 叶脉生长」装饰件。
 * 只用在首页 / AI 候选卡 / 底栏，不全局换肤：
 * - [LedgerDashedDivider] 账本凭证的虚线撕口；
 * - [QingJiLeafMark] 叶片章：复用软件图标同一套三层叶子（见 QingJiLeafLogo），
 *   不再用主脉 + 侧脉的抽象线条（mulin 2026-12-20 真机反馈太抽象）；
 * - [LedgerSectionLabel] 账本式小节标签（叶片章 + 文字 + 虚线）。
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
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()), 0f)
        )
    }
}

/**
 * 叶片章：软件图标同款三层叶子的小尺寸版。
 * 直接复用 [QingJiLeafLogo] 的路径与配色（与 ic_launcher_foreground.xml 同源），
 * zoom 放大到填满 18dp 画布，候选卡这种小尺寸下三层也分得清。
 */
@Composable
fun QingJiLeafMark(
    modifier: Modifier = Modifier
) {
    QingJiLeafLogo(modifier = modifier.size(18.dp), progress = 1f, zoom = 1.45f)
}

@Composable
fun LedgerSectionLabel(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        QingJiLeafMark()
        Spacer(Modifier.width(6.dp))
        Text(text, fontSize = 13.sp, color = TextSecondary)
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f)) { LedgerDashedDivider() }
    }
}
