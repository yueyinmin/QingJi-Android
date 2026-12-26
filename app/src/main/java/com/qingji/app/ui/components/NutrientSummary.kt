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

/** 首页汇总克数：四舍五入取整不带小数（2026-12-26 mulin 定）；
 * 非零小于 1 不显 0，调用方显「约 1」（见 HomeCards NutrientColumn）。
 * 详情等处仍用 formatMacroGrams 保留一位小数。 */
fun formatHomeMacroGrams(value: Double): String {
    if (value <= 0.0) return "0"
    if (value < 1.0) return "1"
    return kotlin.math.round(value).toInt().toString()
}

/** 营养素克数：保留一位小数（13.5 不截成 13，0.4 不截成 0），整数去尾零，极小非零显 <0.1。 */
fun formatMacroGrams(value: Double): String {
    if (value <= 0.0) return "0"
    if (value < 0.05) return "<0.1"
    val s = String.format(java.util.Locale.US, "%.1f", value)
    return if (s.endsWith(".0")) s.dropLast(2) else s
}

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
            Text(formatMacroGrams(grams), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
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
 * 单条食物营养两行（2026-12-21 mulin 验收 55 改定）：
 * 第一行三大营养素一行，第二行克数「这一份共 X 克」。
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
        s("蛋白 ") + "${formatMacroGrams(protein)}g" +
            s(" · 碳水 ") + "${formatMacroGrams(carb)}g" +
            s(" · 脂肪 ") + "${formatMacroGrams(fat)}g"
    }
    Column {
        // 营养行允许换行：旧 maxLines=1 窄行里末尾脂肪被截断看不到
        // （2026-12-26 mulin 详情页反馈），蛋白/碳水/脂肪必须全显。
        Text(text = macros, fontSize = 11.sp, color = TextSecondary, maxLines = 2)
        Text(text = portion, fontSize = 11.sp, color = TextSecondary, maxLines = 1)
    }
}
