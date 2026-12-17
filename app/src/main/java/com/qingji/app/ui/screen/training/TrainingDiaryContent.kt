package com.qingji.app.ui.screen.training
import com.qingji.app.ui.i18n.sNow
import com.qingji.app.ui.i18n.exerciseSnapshotDisplayName
import com.qingji.app.ui.i18n.repsUnit
import com.qingji.app.ui.i18n.repsUnitNow
import com.qingji.app.ui.i18n.setsUnit
import com.qingji.app.ui.i18n.setsUnitNow
import com.qingji.app.ui.i18n.s

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.data.local.TrainingSeed
import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.data.local.entity.WorkoutExercise
import com.qingji.app.data.local.entity.WorkoutSession
import com.qingji.app.domain.AppClock
import com.qingji.app.domain.MealRules
import com.qingji.app.domain.TrainingMath
import com.qingji.app.ui.components.AppBottomSheet
import com.qingji.app.ui.components.AppDialog
import com.qingji.app.ui.components.AppDropdownMenu
import com.qingji.app.ui.components.AppDropdownMenuItem
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.components.MonthPickerSheet
import com.qingji.app.ui.theme.Dimens
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.TextSizes
import com.qingji.app.ui.viewmodel.TrainingViewModel
import kotlinx.coroutines.delay
import java.time.YearMonth

/**
 * 训练日记视图：月/周切换 → 月历 → 训练记录 → 每日汇总 → 本月总结 + 明细弹层。
 * 日记页「训练日记」胶囊和「我的 → 训练记录」全屏页共用这一块，
 * 全屏页把 showModeSwitch 关掉，避免顶上出现两个切换条。
 */
/**
 * 日期切换内容容器（2026-11-21 闪烁修复）：
 * 旧实现用 key(date) + 初始 alpha=0 再淡入，切日期瞬间内容先"消失"再出现，
 * 真机录屏里就是下方整块内容闪一下——用户明确反馈像 bug。
 * 现在内容随 date 直接渲染、alpha 恒 1；高度平滑交给外层 animateContentSize，
 * 不再做"先消失后淡入"。日期变化时数据由调用的 daySummary/dayFoods 携带日期校验。
 * date 参数保留仅为调用点语义清晰（内容自身已按 activeDate 计算）。
 */
@Composable
private fun DateFadeBox(date: java.time.LocalDate, content: @Composable () -> Unit) {
    // 必须用 Column：内容是多张场次卡，Box 会把它们重叠堆在同一位置，
    // 后面的卡盖住前面的头部（真机出现「1 个动作」卡盖住 3 动作场次、
    // 首个动作名被上卡底边遮住像被压扁）。
    Column { content() }
}

/** 项目时长文案：不足 1 分钟显示秒，避免 45 秒被整数除法显示成「0 分钟」。 */
internal fun formatWorkoutItemDurationSec(durationSec: Long): String =
    if (durationSec < 60) "$durationSec" + sNow(" 秒")
    else "${durationSec / 60}" + sNow(" 分钟")

/** 无 ripple 点击：日期切换类小控件不要灰色涟漪，避免被误认为「灰色选中卡片」。 */
@Composable
private fun Modifier.dateClickable(enabled: Boolean = true, onClick: () -> Unit): Modifier = this.clickable(
    enabled = enabled,
    interactionSource = remember { MutableInteractionSource() },
    indication = null,
    onClick = onClick
)

@Composable
fun TrainingDiaryContent(
    vm: TrainingViewModel,
    onStartTraining: () -> Unit,
    onEditSession: () -> Unit,
    /** 2026-11-18：补记一次力量训练（先进补记模式再跳进行中页）。 */
    onBackfill: () -> Unit = {},
    /**
     * 日记页把开始/补记收进标题右上角加号下拉，这里不再画两颗整宽按钮，
     * 传 false；「我的 → 训练记录」全屏页没有日记标题栏，保持默认 true，
     * 入口不丢。
     */
    showStartActions: Boolean = true,
    modifier: Modifier = Modifier,
    /**
     * V2 工单：月份和滚动状态提到调用方（DiaryScreen）。
     * AnimatedContent 在切换结束后会 dispose 旧内容，状态留在这里会被重建、丢掉；
     * 由外层持有才能保证「训练 ↔ 心情」来回切换后月份和滚动位置都不变。
     * 全屏训练记录页不传，走默认值，行为与以前完全一致。
     */
    month: YearMonth = YearMonth.now(),
    onMonthChange: (YearMonth) -> Unit = {},
    scrollState: ScrollState = rememberScrollState(),
    /**
     * 日期切换修复工单：selectedDate 也提到外层（与 month 同理，AnimatedContent 切
     * Tab 会 dispose 重建，留在这里会在切心情日记再回来时重置为今天）。
     * 默认 null = 本组件内部持有（全屏训练记录页走此路径，行为不变）。
     */
    selectedDate: java.time.LocalDate? = null,
    onSelectedDateChange: (java.time.LocalDate) -> Unit = {}
) {
    val sessions by vm.sessions.collectAsState()
    val allExercises by vm.allWorkoutExercises.collectAsState()
    // 分类标签取数：复用动作库流（种子 + 自定义），按 exerciseUuid 查 category，不改数据库
    val libraryExercises by vm.exercises.collectAsState()
    val categoryByExerciseUuid = remember(libraryExercises) {
        libraryExercises.associate { it.uuid to it.category }
    }
    // B1.1：历史展示的统一数据源（力量 + 有氧 + HIIT/柔韧/其他）
    val allItems by vm.allSessionItems.collectAsState()
    val unit by vm.unit.collectAsState()
    val message by vm.message.collectAsState()

    var weekMode by remember { mutableStateOf(false) }
    var detailUuid by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<String?>(null) }
    // QJ 日记日期查询：点「训练记录」旁的日期弹首页同款月历（不动外层月份/Tab 状态）
    var showDatePicker by remember { mutableStateOf(false) }

    // ---------- 健康体系 V1.1（工单 10.4）：月历选日期 → 每日健康汇总 ----------
    val context = androidx.compose.ui.platform.LocalContext.current
    val healthRepo = remember(context) {
        com.qingji.app.data.repository.DailyHealthRepository(context)
    }
    // 受控/非受控双模：外层传了就用外层状态（切 Tab 保留），否则内部自持（全屏页）
    var internalSelectedDate by remember { mutableStateOf(com.qingji.app.domain.AppClock.today()) }
    val activeDate = selectedDate ?: internalSelectedDate
    fun pickDate(date: java.time.LocalDate) {
        if (selectedDate != null) onSelectedDateChange(date) else internalSelectedDate = date
    }
    // 闪烁修复（2026-11-23）：按日期缓存查询结果。切到已看过的日期立刻有数据、
    // 不发空态；切到新日期虽要查一次，但 Room 本地查询通常一帧内完成。
    // 缓存键就是日期，天然不会把旧日期数据误显示到新日期。
    val summaryCache = remember { mutableStateMapOf<java.time.LocalDate, com.qingji.app.data.local.entity.DailyHealthSummaryEntity?>() }
    val latestActiveDate = rememberUpdatedState(activeDate)
    LaunchedEffect(activeDate) {
        val target = activeDate
        if (target in summaryCache) return@LaunchedEffect  // 已缓存，直接渲染，零空态
        val result = healthRepo.summaryFor(target)
        // 竞态防护：查询期间用户又切了日期，丢弃这次结果。
        if (target == latestActiveDate.value) summaryCache[target] = result
    }
    val daySummary = summaryCache[activeDate]

    // 当天饮食明细：同样按日期缓存，切回看过的日期不再清空闪空态。
    val foodRepo = remember(context) { com.qingji.app.data.repository.QingJiRepository(context) }
    val foodCache = remember { mutableStateMapOf<java.time.LocalDate, List<FoodLog>>() }
    LaunchedEffect(activeDate, foodRepo) {
        val target = activeDate
        foodRepo.observeFoodLogs(target).collect { logs ->
            if (target == latestActiveDate.value) {
                foodCache[target] = logs.filter { it.date == target }
            }
        }
    }
    val dayFoods by remember(activeDate, foodCache) {
        derivedStateOf { foodCache[activeDate].orEmpty() }
    }

    val bySession = remember(allExercises) { allExercises.groupBy { it.sessionUuid } }
    val byItemSession = remember(allItems) { allItems.groupBy { it.sessionUuid } }
    val trainingDates = remember(sessions) { sessions.map { it.date }.toSet() }
    val monthSessions = sessions.filter { YearMonth.from(it.date) == month }
    val monthMinutes = monthSessions.sumOf { it.durationMinutes.coerceIn(0, 480) }
    val monthSets = monthSessions.sumOf { s ->
        bySession[s.uuid].orEmpty().sumOf { TrainingMath.decodeSets(it.setsJson).size }
    }

    // 轻提示：2 秒后自己消失，不打断操作
    if (message != null) {
        LaunchedEffect(message) {
            delay(2000)
            vm.consumeMessage()
        }
    }

    Box(modifier = modifier.fillMaxSize().background(PageBackground)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(horizontal = Dimens.ScreenPadding)
        ) {
            Spacer(Modifier.height(12.dp))
            if (message != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Dimens.ItemCorner))
                        .background(QingJiGreenLight)
                        .padding(10.dp)
                ) {
                    Text(message.orEmpty(), fontSize = TextSizes.Caption, color = QingJiGreen)
                }
                Spacer(Modifier.height(8.dp))
            }

            // 开始/补记：日记页在标题右上角加号下拉（showStartActions=false，
            // 月历直接上移，与心情页主按钮高度接近、切换不跳）；
            // 全屏训练记录页无标题栏，仍在这里显示两颗按钮。
            if (showStartActions) {
                DiaryPrimaryButton(s("开始训练"), onStartTraining)
                Spacer(Modifier.height(8.dp))
                androidx.compose.material3.OutlinedButton(
                    onClick = {
                        vm.startBackfill()
                        onBackfill()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(s("补记一次（昨天忘了记？点这里）"), fontSize = TextSizes.Body)
                }
                Spacer(Modifier.height(12.dp))
            }

            // 月/周切换（健身日历合并）：日历在上，每日健康汇总在日历下随选日期切换。
            Row(
                modifier = Modifier.fillMaxWidth().height(DiaryHeaderRowHeight)
                    .clip(RoundedCornerShape(999.dp))
                    .background(QingJiGreenLight).padding(4.dp)
            ) {
                listOf(false to s("月视图"), true to s("周视图")).forEach { (week, label) ->
                    Box(
                        modifier = Modifier.weight(1f).fillMaxHeight()
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (weekMode == week) androidx.compose.ui.graphics.Color.White else androidx.compose.ui.graphics.Color.Transparent)
                            .dateClickable { weekMode = week },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(label, fontSize = TextSizes.Body,
                            fontWeight = if (weekMode == week) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (weekMode == week) QingJiGreen else TextSecondary)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            if (weekMode) {
                TrainingWeekCard(
                    activeDate = activeDate,
                    sessions = sessions,
                    exercisesBySession = bySession,
                    categoryByExerciseUuid = categoryByExerciseUuid,
                    onSelectDate = { pickDate(it); onMonthChange(YearMonth.from(it)) }
                )
            } else {
                TrainingCalendarCard(
                    month = month,
                    trainingDates = trainingDates,
                    selectedDate = activeDate,
                    onPrevMonth = { onMonthChange(month.minusMonths(1)) },
                    onNextMonth = { onMonthChange(month.plusMonths(1)) },
                    onSelectDate = { pickDate(it) }
                )
            }
            Spacer(Modifier.height(12.dp))

            // QJ 日记日期查询：标题行带日期入口（复用首页 MonthPickerSheet）+ 前后一天切换；
            // 只显示选中日期的训练记录，没有就简洁空态，不回退、不平铺其它日期。
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s("训练记录"), fontSize = TextSizes.CardTitle,
                    fontWeight = FontWeight.SemiBold, color = TextPrimary,
                    modifier = Modifier.weight(1f))
                Text("‹", fontSize = 20.sp, color = TextSecondary,
                    modifier = Modifier.dateClickable {
                        val next = activeDate.minusDays(1)
                        pickDate(next)
                        onMonthChange(YearMonth.from(next))
                    }.padding(horizontal = 8.dp))
                Text(
                    text = if (activeDate == com.qingji.app.domain.AppClock.today())
                        s("今天") else activeDate.toString(),
                    fontSize = TextSizes.Caption, color = com.qingji.app.ui.theme.QingJiGreen,
                    modifier = Modifier.dateClickable { showDatePicker = true }.padding(4.dp)
                )
                Text("›", fontSize = 20.sp,
                    color = if (activeDate >= com.qingji.app.domain.AppClock.today())
                        TextSecondary.copy(alpha = 0.4f) else TextSecondary,
                    modifier = Modifier.dateClickable(enabled = activeDate < com.qingji.app.domain.AppClock.today()) {
                        val next = activeDate.plusDays(1)
                        pickDate(next)
                        onMonthChange(YearMonth.from(next))
                    }.padding(horizontal = 8.dp))
            }
            Spacer(Modifier.height(8.dp))

            // 日期切换动画修复：原来用 Crossfade，新旧两套内容会同时参与测量、
            // 高度取 max 再收缩，配合下方汇总卡清空，视觉上就是「下方内容跳一下像 bug」。
            // 改为直接渲染当天内容 + animateContentSize：只有高度平滑过渡，
            // 日历/统计卡与外层 verticalScroll 位置完全不动。
            Box(modifier = Modifier.animateContentSize(animationSpec = tween(
                durationMillis = 200, easing = FastOutSlowInEasing
            ))) {
                DateFadeBox(activeDate) {
                    val daySessions = sessions.filter { it.date == activeDate }
                    if (daySessions.isEmpty()) {
                        SectionCard {
                            Text(s("这一天还没有训练记录"), fontSize = TextSizes.Body, color = TextSecondary)
                        }
                    } else {
                        daySessions.forEach { s ->
                            SessionRow(
                                session = s,
                                exercises = bySession[s.uuid].orEmpty(),
                                categoryByExerciseUuid = categoryByExerciseUuid,
                                extraItems = byItemSession[s.uuid].orEmpty()
                                    .filter { it !is com.qingji.app.domain.WorkoutItem.Strength },
                                unit = unit,
                                onDetail = { detailUuid = s.uuid },
                                onEdit = { vm.editSession(s.uuid) { onEditSession() } },
                                onDelete = { pendingDelete = s.uuid }
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))

            // ---------- 每日汇总 + 当天饮食合并为一张卡 ----------
            Box(modifier = Modifier.animateContentSize(animationSpec = tween(
                durationMillis = 200, easing = FastOutSlowInEasing
            ))) {
                DateFadeBox(activeDate) {
                    DailyHealthSummaryCard(
                        summary = daySummary?.takeIf { it.date == activeDate },
                        footer = { DayFoodDetailCard(foods = dayFoods, embedded = true) }
                    )
                }
            }
            Spacer(Modifier.height(12.dp))

            // ---------- 本月总结：数字全部由明细累加，不手写 ----------
            SectionCard {
                Text(s("本月训练"), fontSize = TextSizes.CardTitle,
                    fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    DiarySummaryItem("${monthSessions.size}", s("训练次数"), Modifier.weight(1f))
                    DiarySummaryItem("$monthMinutes", s("总时长分钟"), Modifier.weight(1f))
                    DiarySummaryItem("$monthSets", s("总组数"), Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(12.dp))

            // v9：悬浮底栏会盖住页尾内容，滚动尾部让出 Dock 高度
            val settings = com.qingji.app.data.prefs.SettingsStore.observe(
                androidx.compose.ui.platform.LocalContext.current
            ).collectAsState(initial = com.qingji.app.data.prefs.QingJiSettings()).value
            Spacer(Modifier.height(if (settings.floatingBottomBar) 116.dp else Dimens.FabSpace))
        }
    }

    // ---------- 明细弹层 ----------
    detailUuid?.let { uuid ->
        val session = sessions.firstOrNull { it.uuid == uuid }
        val items = bySession[uuid].orEmpty()
        val sessionItems = byItemSession[uuid].orEmpty()
        val nonStrengthItems = sessionItems.filter { it !is com.qingji.app.domain.WorkoutItem.Strength }
        val sheetTitle = session?.note?.takeIf { it.isNotBlank() }
            ?: items.singleOrNull()?.exerciseNameSnapshot?.takeIf { it.isNotBlank() }?.let { exerciseSnapshotDisplayName(it) }
            ?: when {
                items.isEmpty() -> s("训练记录")
                nonStrengthItems.isEmpty() -> s("力量训练")
                else -> s("混合训练")
            }
        AppBottomSheet(
            title = sheetTitle,
            subtitle = session?.date?.toString().orEmpty(),
            skipPartiallyExpanded = true,
            onDismiss = { detailUuid = null }
        ) {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                // QJ 来源信息：从计划启动的训练显示来源快照，手动训练不显示
                session?.source?.takeIf { it.startsWith("plan:") }?.let { src ->
                    Text(
                        s("来自计划：") + src.removePrefix("plan:"),
                        fontSize = TextSizes.Caption, color = QingJiGreen
                    )
                    Spacer(Modifier.height(8.dp))
                }
                // 标题 / 速记：历史会话也能补/改，走 note 单列更新，不重算消耗。
                var noteDraft by remember(uuid) { mutableStateOf(session?.note.orEmpty()) }
                OutlinedTextField(
                    value = noteDraft,
                    onValueChange = { noteDraft = it },
                    label = { Text(s("训练标题 / 速记")) },
                    placeholder = { Text(s("给这次训练留个备注，例如：胸部强化、卧推突破60kg")) },
                    singleLine = true,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                TextButton(
                    onClick = { vm.updateSessionNote(uuid, noteDraft) },
                    enabled = noteDraft != session?.note.orEmpty()
                ) {
                    Text(s("保存备注"), fontSize = TextSizes.Caption, color = QingJiGreen)
                }
                Spacer(Modifier.height(12.dp))

                items.forEach { item ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // QJ UI 统一：与计划/开始训练同款动作缩略图
                        com.qingji.app.ui.components.TrainingExerciseThumbnail(
                            exerciseUuid = item.exerciseUuid, fallbackName = item.exerciseNameSnapshot
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(exerciseSnapshotDisplayName(item.exerciseNameSnapshot), fontSize = TextSizes.CardTitle,
                            fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    }
                    Spacer(Modifier.height(4.dp))
                    TrainingMath.decodeSets(item.setsJson).forEachIndexed { i, set ->
                        val weightText = if (set.weightKg > 0.0) {
                            val shown = com.qingji.app.domain.WeightUnit.toDisplay(set.weightKg, unit)
                            "%.1f %s × ".format(shown, com.qingji.app.domain.WeightUnit.symbol(unit))
                        } else ""
                        Text(
                            s("  第 ") + (i + 1) + s(" 组：") + weightText + set.reps + repsUnit() +
                                if (set.rpe > 0) " · RPE ${set.rpe}" else "",
                            fontSize = TextSizes.Body, color = TextPrimary
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                }
                // B1.1：有氧 / HIIT / 柔韧 / 其他按各自字段展示，不再空白组或混入力量。
                nonStrengthItems.sortedBy { it.order }.forEach { item ->
                    val (label, detail) = when (item) {
                        is com.qingji.app.domain.WorkoutItem.Cardio -> s("有氧") to buildString {
                            if (item.durationSec > 0) append(formatWorkoutItemDurationSec(item.durationSec))
                            item.distanceMeters?.let { append(" · " + "%.2f".format(it / 1000.0) + sNow(" 公里")) }
                            item.intensity?.let { append(sNow(" · 强度 ") + it) }
                            if (item.calculatedKcal > 0) append(sNow(" · 约 ") + item.calculatedKcal.toInt() + sNow(" 千卡"))
                        }
                        is com.qingji.app.domain.WorkoutItem.Hiit -> "HIIT" to
                            if (item.rounds > 0 && (item.workSec > 0 || item.restSec > 0))
                                "${item.workSec}" + s("s 工作 / ") + item.restSec + s("s 休息 × ") + item.rounds + s(" 轮")
                            else ""
                        is com.qingji.app.domain.WorkoutItem.Flexibility -> s("柔韧") to
                            listOfNotNull(
                                if (item.durationSec > 0) formatWorkoutItemDurationSec(item.durationSec) else null,
                                item.content.takeIf { it.isNotBlank() }
                            ).joinToString(" · ")
                        is com.qingji.app.domain.WorkoutItem.Other -> s("其他") to
                            listOfNotNull(
                                if (item.durationSec > 0) formatWorkoutItemDurationSec(item.durationSec) else null,
                                item.reps?.takeIf { it > 0 }?.let { "$it" + repsUnitNow() }
                            ).joinToString(" · ")
                        else -> s("未知") to s("保留原始数据")
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("$label · ${item.name}", fontSize = TextSizes.CardTitle,
                        fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    if (detail.isNotBlank()) Text("  $detail", fontSize = TextSizes.Body, color = TextPrimary)
                }
                val allSets = items.flatMap { TrainingMath.decodeSets(it.setsJson) }
                val volume = TrainingMath.sessionVolume(allSets)
                val summaryParts = listOfNotNull(
                    (session?.durationMinutes ?: 0).takeIf { it in 1..480 }?.let { s("总时长 ") + it + s(" 分钟") },
                    allSets.size.takeIf { it > 0 }?.let { s("总组数 ") + it + setsUnit() },
                    if (volume > 0.0) s("训练量 ") + TrainingMath.formatVolume(volume, unit) else null
                )
                if (summaryParts.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(summaryParts.joinToString(" · "),
                        fontSize = TextSizes.Caption, color = TextSecondary)
                }
                if (volume > 0.0) Text(s("训练量是「重量 × 次数」的加总，估算值，仅供参考。"),
                    fontSize = TextSizes.Tiny, color = TextSecondary)
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    // ---------- 删除确认 ----------
    pendingDelete?.let { uuid ->
        AppDialog(
            title = s("删掉这次训练？"),
            confirmText = s("删除"),
            danger = true,
            onConfirm = {
                vm.deleteSession(uuid)
                pendingDelete = null
                detailUuid = null
            },
            onDismiss = { pendingDelete = null }
        ) {
            Text(s("这次训练的所有组记录都会一起删掉，删了找不回来。"),
                fontSize = 14.sp, color = TextPrimary)
        }
    }

    // QJ 日记日期查询：复用首页 MonthPickerSheet（只改本页选日期，不动外层月份/Tab）
    if (showDatePicker) {
        MonthPickerSheet(
            selected = activeDate,
            onSelect = {
                pickDate(it)
                onMonthChange(YearMonth.from(it))
            },
            onDismiss = { showDatePicker = false }
        )
    }
}

/**
 * 标签限长兜底：限长截断，最多 2 个，超出 +N。
 * 分类标签本身只有 4 字（背部训练等），限长只作兜底；英文在展示层走 s() 短词，不经这里截断。
 */
internal fun weekTrainingLabels(raw: List<String>): List<String> {
    val cleaned = raw.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        .map { if (it.length > 6) it.take(6) + "…" else it }
    return if (cleaned.size <= 2) cleaned else cleaned.take(2) + "+${cleaned.size - 2}"
}

/**
 * 训练分类标签（2026-12-16 mulin 口径）：不是给动作库贴标签，而是训练后按
 * 当天/该次训练动作在动作库里的分类自动给那次训练打标签，如背部动作多标「背部训练」；
 * 动作库标了分类就按分类来，不拿训练备注和动作名当标签。
 * [categories] 与动作同序（通过 exerciseUuid 查动作库 category，种子 + 自定义同表）；
 * 查不到分类的动作（老记录/动作已删）传空串或未知值，不产生标签；
 * 有训练但全查不到时兜底「力量训练」。
 * 去重后按该分类当天动作数降序、同数按首次出现，最多 2 个、超出 +N。
 * 返回中文标签，展示层再走 s() 翻译成英文短词。
 */
internal fun trainingCategoryLabels(
    categories: List<String>,
    hasTraining: Boolean = false
): List<String> {
    val labelByCategory = TrainingSeed.CATEGORY_LABELS.toMap()
    val counts = LinkedHashMap<String, Int>()
    categories.forEach { category ->
        if (category in labelByCategory) {
            counts[category] = (counts[category] ?: 0) + 1
        }
    }
    // LinkedHashMap 保留首次出现序，sortedByDescending 为稳定排序，同数保持首次出现序
    val ordered = counts.entries.sortedByDescending { it.value }
        .map { labelByCategory.getValue(it.key) + "训练" }
    if (ordered.isEmpty()) return if (hasTraining) listOf("力量训练") else emptyList()
    return weekTrainingLabels(ordered)
}

@Composable
private fun TrainingWeekCard(
    activeDate: java.time.LocalDate,
    sessions: List<WorkoutSession>,
    exercisesBySession: Map<String, List<WorkoutExercise>>,
    categoryByExerciseUuid: Map<String, String>,
    onSelectDate: (java.time.LocalDate) -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val ledger by remember(context) {
        com.qingji.app.data.repository.HealthRepository(context).observeAllLedger()
    }.collectAsState(initial = emptyList())
    val weekStart = com.qingji.app.domain.WeekStart.weekStart(
        activeDate, com.qingji.app.ui.LocalAppSettings.current.weekStartDay
    )
    val weekDates = (0L..6L).map { weekStart.plusDays(it) }
    val weekSessions = sessions.filter { it.date in weekDates }
    val weekMinutes = weekSessions.sumOf { it.durationMinutes.coerceIn(0, 480) }
    // 千卡走热量账本（来源唯一去重），不与 exercise_log 镜像相加
    val weekKcal = ledger.filter { it.date in weekDates }.sumOf { it.caloriesGross }
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("‹", fontSize = 20.sp, color = TextSecondary,
                modifier = Modifier.dateClickable { onSelectDate(activeDate.minusDays(7)) }
                    .padding(horizontal = 8.dp))
            Text(
                weekStart.toString() + " - " + weekDates.last().toString(),
                fontSize = TextSizes.CardTitle, fontWeight = FontWeight.SemiBold,
                color = TextPrimary, modifier = Modifier.weight(1f)
            )
            Text("›", fontSize = 20.sp, color = TextSecondary,
                modifier = Modifier.dateClickable { onSelectDate(activeDate.plusDays(7)) }
                    .padding(horizontal = 8.dp))
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                "${weekSessions.map { it.date }.distinct().size}" + s("天"),
                "$weekMinutes" + s("分钟"),
                "${weekKcal.toInt()}" + s("千卡")
            ).forEach { text ->
                Box(
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(999.dp))
                        .background(QingJiGreenLight).padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(text, fontSize = TextSizes.Body, fontWeight = FontWeight.SemiBold, color = QingJiGreen)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            weekDates.forEach { date ->
                val daySessions = sessions.filter { it.date == date }
                // 标签按当天动作的分类自动打（如背部动作多标「背部训练」），
                // 不拿训练备注和动作名当标签；查不到分类的动作不产生标签。
                val labels = trainingCategoryLabels(
                    categories = daySessions.flatMap { session ->
                        exercisesBySession[session.uuid].orEmpty()
                            .map { categoryByExerciseUuid[it.exerciseUuid].orEmpty() }
                    },
                    hasTraining = daySessions.isNotEmpty()
                )
                val dayKcal = ledger.filter { it.date == date }.sumOf { it.caloriesGross }
                val dayMinutes = daySessions.sumOf { it.durationMinutes.coerceIn(0, 480) }
                Column(
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                        .dateClickable { onSelectDate(date) }.padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(s(listOf("一", "二", "三", "四", "五", "六", "日")[date.dayOfWeek.value - 1]),
                        fontSize = TextSizes.Tiny, color = TextSecondary)
                    Text(date.dayOfMonth.toString(), fontSize = TextSizes.Body,
                        fontWeight = if (date == activeDate) FontWeight.Bold else FontWeight.Normal,
                        color = if (date == activeDate) QingJiGreen else TextPrimary)
                    if (dayKcal > 0) Text("${dayKcal.toInt()}" + s("千卡"),
                        fontSize = TextSizes.Tiny, color = QingJiGreen, maxLines = 1)
                    if (dayMinutes > 0) Text("$dayMinutes" + s("分钟"),
                        fontSize = TextSizes.Tiny, color = TextSecondary, maxLines = 1)
                    labels.forEach { label ->
                        Box(
                            modifier = Modifier.padding(top = 3.dp).clip(RoundedCornerShape(6.dp))
                                .background(QingJiGreenLight).padding(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Text(s(label), fontSize = TextSizes.Tiny, color = QingJiGreen, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionRow(
    session: WorkoutSession,
    exercises: List<WorkoutExercise>,
    categoryByExerciseUuid: Map<String, String> = emptyMap(),
    extraItems: List<com.qingji.app.domain.WorkoutItem> = emptyList(),
    unit: String,
    onDetail: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val allSets = exercises.flatMap { TrainingMath.decodeSets(it.setsJson) }
    val volume = TrainingMath.sessionVolume(allSets)
    SectionCard(contentPadding = Dimens.CardPaddingCompact) {
        // v10：右侧 44dp 让位取消——快捷按钮默认收起，展开时浮到内容上层，
        // 主人明确「不要怕遮挡」；训练记录卡恢复满宽。
        Column {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                // 单动作场次直接显示动作原名（如八部金刚功），不再只写大类
                Text(session.note.takeIf { it.isNotBlank() }?.let { s(it) }
                    ?: exercises.singleOrNull()?.exerciseNameSnapshot?.takeIf { it.isNotBlank() }?.let { exerciseSnapshotDisplayName(it) }
                    ?: if (extraItems.isEmpty()) s("力量训练") else s("混合训练"),
                    fontSize = TextSizes.CardTitle,
                    fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Spacer(Modifier.height(3.dp))
                // 零值不展示；明细全为零时整场时长多半是计划目标带入，不可信则隐藏
                val hasDetail = allSets.isNotEmpty() || extraItems.any {
                    when (it) {
                        is com.qingji.app.domain.WorkoutItem.Cardio -> it.durationSec > 0
                        is com.qingji.app.domain.WorkoutItem.Hiit -> it.rounds > 0
                        is com.qingji.app.domain.WorkoutItem.Flexibility -> it.durationSec > 0
                        is com.qingji.app.domain.WorkoutItem.Other -> it.durationSec > 0
                        else -> false
                    }
                }
                val metaParts = listOfNotNull(
                    session.date.toString(),
                    session.durationMinutes.takeIf { it in 1..240 || (it in 241..480 && hasDetail) }
                        ?.let { "$it" + sNow(" 分钟") },
                    (exercises.size + extraItems.size).takeIf { it > 0 }?.let { "$it" + sNow(" 个动作") },
                    allSets.size.takeIf { it > 0 }?.let { "$it" + setsUnitNow() },
                    if (volume > 0.0) sNow("训练量 ") + TrainingMath.formatVolume(volume, unit) else null
                )
                Text(metaParts.joinToString(" · "),
                    fontSize = TextSizes.Tiny, color = TextSecondary)
                // 分类标签：与周视图同一口径，按该次训练动作的分类自动打；
                // 放在标题/meta 下方一小行，不挤动作图和组数。
                val categoryLabels = trainingCategoryLabels(
                    categories = exercises.map { categoryByExerciseUuid[it.exerciseUuid].orEmpty() },
                    hasTraining = exercises.isNotEmpty()
                )
                if (categoryLabels.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        categoryLabels.forEach { label ->
                            Box(
                                modifier = Modifier.clip(RoundedCornerShape(6.dp))
                                    .background(QingJiGreenLight)
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                            ) {
                                Text(s(label), fontSize = TextSizes.Tiny,
                                    color = QingJiGreen, maxLines = 1)
                            }
                        }
                    }
                }
            }
            Text(s("明细"), fontSize = TextSizes.Caption, color = QingJiGreen,
                modifier = Modifier.clickable { onDetail() }.padding(6.dp))
        }
        // 动作内容直接展示：按 orderInSession 原始顺序（DAO 已排序），快照名，逐组准确渲染。
        // 每条带具体动作图：复用明细弹层同款 TrainingExerciseThumbnail（无图首字兜底）。
        exercises.forEach { item ->
            val sets = TrainingMath.decodeSets(item.setsJson)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                com.qingji.app.ui.components.TrainingExerciseThumbnail(
                    exerciseUuid = item.exerciseUuid,
                    fallbackName = item.exerciseNameSnapshot.ifBlank { s("未命名动作") },
                    size = 40.dp
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
            Text(item.exerciseNameSnapshot.ifBlank { s("未命名动作") }.let { exerciseSnapshotDisplayName(it) },
                fontSize = TextSizes.Body, color = TextPrimary)
            if (sets.isNotEmpty()) {
                // 各组重量/次数全一致时才合并成「重量×次数×组数」，否则逐组列出。
                val uniform = sets.all { it.weightKg == sets.first().weightKg && it.reps == sets.first().reps }
                if (uniform) {
                    val w = sets.first().weightKg
                    val weightText = if (w > 0.0) {
                        val shown = com.qingji.app.domain.WeightUnit.toDisplay(w, unit)
                        "%.1f %s × ".format(shown, com.qingji.app.domain.WeightUnit.symbol(unit))
                    } else ""
                    Text("$weightText" + sets.size + setsUnit() + " × " + sets.first().reps + repsUnit(),
                        fontSize = TextSizes.Tiny, color = TextSecondary)
                } else {
                    sets.forEachIndexed { i, set ->
                        val weightText = if (set.weightKg > 0.0) {
                            val shown = com.qingji.app.domain.WeightUnit.toDisplay(set.weightKg, unit)
                            "%.1f %s × ".format(shown, com.qingji.app.domain.WeightUnit.symbol(unit))
                        } else ""
                        Text(s("  第 ") + (i + 1) + s(" 组：") + weightText + set.reps + repsUnit(),
                            fontSize = TextSizes.Tiny, color = TextSecondary)
                    }
                }
            }
                }
            }
        }
        extraItems.sortedBy { it.order }.forEach { item ->
            Spacer(Modifier.height(8.dp))
            val label = when (item) {
                is com.qingji.app.domain.WorkoutItem.Cardio -> s("有氧")
                is com.qingji.app.domain.WorkoutItem.Hiit -> "HIIT"
                is com.qingji.app.domain.WorkoutItem.Flexibility -> s("柔韧")
                else -> s("其他")
            }
            val sub = when (item) {
                is com.qingji.app.domain.WorkoutItem.Cardio -> listOfNotNull(
                    if (item.durationSec > 0) formatWorkoutItemDurationSec(item.durationSec) else null,
                    item.distanceMeters?.takeIf { it > 0 }?.let { "%.2f".format(it / 1000.0) + sNow(" 公里") }
                ).joinToString(" · ")
                is com.qingji.app.domain.WorkoutItem.Hiit ->
                    if (item.rounds > 0 && (item.workSec > 0 || item.restSec > 0))
                        "${item.workSec}s/${item.restSec}s × ${item.rounds}" + s(" 轮") else ""
                is com.qingji.app.domain.WorkoutItem.Flexibility ->
                    if (item.durationSec > 0) formatWorkoutItemDurationSec(item.durationSec) else ""
                is com.qingji.app.domain.WorkoutItem.Other ->
                    if (item.durationSec > 0) formatWorkoutItemDurationSec(item.durationSec) else ""
                else -> ""
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                com.qingji.app.ui.components.TrainingExerciseThumbnail(
                    exerciseUuid = item.exerciseUuid,
                    fallbackName = item.name,
                    size = 40.dp
                )
                Spacer(Modifier.width(10.dp))
                Text(if (sub.isBlank()) "$label · ${item.name}" else "$label · ${item.name} · $sub",
                    fontSize = TextSizes.Body, color = TextPrimary,
                    modifier = Modifier.weight(1f))
            }
        }
        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
            var menuOpen by remember { mutableStateOf(false) }
            Box {
                Text("···", fontSize = TextSizes.CardTitle, color = TextSecondary,
                    modifier = Modifier.clickable { menuOpen = true }.padding(horizontal = 8.dp, vertical = 2.dp))
                AppDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    if (session.date == AppClock.today()) {
                        AppDropdownMenuItem(text = { Text(s("修改")) },
                            onClick = { menuOpen = false; onEdit() })
                    }
                    AppDropdownMenuItem(text = { Text(s("删除")) },
                        onClick = { menuOpen = false; onDelete() })
                }
            }
        }
        }
    }
}

/**
 * 当天饮食明细（训练日记日期联动用）：只显示名称/克数/热量 + 每餐小计 + 合计。
 * 刻意不展示蛋白/碳水/脂肪等指标——保留饮食日记「快速看吃了什么」的简洁原则。
 */
@Composable
private fun DayFoodDetailCard(foods: List<FoodLog>, embedded: Boolean = false) {
    if (embedded) {
        DayFoodDetailContent(foods)
        return
    }
    SectionCard(contentPadding = Dimens.CardPaddingCompact) {
        DayFoodDetailContent(foods)
    }
}

@Composable
private fun DayFoodDetailContent(foods: List<FoodLog>) {
    Column {
        val total = foods.sumOf { it.kcal }
        Text(s("当天饮食 · 合计 ") + total.toInt() + s(" 千卡"),
            fontSize = TextSizes.CardTitle, fontWeight = FontWeight.SemiBold, color = TextPrimary)
        Spacer(Modifier.height(8.dp))
        if (foods.isEmpty()) {
            Text(s("这天还没有饮食记录。"), fontSize = TextSizes.Body, color = TextSecondary)
        }
        MealRules.ALL.forEach { meal ->
            val items = foods.filter { it.mealType == meal }
            if (items.isEmpty()) return@forEach
            val sub = items.sumOf { it.kcal }
            Text(s(MealRules.label(meal)) + s(" · 小计 ") + sub.toInt() + s(" 千卡"),
                fontSize = TextSizes.Caption, color = QingJiGreen)
            items.forEach { food ->
                Text("  ${food.foodName} · ${food.grams.toInt()}g · ${food.kcal.toInt()}" + s(" 千卡"),
                    fontSize = TextSizes.Tiny, color = TextPrimary)
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}
