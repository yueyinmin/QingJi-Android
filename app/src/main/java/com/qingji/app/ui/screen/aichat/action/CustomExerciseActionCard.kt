package com.qingji.app.ui.screen.aichat.action

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.ai.proposal.ProposalUiRules
import com.qingji.app.data.ai.rich.AiActionCardPayload
import com.qingji.app.data.local.ai.AiProposalEntity
import com.qingji.app.data.local.TrainingSeed
import com.qingji.app.domain.CardioInputMode
import com.qingji.app.domain.exercise.AerobicExerciseValidator
import com.qingji.app.domain.exercise.StrengthExerciseValidator
import com.qingji.app.ui.components.PrimaryButton
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.components.SecondaryButton
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import org.json.JSONObject
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.i18n.sNow

/** V2：AI 新增自定义动作候选卡。字段不完整时不能确认；补充后复用同一 Validator。 */
@Composable
fun CustomExerciseActionCard(
    payload: AiActionCardPayload,
    proposal: AiProposalEntity,
    busy: Boolean,
    onConfirm: () -> Unit,
    onEdit: (String) -> Unit,
    onEditAndConfirm: (String) -> Unit,
    onIgnore: () -> Unit,
    modifier: Modifier = Modifier
) {
    // 生命周期 V2：原候选卡被对话式补充后 afterJson/updatedAt 会变化，卡片必须重新回显。
    val cardKey = "${proposal.id}:${proposal.updatedAt}"
    val initial = remember(cardKey) { runCatching { JSONObject(proposal.afterJson) }.getOrNull() ?: JSONObject() }
    val isStrength = payload.actionType == "CUSTOM_STRENGTH_EXERCISE_ADD"
    var name by remember(cardKey) { mutableStateOf(initial.optString("name")) }
    var category by remember(cardKey) { mutableStateOf(initial.optString("category").ifBlank { TrainingSeed.CHEST }) }
    var muscles by remember(cardKey) { mutableStateOf(initial.optString("primaryMuscles")) }
    var equipment by remember(cardKey) { mutableStateOf(initial.optString("equipment")) }
    var steps by remember(cardKey) { mutableStateOf(initial.optString("steps")) }
    var mode by remember(cardKey) { mutableStateOf(AerobicExerciseValidator.normalizeMode(initial.optString("mode").ifBlank { null })) }
    var met by remember(cardKey) { mutableStateOf(initial.optString("met")) }
    val metIsSuggestion = runCatching { JSONObject(payload.payloadJson).optBoolean("metIsSuggestion") }.getOrDefault(false)

    val metCheck = AerobicExerciseValidator.validateMet(met)
    val validation = if (isStrength) {
        StrengthExerciseValidator.validate(name, category, muscles, equipment, steps)
    } else if (metCheck.error != null) {
        com.qingji.app.domain.exercise.ExerciseValidationResult(false, errors = listOf(metCheck.error!!))
    } else {
        AerobicExerciseValidator.validate(name, mode)
    }
    val executed = proposal.status == com.qingji.app.ai.proposal.ProposalStatus.EXECUTED
    // 与饮食候选卡同一口径：只有 PENDING 能确认/忽略，终态不留点了没反应的按钮。
    val decidable = ProposalUiRules.canDecide(proposal.status)

    fun buildJson(): String = JSONObject(initial.toString()).apply {
        put("name", name.trim())
        if (isStrength) {
            put("category", category)
            put("primaryMuscles", muscles.trim())
            put("equipment", equipment.trim())
            put("steps", steps.trim())
        } else {
            put("mode", mode)
            put("met", met.takeIf { it.isNotBlank() } ?: "")
        }
    }.toString()

    SectionCard(modifier = modifier.padding(vertical = 4.dp), contentPadding = 14.dp) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(if (isStrength) sNow("新增自定义力量动作") else sNow("新增自定义有氧运动"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
            Spacer(Modifier.height(4.dp))
            Text(s(ProposalUiRules.label(proposal.status)), fontSize = 11.sp, color = TextSecondary)
            Spacer(Modifier.height(8.dp))
            Text(sNow("添加目标：我的自定义动作库"), fontSize = 11.sp, color = TextSecondary)
            Spacer(Modifier.height(8.dp))

            Field(sNow("动作名称"), name) { name = it }
            if (isStrength) {
                Field(sNow("动作分类（chest/back/shoulders/arms/legs/core/mobility）"), category) { category = it }
                Field(sNow("主要肌群"), muscles) { muscles = it }
                Field(sNow("使用器械"), equipment) { equipment = it }
                Field(sNow("动作步骤（每行一步）"), steps) { steps = it }
            } else {
                Text(s("记录方式：") + s(CardioInputMode.modes().first { it.first == mode }.second), fontSize = 12.sp, color = TextPrimary)
                Spacer(Modifier.height(4.dp))
                Row {
                    CardioInputMode.modes().forEach { (key, label) ->
                        Text(label, fontSize = 12.sp, color = if (mode == key) QingJiGreenDark else TextSecondary,
                            modifier = Modifier.padding(end = 12.dp).clickableNoRipple { mode = key })
                    }
                }
                Spacer(Modifier.height(6.dp))
                Field(sNow("MET（可选，估算值需确认）"), met) { met = it }
                if (metIsSuggestion && met.isNotBlank()) {
                    Text(sNow("当前 MET 为 AI 建议值，非数据库权威数据，可修改或删除。"), fontSize = 10.sp, color = QingJiGreenDark)
                }
            }

            if (!validation.isValid) {
                Spacer(Modifier.height(8.dp))
                Text(s("还需要补充：") + (validation.missingFields + validation.errors).joinToString("、"), fontSize = 11.sp, color = androidx.compose.ui.graphics.Color(0xFFD64545))
            }

            Spacer(Modifier.height(10.dp))
            if (executed) {
                Text(s("✓ 已成功添加到我的自定义") + s(if (isStrength) "力量动作" else "有氧动作") + s("库"), fontSize = 12.sp, color = QingJiGreenDark)
            } else if (!decidable) {
                Text(
                    sNow(ProposalUiRules.label(proposal.status)) + sNow("，这张卡不再处理；想改的话重新跟管家说一句"),
                    fontSize = 12.sp, color = TextSecondary
                )
            } else {
                PrimaryButton(text = sNow("保存修改"), enabled = !busy && validation.isValid, onClick = { onEdit(buildJson()) })
                Spacer(Modifier.height(6.dp))
                PrimaryButton(text = sNow("确认添加"), enabled = !busy && validation.isValid, onClick = { onEditAndConfirm(buildJson()) })
                Spacer(Modifier.height(6.dp))
                SecondaryButton(text = sNow("忽略"), enabled = !busy, onClick = onIgnore)
            }
        }
    }
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(6.dp))
}

private fun Modifier.clickableNoRipple(onClick: () -> Unit): Modifier =
    this.clickable(onClick = onClick)
