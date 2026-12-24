package com.qingji.app.ui.screen.aichat.plan

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.ai.proposal.ProposalStatus
import com.qingji.app.ai.proposal.ProposalUiRules
import com.qingji.app.data.local.ai.AiProposalEntity
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.i18n.sNow

/**
 * 阶段 D：计划提案卡。
 *
 * 只展示规则层算好的差异，不在这里计算、更不在这里写库。
 * 确认/忽略各只有一个入口：ViewModel 的 confirmProposal / ignoreProposal。
 */
@Composable
fun PlanProposalCard(
    proposal: AiProposalEntity,
    busy: Boolean,
    onConfirm: () -> Unit,
    onIgnore: () -> Unit,
    modifier: Modifier = Modifier
) {
    val decidable = ProposalUiRules.canDecide(proposal.status) && !busy
    val status = ProposalUiRules.label(proposal.status)
    val before = planFields(proposal.beforeJson)
    val after = planFields(proposal.afterJson)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CardWhite)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = s("计划提案"),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = QingJiGreenDark,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(QingJiGreenLight)
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            )
            Spacer(Modifier.weight(1f))
            Text(text = s(status), fontSize = 11.sp, color = TextSecondary)
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = proposal.title.ifBlank { s("调整训练计划") },
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextPrimary
        )

        Spacer(Modifier.height(8.dp))
        InfoLine(s("修改目标"), targetLabel(proposal))
        InfoLine(s("修改前"), before)
        InfoLine(s("修改后"), after)
        InfoLine(s("影响"), proposal.reason.ifBlank { s("按提案差异调整训练计划") })
        InfoLine(s("风险"), riskOf(proposal))
        InfoLine(s("时间"), timeLabel(proposal))

        if (decidable) {
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = s("忽略"),
                    fontSize = 12.sp,
                    color = TextSecondary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(QingJiGreenLight)
                        .clickable { onIgnore() }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = if (busy) s("处理中…") else s("确认执行"),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = QingJiGreenDark,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(QingJiGreenLight)
                        .clickable(enabled = !busy) { onConfirm() }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                )
            }
        } else if (proposal.status == ProposalStatus.STALE || proposal.status == ProposalStatus.EXPIRED) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (proposal.status == ProposalStatus.STALE) {
                    s("数据已变化，提案不再执行；请重新分析后再确认。")
                } else {
                    s("提案已过期，不再执行。")
                },
                fontSize = 11.sp,
                color = TextSecondary
            )
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    if (value.isBlank()) return
    Row(modifier = Modifier.padding(vertical = 2.dp)) {
        Text(text = s(label) + s("："), fontSize = 12.sp, color = TextSecondary)
        Text(
            text = value,
            fontSize = 12.sp,
            color = TextPrimary,
            modifier = Modifier.weight(1f)
        )
    }
}

private fun targetLabel(proposal: AiProposalEntity): String {
    val name = planFields(proposal.beforeJson).substringAfter("名称=", "")
        .substringBefore("，").ifBlank { null }
    return listOfNotNull(name, "ID ${proposal.targetRecordId}").joinToString(" · ")
}

private fun planFields(json: String): String {
    val obj = runCatching { JSONObject(json) }.getOrNull() ?: return json.take(120)
    val name = obj.optString("name")
    val active = obj.optBoolean("isActive")
    val version = obj.optInt("version")
    return buildString {
        if (name.isNotBlank()) append(sNow("名称=")).append(name)
        append(if (active) sNow("启用") else sNow("停用"))
        append(sNow("，版本=")).append(version)
    }
}

private fun riskOf(proposal: AiProposalEntity): String = when (proposal.proposalType) {
    "PLAN_DEACTIVATE" -> sNow("暂停期间该计划不再出现在今日安排；版本变化后提案自动失效。")
    "PLAN_ACTIVATE" -> sNow("启用后该计划进入今日安排；版本变化后提案自动失效。")
    "PLAN_DELETE" -> sNow("删除不可恢复；确认前请确认目标版本未变化。")
    else -> sNow("确认后按提案差异修改计划；版本变化后提案自动失效。")
}

private fun timeLabel(proposal: AiProposalEntity): String {
    val created = format(proposal.createdAt)
    val expires = if (proposal.expiresAt > 0) sNow("，有效至 ") + (format(proposal.expiresAt)) else ""
    return "$created$expires"
}

private fun format(epochMs: Long): String {
    if (epochMs <= 0L) return "—"
    return runCatching {
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
            .format(Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).toLocalDateTime())
    }.getOrDefault("—")
}
