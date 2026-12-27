package com.qingji.app.ui.screen.training

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material3.Icon

import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.data.local.entity.Diary
import com.qingji.app.domain.DiaryRules
import com.qingji.app.ui.components.AppBottomSheet
import com.qingji.app.ui.components.MonthPickerSheet
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.Dimens
import com.qingji.app.ui.theme.DividerColor
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.TextSizes
import java.time.LocalDate
import java.time.YearMonth

/**
 * ============================================================
 * 心情日记（P1 改造）
 * ------------------------------------------------------------
 * 主人要求「训练日记放默认页，心情日记复用训练日记的结构和规则，
 * 但是记录心情好坏」。所以这里和 TrainingDiaryContent 是同一套骨架：
 *   顶部胶囊切换 → 主操作按钮 → 月历 → 本月总结 → 历史列表 → 明细弹层
 * 月历直接复用 TrainingCalendarCard，只是把「练过打绿点」换成
 * 「按 DiaryRules.level 的四档心情给格子着色」，规则仍在 domain 层，不重写。
 * ============================================================
 */
/**
 * 日期切换内容容器（2026-11-21 闪烁修复）：
 * 旧实现 key(date) + alpha 从 0 淡入，会让内容在切日期瞬间先消失再出现；
 * 现在直接渲染、alpha 恒 1，高度平滑交给外层 animateContentSize。
 * date 参数保留仅为调用点语义清晰（内容自身按 queryDate 计算）。
 */
@Composable
private fun DateFadeBox(date: java.time.LocalDate, content: @Composable () -> Unit) {
    // 必须用 Column：内容是多张日记卡，Box 会把它们重叠堆在同一位置，
    // 后面的卡盖住前面的头部（训练日记真机已出现卡片重叠遮挡）。
    Column { content() }
}

/** 无 ripple 点击：日期切换类小控件不要灰色涟漪，避免被误认为「灰色选中卡片」。 */
@Composable
private fun Modifier.dateClickable(enabled: Boolean = true, onClick: () -> Unit): Modifier = this.clickable(
    enabled = enabled,
    interactionSource = remember { MutableInteractionSource() },
    indication = null,
    onClick = onClick
)

@Composable
fun MoodDiaryContent(
    diaries: List<Diary>,
    onOpenEdit: (Long, LocalDate?) -> Unit,
    onRequestDelete: (Diary) -> Unit,
    /**
     * 与训练日记共用同一个月份状态（由 DiaryScreen 持有）。
     * 旧版两个 Tab 各 remember 一份，翻过月份再切回来日历会跳月，
     * 这是「切换像切屏」的直观来源之一。唯一调用方就是 DiaryScreen，
     * 所以直接设成必传，不留空回调。
     */
    month: YearMonth,
    onMonthChange: (YearMonth) -> Unit,
    /** 自动活动标签（饮食/训练/睡眠按天汇总），由 DiaryViewModel 提供。 */
    activityByDate: Map<LocalDate, DiaryRules.DayActivity> = emptyMap(),
    /** 点选即存：选一种 emoji 心情即存今天。 */
    onQuickMood: (DiaryRules.MoodChoice) -> Unit = {},
    /**
     * 饮食/睡眠日记（2026-12-19 mulin：从进展页搬进心情日记，不改名）。
     * 数据与日期状态复用 ProgressViewModel 那套，卡片复用原组件，口径不变。
     */
    sleepRecords: List<com.qingji.app.data.local.entity.SleepRecordEntity> = emptyList(),
    foodDiaryDate: LocalDate = com.qingji.app.domain.AppClock.today(),
    foodLogs: List<com.qingji.app.data.local.entity.FoodLog> = emptyList(),
    onOpenSleep: () -> Unit = {},
    onOpenSleepDate: (LocalDate) -> Unit = {},
    onOpenMealDetail: (LocalDate, String, Long) -> Unit = { _, _, _ -> },
    onOpenFoodLibrary: () -> Unit = {},
    onSelectFoodDate: (LocalDate) -> Unit = {},
    onShiftFoodDate: (Long) -> Unit = {},
    onFoodBackToToday: () -> Unit = {},
    scrollState: ScrollState = rememberScrollState(),
    /** 编辑保存回传的落库日期：切到该日（含跨月），消费后回调清空。 */
    focusDate: LocalDate? = null,
    onFocusConsumed: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var detailDate by remember { mutableStateOf<LocalDate?>(null) }
    // QJ 日记日期查询：点「日记记录」旁的日期弹首页同款月历，只显示该日记录
    var queryDate by remember { mutableStateOf(focusDate ?: com.qingji.app.domain.AppClock.today()) }
    var showDatePicker by remember { mutableStateOf(false) }
    LaunchedEffect(focusDate) {
        focusDate?.let {
            queryDate = it
            onMonthChange(YearMonth.from(it))
            onFocusConsumed()
        }
    }

    // 一天可能写多篇，取当天最高的那次评分；未评分（0）不算心情记录，
    // 否则月历着色、本月篇数/平均/连续天数会被没评的心情日记污染。
    val ratingByDate = remember(diaries) {
        diaries.filter { it.rating in 1..5 }
            .groupBy { it.date }.mapValues { (_, list) -> list.maxOf { it.rating } }
    }
    val moodStats = remember(diaries, month) {
        DiaryRules.moodStats(
            diaries.map { it.date to it.rating }, month,
            com.qingji.app.domain.AppClock.today()
        )
    }

    // A 版 emoji 月历（2026-12-16 mulin 选定）：格子直接露当天心情 emoji 脸，
    // 不再铺五色色块、不用图例；一天多篇取评分最高、最新的一篇，
    // 旧五档记录按评分给代表 emoji。没记录的日子空心圆圈占位（组件内处理）。
    val dateEmojis = remember(month, diaries) {
        diaries.filter { it.rating in 1..5 && YearMonth.from(it.date) == month }
            .groupBy { it.date }
            .mapValues { (_, list) ->
                val best = list.maxWithOrNull(
                    compareBy<Diary> { it.rating }.thenBy { it.updatedAt }
                )!!
                DiaryRules.moodChoiceFor(best.mood, best.rating)?.emoji ?: ""
            }
            .filterValues { it.isNotEmpty() }
    }

    Box(modifier = modifier.fillMaxSize().background(ScreenBackground)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .qingJiVerticalScrollWithEdgeFade(scrollState)
                .padding(horizontal = Dimens.ScreenPadding)
        ) {
            Spacer(Modifier.height(12.dp))

            // 写一篇日记放最上方：进心情日记先够得着写正文入口，
            // 与下方「记录心情」点选即存仍是两件事，不混在一个卡里。
            DiaryPrimaryButton(s("写一篇日记")) { onOpenEdit(0L, queryDate) }
            Spacer(Modifier.height(12.dp))

            // ---------- 月历（复用训练日历） ----------
            TrainingCalendarCard(
                month = month,
                trainingDates = emptySet(),
                dateEmojis = dateEmojis,
                onPrevMonth = { onMonthChange(month.minusMonths(1)) },
                onNextMonth = { onMonthChange(month.plusMonths(1)) },
                onSelectDate = { detailDate = it }
            )
            Spacer(Modifier.height(12.dp))

            // ---------- 此刻的心情是？（月历下方）：紧凑5快捷 + 更多12种 ----------
            val today = com.qingji.app.domain.AppClock.today()
            val todayDiary = diaries.filter { it.date == today && it.rating in 1..5 }
                .maxWithOrNull(compareBy<Diary> { it.rating }.thenBy { it.updatedAt })
            val todayChoice = todayDiary?.let { DiaryRules.moodChoiceFor(it.mood, it.rating) }
            var picked by remember(todayChoice?.labelKey) {
                mutableStateOf(todayChoice?.labelKey ?: "")
            }
            val pickedRating = DiaryRules.MOOD_CHOICES
                .firstOrNull { it.labelKey == picked }?.rating ?: (todayDiary?.rating ?: 0)
            // 紧凑版（2026-12-16 mulin 定）：默认一行 5 个快捷 emoji +「更多」，
            // 点更多展开 12 种网格；无圆底、无吉祥物，emoji 直接露脸，
            // 选中才有主题色描边，点选即存，不加重复的保存按钮。
            var showAllMoods by remember { mutableStateOf(false) }
            val quickMoods = listOf("开心", "平静", "焦虑", "难过", "生气")
                .mapNotNull { label -> DiaryRules.MOOD_CHOICES.firstOrNull { it.labelKey == label } }
            Column(
                modifier = Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(com.qingji.app.ui.theme.CardWhite)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                // 右侧留悬浮快捷列宽度（56dp），「更多」不被水滴/书本/相机列压住
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 56.dp)) {
                    Text(s("此刻的心情是？"), fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    Spacer(Modifier.weight(1f))
                    Text(
                        s(if (showAllMoods) "收起" else "更多"),
                        fontSize = TextSizes.Caption, color = QingJiGreen,
                        modifier = Modifier.clickable { showAllMoods = !showAllMoods }
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    )
                }
                Spacer(Modifier.height(8.dp))
                if (!showAllMoods) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        quickMoods.forEach { choice ->
                            val selected = picked == choice.labelKey
                            Column(
                                modifier = Modifier.weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        if (selected) QingJiGreenLight else Color.Transparent
                                    )
                                    .then(
                                        if (selected) Modifier.border(
                                            1.5.dp, QingJiGreen, RoundedCornerShape(12.dp)
                                        ) else Modifier
                                    )
                                    .clickable {
                                        picked = choice.labelKey
                                        onQuickMood(choice)
                                    }
                                    .padding(vertical = 6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(choice.emoji, fontSize = 28.sp)
                                Spacer(Modifier.height(2.dp))
                                Text(s(choice.labelKey), fontSize = TextSizes.Tiny,
                                    color = TextSecondary, maxLines = 1)
                            }
                        }
                    }
                    // 今天选的是快捷五种之外的心情时，紧凑行下方明示当前选择，不藏起来。
                    if (picked.isNotEmpty() && quickMoods.none { it.labelKey == picked }) {
                        val current = DiaryRules.MOOD_CHOICES
                            .firstOrNull { it.labelKey == picked }
                        if (current != null) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "${current.emoji} ${s(current.labelKey)}",
                                fontSize = TextSizes.Caption, color = QingJiGreen
                            )
                        }
                    }
                } else {
                    Text(s("每一刻都值得被记录"), fontSize = TextSizes.Caption,
                        color = TextSecondary)
                    Spacer(Modifier.height(8.dp))
                    DiaryRules.MOOD_CHOICES.chunked(com.qingji.app.ui.components.adaptiveColumns(normal = 3, large = 3, huge = 2)).forEach { rowChoices ->
                        Row(modifier = Modifier.fillMaxWidth()) {
                            rowChoices.forEach { choice ->
                                val selected = picked == choice.labelKey
                                Column(
                                    modifier = Modifier.weight(1f)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(
                                            if (selected) QingJiGreenLight else Color.Transparent
                                        )
                                        .then(
                                            if (selected) Modifier.border(
                                                1.5.dp, QingJiGreen, RoundedCornerShape(14.dp)
                                            ) else Modifier
                                        )
                                        .clickable {
                                            picked = choice.labelKey
                                            onQuickMood(choice)
                                        }
                                        .padding(vertical = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(choice.emoji, fontSize = 34.sp)
                                    Spacer(Modifier.height(4.dp))
                                    Text(s(choice.labelKey), fontSize = TextSizes.Caption,
                                        color = TextSecondary, maxLines = 1)
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                }
            }
            ActivityTagRow(activityByDate[today])
            DiaryRules.moodAdviceKey(pickedRating, activityByDate[today])?.let { advice ->
                Spacer(Modifier.height(6.dp))
                Text(s(advice), fontSize = TextSizes.Caption, color = TextSecondary)
            }
            Spacer(Modifier.height(12.dp))

            // ---------- 本月总结：和训练日记同样三栏 ----------
            SectionCard {
                Text(s("本月心情"), fontSize = TextSizes.CardTitle,
                    fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    DiarySummaryItem("${moodStats.monthCount} ${s("篇")}", s("篇数"), Modifier.weight(1f))
                    DiarySummaryItem(
                        // 当月平均：只对已评分记录求平均，未评分日记不参与（不按 0 分摊）
                        moodStats.monthAvg?.let { "%.1f / 5".format(it) } ?: "--",
                        s("平均评分"), Modifier.weight(1f)
                    )
                    DiarySummaryItem("${moodStats.streak} ${s("天")}", s("连续记录"), Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(12.dp))

            // QJ 日记日期查询：标题行带日期入口 + 前后一天；列表只显示选中日期
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s("日记记录"), fontSize = TextSizes.CardTitle,
                    fontWeight = FontWeight.SemiBold, color = TextPrimary,
                    modifier = Modifier.weight(1f))
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = null, tint = TextSecondary,
                    modifier = Modifier.size(24.dp).dateClickable {
                        queryDate = queryDate.minusDays(1)
                        onMonthChange(YearMonth.from(queryDate))
                    }.padding(horizontal = 8.dp))
                Text(
                    text = if (queryDate == com.qingji.app.domain.AppClock.today())
                        s("今天") else queryDate.toString(),
                    fontSize = TextSizes.Caption, color = QingJiGreen,
                    modifier = Modifier.dateClickable { showDatePicker = true }.padding(4.dp)
                )
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = if (queryDate >= com.qingji.app.domain.AppClock.today(, modifier = Modifier.size(24.dp)))
                        TextSecondary.copy(alpha = 0.4f) else TextSecondary,
                    modifier = Modifier.dateClickable(enabled = queryDate < com.qingji.app.domain.AppClock.today()) {
                        queryDate = queryDate.plusDays(1)
                        onMonthChange(YearMonth.from(queryDate))
                    }.padding(horizontal = 8.dp))
            }
            Spacer(Modifier.height(8.dp))

            // 切日期时列表 0↔N 张卡高度突变，原来硬切会让下方内容跳动。
            // animateContentSize 让高度平滑过渡，月历与滚动位置不动。
            Box(modifier = Modifier.animateContentSize(animationSpec = tween(
                durationMillis = 200, easing = FastOutSlowInEasing
            ))) {
            DateFadeBox(queryDate) {
            val dayDiaries = diaries.filter { it.date == queryDate }
            if (dayDiaries.isEmpty()) {
                SectionCard(onClick = { onOpenEdit(0L, queryDate) }) {
                    Text(s("这天没有日记。点这里写一篇，记下心情怎么样。"),
                        fontSize = TextSizes.Body, color = TextSecondary)
                }
            } else {
                dayDiaries.forEach { diary ->
                    SectionCard(
                        onClick = { onOpenEdit(diary.id, diary.date) },
                        contentPadding = Dimens.CardPaddingCompact
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(diary.date.toString(), fontSize = TextSizes.CardTitle,
                                    fontWeight = FontWeight.SemiBold, color = TextPrimary)
                                Spacer(Modifier.height(3.dp))
                                Text(DiaryRules.previewText(diary.content, diary.date),
                                    fontSize = TextSizes.Tiny, color = TextSecondary, maxLines = 2)
                            }
                            Spacer(Modifier.size(8.dp))
                            Text(moodLabel(diary), fontSize = TextSizes.Caption, color = QingJiGreen)
                        }
                        ActivityTagRow(activityByDate[diary.date])
                        Row(modifier = Modifier.fillMaxWidth().padding(end = 56.dp), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { detailDate = diary.date }) {
                                Text(s("明细"), fontSize = TextSizes.Caption, color = QingJiGreen)
                            }
                            TextButton(onClick = { onRequestDelete(diary) }) {
                                Text(s("删除"), fontSize = TextSizes.Caption, color = TextSecondary)
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
            }   // DateFadeBox 结束
            }   // animateContentSize 包裹结束
            Spacer(Modifier.height(12.dp))
            // v1.5.7：饮食月历走首页点日期进独立页（日记第三 Tab 已删），
            // 心情页只留睡眠日记，不再重复一份饮食列表。
            Spacer(Modifier.height(12.dp))
            com.qingji.app.ui.screen.progress.SleepDiaryCard(
                sleepRecords = sleepRecords,
                onOpenSleep = onOpenSleep,
                onOpenSleepDate = onOpenSleepDate
            )
            // v9：悬浮底栏会盖住页尾内容，滚动尾部让出 Dock 高度
            // TASK-05：统一从 LocalAppSettings 取，不再单独订阅 SettingsStore。
            val settings = com.qingji.app.ui.LocalAppSettings.current
            Spacer(Modifier.height(if (settings.floatingBottomBar) Dimens.BottomSafeSpace else Dimens.FabSpace))
        }
    }

    // ---------- 某一天的明细弹层（和训练明细同款） ----------
    detailDate?.let { date ->
        val sameDay = diaries.filter { it.date == date }
        AppBottomSheet(
            title = s("心情明细"),
            subtitle = date.toString(),
            skipPartiallyExpanded = true,
            onDismiss = { detailDate = null }
        ) {
            Column(modifier = Modifier.qingJiVerticalScrollWithEdgeFade()) {
                if (sameDay.isEmpty()) {
                    Text(s("这天还没写日记。"), fontSize = TextSizes.Body, color = TextSecondary)
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = { detailDate = null; onOpenEdit(0L, date) }) {
                        Text(s("写一篇"), fontSize = TextSizes.Body)
                    }
                } else {
                    sameDay.forEach { d ->
                        Text(moodLabel(d) + "  " + "★".repeat(d.rating.coerceIn(0, 5)),
                            fontSize = TextSizes.CardTitle,
                            fontWeight = FontWeight.SemiBold, color = QingJiGreen)
                        ActivityTagRow(activityByDate[d.date])
                        Spacer(Modifier.height(6.dp))
                        Text(d.content.ifBlank { s("（没写内容）") },
                            fontSize = TextSizes.Body, color = TextPrimary, lineHeight = 21.sp)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                            TextButton(onClick = { detailDate = null; onOpenEdit(d.id, d.date) }) {
                                Text(s("编辑"), fontSize = TextSizes.Caption, color = QingJiGreen)
                            }
                            TextButton(onClick = { onRequestDelete(d); detailDate = null }) {
                                Text(s("删除"), fontSize = TextSizes.Caption, color = TextSecondary)
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                }
            }
        }
    }

    // QJ 日记日期查询：复用首页 MonthPickerSheet（只改本页查询日期，不动外层月份）
    if (showDatePicker) {
        MonthPickerSheet(
            selected = queryDate,
            onSelect = {
                queryDate = it
                onMonthChange(YearMonth.from(it))
            },
            onDismiss = { showDatePicker = false }
        )
    }
}

/** 列表/明细的心情文案：emoji + 具体标签；旧五档记录按评分兜底，未评分显示未评分。 */
@Composable
private fun moodLabel(diary: Diary): String {
    val choice = DiaryRules.moodChoiceFor(diary.mood, diary.rating)
    return if (choice != null) "${choice.emoji} ${s(choice.labelKey)}"
    else s(DiaryRules.moodLabelKey(diary.rating))
}

/** 自动活动标签行：复用现有淡底芯片样式，饮食/训练/睡眠有记录才显示。 */
@Composable
private fun ActivityTagRow(activity: DiaryRules.DayActivity?) {
    val tags = DiaryRules.activityTags(activity)
    if (tags.isEmpty() || activity == null) return
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        tags.forEach { tag ->
            val text = when (tag) {
                DiaryRules.ActivityTag.FOOD -> "${s("饮食")} ${activity.foodKcal} ${s("千卡")}"
                DiaryRules.ActivityTag.EXERCISE -> "${s("训练")} ${activity.exerciseMinutes} ${s("分钟")}"
                DiaryRules.ActivityTag.SLEEP -> {
                    val min = activity.sleepMinutes ?: 0
                    "${s("睡眠")} ${min / 60}h${min % 60}m"
                }
            }
            Text(
                text = text, fontSize = TextSizes.Tiny, color = QingJiGreen,
                modifier = Modifier.clip(RoundedCornerShape(999.dp))
                    .background(QingJiGreenLight)
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }
    }
}

