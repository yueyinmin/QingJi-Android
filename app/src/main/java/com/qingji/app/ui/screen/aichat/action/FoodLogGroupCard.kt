package com.qingji.app.ui.screen.aichat.action

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.ai.proposal.ProposalStatus
import com.qingji.app.ai.proposal.ProposalUiRules
import com.qingji.app.data.ai.rich.AiActionCardPayload
import com.qingji.app.data.local.ai.AiProposalEntity
import com.qingji.app.domain.MealRules
import com.qingji.app.ui.components.MealSelector
import com.qingji.app.ui.components.PrimaryButton
import com.qingji.app.ui.components.SecondaryButton
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.i18n.sNow

import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.pressable
import com.qingji.app.ui.viewmodel.FoodDayProgress
import org.json.JSONObject

/** 合卡里的一道菜：解析好的展示字段，营养随克数编辑本地重算。 */
internal data class FoodLogGroupItem(
    val proposalId: String,
    val status: String,
    val initial: JSONObject,
    val name: String,
    val grams: Double,
    val kcal: Double,
    val proteinG: Double,
    val carbG: Double,
    val fatG: Double,
    val date: String,
    val mealType: String
) {
    val decidable: Boolean get() = ProposalUiRules.canDecide(status)
    val executed: Boolean get() = status == ProposalStatus.EXECUTED

    fun scaled(grams: Double): FoodLogGroupItem {
        val ratio = if (this.grams > 0) grams / this.grams else 1.0
        return copy(
            grams = grams, kcal = kcal * ratio, proteinG = proteinG * ratio,
            carbG = carbG * ratio, fatG = fatG * ratio
        )
    }
}

internal fun parseFoodLogGroupItem(proposal: AiProposalEntity): FoodLogGroupItem {
    val json = runCatching { JSONObject(proposal.afterJson) }.getOrNull() ?: JSONObject()
    return FoodLogGroupItem(
        proposalId = proposal.id,
        status = proposal.status,
        initial = json,
        name = json.optString("foodName").ifBlank { sNow("未命名食物") },
        grams = json.optDouble("grams", 0.0).takeIf { it > 0 } ?: 1.0,
        kcal = json.optDouble("kcal", 0.0),
        proteinG = json.optDouble("proteinG", 0.0),
        carbG = json.optDouble("carbG", 0.0),
        fatG = json.optDouble("fatG", 0.0),
        date = json.optString("date"),
        mealType = json.optString("mealType").takeIf { MealRules.isValid(it) } ?: MealRules.LUNCH
    )
}

/** 已选合计（纯函数，单测覆盖）：只算勾中的，取消勾选不进合计。 */
internal fun foodLogGroupTotals(selected: List<FoodLogGroupItem>): DoubleArray = doubleArrayOf(
    selected.sumOf { it.kcal }, selected.sumOf { it.proteinG },
    selected.sumOf { it.carbG }, selected.sumOf { it.fatG }
)

/**
 * A+C 合卡：同一餐多道菜合成一张——A 的汇总排列（日期餐次标题、菜名（克数）+千卡逐行、
 * 本餐合计）加 C 的清单勾选（取消勾选的菜不记录）。逐道可编辑名称/份量，餐次整卡共用一个。
 * 数据仍分条：确认时逐条走原提案执行，未选逐条忽略；AI 只出候选、用户确认才写入不变。
 */
@Composable
fun FoodLogGroupCard(
    items: List<Pair<AiActionCardPayload, AiProposalEntity>>,
    busy: Boolean,
    onConfirmGroup: (selected: List<Pair<String, String>>, unselectedIds: List<String>) -> Unit,
    onIgnoreGroup: (List<String>) -> Unit,
    /** 保存后同卡展开的饮食进度；null = 还没保存/没设目标，不画圆环。 */
    progress: FoodDayProgress? = null,
    onUndoGroup: (List<String>) -> Unit = {},
    onViewRecords: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val groupKey = items.joinToString("|") { "${it.second.id}:${it.second.updatedAt}" }
    val parsed = remember(groupKey) { items.map { parseFoodLogGroupItem(it.second) } }
    val first = parsed.first()
    val anyDecidable = parsed.any { it.decidable }
    val allExecuted = parsed.all { it.executed }

    // 勾选默认全选待确认的；已入账/已忽略的不可勾。
    val checked = remember(groupKey) {
        mutableStateMapOf<String, Boolean>().apply {
            parsed.forEach { put(it.proposalId, it.decidable) }
        }
    }
    val names = remember(groupKey) {
        mutableStateMapOf<String, String>().apply { parsed.forEach { put(it.proposalId, it.name) } }
    }
    val gramsTexts = remember(groupKey) {
        mutableStateMapOf<String, String>().apply {
            parsed.forEach {
                put(it.proposalId, if (it.grams % 1.0 == 0.0) it.grams.toInt().toString() else it.grams.toString())
            }
        }
    }
    var mealType by remember(groupKey) { mutableStateOf(first.mealType) }
    var editingId by remember(groupKey) { mutableStateOf<String?>(null) }
    var error by remember(groupKey) { mutableStateOf<String?>(null) }

    fun currentItem(item: FoodLogGroupItem): FoodLogGroupItem {
        val g = gramsTexts[item.proposalId]?.toDoubleOrNull()
        val base = if (g != null && g > 0) item.scaled(g) else item
        return base.copy(name = names[item.proposalId] ?: item.name)
    }

    val selectedPending = parsed.filter { it.decidable && checked[it.proposalId] == true }
    val totals = foodLogGroupTotals(
        if (anyDecidable) selectedPending.map { currentItem(it) }
        else parsed.filter { it.executed }
    )

    SectionCard(modifier = modifier.padding(vertical = 4.dp), contentPadding = 14.dp) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                com.qingji.app.ui.components.QingJiLeafMark(modifier = Modifier.width(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(
                    when {
                        allExecuted -> s("已入账")
                        anyDecidable -> s("待确认")
                        else -> s("已处理")
                    },
                    fontSize = 11.sp, color = QingJiGreenDark,
                    modifier = Modifier.clip(RoundedCornerShape(999.dp))
                        .background(QingJiGreenLight).padding(horizontal = 8.dp, vertical = 2.dp)
                )
                Spacer(Modifier.weight(1f))
                Text("${parsed.size} " + s("道菜"), fontSize = 11.sp, color = TextSecondary)
            }
            Spacer(Modifier.height(10.dp))
            Text(
                s("记录到") + s(MealRules.label(mealType)),
                fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary
            )
            Text(
                listOf(first.date, s(MealRules.label(mealType))).filter { it.isNotBlank() }
                    .joinToString(" · ") +
                    if (anyDecidable) " · " + s("取消勾选的菜不会记录") else "",
                fontSize = 11.sp, color = TextSecondary
            )
            Spacer(Modifier.height(8.dp))
            com.qingji.app.ui.components.LedgerDashedDivider()

            parsed.forEachIndexed { index, item ->
                val current = currentItem(item)
                val isChecked = checked[item.proposalId] == true
                val dimmed = item.decidable && !isChecked
                Column(modifier = Modifier.alpha(if (dimmed) 0.45f else 1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)
                    ) {
                        if (item.decidable) {
                            Checkbox(
                                checked = isChecked,
                                onCheckedChange = { checked[item.proposalId] = it },
                                enabled = !busy,
                                colors = CheckboxDefaults.colors(checkedColor = QingJiGreenDark)
                            )
                        } else {
                            Spacer(Modifier.width(48.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "${current.name}（${formatGrams(current.grams)}${s("克")}）",
                                fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary
                            )
                            Text(
                                s("蛋白") + " ${com.qingji.app.ui.components.formatMacroGrams(current.proteinG)}g · " + s("碳水") +
                                    " ${com.qingji.app.ui.components.formatMacroGrams(current.carbG)}g · " + s("脂肪") + " ${com.qingji.app.ui.components.formatMacroGrams(current.fatG)}g",
                                fontSize = 11.sp, color = TextSecondary
                            )
                            if (!item.decidable) {
                                Text(
                                    s(ProposalUiRules.label(item.status)),
                                    fontSize = 11.sp, color = QingJiGreenDark
                                )
                            }
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                "${current.kcal.toInt()} " + s("千卡"),
                                fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = QingJiGreenDark
                            )
                            if (item.decidable) {
                                Text(
                                    if (editingId == item.proposalId) s("收起") else s("编辑") + " ›",
                                    fontSize = 11.sp, color = QingJiGreenDark,
                                    modifier = Modifier.clip(RoundedCornerShape(999.dp))
                                        .background(QingJiGreenLight)
                                        .pressable {
                                            if (!busy) editingId =
                                                if (editingId == item.proposalId) null else item.proposalId
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                    if (editingId == item.proposalId && item.decidable) {
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = names[item.proposalId] ?: "",
                            onValueChange = { names[item.proposalId] = it },
                            label = { Text(s("食物名称")) }, singleLine = true,
                            modifier = Modifier.fillMaxWidth(), enabled = !busy
                        )
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = gramsTexts[item.proposalId] ?: "",
                            onValueChange = { gramsTexts[item.proposalId] = it },
                            label = { Text(s("份量（g）")) }, singleLine = true,
                            modifier = Modifier.fillMaxWidth(), enabled = !busy
                        )
                    }
                }
                if (index < parsed.lastIndex) {
                    Spacer(Modifier.height(2.dp))
                    com.qingji.app.ui.components.LedgerDashedDivider()
                }
            }

            Spacer(Modifier.height(8.dp))
            com.qingji.app.ui.components.LedgerDashedDivider()
            Spacer(Modifier.height(10.dp))
            if (anyDecidable) {
                MealSelector(selected = mealType, onSelect = { mealType = it })
                Spacer(Modifier.height(10.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (anyDecidable) s("已选") + " ${selectedPending.size} " + s("道")
                    else s("本餐合计"),
                    fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "${totals[0].toInt()} " + s("千卡"),
                    fontSize = 17.sp, fontWeight = FontWeight.Bold, color = QingJiGreenDark
                )
            }
            Text(
                s("蛋白") + " ${totals[1].toInt()}g · " + s("碳水") + " ${totals[2].toInt()}g · " +
                    s("脂肪") + " ${totals[3].toInt()}g",
                fontSize = 11.sp, color = TextSecondary
            )
            Spacer(Modifier.height(6.dp))
            Text(
                s("AI 估算 · 确认前可逐道修改份量"),
                fontSize = 11.sp, color = TextSecondary
            )
            error?.let {
                Spacer(Modifier.height(4.dp))
                Text(it, fontSize = 11.sp, color = androidx.compose.ui.graphics.Color(0xFFD64545))
            }
            Spacer(Modifier.height(10.dp))
            if (allExecuted) {
                if (progress != null) {
                    Text(
                        s("我的饮食进度"),
                        fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                "${progress.remainingKcal}",
                                fontSize = 20.sp, fontWeight = FontWeight.Bold, color = TextPrimary
                            )
                            Text(s("剩余热量"), fontSize = 11.sp, color = TextSecondary)
                        }
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(104.dp)) {
                            val fraction = if (progress.goalKcal > 0)
                                (progress.eatenKcal.toFloat() / progress.goalKcal).coerceIn(0f, 1f)
                            else 0f
                            Canvas(modifier = Modifier.size(104.dp)) {
                                val stroke = 10.dp.toPx()
                                drawArc(
                                    color = QingJiGreenLight, startAngle = -90f, sweepAngle = 360f,
                                    useCenter = false,
                                    style = androidx.compose.ui.graphics.drawscope.Stroke(stroke)
                                )
                                drawArc(
                                    color = QingJiGreenDark, startAngle = -90f,
                                    sweepAngle = 360f * fraction, useCenter = false,
                                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                                        stroke,
                                        cap = androidx.compose.ui.graphics.StrokeCap.Round
                                    )
                                )
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    "${progress.eatenKcal}",
                                    fontSize = 20.sp, fontWeight = FontWeight.Bold, color = TextPrimary
                                )
                                Text(s("今日已摄入"), fontSize = 10.sp, color = TextSecondary)
                                Text(
                                    s("推荐摄入") + " ${progress.goalKcal}",
                                    fontSize = 10.sp, color = TextSecondary
                                )
                            }
                        }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                "${progress.exerciseKcal}",
                                fontSize = 20.sp, fontWeight = FontWeight.Bold, color = TextPrimary
                            )
                            Text(s("运动消耗"), fontSize = 11.sp, color = TextSecondary)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        s("已保存到今日记录"),
                        fontSize = 12.sp, color = TextSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        s("撤销"), fontSize = 12.sp, color = QingJiGreenDark,
                        modifier = Modifier.clip(RoundedCornerShape(999.dp))
                            .pressable { if (!busy) onUndoGroup(parsed.map { it.proposalId }) }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                    Text(s("｜"), fontSize = 12.sp, color = TextSecondary)
                    Text(
                        s("查看"), fontSize = 12.sp, color = QingJiGreenDark,
                        modifier = Modifier.clip(RoundedCornerShape(999.dp))
                            .pressable { onViewRecords() }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            } else if (!anyDecidable) {
                Text(
                    s("这张卡不再记录；想记的话重新跟管家说一句"),
                    fontSize = 12.sp, color = TextSecondary
                )
            } else {
                PrimaryButton(
                    text = if (busy) s("正在保存…")
                    else s("确认已选") + " ${selectedPending.size} " + s("道"),
                    enabled = !busy && selectedPending.isNotEmpty(),
                    onClick = {
                        val selected = mutableListOf<Pair<String, String>>()
                        for (item in selectedPending) {
                            val json = buildFoodLogAfterJson(
                                item.initial,
                                names[item.proposalId] ?: item.name,
                                gramsTexts[item.proposalId]?.toDoubleOrNull(),
                                mealType
                            )
                            if (json == null) {
                                error = sNow("有菜的名称或份量不正确，改好再确认")
                                return@PrimaryButton
                            }
                            selected += item.proposalId to json
                        }
                        error = null
                        val unselected = parsed
                            .filter { it.decidable && checked[it.proposalId] != true }
                            .map { it.proposalId }
                        onConfirmGroup(selected, unselected)
                    }
                )
                Spacer(Modifier.height(6.dp))
                SecondaryButton(
                    text = s("忽略"),
                    enabled = !busy,
                    onClick = {
                        onIgnoreGroup(parsed.filter { it.decidable }.map { it.proposalId })
                    }
                )
            }
        }
    }
}

private fun formatGrams(grams: Double): String =
    if (grams % 1.0 == 0.0) grams.toInt().toString() else grams.toString()
