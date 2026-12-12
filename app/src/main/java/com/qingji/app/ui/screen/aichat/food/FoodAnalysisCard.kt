package com.qingji.app.ui.screen.aichat.food

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.data.ai.rich.AiFoodAnalysisPayload
import com.qingji.app.data.ai.rich.AiFoodGoalSnapshot
import com.qingji.app.data.ai.rich.AiFoodTotalsSnapshot
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.WarnOrange
import kotlin.math.roundToInt
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.i18n.sNow

/**
 * AI 管家里的饮食分析卡。
 *
 * 所有数字都是数据层从本地 FoodLog / UserProfile 装配好的快照；
 * AI 文本只作为「解读」展示，不参与数字计算。无目标时显示空状态，不显示 0。
 */
@Composable
fun FoodAnalysisCard(
    payload: AiFoodAnalysisPayload,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CardWhite)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = s("饮食分析"),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = QingJiGreenDark,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(QingJiGreenLight)
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = payload.dataDate.ifBlank { s("本地数据") },
                fontSize = 11.sp,
                color = TextSecondary
            )
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = payload.title.ifBlank { s("饮食复盘") },
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextPrimary
        )
        if (payload.summary.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(text = payload.summary, fontSize = 12.sp, color = TextSecondary)
        }

        val totals = payload.totals
        if (totals != null && totals.itemCount > 0) {
            Spacer(Modifier.height(12.dp))
            TotalRow(totals)
            Spacer(Modifier.height(12.dp))
            GoalRows(totals, payload.goals)
        } else {
            Spacer(Modifier.height(10.dp))
            Text(
                text = s("暂无可分析的饮食记录"),
                fontSize = 12.sp,
                color = TextSecondary
            )
        }

        Spacer(Modifier.height(12.dp))
        MealSection(payload)

        if (payload.localAdviceTitle.isNotBlank()) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = s("本地建议 · ") + (payload.localAdviceTitle),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = QingJiGreenDark
            )
            if (payload.localAdviceDetail.isNotBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(text = payload.localAdviceDetail, fontSize = 12.sp, color = TextSecondary)
            }
            if (payload.recommendedFoods.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = s("可选：") + payload.recommendedFoods.joinToString("、"),
                    fontSize = 11.sp,
                    color = TextSecondary
                )
            }
        }

        if (payload.aiExplanation.isNotBlank()) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = s("AI 解读（仅供参考，不作为数字来源）"),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = QingJiGreenDark
            )
            Spacer(Modifier.height(3.dp))
            Text(text = payload.aiExplanation, fontSize = 12.sp, color = TextPrimary)
        }

        Spacer(Modifier.height(10.dp))
        Text(
            text = s("热量与营养数字均来自本地饮食记录；目标未设置时不做推断。"),
            fontSize = 10.sp,
            color = TextSecondary
        )
    }
}

@Composable
private fun TotalRow(totals: AiFoodTotalsSnapshot) {
    Row(modifier = Modifier.fillMaxWidth()) {
        TotalCell(s("热量"), fmt(totals.kcal), s("千卡"), Modifier.weight(1f))
        TotalCell(s("蛋白"), fmt(totals.proteinG), "g", Modifier.weight(1f))
        TotalCell(s("碳水"), fmt(totals.carbG), "g", Modifier.weight(1f))
        TotalCell(s("脂肪"), fmt(totals.fatG), "g", Modifier.weight(1f))
    }
}

@Composable
private fun TotalCell(label: String, value: String, unit: String, modifier: Modifier) {
    Column(modifier = modifier) {
        Text(text = label, fontSize = 10.sp, color = TextSecondary)
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextPrimary
        )
        Text(text = unit, fontSize = 10.sp, color = TextSecondary)
    }
}

@Composable
private fun GoalRows(totals: AiFoodTotalsSnapshot, goals: AiFoodGoalSnapshot?) {
    if (goals == null || (goals.kcal == null && goals.proteinG == null && goals.carbG == null && goals.fatG == null)) {
        Text(text = s("未设置营养目标，仅展示实际摄入"), fontSize = 11.sp, color = TextSecondary)
        return
    }
    Column {
        GoalBar(s("热量"), totals.kcal, goals.kcal, s("千卡"))
        GoalBar(s("蛋白"), totals.proteinG, goals.proteinG, "g")
        GoalBar(s("碳水"), totals.carbG, goals.carbG, "g")
        GoalBar(s("脂肪"), totals.fatG, goals.fatG, "g")
    }
}

@Composable
private fun GoalBar(label: String, actual: Double, goal: Double?, unit: String) {
    if (goal == null || goal <= 0.0) {
        Text(text = "" + (label) + s("：未设置目标"), fontSize = 11.sp, color = TextSecondary)
        return
    }
    val progress = (actual / goal).coerceIn(0.0, 1.0).toFloat()
    val percent = (actual / goal * 100).roundToInt()
    Spacer(Modifier.height(5.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "$label ${fmt(actual)}/${fmt(goal)} $unit（$percent%）",
            fontSize = 11.sp,
            color = if (actual > goal * 1.15) WarnOrange else TextSecondary,
            modifier = Modifier.weight(1f)
        )
    }
    LinearProgressIndicator(
        progress = { progress },
        modifier = Modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(RoundedCornerShape(999.dp)),
        color = QingJiGreenDark,
        trackColor = QingJiGreenLight
    )
}

@Composable
private fun MealSection(payload: AiFoodAnalysisPayload) {
    Text(
        text = s("餐次明细"),
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        color = TextPrimary
    )
    val filled = payload.meals.filter { it.itemCount > 0 }
    if (filled.isEmpty()) {
        Spacer(Modifier.height(4.dp))
        Text(text = s("暂无记录"), fontSize = 11.sp, color = TextSecondary)
        return
    }
    filled.forEach { meal ->
        Spacer(Modifier.height(7.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = meal.label.ifBlank { s("其他") },
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = TextPrimary,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "" + (fmt(meal.kcal)) + s(" 千卡 · ") + (meal.itemCount) + s(" 道"),
                fontSize = 11.sp,
                color = TextSecondary
            )
        }
        val foodLine = meal.foods.joinToString("、") { food ->
            val flag = if (food.lowConfidence) sNow("（待核对）") else ""
            "${food.name} ${fmt(food.grams)}g${flag}"
        }
        if (foodLine.isNotBlank()) {
            Text(text = foodLine, fontSize = 11.sp, color = TextSecondary)
        }
    }
}

private fun fmt(value: Double): String = if (value % 1.0 == 0.0) {
    value.toLong().toString()
} else {
    String.format(java.util.Locale.CHINA, "%.1f", value)
}
