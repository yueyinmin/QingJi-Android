package com.qingji.app.ui.screen.aichat.action

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.ai.proposal.ProposalUiRules
import com.qingji.app.data.ai.rich.AiActionCardPayload
import com.qingji.app.data.local.ai.AiProposalEntity
import com.qingji.app.ui.components.PrimaryButton
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.components.SecondaryButton
import com.qingji.app.ui.theme.MacroCarb
import com.qingji.app.ui.theme.MacroFat
import com.qingji.app.ui.theme.MacroProtein
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import org.json.JSONObject
import kotlin.math.max

/**
 * V4.0：FOOD_LOG_ADD 专用候选卡。
 * 只展示用户关心的业务字段；克数在本地重算营养，确认前写入 Proposal.afterJson。
 */
@Composable
fun FoodLogActionCard(
    payload: AiActionCardPayload,
    proposal: AiProposalEntity,
    busy: Boolean,
    onConfirm: () -> Unit,
    onIgnore: () -> Unit,
    onEditAndConfirm: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val initial = remember(proposal.id) { runCatching { JSONObject(proposal.afterJson) }.getOrNull() ?: JSONObject() }
    val baseGrams = initial.optDouble("grams", 0.0).takeIf { it > 0 } ?: 1.0
    val baseKcal = initial.optDouble("kcal", 0.0)
    val baseProtein = initial.optDouble("proteinG", 0.0)
    val baseCarb = initial.optDouble("carbG", 0.0)
    val baseFat = initial.optDouble("fatG", 0.0)

    var name by remember(proposal.id) { mutableStateOf(initial.optString("foodName").ifBlank { "未命名食物" }) }
    var gramsText by remember(proposal.id) { mutableStateOf(baseGrams.toInt().toString()) }
    var error by remember(proposal.id) { mutableStateOf<String?>(null) }
    var confirming by remember(proposal.id) { mutableStateOf(false) }
    val executed = proposal.status == com.qingji.app.ai.proposal.ProposalStatus.EXECUTED

    val grams = gramsText.toDoubleOrNull()
    val ratio = if (grams != null && grams > 0) grams / baseGrams else 1.0
    val kcal = baseKcal * ratio
    val protein = baseProtein * ratio
    val carb = baseCarb * ratio
    val fat = baseFat * ratio
    val source = initial.optString("nutritionSource").ifBlank { "estimate" }

    fun buildAfterJson(): String? {
        val g = grams
        if (g == null || g <= 0 || !g.isFinite()) {
            error = "份量必须大于 0"
            return null
        }
        if (name.isBlank()) {
            error = "食物名称不能为空"
            return null
        }
        return JSONObject(initial.toString()).apply {
            put("foodName", name.trim())
            put("grams", g)
            put("kcal", round1(kcal))
            put("proteinG", round1(protein))
            put("carbG", round1(carb))
            put("fatG", round1(fat))
            put("nutritionSource", source)
        }.toString()
    }

    SectionCard(modifier = modifier.padding(vertical = 4.dp), contentPadding = 14.dp) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("饮食记录", fontSize = 11.sp, color = QingJiGreenDark,
                    modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(QingJiGreenLight).padding(horizontal = 8.dp, vertical = 2.dp))
                Spacer(Modifier.width(8.dp))
                Text(ProposalUiRules.label(proposal.status), fontSize = 11.sp, color = TextSecondary)
            }
            Spacer(Modifier.height(10.dp))
            Text(payload.title.ifBlank { "饮食记录候选" }, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("食物名称") }, singleLine = true,
                modifier = Modifier.fillMaxWidth(), enabled = !busy)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(value = gramsText, onValueChange = { gramsText = it }, label = { Text("份量（g）") }, singleLine = true,
                    modifier = Modifier.weight(1f), enabled = !busy)
                Spacer(Modifier.width(8.dp))
                Text("${initial.optString("mealType").ifBlank { "待确认" }}\n${initial.optString("date").ifBlank { "日期待确认" }}",
                    fontSize = 11.sp, color = TextSecondary)
            }
            Spacer(Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                MacroValue("热量", kcal.toInt().toString(), "kcal", TextPrimary, Modifier.weight(1f))
                MacroValue("蛋白", protein.toInt().toString(), "g", MacroProtein, Modifier.weight(1f))
                MacroValue("碳水", carb.toInt().toString(), "g", MacroCarb, Modifier.weight(1f))
                MacroValue("脂肪", fat.toInt().toString(), "g", MacroFat, Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Text(if (source.equals("catalog", true)) "本地食物库数据" else "AI 估算 · 可在确认前修改份量", fontSize = 11.sp, color = TextSecondary)
            error?.let { Text(it, fontSize = 11.sp, color = androidx.compose.ui.graphics.Color(0xFFD64545)) }
            Spacer(Modifier.height(10.dp))
            if (executed) {
                Text("✓ 已记录到${initial.optString("mealType").ifBlank { "对应餐次" }}，可在首页查看", fontSize = 12.sp, color = QingJiGreenDark)
            } else {
                PrimaryButton(text = if (confirming) "正在保存…" else "确认记录", enabled = !busy && !confirming, onClick = {
                    val json = buildAfterJson() ?: return@PrimaryButton
                    confirming = true
                    onEditAndConfirm(json)
                })
                Spacer(Modifier.height(6.dp))
                SecondaryButton(text = "忽略", enabled = !busy && !confirming, onClick = onIgnore)
            }
        }
    }
}

@Composable
private fun MacroValue(label: String, value: String, unit: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    Column(modifier = modifier) {
        Text(label, fontSize = 10.sp, color = TextSecondary)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = color)
            Spacer(Modifier.width(2.dp))
            Text(unit, fontSize = 10.sp, color = TextSecondary)
        }
    }
}

private fun round1(v: Double): Double = Math.round(max(0.0, v) * 10) / 10.0
