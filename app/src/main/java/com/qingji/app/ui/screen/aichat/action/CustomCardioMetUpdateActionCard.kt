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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.ai.proposal.ProposalUiRules
import com.qingji.app.data.ai.rich.AiActionCardPayload
import com.qingji.app.data.local.ai.AiProposalEntity
import com.qingji.app.domain.exercise.AerobicExerciseValidator
import com.qingji.app.ui.components.PrimaryButton
import com.qingji.app.ui.components.SecondaryButton
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import org.json.JSONObject
import com.qingji.app.ui.i18n.sNow
import com.qingji.app.ui.i18n.s

/** 生命周期 V2：修改/清除已有自定义有氧动作 MET 的 AI 候选卡。 */
@Composable
fun CustomCardioMetUpdateActionCard(
    payload: AiActionCardPayload,
    proposal: AiProposalEntity,
    busy: Boolean,
    onConfirm: () -> Unit,
    onEdit: (String) -> Unit,
    onEditAndConfirm: (String) -> Unit,
    onIgnore: () -> Unit,
    modifier: Modifier = Modifier
) {
    val key = "${proposal.id}:${proposal.updatedAt}"
    val initial = remember(key) { runCatching { JSONObject(proposal.afterJson) }.getOrNull() ?: JSONObject() }
    var met by remember(key) { mutableStateOf(initial.optString("met")) }
    var clear by remember(key) { mutableStateOf(initial.optBoolean("clearMet", false)) }
    val metCheck = AerobicExerciseValidator.validateMet(met)
    val valid = clear || metCheck.error == null
    val before = runCatching { JSONObject(payload.payloadJson).opt("beforeMet") }.getOrNull()
    val executed = proposal.status == com.qingji.app.ai.proposal.ProposalStatus.EXECUTED
    // 与饮食候选卡同一口径：只有 PENDING 能确认/忽略，终态不留点了没反应的按钮。
    val decidable = com.qingji.app.ai.proposal.ProposalUiRules.canDecide(proposal.status)

    fun buildJson(): String = JSONObject(initial.toString()).apply {
        put("met", if (clear) "" else met.trim())
        put("clearMet", clear)
    }.toString()

    SectionCard(modifier = modifier.padding(vertical = 4.dp), contentPadding = 14.dp) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(payload.title, fontSize = 15.sp, color = TextPrimary)
            Spacer(Modifier.height(4.dp))
            Text(s(ProposalUiRules.label(proposal.status)), fontSize = 11.sp, color = TextSecondary)
            Spacer(Modifier.height(8.dp))
            Text(s("目标动作：") + initial.optString("name"), fontSize = 12.sp, color = TextPrimary)
            Text("UUID：${proposal.targetRecordId}", fontSize = 10.sp, color = TextSecondary)
            if (before != null && before != JSONObject.NULL) {
                Text(sNow("当前动作级 MET：") + (before), fontSize = 11.sp, color = TextSecondary)
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = met,
                onValueChange = { met = it; clear = false },
                label = { Text(sNow("修改后 MET（0.5–20.0）")) },
                singleLine = true,
                enabled = !clear,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(4.dp))
            Row {
                Text(
                    if (clear) sNow("✓ 已选择清除动作级 MET") else sNow("清除动作级 MET"),
                    fontSize = 12.sp,
                    color = if (clear) QingJiGreenDark else TextSecondary,
                    modifier = Modifier.clickable { clear = !clear }
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(sNow("估算值；只影响未来训练消耗，不修改历史训练热量快照。"), fontSize = 10.sp, color = TextSecondary)
            if (!valid) {
                Spacer(Modifier.height(6.dp))
                Text(metCheck.error ?: "", fontSize = 11.sp, color = androidx.compose.ui.graphics.Color(0xFFD64545))
            }
            Spacer(Modifier.height(10.dp))
            if (executed) {
                Text(sNow("✓ MET 已更新，后续训练采用新参数"), fontSize = 12.sp, color = QingJiGreenDark)
            } else if (!decidable) {
                Text(
                    sNow(com.qingji.app.ai.proposal.ProposalUiRules.label(proposal.status)) +
                        sNow("，这张卡不再处理；想改的话重新跟管家说一句"),
                    fontSize = 12.sp, color = TextSecondary
                )
            } else {
                PrimaryButton(text = sNow("保存修改"), enabled = !busy && valid, onClick = { onEdit(buildJson()) })
                Spacer(Modifier.height(6.dp))
                PrimaryButton(text = sNow("保存并确认"), enabled = !busy && valid, onClick = { onEditAndConfirm(buildJson()) })
                Spacer(Modifier.height(6.dp))
                SecondaryButton(text = sNow("忽略"), enabled = !busy, onClick = onIgnore)
            }
        }
    }
}
