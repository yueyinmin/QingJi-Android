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
 * 单条食物营养一行（2026-12-20 mulin 改定，替代 12-16 两行排法）：
 * 克数不再孤零零单独一行，按行业份量标注习惯写成「这一份共 X 克」
 * 打头、三大营养跟在后面同一行，读起来是一句话：
 * 这一份共 300 克 · 蛋白 7g · 碳水 77g · 脂肪 0g。
 * 大字档允许换行（maxLines=2），不硬溢出盖右侧千卡。
 * 首页餐食行与餐食详情共用，改一处两处一致。
 */
@Composable
fun FoodMacroLines(grams: Double, protein: Double, carb: Double, fat: Double) {
    val portion = if (grams > 0) {
        s("这一份共 ") + "${grams.toInt()}" + s(" 克")
    } else {
        s("份量未知")
    }
    val macros = if (protein == 0.0 && carb == 0.0 && fat == 0.0) {
        s("营养未填")
    } else {
        s("蛋白 ") + "${protein.toInt()}g" +
            s(" · 碳水 ") + "${carb.toInt()}g" +
            s(" · 脂肪 ") + "${fat.toInt()}g"
    }
    Text(
        text = portion + s(" · ") + macros,
        fontSize = 11.sp,
        color = TextSecondary,
        maxLines = 2
    )
}
