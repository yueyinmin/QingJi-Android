package com.qingji.app.ui.screen.training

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
    onOpenEdit: (Long) -> Unit,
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
    /** 两点完成快捷心情：选五档 + 点记下。 */
    onQuickMood: (Int) -> Unit = {},
    scrollState: ScrollState = rememberScrollState(),
    modifier: Modifier = Modifier
) {
    var detailDate by remember { mutableStateOf<LocalDate?>(null) }
    // QJ 日记日期查询：点「日记记录」旁的日期弹首页同款月历，只显示该日记录
    var queryDate by remember { mutableStateOf(com.qingji.app.domain.AppClock.today()) }
    var showDatePicker by remember { mutableStateOf(false) }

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

    // 主人 2026-11-13 要求：日历里的灰色块去掉。没写日记的日子不再铺灰色底，
    // 只给当天真的有记录的日子着色；没记录的日子就是透明底 + 普通数字。
    val dateColors = remember(month, ratingByDate) {
        ratingByDate
            .filterKeys { YearMonth.from(it) == month }
            .mapValues { (date, rating) -> moodPixelColor(rating) }
    }

    Box(modifier = modifier.fillMaxSize().background(PageBackground)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(horizontal = Dimens.ScreenPadding)
        ) {
            Spacer(Modifier.height(12.dp))

            // 写一篇日记放最上方：进心情日记先够得着写正文入口，
            // 与下方「记录心情」点选即存仍是两件事，不混在一个卡里。
            DiaryPrimaryButton(s("写一篇日记")) { onOpenEdit(0L) }
            Spacer(Modifier.height(12.dp))

            // ---------- 月历（复用训练日历） ----------
            TrainingCalendarCard(
                month = month,
                trainingDates = emptySet(),
                dateColors = dateColors,
                onPrevMonth = { onMonthChange(month.minusMonths(1)) },
                onNextMonth = { onMonthChange(month.plusMonths(1)) },
                onSelectDate = { detailDate = it }
            )
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                (1..5).forEach { rating ->
                    MoodLegend(s(DiaryRules.moodLabelKey(rating)), moodPixelColor(rating))
                }
            }
            Spacer(Modifier.height(12.dp))

            // ---------- 记录心情（月历下方）：点五档即存，活动标签自动关联 ----------
            val today = com.qingji.app.domain.AppClock.today()
            val todayRating = ratingByDate[today] ?: 0
            var picked by remember(todayRating) { mutableStateOf(todayRating) }
            SectionCard {
                Text(s("今天心情"), fontSize = TextSizes.CardTitle,
                    fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Spacer(Modifier.height(2.dp))
                // 与「写一篇日记」区分：记录心情点一下就存，不用写正文
                Text(s("记录心情点一下就存，不用写正文"), fontSize = TextSizes.Caption,
                    color = TextSecondary)
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    val faces = listOf("😖", "🙁", "😐", "🙂", "😄")
                    (1..5).forEach { rating ->
                        val selected = picked == rating
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                // 五档柔和分色底（红→橙→黄→浅绿→绿，与像素月历同色系），
                                // 不再五块灰底配黄脸；选中加深底色 + 同色描边，一眼分清。
                                .background(moodTileColor(rating, selected))
                                .then(
                                    if (selected) Modifier.border(
                                        1.5.dp, moodPixelColor(rating), RoundedCornerShape(12.dp)
                                    ) else Modifier
                                )
                                // 点脸即存：旧版只改本地预选、还要再点「记下心情」，
                                // 选中态看起来像已记录，本月统计却还是 0。
                                .clickable { picked = rating; onQuickMood(rating) }
                                .padding(vertical = 8.dp)
                        ) {
                            Text(faces[rating - 1], fontSize = 22.sp)
                            Text(s(DiaryRules.moodLabelKey(rating)),
                                fontSize = TextSizes.Tiny,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) moodPixelColor(rating) else TextSecondary)
                        }
                    }
                }
                ActivityTagRow(activityByDate[today])
                DiaryRules.moodAdviceKey(picked, activityByDate[today])?.let { advice ->
                    Spacer(Modifier.height(8.dp))
                    Text(s(advice), fontSize = TextSizes.Caption, color = TextSecondary)
                }
                Spacer(Modifier.height(10.dp))
                DiaryPrimaryButton(
                    when {
                        todayRating > 0 && picked == todayRating -> s("已记下今天心情")
                        todayRating > 0 -> s("更新今天心情")
                        else -> s("记下心情")
                    }
                ) { if (picked in 1..5) onQuickMood(picked) }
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
                Text("‹", fontSize = 20.sp, color = TextSecondary,
                    modifier = Modifier.dateClickable {
                        queryDate = queryDate.minusDays(1)
                        onMonthChange(YearMonth.from(queryDate))
                    }.padding(horizontal = 8.dp))
                Text(
                    text = if (queryDate == com.qingji.app.domain.AppClock.today())
                        s("今天") else queryDate.toString(),
                    fontSize = TextSizes.Caption, color = QingJiGreen,
                    modifier = Modifier.dateClickable { showDatePicker = true }.padding(4.dp)
                )
                Text("›", fontSize = 20.sp,
                    color = if (queryDate >= com.qingji.app.domain.AppClock.today())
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
                SectionCard {
                    Text(s("这天没有日记。点上面的「写一篇日记」，记下心情怎么样。"),
                        fontSize = TextSizes.Body, color = TextSecondary)
                }
            } else {
                dayDiaries.forEach { diary ->
                    SectionCard(
                        modifier = Modifier.clickable { onOpenEdit(diary.id) },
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
                            Text(moodLabel(diary.rating), fontSize = TextSizes.Caption, color = QingJiGreen)
                        }
                        ActivityTagRow(activityByDate[diary.date])
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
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
            // v9：悬浮底栏会盖住页尾内容，滚动尾部让出 Dock 高度
            // TASK-05：统一从 LocalAppSettings 取，不再单独订阅 SettingsStore。
            val settings = com.qingji.app.ui.LocalAppSettings.current
            Spacer(Modifier.height(if (settings.floatingBottomBar) 116.dp else Dimens.FabSpace))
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
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                if (sameDay.isEmpty()) {
                    Text(s("这天还没写日记。"), fontSize = TextSizes.Body, color = TextSecondary)
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = { detailDate = null; onOpenEdit(0L) }) {
                        Text(s("写一篇"), fontSize = TextSizes.Body)
                    }
                } else {
                    sameDay.forEach { d ->
                        Text(moodLabel(d.rating) + "  " + "★".repeat(d.rating.coerceIn(0, 5)),
                            fontSize = TextSizes.CardTitle,
                            fontWeight = FontWeight.SemiBold, color = QingJiGreen)
                        ActivityTagRow(activityByDate[d.date])
                        Spacer(Modifier.height(6.dp))
                        Text(d.content.ifBlank { s("（没写内容）") },
                            fontSize = TextSizes.Body, color = TextPrimary, lineHeight = 21.sp)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                            TextButton(onClick = { detailDate = null; onOpenEdit(d.id) }) {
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

@Composable
private fun MoodLegend(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 6.dp)) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(color))
        Spacer(Modifier.size(4.dp))
        Text(label, fontSize = TextSizes.Tiny, color = TextSecondary)
    }
}

/** 像素月历五色：1 红 → 5 绿，一天一格看全月心情。 */
private fun moodPixelColor(rating: Int): Color = when (rating) {
    1 -> Color(0xFFD64545)
    2 -> Color(0xFFF0A04B)
    3 -> Color(0xFFF2D16B)
    4 -> QingJiGreen.copy(alpha = 0.55f)
    5 -> QingJiGreen
    else -> DividerColor
}

@Composable
private fun moodLabel(rating: Int): String = s(DiaryRules.moodLabelKey(rating))

/** 五档柔和分色底：未选中淡一档，选中加深；色相与像素月历 moodPixelColor 一致。 */
private fun moodTileColor(rating: Int, selected: Boolean): Color = when (rating) {
    1 -> if (selected) Color(0xFFFADDDD) else Color(0xFFFDF0F0)
    2 -> if (selected) Color(0xFFFBE3C8) else Color(0xFFFDF4E7)
    3 -> if (selected) Color(0xFFF7EBC0) else Color(0xFFFBF6E0)
    4 -> if (selected) Color(0xFFD9EEDD) else Color(0xFFEFF7F0)
    else -> if (selected) QingJiGreenLight else Color(0xFFF2F8F2)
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

