package com.qingji.app.ui.screen.selfdiscipline

import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.qingji.app.data.local.entity.SelfDisciplineGoalEntity
import com.qingji.app.domain.GoalState
import com.qingji.app.domain.GoalStateMachine
import com.qingji.app.domain.SelfDisciplineContracts
import com.qingji.app.ui.components.AppDialog
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.components.PrimaryButton
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.theme.DangerRed
import com.qingji.app.ui.theme.Dimens
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.TextSizes
import com.qingji.app.ui.viewmodel.SelfDisciplineViewModel
import kotlinx.coroutines.launch
import com.qingji.app.ui.i18n.s

/**
 * 目标管理列表（SD-003）。
 * 支持多个目标并存：新建 / 编辑 / 暂停 / 恢复 / 设为首页 / 删除（二次确认）。
 * 暂停只改 isEnabled，历史周期和打卡一条都不动。
 */
@Composable
fun SelfDisciplineGoalsScreen(
    onBack: () -> Unit,
    vm: SelfDisciplineViewModel,
    onCreate: () -> Unit,
    onEdit: (Long) -> Unit,
    onOpenCheckin: (Long) -> Unit,
    onOpenRegret: (Long) -> Unit,
    onOpenHistory: (Long) -> Unit
) {
    val goals by vm.goals.collectAsState(initial = emptyList())
    val goalStates by vm.goalStates.collectAsState(initial = emptyMap())
    val primary by vm.primaryGoal.collectAsState()
    val scope = rememberCoroutineScope()
    var pendingDelete by remember { mutableStateOf<SelfDisciplineGoalEntity?>(null) }
    // 完成/放弃先确认（可恢复、历史保留，确认框里说清），暂停/恢复直接做。
    var pendingTransition by remember {
        mutableStateOf<Pair<SelfDisciplineGoalEntity, GoalState>?>(null)
    }

    Column(modifier = Modifier.fillMaxSize().background(ScreenBackground)) {
        PageTopBar(
            title = s("自律目标"),
            onBack = onBack,
            actionText = s("新建"),
            onAction = onCreate
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .qingJiVerticalScrollWithEdgeFade()
                .padding(horizontal = Dimens.ScreenPadding)
        ) {
            Spacer(Modifier.height(12.dp))

            if (goals.isEmpty()) {
                SectionCard {
                    Text(
                        s("还没有目标"),
                        fontSize = TextSizes.CardTitle,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        s("一个目标就是一段想坚持的行为改变。可以建多个，首页只突出显示其中一个。"),
                        fontSize = TextSizes.Body,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(12.dp))
                    PrimaryButton(text = s("新建目标"), onClick = onCreate)
                }
            } else {
                goals.forEach { goal ->
                    val state = GoalStateMachine.resolve(
                        goalStates[goal.id]?.token, goal.isEnabled
                    )
                    GoalCard(
                        vm = vm,
                        goal = goal,
                        state = state,
                        isPrimary = primary?.id == goal.id,
                        onCheckin = { onOpenCheckin(goal.id) },
                        onRegret = { onOpenRegret(goal.id) },
                        onHistory = { onOpenHistory(goal.id) },
                        onSetPrimary = { scope.launch { vm.setPrimaryGoal(goal.id) } },
                        onTransition = { target ->
                            if (target == GoalState.COMPLETED ||
                                target == GoalState.ABANDONED
                            ) {
                                pendingTransition = goal to target
                            } else {
                                scope.launch { vm.transitionGoalState(goal.id, target) }
                            }
                        },
                        onEdit = { onEdit(goal.id) },
                        onDelete = { pendingDelete = goal }
                    )
                    Spacer(Modifier.height(12.dp))
                }
                Text(
                    s("暂停、完成或放弃都不会删除历史记录，之后都能恢复进行中；删除才会连同周期和打卡一起清掉。"),
                    fontSize = TextSizes.Tiny,
                    color = TextSecondary,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
            Spacer(Modifier.height(Dimens.FabSpace))
        }
    }

    pendingTransition?.let { (goal, target) ->
        AppDialog(
            title = if (target == GoalState.COMPLETED) {
                s("把「") + s(goal.title) + s("」标记为已完成？")
            } else {
                s("放弃「") + s(goal.title) + s("」？")
            },
            onDismiss = { pendingTransition = null },
            confirmText = if (target == GoalState.COMPLETED) s("标记完成") else s("放弃目标"),
            danger = target == GoalState.ABANDONED,
            onConfirm = {
                scope.launch { vm.transitionGoalState(goal.id, target) }
                pendingTransition = null
            }
        ) {
            Text(
                s("当前周期会结束，历史周期和打卡都保留；之后可以在这里恢复进行中。"),
                fontSize = TextSizes.Body,
                color = TextSecondary
            )
        }
    }

    pendingDelete?.let { goal ->
        AppDialog(
            title = s("删除「") + s(goal.title) + s("」？"),
            onDismiss = { pendingDelete = null },
            confirmText = s("删除"),
            danger = true,
            onConfirm = {
                scope.launch { vm.deleteGoal(goal.id) }
                pendingDelete = null
            }
        ) {
            Text(
                s("这个目标名下的所有周期、打卡、后悔药记录都会一起删除，无法恢复。"),
                fontSize = TextSizes.Body,
                color = TextSecondary
            )
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun GoalCard(
    vm: SelfDisciplineViewModel,
    goal: SelfDisciplineGoalEntity,
    state: GoalState,
    isPrimary: Boolean,
    onCheckin: () -> Unit,
    onRegret: () -> Unit,
    onHistory: () -> Unit,
    onSetPrimary: () -> Unit,
    onTransition: (GoalState) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                s(goal.title),
                fontSize = TextSizes.CardTitle,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
                modifier = Modifier.weight(1f)
            )
            // 状态胶囊：进行中 / 已暂停 / 已完成 / 已放弃（Goal 状态机）
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(Dimens.PillCorner))
                    .background(
                        if (state == GoalState.ACTIVE) QingJiGreenLight else PageBackground
                    )
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Box(
                    Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(
                            if (state == GoalState.ACTIVE) QingJiGreen else TextSecondary
                        )
                )
                Spacer(Modifier.size(4.dp))
                Text(
                    s(
                        when (state) {
                            GoalState.ACTIVE -> "进行中"
                            GoalState.PAUSED -> "已暂停"
                            GoalState.COMPLETED -> "已完成"
                            GoalState.ABANDONED -> "已放弃"
                        }
                    ),
                    fontSize = TextSizes.Tiny,
                    color = if (state == GoalState.ACTIVE) QingJiGreen else TextSecondary
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            buildString {
                append(s(SelfDisciplineContracts.GOAL_TYPE_LABELS[goal.goalType] ?: s("自定义目标")))
                append(s(" · 开始于 "))
                append(goal.startDate.displayCn())
                append(" · ")
                append(if (goal.targetDays > 0) "" + (goal.targetDays) + s(" 天目标") else s("长期目标"))
            },
            fontSize = TextSizes.Caption,
            color = TextSecondary
        )
        // 今日打卡状态（含次数 ×N），每个目标单独打卡
        val checkinsFlow = remember(goal.id) { vm.observeCheckins(goal.id) }
        val checkins by checkinsFlow.collectAsState(initial = emptyList())
        val todayCheckin = checkins.firstOrNull { it.localDate == java.time.LocalDate.now() }
        Spacer(Modifier.height(4.dp))
        Text(
            if (todayCheckin == null) s("今天还没记录")
            else s("今天：") + s(statusLabelOf(todayCheckin.status)) +
                if (todayCheckin.count > 1) " · " + s("今日{n}次").replace("{n}", todayCheckin.count.toString()) else "",
            fontSize = TextSizes.Caption,
            color = if (todayCheckin == null) TextSecondary else QingJiGreen
        )
        if (isPrimary) {
            Spacer(Modifier.height(6.dp))
            Text(s("首页突出显示"), fontSize = TextSizes.Tiny, color = QingJiGreen)
        }
        Spacer(Modifier.height(10.dp))
        // 第一行：每个目标自己的日常入口（单独打卡 / 后悔药 / 历史）。
        // 非进行中不给打卡入口，免得给已完成/已放弃的目标记新打卡。
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (state == GoalState.ACTIVE) {
                GoalAction(s("打卡"), QingJiGreen, onCheckin)
                if (SelfDisciplineContracts.showsRegretEntry(goal.goalType)) {
                    GoalAction(s("后悔药"), QingJiGreen, onRegret)
                }
            }
            GoalAction(s("历史记录"), QingJiGreen, onHistory)
        }
        // 第二行：状态流转（按状态机只给合法下一步）+ 管理动作。
        // 动作多时允许换行，大字下不挤压截断。
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (state == GoalState.ACTIVE && !isPrimary) {
                GoalAction(s("设为首页"), QingJiGreen, onSetPrimary)
            }
            GoalStateMachine.nextStates(state).forEach { target ->
                GoalAction(
                    label = s(
                        when (target) {
                            GoalState.ACTIVE -> "恢复进行中"
                            GoalState.PAUSED -> "暂停"
                            GoalState.COMPLETED -> "标记完成"
                            GoalState.ABANDONED -> "放弃"
                        }
                    ),
                    color = if (target == GoalState.ABANDONED) DangerRed else QingJiGreen,
                    onClick = { onTransition(target) }
                )
            }
            GoalAction(s("编辑"), QingJiGreen, onEdit)
            GoalAction(s("删除"), DangerRed, onDelete)
        }
    }
}

@Composable
private fun GoalAction(label: String, color: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    Text(
        text = s(label),
        fontSize = TextSizes.Caption,
        color = color,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 6.dp)
    )
}
