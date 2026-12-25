package com.qingji.app.ui.screen

import com.qingji.app.ui.i18n.s

import androidx.compose.foundation.background
import com.qingji.app.ui.theme.pressable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.screen.selfdiscipline.statusLabelOf
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.TextSizes
import com.qingji.app.ui.viewmodel.SelfDisciplineViewModel
import java.time.LocalDate

/**
 * 首页「今日自律」：全部启用目标逐行列出，每个目标单独一个打卡入口。
 * 不再堆每日打卡/记冲动/历史三个快捷格——冲动与历史在目标列表/详情里，
 * 首页只做一件事：看今天状态、点打卡。「查看全部」进全部目标列表管理。
 * 没建目标时整块不显示；已暂停目标不在首页占位。
 */
@Composable
internal fun SelfDisciplineQuickCard(
    vm: SelfDisciplineViewModel,
    onOpen: () -> Unit,
    onCheckin: (Long) -> Unit
) {
    val goals by vm.goals.collectAsState(initial = emptyList())
    if (goals.isEmpty()) return
    val enabledGoals = goals.filter { it.isEnabled }
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(s("今日自律"), fontSize = TextSizes.CardTitle, fontWeight = FontWeight.SemiBold,
                color = TextPrimary, modifier = Modifier.weight(1f))
            Text(s("查看全部 ›"), fontSize = TextSizes.Caption, color = QingJiGreen,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).pressable(cornerRadius = 8.dp) { onOpen() }
                    .padding(horizontal = 6.dp, vertical = 4.dp))
        }
        enabledGoals.forEach { goal ->
            Spacer(Modifier.height(10.dp))
            GoalCheckinRow(vm, goal) { onCheckin(goal.id) }
        }
    }
}

@Composable
private fun GoalCheckinRow(
    vm: SelfDisciplineViewModel,
    goal: com.qingji.app.data.local.entity.SelfDisciplineGoalEntity,
    onCheckin: () -> Unit
) {
    val checkinsFlow = remember(goal.id) { vm.observeCheckins(goal.id) }
    val checkins by checkinsFlow.collectAsState(initial = emptyList())
    val todayCheckin = checkins.firstOrNull { it.localDate == LocalDate.now() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(s(goal.title), fontSize = TextSizes.Caption, fontWeight = FontWeight.Medium,
                color = TextPrimary)
            Text(
                if (todayCheckin == null) s("今天还没记录")
                else s("今天：") + s(statusLabelOf(todayCheckin.status)) +
                    if (todayCheckin.count > 1) " · " + s("今日{n}次").replace("{n}", todayCheckin.count.toString()) else "",
                fontSize = TextSizes.Caption,
                color = if (todayCheckin == null) TextSecondary else QingJiGreen
            )
        }
        Text(
            s("打卡"), fontSize = TextSizes.Caption, fontWeight = FontWeight.Medium,
            color = QingJiGreen,
            modifier = Modifier.clip(RoundedCornerShape(999.dp))
                // 卡内胶囊同口径：主题色半透明调，不用近实心浅色容器底
                .background(QingJiGreen.copy(alpha = 0.12f))
                .pressable(cornerRadius = 999.dp) { onCheckin() }
                .padding(horizontal = 14.dp, vertical = 7.dp)
        )
    }
}
