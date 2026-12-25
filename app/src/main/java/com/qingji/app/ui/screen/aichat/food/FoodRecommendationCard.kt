package com.qingji.app.ui.screen.aichat.food

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.data.ai.rich.AiFoodRecommendationItem
import com.qingji.app.data.ai.rich.AiFoodRecommendationPayload
import com.qingji.app.ui.components.MealSelector
import com.qingji.app.ui.components.PrimaryButton
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.i18n.s

/** AI 管家里的结构化食物推荐卡：只展示真实候选数据，点击后走正式确认保存链路。 */
@Composable
fun FoodRecommendationCard(
    payload: AiFoodRecommendationPayload,
    onRecord: (String, String, List<AiFoodRecommendationItem>) -> Unit,
    modifier: Modifier = Modifier
) {
    var mealType by remember(payload.dataDate) {
        mutableStateOf(payload.items.firstOrNull()?.suggestedMeal?.takeIf { it.isNotBlank() } ?: "snack")
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CardWhite)
            .padding(14.dp)
    ) {
        Text(payload.title.ifBlank { s("按今天缺口推荐") }, fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold, color = TextPrimary)
        if (payload.reason.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(payload.reason, fontSize = 11.sp, color = TextSecondary)
        }
        Spacer(Modifier.height(10.dp))
        payload.items.forEach { item ->
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    Text(item.name, fontSize = 13.sp, color = TextPrimary, modifier = Modifier.weight(1f))
                    Text("" + (item.kcal.toInt()) + s(" 千卡"), fontSize = 12.sp, color = TextSecondary)
                }
                Text("" + (item.grams.toInt()) + s("g · 蛋白 ") + (com.qingji.app.ui.components.formatMacroGrams(item.proteinG)) + s("g · 碳水 ") + (com.qingji.app.ui.components.formatMacroGrams(item.carbG)) + s("g · 脂肪 ") + (com.qingji.app.ui.components.formatMacroGrams(item.fatG)) + "g",
                    fontSize = 11.sp, color = TextSecondary)
                if (item.reason.isNotBlank()) Text(item.reason, fontSize = 11.sp, color = TextSecondary)
                if (item.estimated) Text(s("估算值，请在确认页核对"), fontSize = 10.sp, color = TextSecondary)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(s("记录到"), fontSize = 12.sp, color = TextSecondary)
        Spacer(Modifier.height(4.dp))
        MealSelector(selected = mealType, onSelect = { mealType = it })
        Spacer(Modifier.height(8.dp))
        PrimaryButton(
            text = s("加入这一餐"),
            enabled = payload.items.isNotEmpty(),
            onClick = { onRecord(payload.dataDate, mealType, payload.items) }
        )
    }
}
