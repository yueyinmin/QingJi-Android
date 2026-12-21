package com.qingji.app.ui.screen.selfdiscipline

import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.qingji.app.data.local.entity.SelfDisciplineCheckinEntity
import com.qingji.app.data.local.entity.SelfDisciplineUrgeEntity
import com.qingji.app.domain.SelfDisciplineContracts
import com.qingji.app.ui.components.AppBottomSheet
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.screen.training.TrainingCalendarCard
import com.qingji.app.ui.theme.DangerRed
import com.qingji.app.ui.theme.Dimens
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.TextSizes
import com.qingji.app.ui.viewmodel.SelfDisciplineViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.i18n.sNow

/**
 * 历史日历（SD-008）。
 * 复用训练月历的格子（dateColors 着色），点某一天看当天完整记录。
 * 未记录的日子保持空白，绝不自动填成「符合目标」。
 */
@Composable
fun SelfDisciplineHistoryScreen(
    goalId: Long,
    vm: SelfDisciplineViewModel,
    onBack: () -> Unit
) {
    var month by remember { mutableStateOf(YearMonth.now()) }
    var selectedDate by remember { mutableStateOf<LocalDate?>(null) }
    var goalStart by remember { mutableStateOf<LocalDate?>(null) }

    LaunchedEffect(goalId) {
        goalStart = vm.getGoal(goalId)?.startDate
    }

    val checkinsFlow = remember(goalId, month) {
        vm.observeCheckinRange(goalId, month.atDay(1), month.atEndOfMonth())
    }
    val monthCheckins by checkinsFlow.collectAsState(initial = emptyList())
    val urges by remember(goalId) { vm.observeUrges(goalId) }.collectAsState(initial = emptyList())
    val remedies by remember(goalId) { vm.observeRemedies(goalId) }.collectAsState(initial = emptyList())
    val periods by remember(goalId) { vm.observePeriods(goalId) }.collectAsState(initial = emptyList())

    // 偏离日期从「周期结束原因」取：当天即使有自己的打卡，也要显示成偏离色
    val deviationPeriods = periods.filter {
        it.endReason == SelfDisciplineContracts.REASON_DEVIATION && it.endAt != null
    }

    // 月历热力：复用现有月历格子，颜色深浅随当天打卡次数（1 次浅、3 次以上最深）
    val dateColors: Map<LocalDate, Color> = buildMap {
        monthCheckins
            .filter { it.status != SelfDisciplineContracts.STATUS_SKIP }
            .forEach {
                val alpha = when {
                    it.count >= 3 -> 1f
                    it.count == 2 -> 0.7f
                    else -> 0.45f
                }
                put(it.localDate, statusColorOf(it.status).copy(alpha = alpha))
            }
        deviationPeriods
            .mapNotNull { it.endAt }
            .filter { YearMonth.from(it) == month }
            .forEach { put(it, DangerRed) }
        remedies
            .filter { it.type == SelfDisciplineContracts.INTERVENTION_LAPSE }
            .map { Instant.ofEpochMilli(it.occurredAt).atZone(ZoneId.systemDefault()).toLocalDate() }
            .filter { YearMonth.from(it) == month }
            .forEach { put(it, DangerRed) }
    }

    Column(modifier = Modifier.fillMaxSize().background(ScreenBackground)) {
        PageTopBar(title = s("历史记录"), onBack = onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .qingJiVerticalScrollWithEdgeFade()
                .padding(horizontal = Dimens.ScreenPadding)
        ) {
            Spacer(Modifier.height(12.dp))

            TrainingCalendarCard(
                month = month,
                trainingDates = emptySet(),
                onPrevMonth = { month = month.minusMonths(1) },
                onNextMonth = { month = month.plusMonths(1) },
                onSelectDate = { selectedDate = it },
                dateColors = dateColors,
                // 全屏页没有悬浮按钮，不需要让位
                fabSafeEnd = 0.dp,
                cellHeight = 36.dp
            )

            Spacer(Modifier.height(10.dp))
            SelfDisciplineLegend(modifier = Modifier.fillMaxWidth())

            Spacer(Modifier.height(12.dp))
            SectionCard {
                Text(
                    s("本月概览"),
                    fontSize = TextSizes.CardTitle,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Spacer(Modifier.height(10.dp))
                val onTarget = monthCheckins.count { it.status == SelfDisciplineContracts.STATUS_ON_TARGET }
                val offTarget = monthCheckins.count { it.status == SelfDisciplineContracts.STATUS_OFF_TARGET }
                val skipped = monthCheckins.count { it.status == SelfDisciplineContracts.STATUS_SKIP }
                Row(modifier = Modifier.fillMaxWidth()) {
                    MonthStat("$onTarget", s("符合"), Modifier.weight(1f))
                    MonthStat("$offTarget", s("偏离"), Modifier.weight(1f))
                    MonthStat("$skipped", s("暂不记录"), Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    s("颜色越深当天打卡次数越多。点任意一天看打卡和后悔药记录。"),
                    fontSize = TextSizes.Tiny,
                    color = TextSecondary
                )
            }
            Spacer(Modifier.height(Dimens.FabSpace))
        }
    }

    val day = selectedDate
    if (day != null) {
        DayDetailSheet(
            date = day,
            checkin = monthCheckins.firstOrNull { it.localDate == day },
            urgesOfDay = urges.filter { it.localDate() == day },
            remediesOfDay = remedies.filter {
                Instant.ofEpochMilli(it.occurredAt).atZone(ZoneId.systemDefault()).toLocalDate() == day
            },
            deviationPeriods = deviationPeriods.filter { it.endAt == day },
            isBeforeGoal = goalStart != null && day.isBefore(goalStart),
            onDismiss = { selectedDate = null }
        )
    }
}

/** 冲动记录的时间戳转成当地日期，用来判断「这一天有没有冲动」。 */
private fun SelfDisciplineUrgeEntity.localDate(): LocalDate =
    Instant.ofEpochMilli(occurredAt).atZone(ZoneId.systemDefault()).toLocalDate()

@Composable
private fun MonthStat(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontSize = TextSizes.CardTitle, fontWeight = FontWeight.Bold, color = QingJiGreen)
        Text(s(label), fontSize = TextSizes.Tiny, color = TextSecondary)
    }
}

@Composable
private fun DayDetailSheet(
    date: LocalDate,
    checkin: SelfDisciplineCheckinEntity?,
    urgesOfDay: List<SelfDisciplineUrgeEntity>,
    remediesOfDay: List<com.qingji.app.data.local.entity.SelfDisciplineInterventionEntity> = emptyList(),
    deviationPeriods: List<com.qingji.app.data.local.entity.SelfDisciplinePeriodEntity>,
    isBeforeGoal: Boolean,
    onDismiss: () -> Unit
) {
    AppBottomSheet(
        title = date.displayCn(includeYear = true),
        subtitle = when {
            isBeforeGoal -> s("这天在目标开始之前，不算有效日期")
            deviationPeriods.isNotEmpty() -> s("这天记录了目标偏离")
            checkin == null -> s("这天没有记录")
            else -> statusLabelOf(checkin.status)
        },
        confirmText = s("知道了"),
        onConfirm = {},
        // 当天记录多时可能超屏：限高滚动，知道了按钮固定
        scrollableContent = true,
        onDismiss = onDismiss
    ) {
        if (checkin == null && urgesOfDay.isEmpty() && remediesOfDay.isEmpty() && deviationPeriods.isEmpty()) {
            Text(
                if (isBeforeGoal) s("目标还没开始，这天不参与统计。") else s("这天没有打卡，也没有后悔药记录。"),
                fontSize = TextSizes.Body,
                color = TextSecondary
            )
            return@AppBottomSheet
        }

        if (deviationPeriods.isNotEmpty()) {
            Text(
                s("目标偏离记录：这天的偏离结束了当轮周期"),
                fontSize = TextSizes.Body,
                color = DangerRed
            )
            Spacer(Modifier.height(6.dp))
        }

        if (checkin != null) {
            Text(
                s("状态：") + (statusLabelOf(checkin.status)) +
                    if (checkin.count > 1) " · " + checkin.count + s("次") else "",
                fontSize = TextSizes.Body,
                color = TextPrimary
            )
            if (checkin.mood.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(s("情绪：") + s(checkin.mood), fontSize = TextSizes.Body, color = TextSecondary)
            }
            if (checkin.urgeLevel > 0) {
                Spacer(Modifier.height(6.dp))
                Text(s("冲动程度：") + (checkin.urgeLevel) + s(" 级"), fontSize = TextSizes.Body, color = TextSecondary)
            }
            val triggers = SelfDisciplineContracts.splitCsv(checkin.triggers)
            if (triggers.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(s("诱因：") + triggers.joinToString("、") { sNow(it) }, fontSize = TextSizes.Body, color = TextSecondary)
            }
            val coping = SelfDisciplineContracts.splitCsv(checkin.copingMethods)
            if (coping.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(s("应对：") + coping.joinToString("、") { sNow(it) }, fontSize = TextSizes.Body, color = TextSecondary)
            }
            if (checkin.note.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(s("备注：") + (checkin.note), fontSize = TextSizes.Body, color = TextSecondary)
            }
        }

        if (remediesOfDay.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text(
                s("这天的后悔药（") + (remediesOfDay.size) + s(" 次）"),
                fontSize = TextSizes.Body,
                fontWeight = FontWeight.Medium,
                color = TextPrimary
            )
            remediesOfDay.forEach { r ->
                Spacer(Modifier.height(6.dp))
                Text(
                    if (r.type == SelfDisciplineContracts.INTERVENTION_LAPSE)
                        s("已经破戒") + if (r.note.isNotBlank()) " · " + r.note else ""
                    else s("补救：") + s(r.type) +
                        if (r.effective == true) s(" · 有效") else "",
                    fontSize = TextSizes.Caption,
                    color = TextSecondary
                )
            }
        }

        if (urgesOfDay.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text(
                s("这天的冲动记录（") + (urgesOfDay.size) + s(" 次）"),
                fontSize = TextSizes.Body,
                fontWeight = FontWeight.Medium,
                color = TextPrimary
            )
            urgesOfDay.forEach { u ->
                Spacer(Modifier.height(6.dp))
                Text(
                    buildString {
                        append(s("强度 ") + (u.intensity) + s(" 级"))
                        if (u.trigger.isNotBlank()) append(s(" · 诱因 ") + (u.trigger))
                        if (u.copingMethod.isNotBlank()) append(s(" · 应对 ") + (u.copingMethod))
                        if (u.resolved) append(s(" · 已缓解"))
                    },
                    fontSize = TextSizes.Caption,
                    color = TextSecondary
                )
            }
        }
    }
}
