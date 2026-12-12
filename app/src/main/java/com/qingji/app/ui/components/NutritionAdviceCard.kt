package com.qingji.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.domain.BalanceAdvice
import com.qingji.app.domain.RecommendedFood
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.Dimens
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.TextSizes
import com.qingji.app.ui.i18n.s

/** 一天饮食结束后的营养建议 + 推荐食物卡（本地规则，不写 food_log）。 */
@Composable
fun NutritionAdviceCard(
    advice: BalanceAdvice,
    onAddFood: (RecommendedFood) -> Unit,
    onOpenAi: () -> Unit = {}
) {
    if (!advice.visible) return
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(QingJiGreenLight),
                contentAlignment = Alignment.Center
            ) {
                Text(s("衡"), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = QingJiGreenDark)
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = advice.headline,
                fontSize = TextSizes.CardTitle,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(advice.detail, fontSize = TextSizes.Body, color = TextSecondary)

        if (advice.gaps.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = advice.gaps.joinToString("  ·  ") { gap ->
                    val current = if (gap.unit == "千卡") gap.current.toInt() else gap.current.toInt()
                    "${gap.label} ${current}/${gap.goal.toInt()}${gap.unit}"
                },
                fontSize = TextSizes.Tiny,
                color = TextSecondary
            )
        }

        if (advice.recommended.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                advice.recommended.forEach { food ->
                    NutritionFoodChip(food = food, onAdd = { onAddFood(food) })
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = s("让管家展开说说 ›"),
            fontSize = TextSizes.Caption,
            color = QingJiGreenDark,
            modifier = Modifier.clickable { onOpenAi() }
        )
    }
}

@Composable
private fun NutritionFoodChip(food: RecommendedFood, onAdd: () -> Unit) {
    Column(
        modifier = Modifier
            .width(132.dp)
            .clip(RoundedCornerShape(Dimens.ItemCorner))
            .background(CardWhite)
            .padding(10.dp)
    ) {
        Text(
            text = food.name,
            fontSize = TextSizes.Body,
            fontWeight = FontWeight.Medium,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = (food.servingGrams.toInt()).toString() + "g · " + ((food.kcalPer100g * food.servingGrams / 100).toInt()).toString() + s(" 千卡"),
            fontSize = TextSizes.Tiny,
            color = TextSecondary
        )
        Text(
            text = food.reason,
            fontSize = TextSizes.Tiny,
            color = TextSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(8.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(QingJiGreen)
                .clickable { onAdd() }
                .padding(vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(s("加入食物库"), fontSize = TextSizes.Tiny, color = CardWhite)
        }
    }
}
