package com.qingji.app.ui.screen

import com.qingji.app.ui.i18n.s

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.qingji.app.ui.components.IconTones
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.components.container
import com.qingji.app.ui.screen.selfdiscipline.statusLabelOf
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.TextSizes
import com.qingji.app.ui.viewmodel.SelfDisciplineViewModel
import java.time.LocalDate
import kotlinx.coroutines.flow.flowOf


/**
 * 首页「今日自律」菜单（SD-001，2026-11-13 升级为菜单）。
 * 放在今日训练卡下面：上面一行是目标与今日状态，下面三个入口直接可用，
 * 不再需要先点进模块首页再找按钮。没建目标时整块不显示。
 */
@Composable
internal fun SelfDisciplineQuickCard(
    vm: SelfDisciplineViewModel,
    onOpen: () -> Unit,
    onCheckin: (Long) -> Unit,
    onUrge: (Long) -> Unit,
    onHistory: (Long) -> Unit
) {
    val goals by vm.goals.collectAsState(initial = emptyList())
    if (goals.isEmpty()) return
    // 已暂停/停用的目标不在首页占位（在「查看全部」目标列表里可恢复或删除）。
    val enabledGoals = goals.filter { it.isEnabled }
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(s("今日自律"), fontSize = TextSizes.CardTitle, fontWeight = FontWeight.SemiBold,
                color = TextPrimary, modifier = Modifier.weight(1f))
            Text(s("查看全部 ›"), fontSize = TextSizes.Caption, color = QingJiGreen,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onOpen() }
                    .padding(horizontal = 6.dp, vertical = 4.dp))
        }
        enabledGoals.forEachIndexed { index, goal ->
            if (index > 0) Spacer(Modifier.height(16.dp))
            Spacer(Modifier.height(10.dp))
            GoalQuickSection(vm, goal, { onCheckin(goal.id) }, { onUrge(goal.id) }, { onHistory(goal.id) })
        }
    }
}

@Composable
private fun GoalQuickSection(
    vm: SelfDisciplineViewModel,
    goal: com.qingji.app.data.local.entity.SelfDisciplineGoalEntity,
    onCheckin: () -> Unit,
    onUrge: () -> Unit,
    onHistory: () -> Unit
) {
    val checkinsFlow = remember(goal.id) { vm.observeCheckins(goal.id) }
    val checkins by checkinsFlow.collectAsState(initial = emptyList())
    val todayCheckin = checkins.firstOrNull { it.localDate == LocalDate.now() }
    val todayStatus = todayCheckin?.status
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(goal.title, fontSize = TextSizes.Caption, fontWeight = FontWeight.Medium,
            color = TextPrimary, modifier = Modifier.weight(1f))
        Text(if (todayStatus == null) s("今天还没记录") else s("今天：") + s(statusLabelOf(todayStatus)) +
                if ((todayCheckin?.count ?: 1) > 1) " ×${todayCheckin?.count}" else "",
            fontSize = TextSizes.Caption,
            color = if (todayStatus == null) TextSecondary else QingJiGreen)
    }
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SelfDisciplineMenuItem(s("每日打卡"), Icons.Outlined.CheckCircle, IconTones.Green, Modifier.weight(1f), onCheckin)
        if (com.qingji.app.domain.SelfDisciplineContracts.showsUrgeEntry(goal.goalType)) {
            SelfDisciplineMenuItem(s("记一次冲动"), Icons.Filled.Bolt, IconTones.Orange, Modifier.weight(1f), onUrge)
        }
        SelfDisciplineMenuItem(s("历史记录"), Icons.Outlined.History, IconTones.Blue, Modifier.weight(1f), onHistory)
    }
}


/** 今日自律菜单的一格：浅色圆角底 + 图标 + 名称。 */
@Composable
internal fun SelfDisciplineMenuItem(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tone: com.qingji.app.ui.components.IconTone,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(tone.container)
            .clickable { onClick() }
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = null, tint = tone.icon, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, fontSize = TextSizes.Tiny, color = TextPrimary, maxLines = 1)
    }
}
