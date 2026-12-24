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
import org.json.JSONObject
import com.qingji.app.ui.i18n.s

/**
 * QJ-HEALTH-AGENT-V6.1 · 健康目标修改卡片。
 *
 * 展示的是**真实差异**：beforeJson 来自生成提案时读到的 UserProfile，
 * afterJson 是准备写入的字段；这里只做「旧 → 新」的排版，
 * 不计算目标值、不写库，确认只有一个入口（ViewModel.confirmProposal）。
 *
 * 只对 afterJson 里出现的字段出行，没有提到的目标如实显示「保持不变」，
 * 不为了卡片好看把六个字段全列一遍。
 */
@Composable
fun HealthGoalUpdateCard(
    proposal: AiProposalEntity,
    busy: Boolean,
    onConfirm: () -> Unit,
    onIgnore: () -> Unit,
    modifier: Modifier = Modifier
) {
    val decidable = ProposalUiRules.canDecide(proposal.status) && !busy
    val before = runCatching { JSONObject(proposal.beforeJson) }.getOrNull()
    val after = runCatching { JSONObject(proposal.afterJson) }.getOrNull()
    val rows = goalDiffRows(before, after)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CardWhite)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = s("健康目标"),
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
            text = proposal.title.ifBlank { s("调整健康目标") },
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextPrimary
        )

        if (rows.isEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(s("提案里没有可执行的字段，确认不会改动任何数据。"), fontSize = 12.sp, color = TextSecondary)
        } else {
            Spacer(Modifier.height(8.dp))
            rows.forEach { row -> DiffRow(row.first, row.second, row.third) }
        }

        if (proposal.reason.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            InfoLine(s("依据"), proposal.reason)
        }
        if (before != null && after != null) {
            val keep = keptFields(before, after)
            if (keep.isNotEmpty()) InfoLine(s("保持不变"), keep.joinToString("、"))
        }
        InfoLine(s("生效"), s("确认后写入个人目标并升版本；目标期间被改过则本提案自动失效。"))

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
                    text = if (busy) s("处理中…") else s("确认修改"),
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
                    s("目标已在你确认前发生变化，提案不再执行；请重新提出需求。")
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
private fun DiffRow(label: String, from: String, to: String) {
    Row(modifier = Modifier.padding(vertical = 2.dp)) {
        Text(text = s(label) + s("："), fontSize = 12.sp, color = TextSecondary)
        Text(text = from, fontSize = 12.sp, color = TextSecondary)
        Text(text = " → ", fontSize = 12.sp, color = TextSecondary)
        Text(
            text = to,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = TextPrimary,
            modifier = Modifier.weight(1f)
        )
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

/** 字段顺序固定，卡片每次排版一致；单位与产品里的展示口径一致。 */
private val GOAL_FIELDS = listOf(
    Triple("targetWeightKg", "目标体重", "公斤"),
    Triple("dailyKcalGoal", "每日热量", "千卡"),
    Triple("proteinGoalG", "蛋白质", "g"),
    Triple("carbGoalG", "碳水", "g"),
    Triple("fatGoalG", "脂肪", "g"),
    Triple("waterGoalMl", "饮水目标", "ml")
)

private fun goalDiffRows(before: JSONObject?, after: JSONObject?): List<Triple<String, String, String>> {
    if (after == null) return emptyList()
    return GOAL_FIELDS.mapNotNull { (key, label, unit) ->
        if (!after.has(key) || after.isNull(key)) return@mapNotNull null
        val newValue = after.optDouble(key, Double.NaN)
        if (newValue.isNaN()) return@mapNotNull null
        val oldValue = before?.takeIf { it.has(key) && !it.isNull(key) }?.optDouble(key, Double.NaN)
        Triple(label, fmt(oldValue) + com.qingji.app.ui.i18n.sNow(unit), fmt(newValue) + com.qingji.app.ui.i18n.sNow(unit))
    }
}

private fun keptFields(before: JSONObject, after: JSONObject): List<String> =
    GOAL_FIELDS.filter { (key, _, _) ->
        (!after.has(key) || after.isNull(key)) && before.has(key) && !before.isNull(key)
    }.map { it.second }

private fun fmt(value: Double?): String {
    if (value == null || value.isNaN()) return "—"
    val rounded = kotlin.math.round(value * 10) / 10.0
    return if (kotlin.math.abs(rounded - kotlin.math.round(rounded)) < 0.01) {
        kotlin.math.round(rounded).toInt().toString()
    } else {
        rounded.toString()
    }
}
