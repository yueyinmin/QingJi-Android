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
import com.qingji.app.domain.MealRules
import com.qingji.app.ui.components.MealSelector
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
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.i18n.sNow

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
    val cardKey = "${proposal.id}:${proposal.updatedAt}"
    val initial = remember(cardKey) { runCatching { JSONObject(proposal.afterJson) }.getOrNull() ?: JSONObject() }
    val baseGrams = initial.optDouble("grams", 0.0).takeIf { it > 0 } ?: 1.0
    val baseKcal = initial.optDouble("kcal", 0.0)
    val baseProtein = initial.optDouble("proteinG", 0.0)
    val baseCarb = initial.optDouble("carbG", 0.0)
    val baseFat = initial.optDouble("fatG", 0.0)

    var name by remember(cardKey) { mutableStateOf(initial.optString("foodName").ifBlank { sNow("未命名食物") }) }
    var gramsText by remember(cardKey) {
        mutableStateOf(if (baseGrams % 1.0 == 0.0) baseGrams.toInt().toString() else baseGrams.toString())
    }
    var mealType by remember(cardKey) {
        mutableStateOf(initial.optString("mealType").takeIf { MealRules.isValid(it) } ?: MealRules.LUNCH)
    }
    var error by remember(cardKey) { mutableStateOf<String?>(null) }
    var confirming by remember(cardKey) { mutableStateOf(false) }
    val executed = proposal.status == com.qingji.app.ai.proposal.ProposalStatus.EXECUTED
    // 只有 PENDING 能确认/忽略（与饮水等业务卡同一口径）。已忽略等终态若还留着按钮，
    // 点确认会被状态机挡回且 updatedAt 不变，本地 confirming 永远不复位，卡死在「正在保存…」。
    val decidable = ProposalUiRules.canDecide(proposal.status)
    // 保存中由 busy 派生，不靠本地 latch：busy 结束（成功/失败/被挡回）按钮立刻恢复。
    val saving = confirming && busy

    val grams = gramsText.toDoubleOrNull()
    val ratio = if (grams != null && grams > 0) grams / baseGrams else 1.0
    val kcal = baseKcal * ratio
    val protein = baseProtein * ratio
    val carb = baseCarb * ratio
    val fat = baseFat * ratio
    val source = initial.optString("nutritionSource").ifBlank { "estimate" }

    fun buildAfterJson(): String? {
        val json = buildFoodLogAfterJson(initial, name, grams, mealType)
        if (json == null) {
            error = when {
                name.isBlank() -> sNow("食物名称不能为空")
                !MealRules.isValid(mealType) -> sNow("餐次不正确")
                else -> sNow("份量必须大于 0")
            }
        }
        return json
    }

    SectionCard(modifier = modifier.padding(vertical = 4.dp), contentPadding = 14.dp) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                com.qingji.app.ui.components.QingJiLeafMark(modifier = Modifier.width(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (executed) s("已入账") else s("待入账凭证"), fontSize = 11.sp, color = QingJiGreenDark,
                    modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(QingJiGreenLight).padding(horizontal = 8.dp, vertical = 2.dp))
                Spacer(Modifier.width(8.dp))
                Text(s(ProposalUiRules.label(proposal.status)), fontSize = 11.sp, color = TextSecondary)
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val cardImage = initial.optString("imagePath").takeIf { it.isNotBlank() && java.io.File(it).exists() }
                if (cardImage != null) {
                    coil.compose.AsyncImage(
                        model = java.io.File(cardImage),
                        contentDescription = s("识别照片"),
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        modifier = Modifier.width(56.dp).height(56.dp).clip(RoundedCornerShape(12.dp))
                    )
                    Spacer(Modifier.width(10.dp))
                }
                Text(payload.title.ifBlank { s("饮食记录候选") }, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            com.qingji.app.ui.components.LedgerDashedDivider()
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(s("食物名称")) }, singleLine = true,
                modifier = Modifier.fillMaxWidth(), enabled = !busy && decidable)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(value = gramsText, onValueChange = { gramsText = it }, label = { Text(s("份量（g）")) }, singleLine = true,
                    modifier = Modifier.weight(1f), enabled = !busy && decidable)
                Spacer(Modifier.width(8.dp))
                Text(initial.optString("date").ifBlank { s("日期待确认") },
                    fontSize = 11.sp, color = TextSecondary)
            }
            Spacer(Modifier.height(8.dp))
            // P1-6：餐次确认前可改（克数此前已可改）；只写回 afterJson 既有字段
            if (!decidable) {
                Text(s("餐次：") + s(MealRules.label(mealType)), fontSize = 12.sp, color = TextSecondary)
            } else {
                MealSelector(selected = mealType, onSelect = { mealType = it })
            }
            Spacer(Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                MacroValue(s("热量"), kcal.toInt().toString(), "kcal", TextPrimary, Modifier.weight(1f))
                MacroValue(s("蛋白"), protein.toInt().toString(), "g", MacroProtein, Modifier.weight(1f))
                MacroValue(s("碳水"), carb.toInt().toString(), "g", MacroCarb, Modifier.weight(1f))
                MacroValue(s("脂肪"), fat.toInt().toString(), "g", MacroFat, Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Text(if (source.equals("catalog", true)) s("本地食物库数据") else s("AI 估算 · 可在确认前修改份量"), fontSize = 11.sp, color = TextSecondary)
            // P1-6：默认/缺失填充的字段卡面明示待核对，不能让用户误以为是模型真实估算。
            val defaultedLabels = defaultedFieldLabels(initial)
            if (decidable && defaultedLabels.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    s("待核对：") + defaultedLabels.joinToString("、") { sNow(it) } +
                        s("为默认/缺失估算，确认前请核对"),
                    fontSize = 11.sp, color = androidx.compose.ui.graphics.Color(0xFFB7791F)
                )
            }
            error?.let { Text(it, fontSize = 11.sp, color = androidx.compose.ui.graphics.Color(0xFFD64545)) }
            Spacer(Modifier.height(10.dp))
            if (executed) {
                Text(s("✓ 已记录到") + s(MealRules.label(mealType)) + s("，可在首页查看"), fontSize = 12.sp, color = QingJiGreenDark)
            } else if (!decidable) {
                Text(
                    s(ProposalUiRules.label(proposal.status)) + s("，这张卡不再记录；想记的话重新跟管家说一句"),
                    fontSize = 12.sp, color = TextSecondary
                )
            } else {
                PrimaryButton(text = if (saving) s("正在保存…") else s("确认记录"), enabled = !busy, onClick = {
                    val json = buildAfterJson() ?: return@PrimaryButton
                    confirming = true
                    onEditAndConfirm(json)
                })
                Spacer(Modifier.height(6.dp))
                SecondaryButton(text = s("忽略"), enabled = !busy, onClick = onIgnore)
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

/**
 * P1-6 纯函数：afterJson.defaultedFields → 卡面中文标签（去重、保序、未知字段透传）。
 * 旧提案无该字段时返回空，不误报。
 */
internal fun defaultedFieldLabels(initial: JSONObject): List<String> {
    val arr = initial.optJSONArray("defaultedFields") ?: return emptyList()
    val labels = linkedSetOf<String>()
    for (i in 0 until arr.length()) {
        val field = arr.optString(i).trim()
        if (field.isBlank()) continue
        labels += com.qingji.app.domain.ai.AiActionCardGenerator.defaultedFieldLabel(field)
    }
    return labels.toList()
}

/**
 * P1-6 纯函数：把用户在候选卡上改的名称/克数/餐次写回 afterJson。
 * 营养按克数比例本地重算；未编辑字段（date/time 等）原样保留。
 * 非法输入返回 null。AI 写入权限不变：仍须用户确认、走 PENDING 提案执行。
 */
internal fun buildFoodLogAfterJson(
    initial: JSONObject, name: String, grams: Double?, mealType: String
): String? {
    if (name.isBlank() || !MealRules.isValid(mealType)) return null
    val g = grams ?: return null
    if (g <= 0 || !g.isFinite()) return null
    val baseGrams = initial.optDouble("grams", 0.0).takeIf { it > 0 } ?: 1.0
    val ratio = g / baseGrams
    // W7：标记用户手动改过的字段。确认落库时这些字段（含按克数比例
    // 重算的营养）保留用户值，不再被本地库匹配静默覆盖成另一套数。
    val edited = buildList {
        if (name.trim() != initial.optString("foodName").trim()) add("foodName")
        if (kotlin.math.abs(g - baseGrams) > 0.001) add("grams")
        if (mealType != initial.optString("mealType")) add("mealType")
    }
    return JSONObject(initial.toString()).apply {
        if (edited.isNotEmpty()) {
            put("userEditedFields", org.json.JSONArray(edited))
        }
        put("foodName", name.trim())
        put("mealType", mealType)
        put("grams", g)
        put("kcal", round1(initial.optDouble("kcal", 0.0) * ratio))
        put("proteinG", round1(initial.optDouble("proteinG", 0.0) * ratio))
        put("carbG", round1(initial.optDouble("carbG", 0.0) * ratio))
        put("fatG", round1(initial.optDouble("fatG", 0.0) * ratio))
        if (!has("nutritionSource")) put("nutritionSource", "estimate")
    }.toString()
}
