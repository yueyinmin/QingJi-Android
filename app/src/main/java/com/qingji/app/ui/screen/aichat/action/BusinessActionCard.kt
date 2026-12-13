package com.qingji.app.ui.screen.aichat.action

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.ai.proposal.ProposalUiRules
import com.qingji.app.data.ai.rich.AiActionCardPayload
import com.qingji.app.data.local.ai.AiProposalEntity
import com.qingji.app.ui.components.PrimaryButton
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.components.SecondaryButton
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import org.json.JSONObject
import com.qingji.app.ui.i18n.s

/** V4.1：饮水/睡眠/体重等业务的统一候选卡。只展示业务字段，不展示内部 JSON/版本/表名。 */
@Composable
fun BusinessActionCard(
    payload: AiActionCardPayload,
    proposal: AiProposalEntity,
    busy: Boolean,
    onConfirm: () -> Unit,
    onIgnore: () -> Unit,
    modifier: Modifier = Modifier
) {
    val json = runCatching { JSONObject(proposal.afterJson) }.getOrNull()
    SectionCard(modifier = modifier.padding(vertical = 4.dp), contentPadding = 14.dp) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(payload.title.ifBlank { s("待确认记录") }, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
            Spacer(Modifier.height(4.dp))
            Text(s(ProposalUiRules.label(proposal.status)), fontSize = 11.sp, color = TextSecondary)
            Spacer(Modifier.height(8.dp))
            Text(payload.summary, fontSize = 12.sp, color = TextSecondary)
            Spacer(Modifier.height(8.dp))
            Row {
                Text(s("日期：") + json?.optString("date").orEmpty(), fontSize = 11.sp, color = TextSecondary)
            }
            if (ProposalUiRules.canDecide(proposal.status)) {
                Spacer(Modifier.height(10.dp))
                PrimaryButton(text = s("确认记录"), enabled = !busy, onClick = onConfirm)
                Spacer(Modifier.height(6.dp))
                SecondaryButton(text = s("忽略"), enabled = !busy, onClick = onIgnore)
            }
        }
    }
}
