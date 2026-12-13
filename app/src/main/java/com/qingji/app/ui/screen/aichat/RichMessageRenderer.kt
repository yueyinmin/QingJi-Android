package com.qingji.app.ui.screen.aichat

import com.qingji.app.ai.proposal.HealthGoalUpdateBuilder
import com.qingji.app.ai.proposal.TrainingPlanUpdateBuilder
import com.qingji.app.ui.screen.aichat.action.BusinessActionCard
import com.qingji.app.ui.screen.aichat.action.CustomCardioMetUpdateActionCard
import com.qingji.app.ui.screen.aichat.action.CustomExerciseActionCard
import com.qingji.app.ui.screen.aichat.action.FoodLogActionCard

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.data.ai.rich.AiFoodAnalysisPayload
import com.qingji.app.data.ai.rich.AiActionCardPayload
import com.qingji.app.data.ai.rich.AiFoodRecommendationPayload
import com.qingji.app.data.ai.rich.AiPlanProposalPayload
import com.qingji.app.data.ai.rich.AiRichMessageType
import com.qingji.app.data.ai.rich.AiSystemPayload
import com.qingji.app.ui.screen.aichat.action.ActionCard
import com.qingji.app.ui.screen.aichat.food.FoodAnalysisCard
import com.qingji.app.ui.screen.aichat.food.FoodRecommendationCard
import com.qingji.app.ui.screen.aichat.plan.PlanProposalCard
import com.qingji.app.ui.screen.aichat.proposal.HealthGoalUpdateCard
import com.qingji.app.ui.screen.aichat.proposal.TrainingPlanUpdateCard
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.viewmodel.ChatMessageUi
import com.qingji.app.ui.i18n.s

/**
 * 阶段 C：按 messageType 分发的唯一入口。
 *
 * TEXT / 无 rich → 原来的 [ChatBubble]，老消息展示完全不变；
 * FOOD_ANALYSIS → [FoodAnalysisCard] 完整卡片（本地数字 + AI 解读），占满消息区宽度；
 * PLAN_PROPOSAL → 计划建议占位卡（真实交互由 message.proposal 的 [PlanProposalCard] 承载）；
 * SYSTEM → 居中系统提示，不走气泡样式。
 *
 * 这里只读 ChatMessageUi.rich（数据层已解析好的结果），不解析 JSON，重组零解析开销。
 */
@Composable
fun RichMessageRenderer(
    message: ChatMessageUi,
    maxBubbleWidth: Dp,
    canRetry: Boolean,
    retryEnabled: Boolean,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    /** 阶段 D：提案卡的确认/忽略回调与防重复点击状态。 */
    proposalBusyId: String? = null,
    onConfirmProposal: (String) -> Unit = {},
    onIgnoreProposal: (String) -> Unit = {},
    onEditProposal: (String, String) -> Unit = { _, _ -> },
    onEditAndConfirmProposal: (String, String) -> Unit = { _, _ -> },
    onRecordRecommendation: (String, String, List<com.qingji.app.data.ai.rich.AiFoodRecommendationItem>) -> Unit = { _, _, _ -> }
) {
    val rich = message.rich
    when {
        // V4.0：ACTION_CARD 必须先按消息类型分流，不能让 proposal != null 抢占。
        rich?.messageType == AiRichMessageType.ACTION_CARD -> {
            val payload = rich.payload as? AiActionCardPayload
            val proposal = message.proposal
            if (payload == null) {
                PlainTextMessage(message, maxBubbleWidth, canRetry, retryEnabled, onRetry, modifier)
            } else if (payload.actionType == "CUSTOM_CARDIO_MET_UPDATE" && proposal != null) {
                CustomCardioMetUpdateActionCard(
                    payload = payload,
                    proposal = proposal,
                    busy = proposalBusyId == proposal.id,
                    onConfirm = { onConfirmProposal(proposal.id) },
                    onEdit = { json -> onEditProposal(proposal.id, json) },
                    onEditAndConfirm = { json -> onEditAndConfirmProposal(proposal.id, json) },
                    onIgnore = { onIgnoreProposal(proposal.id) },
                    modifier = modifier
                )
            } else if (payload.actionType in setOf(
                    "CUSTOM_STRENGTH_EXERCISE_ADD", "CUSTOM_CARDIO_EXERCISE_ADD"
                ) && proposal != null) {
                CustomExerciseActionCard(
                    payload = payload,
                    proposal = proposal,
                    busy = proposalBusyId == proposal.id,
                    onConfirm = { onConfirmProposal(proposal.id) },
                    onEdit = { json -> onEditProposal(proposal.id, json) },
                    onEditAndConfirm = { json -> onEditAndConfirmProposal(proposal.id, json) },
                    onIgnore = { onIgnoreProposal(proposal.id) },
                    modifier = modifier
                )
            } else if (payload.actionType in setOf(
                    "WATER_ADD", "SLEEP_RECORD_CREATE", "WEIGHT_LOG_ADD", "DIARY_ADD",
                    "BODY_MEASURE_ADD", "FASTING_SET", "SELF_DISCIPLINE_CHECKIN"
                ) && proposal != null) {
                BusinessActionCard(
                    payload = payload,
                    proposal = proposal,
                    busy = proposalBusyId == proposal.id,
                    onConfirm = { onConfirmProposal(proposal.id) },
                    onIgnore = { onIgnoreProposal(proposal.id) },
                    modifier = modifier
                )
            } else if (payload.actionType == "FOOD_LOG_ADD" && proposal != null) {
                FoodLogActionCard(
                    payload = payload,
                    proposal = proposal,
                    busy = proposalBusyId == proposal.id,
                    onConfirm = { onConfirmProposal(proposal.id) },
                    onIgnore = { onIgnoreProposal(proposal.id) },
                    onEditAndConfirm = { json -> onEditAndConfirmProposal(proposal.id, json) },
                    modifier = modifier
                )
            } else {
                ActionCard(
                    payload = payload.copy(
                        status = proposal?.status?.let {
                            com.qingji.app.ai.proposal.ProposalUiRules.label(it)
                        } ?: payload.status
                    ),
                    canConfirm = proposal?.let { com.qingji.app.ai.proposal.ProposalUiRules.canDecide(it.status) } == true,
                    busy = proposalBusyId == proposal?.id,
                    afterJson = proposal?.afterJson ?: payload.payloadJson,
                    onConfirm = { proposal?.let { onConfirmProposal(it.id) } },
                    onIgnore = { proposal?.let { onIgnoreProposal(it.id) } },
                    onEdit = { json -> proposal?.let { onEditProposal(it.id, json) } },
                    modifier = modifier
                )
            }
        }

        rich?.messageType == AiRichMessageType.PLAN_PROPOSAL -> {
            val proposal = message.proposal
            if (proposal != null) {
                Column(modifier) {
                    PlainTextMessage(message, maxBubbleWidth, canRetry, retryEnabled, onRetry, Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    PlanProposalCard(
                        proposal = proposal,
                        busy = proposalBusyId == proposal.id,
                        onConfirm = { onConfirmProposal(proposal.id) },
                        onIgnore = { onIgnoreProposal(proposal.id) }
                    )
                }
            } else {
                val payload = rich.payload as? AiPlanProposalPayload
                if (payload == null) {
                    PlainTextMessage(message, maxBubbleWidth, canRetry, retryEnabled, onRetry, modifier)
                } else {
                    RichPlaceholderCard(
                        label = s("计划建议"), title = payload.title, summary = payload.summary, modifier = modifier
                    )
                }
            }
        }

        rich?.messageType == AiRichMessageType.FOOD_ANALYSIS -> {
            val payload = rich.payload as? AiFoodAnalysisPayload
            if (payload == null) PlainTextMessage(message, maxBubbleWidth, canRetry, retryEnabled, onRetry, modifier)
            else Column(modifier) {
                // 数据卡与 AI 解读分开排版：卡只放本地数字，解读是独立气泡，
                // 长解读在消息列表里自然滚动，不与卡内文字重叠截断。
                FoodAnalysisCard(payload = payload, modifier = Modifier.fillMaxWidth())
                if (payload.aiExplanation.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp, 18.dp, 18.dp, 6.dp))
                            .background(ChatAiBubble)
                            .padding(horizontal = 12.dp, vertical = 11.dp)
                    ) {
                        Text(
                            text = s("AI 解读（仅供参考，不作为数字来源）"),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = QingJiGreenDark
                        )
                        // 解读按【标题】分节排版：标题加粗、编号要点成列表，长文不再一堵墙。
                        com.qingji.app.domain.ai.ReviewTextFormatter.parse(payload.aiExplanation)
                            .forEachIndexed { index, section ->
                                Spacer(Modifier.height(if (index == 0) 6.dp else 12.dp))
                                if (section.title != null) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            Modifier
                                                .clip(RoundedCornerShape(2.dp))
                                                .background(QingJiGreenDark)
                                                .padding(horizontal = 1.5.dp, vertical = 7.dp)
                                        )
                                        Spacer(Modifier.padding(horizontal = 4.dp))
                                        Text(
                                            text = section.title,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = TextPrimary
                                        )
                                    }
                                    Spacer(Modifier.height(4.dp))
                                }
                                section.lines.forEach { line ->
                                    val numbered = line.firstOrNull() in '①'..'⑩'
                                    if (numbered) {
                                        Row(modifier = Modifier.padding(start = 2.dp, top = 2.dp)) {
                                            Text(
                                                text = "•",
                                                fontSize = 14.sp,
                                                lineHeight = 22.sp,
                                                color = QingJiGreenDark,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Spacer(Modifier.padding(horizontal = 4.dp))
                                            Text(
                                                text = line.drop(1).trimStart(' ', '、', '：', ':'),
                                                fontSize = 14.sp,
                                                lineHeight = 22.sp,
                                                color = TextPrimary,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    } else {
                                        Text(
                                            text = line,
                                            fontSize = 14.sp,
                                            lineHeight = 22.sp,
                                            color = TextPrimary
                                        )
                                    }
                                }
                            }
                    }
                }
            }
        }

        rich?.messageType == AiRichMessageType.FOOD_RECOMMENDATION -> {
            val payload = rich.payload as? AiFoodRecommendationPayload
            if (payload == null || payload.items.isEmpty()) {
                PlainTextMessage(message, maxBubbleWidth, canRetry, retryEnabled, onRetry, modifier)
            } else {
                FoodRecommendationCard(payload = payload, onRecord = onRecordRecommendation, modifier = modifier)
            }
        }

        rich?.messageType == AiRichMessageType.SYSTEM -> {
            val payload = rich.payload as? AiSystemPayload
            if (payload == null) PlainTextMessage(message, maxBubbleWidth, canRetry, retryEnabled, onRetry, modifier)
            else SystemNotice(text = payload.text, modifier = modifier)
        }

        // 旧 assistant_result 被解析为 TEXT，但历史上挂了计划提案；保留兼容。
        message.proposal != null -> {
            val proposal = message.proposal!!
            Column(modifier) {
                PlainTextMessage(message, maxBubbleWidth, canRetry, retryEnabled, onRetry, Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                // V6.1：健康目标 / 训练计划修改各自有专用卡（带「修改前 → 修改后」），
                // 其余计划类提案继续用 PlanProposalCard，行为不变。
                when (proposal.proposalType) {
                    HealthGoalUpdateBuilder.TYPE -> HealthGoalUpdateCard(
                        proposal = proposal,
                        busy = proposalBusyId == proposal.id,
                        onConfirm = { onConfirmProposal(proposal.id) },
                        onIgnore = { onIgnoreProposal(proposal.id) }
                    )

                    TrainingPlanUpdateBuilder.TYPE -> TrainingPlanUpdateCard(
                        proposal = proposal,
                        busy = proposalBusyId == proposal.id,
                        onConfirm = { onConfirmProposal(proposal.id) },
                        onIgnore = { onIgnoreProposal(proposal.id) }
                    )

                    else -> PlanProposalCard(
                        proposal = proposal,
                        busy = proposalBusyId == proposal.id,
                        onConfirm = { onConfirmProposal(proposal.id) },
                        onIgnore = { onIgnoreProposal(proposal.id) }
                    )
                }
            }
        }

        else -> PlainTextMessage(message, maxBubbleWidth, canRetry, retryEnabled, onRetry, modifier)
    }
}

/** 普通文本仍复用原气泡，包括结论、警告、工具摘要与失败重试入口。 */
@Composable
private fun PlainTextMessage(
    message: ChatMessageUi,
    maxBubbleWidth: Dp,
    canRetry: Boolean,
    retryEnabled: Boolean,
    onRetry: () -> Unit,
    modifier: Modifier
) {
    ChatBubble(
        message = message,
        maxBubbleWidth = maxBubbleWidth,
        canRetry = canRetry,
        retryEnabled = retryEnabled,
        onRetry = onRetry,
        modifier = modifier
    )
}

/**
 * 富消息占位卡片：只展示标题与摘要。后续阶段在这里换成真实的饮食/计划卡片，
 * 不需要再动消息列表或解析器。
 */
@Composable
private fun RichPlaceholderCard(
    label: String,
    title: String,
    summary: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(ChatDimens.BubbleCorner))
            .background(CardWhite)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = QingJiGreenDark,
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(QingJiGreenLight)
                .padding(horizontal = 8.dp, vertical = 2.dp)
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = title.ifBlank { s("AI 分析结果") },
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextPrimary
        )
        if (summary.isNotBlank()) {
            Spacer(Modifier.height(5.dp))
            Text(
                text = summary,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = TextSecondary
            )
        }
    }
}

/** 系统提示：居中一行小胶囊，不带「AI 管家」名字，也不带气泡圆角。 */
@Composable
private fun SystemNotice(text: String, modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text(
            text = text,
            fontSize = 11.sp,
            color = TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(QingJiGreenLight)
                .padding(horizontal = 12.dp, vertical = 5.dp)
        )
    }
}
