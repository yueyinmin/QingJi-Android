package com.qingji.app.ui.screen.aichat.proposal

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
import org.json.JSONArray
import org.json.JSONObject
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.i18n.sNow

/**
 * QJ-HEALTH-AGENT-V6.1 · 训练计划修改卡片。
 *
 * beforeJson.changes 带动作名与旧目标，afterJson.changes 只带新目标；
 * 两边按 exerciseId 对齐后逐条展示「组数×重量 → 组数×重量」。
 * 对齐不上就如实提示，不猜、不合并、不补 0。
 */
@Composable
fun TrainingPlanUpdateCard(
    proposal: AiProposalEntity,
    busy: Boolean,
    onConfirm: () -> Unit,
    onIgnore: () -> Unit,
    modifier: Modifier = Modifier
) {
    val decidable = ProposalUiRules.canDecide(proposal.status) && !busy
    val beforeObj = runCatching { JSONObject(proposal.beforeJson) }.getOrNull()
    val afterObj = runCatching { JSONObject(proposal.afterJson) }.getOrNull()
    val changes = planChanges(beforeObj, afterObj)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CardWhite)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = s("训练计划"),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = QingJiGreenDark,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(QingJiGreenLight)
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            )
            Spacer(Modifier.weight(1f))
            Text(text = s(ProposalUiRules.label(proposal.status)), fontSize = 11.sp, color = TextSecondary)
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = proposal.title.ifBlank { s("调整训练计划") },
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextPrimary
        )

        if (changes.isEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(s("提案里没有可执行的动作变更，确认不会改动计划。"), fontSize = 12.sp, color = TextSecondary)
        } else {
            Spacer(Modifier.height(8.dp))
            changes.forEach { row ->
                Row(modifier = Modifier.padding(vertical = 2.dp)) {
                    Text(text = "${row.name}：", fontSize = 12.sp, color = TextSecondary)
                    Text(text = row.from, fontSize = 12.sp, color = TextSecondary)
                    Text(text = " → ", fontSize = 12.sp, color = TextSecondary)
                    Text(
                        text = row.to,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        if (proposal.reason.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            InfoLine(s("依据"), proposal.reason)
        }
        InfoLine(s("生效"), s("确认后更新计划动作目标并升计划版本；期间计划被改过则本提案自动失效。"))
        InfoLine(s("恢复"), s("改动可回滚：先前的目标值仍保留在计划快照与执行台账里。"))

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
                    text = if (busy) s("处理中…") else s("确认调整"),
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
                    s("计划已在你确认前发生变化，提案不再执行；请重新提出需求。")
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
        Text(text = value, fontSize = 12.sp, color = TextPrimary, modifier = Modifier.weight(1f))
    }
}

private data class ChangeRow(val name: String, val from: String, val to: String)

private fun planChanges(before: JSONObject?, after: JSONObject?): List<ChangeRow> {
    val afterArray = after?.optJSONArray("changes") ?: return emptyList()
    val names = mutableMapOf<Long, String>()
    before?.optJSONArray("changes")?.let { array ->
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            names[item.optLong("exerciseId", 0)] = item.optString("name")
        }
    }
    return (0 until afterArray.length()).mapNotNull { i ->
        val item = afterArray.optJSONObject(i) ?: return@mapNotNull null
        val id = item.optLong("exerciseId", 0)
        val old = findBefore(before, id)
        val name = names[id]?.takeIf { it.isNotBlank() } ?: sNow("动作 #") + (id)
        val from = old?.let { targetText(it) } ?: "—"
        ChangeRow(name = name, from = from, to = targetText(item))
    }
}

private fun findBefore(before: JSONObject?, id: Long): JSONObject? {
    val array: JSONArray = before?.optJSONArray("changes") ?: return null
    for (i in 0 until array.length()) {
        val item = array.optJSONObject(i) ?: continue
        if (item.optLong("exerciseId", 0) == id) return item
    }
    return null
}

private fun targetText(item: JSONObject): String {
    val sets = item.optInt("targetSets", 0)
    val weight = item.optDouble("targetWeightKg", 0.0)
    val weightText = if (weight <= 0.0) sNow("自重") else fmt(weight) + "kg"
    return "" + (sets) + sNow(" 组 × ") + (weightText)
}

private fun fmt(value: Double): String {
    val rounded = kotlin.math.round(value * 10) / 10.0
    return if (kotlin.math.abs(rounded - kotlin.math.round(rounded)) < 0.01) {
        kotlin.math.round(rounded).toInt().toString()
    } else {
        rounded.toString()
    }
}
