package com.qingji.app.ui.screen.aichat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.ui.guide.guideAnchor
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.viewmodel.ChatMessageUi
import com.qingji.app.ui.i18n.s
import com.qingji.app.data.ai.rich.AiActionCardPayload
import com.qingji.app.ui.screen.aichat.action.FoodLogGroupCard
import org.json.JSONObject

/**
 * 消息列表（工单 4.1~4.4）。
 *
 * 气泡最大宽度在这里算一次（BoxWithConstraints），再传给每条气泡——
 * 避免每个 item 各自套一层 BoxWithConstraints 造成额外的 subcomposition。
 */
@Composable
fun ChatMessageList(
    messages: List<ChatMessageUi>,
    context: String,
    hasOlderMessages: Boolean,
    isRunning: Boolean,
    listState: LazyListState,
    onLoadOlder: () -> Unit,
    onRetry: (String) -> Unit,
    modifier: Modifier = Modifier,
    /**
     * 快捷问题作为列表最后一项挂出来（欢迎态和对话中都只有这一处）：
     * 不再固定占据输入框上方的空间，也不会在「首条消息发出」时从列表跳到底部。
     */
    quickPrompts: List<String> = emptyList(),
    onQuickPrompt: (String) -> Unit = {},
    /** 阶段 D：提案卡回调由页面从 ViewModel 透传。 */
    proposalBusyId: String? = null,
    onConfirmProposal: (String) -> Unit = {},
    onIgnoreProposal: (String) -> Unit = {},
    onEditProposal: (String, String) -> Unit = { _, _ -> },
    onEditAndConfirmProposal: (String, String) -> Unit = { _, _ -> },
    /** A+C 合卡：多菜勾选后批量确认（选中逐条入账、未选逐条忽略）。 */
    onConfirmFoodLogGroup: (List<Pair<String, String>>, List<String>) -> Unit = { _, _ -> },
    onIgnoreFoodLogGroup: (List<String>) -> Unit = {},
    foodProgressByDate: Map<String, com.qingji.app.ui.viewmodel.FoodDayProgress> = emptyMap(),
    onUndoFoodLogGroup: (List<String>) -> Unit = {},
    onViewFoodRecords: () -> Unit = {},
    onRecordRecommendation: (String, String, List<com.qingji.app.data.ai.rich.AiFoodRecommendationItem>) -> Unit = { _, _, _ -> },
    /** 悬浮底栏高度：列表滚到最后一条时不被底栏遮挡 */
    bottomPadding: Dp = 6.dp,
    /** 列表顶距：静止第一条在胶囊下沿下方约 10dp，滚动时可滚到状态栏下沿、在头像后面淡出 */
    topPadding: Dp = 6.dp
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val maxBubbleWidth = maxWidth * ChatDimens.BubbleMaxWidthAi
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = ChatDimens.ListHPad,
                end = ChatDimens.ListHPad,
                top = topPadding,
                bottom = bottomPadding
            ),
            verticalArrangement = Arrangement.spacedBy(ChatDimens.ListGap)
        ) {
            if (hasOlderMessages) {
                item(key = "older") {
                    OlderMessagesRow(enabled = !isRunning, onLoadOlder = onLoadOlder)
                }
            }
            // 来源标签：从「单独占一行的大胶囊」压成一行小字，保留信息但不割裂（工单 4.3）
            item(key = "context") {
                Text(
                    text = s("来源 · ") + (context),
                    fontSize = 11.sp,
                    color = TextSecondary,
                    modifier = Modifier.padding(start = 2.dp, bottom = 2.dp)
                )
            }
            // 引导锚点只圈第一张候选/提案卡，不圈整页消息列表；
            // 还没有候选卡时锚点不存在，该步自动跳过（2026-12-30 mulin 真机同类收小）。
            val groups = groupFoodLogMessages(messages)
            val firstProposalGroupId = groups.firstOrNull { g -> g.any { it.proposal != null } }?.first()?.id
            items(groups, key = { it.first().id }) { group ->
              Box(
                modifier = if (group.first().id == firstProposalGroupId) {
                    Modifier.guideAnchor("ai_chat_candidate")
                } else Modifier
              ) {
                if (group.size > 1) {
                    // A+C 合卡：同一餐连续多道菜只画一张汇总勾选卡，数据仍分条。
                    FoodLogGroupCard(
                        items = group.map { msg ->
                            (msg.rich!!.payload as AiActionCardPayload) to msg.proposal!!
                        },
                        busy = group.any { it.proposal!!.id == proposalBusyId },
                        onConfirmGroup = onConfirmFoodLogGroup,
                        onIgnoreGroup = onIgnoreFoodLogGroup,
                        progress = foodProgressByDate[
                            runCatching {
                                JSONObject(group.first().proposal!!.afterJson).optString("date")
                            }.getOrNull()
                        ],
                        onUndoGroup = onUndoFoodLogGroup,
                        onViewRecords = onViewFoodRecords
                    )
                } else {
                val message = group.first()
                RichMessageRenderer(
                    message = message,
                    maxBubbleWidth = maxBubbleWidth,
                    canRetry = message.isError,
                    retryEnabled = !isRunning,
                    onRetry = { onRetry(message.id) },
                    proposalBusyId = proposalBusyId,
                    onConfirmProposal = onConfirmProposal,
                    onIgnoreProposal = onIgnoreProposal,
                    onEditProposal = onEditProposal,
                    onEditAndConfirmProposal = onEditAndConfirmProposal,
                    onRecordRecommendation = onRecordRecommendation
                )
                }
              }
            }
            if (quickPrompts.isNotEmpty()) {
                item(key = "quick-prompts") {
                    // 列表内左右留白已由 LazyColumn 的 contentPadding 提供，这里不再叠加
                    QuickPrompts(
                        prompts = quickPrompts,
                        enabled = !isRunning,
                        onPick = onQuickPrompt,
                        modifier = Modifier.padding(top = 4.dp),
                        contentPadding = PaddingValues(0.dp)
                    )
                }
            }
        }
    }
}

/** 「加载更早消息」：保留原能力，只是从大按钮改成居中小胶囊。 */
@Composable
private fun OlderMessagesRow(enabled: Boolean, onLoadOlder: () -> Unit) {
    Text(
        text = s("加载更早的消息"),
        fontSize = 12.sp,
        color = QingJiGreenDark,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(999.dp))
            .background(QingJiGreenLight)
            .clickable(enabled = enabled) { onLoadOlder() }
            .padding(vertical = 7.dp)
    )
}


/**
 * A+C 合卡分组（纯函数）：连续的 FOOD_LOG_ADD 候选、且同一日期同一餐次，才并成一组；
 * 单道、不同餐次/日期、被其他消息隔开的都不合，顺序不搬动。
 */
internal fun groupFoodLogMessages(messages: List<ChatMessageUi>): List<List<ChatMessageUi>> {
    fun foodKey(message: ChatMessageUi): String? {
        val payload = message.rich?.payload as? AiActionCardPayload ?: return null
        if (payload.actionType != "FOOD_LOG_ADD") return null
        val proposal = message.proposal ?: return null
        val json = runCatching { JSONObject(proposal.afterJson) }.getOrNull() ?: return null
        return json.optString("date") + "|" + json.optString("mealType")
    }
    val groups = mutableListOf<List<ChatMessageUi>>()
    var i = 0
    while (i < messages.size) {
        val key = foodKey(messages[i])
        if (key == null) {
            groups += listOf(messages[i]); i++
        } else {
            var j = i + 1
            while (j < messages.size && foodKey(messages[j]) == key) j++
            groups += messages.subList(i, j).toList(); i = j
        }
    }
    return groups
}
