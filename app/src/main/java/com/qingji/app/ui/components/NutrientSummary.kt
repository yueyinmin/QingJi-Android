package com.qingji.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.qingji.app.ui.theme.MacroCarb
import com.qingji.app.ui.theme.MacroFat
import com.qingji.app.ui.theme.MacroProtein
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.i18n.s

/**
 * V4.0：单餐摄入营养素三列展示。
 * 与首页视觉一致，但语义是「本餐摄入」，不显示每日目标或完成百分比。
 */
@Composable
fun MealMacroSummary(protein: Double, carb: Double, fat: Double, modifier: Modifier = Modifier) {
    val total = (protein * 4 + carb * 4 + fat * 9).takeIf { it > 0 } ?: 1.0
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        MacroColumn(s("蛋白质"), protein, protein * 4 / total, MacroProtein, Modifier.weight(1f))
        MacroColumn(s("碳水"), carb, carb * 4 / total, MacroCarb, Modifier.weight(1f))
        MacroColumn(s("脂肪"), fat, fat * 9 / total, MacroFat, Modifier.weight(1f))
    }
}

@Composable
private fun MacroColumn(
    label: String,
    grams: Double,
    ratio: Double,
    color: androidx.compose.ui.graphics.Color,
    modifier: Modifier
) {
    Column(modifier = modifier) {
        Text(label, fontSize = 11.sp, color = TextSecondary)
        Spacer(Modifier.height(2.dp))
        Row(verticalAlignment = androidx.compose.ui.Alignment.Bottom) {
            Text(grams.toInt().toString(), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
            Spacer(Modifier.height(2.dp))
            Text("g", fontSize = 11.sp, color = TextSecondary)
        }
        Spacer(Modifier.height(4.dp))
        ThinProgressBar(progress = ratio.toFloat().coerceIn(0f, 1f), color = color, barHeight = 4.dp)
        Spacer(Modifier.height(3.dp))
        Text(s("本餐摄入"), fontSize = 10.sp, color = TextSecondary)
    }
}

/**
 * 单条食物营养两行（2026-12-16 mulin 确认）：三大营养固定一排完整显示，
 * 份量单独放下方。旧排法份量与三大营养挤同一行、右侧热量抢宽，脂肪被截成「脂…」。
 * 首页餐食行与餐食详情共用，改一处两处一致。
 */
@Composable
fun FoodMacroLines(grams: Double, protein: Double, carb: Double, fat: Double) {
    Column {
        Text(
            text = if (protein == 0.0 && carb == 0.0 && fat == 0.0) {
                s("营养未填")
            } else {
                s("蛋白 ") + "${protein.toInt()}g" +
                    s(" · 碳水 ") + "${carb.toInt()}g" +
                    s(" · 脂肪 ") + "${fat.toInt()}g"
            },
            fontSize = 11.sp,
            color = TextSecondary,
            // 大字版允许换行，不再 softWrap=false 硬溢出盖住右侧千卡
            maxLines = 2
        )
        Text(
            text = if (grams > 0) "${grams.toInt()} g" else s("份量未知"),
            fontSize = 11.sp,
            color = TextSecondary,
            maxLines = 1,
            softWrap = false
        )
    }
}
