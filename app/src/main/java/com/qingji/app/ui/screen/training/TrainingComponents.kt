package com.qingji.app.ui.screen.training
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.filled.CheckCircle

import com.qingji.app.ui.components.HapticLevel
import com.qingji.app.ui.components.QingJiLazyColumn
import com.qingji.app.ui.components.rememberQingJiHaptics
import com.qingji.app.ui.i18n.sNow
import com.qingji.app.ui.i18n.exerciseSnapshotDisplayName
import com.qingji.app.ui.i18n.exerciseDisplayName
import com.qingji.app.ui.i18n.exerciseNameMatches

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import com.qingji.app.ui.components.QingJiOutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.data.local.TrainingSeed
import com.qingji.app.data.local.entity.WorkoutSession
import com.qingji.app.data.prefs.WorkoutDraft
import com.qingji.app.domain.ExerciseRecordType
import com.qingji.app.domain.TrainingMath
import com.qingji.app.domain.UnifiedExerciseOption
import com.qingji.app.domain.WorkoutSet
import com.qingji.app.data.training.media.ExerciseMediaMapping
import com.qingji.app.ui.components.AppDialog
import com.qingji.app.ui.components.PrimaryButton
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.SurfaceSheet
import com.qingji.app.ui.theme.SurfaceVariant
import com.qingji.app.ui.theme.DialogScrim
import com.qingji.app.ui.theme.Dimens
import com.qingji.app.ui.theme.DividerColor
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.TextSizes
import java.time.LocalDate
import java.time.YearMonth

/** 日记页顶部「训练日记 / 心情日记」切换：训练日记在左、心情日记在右（主人 2026-11-13 指定）。两个视图都放一份，切到哪边都能切回来。 */
@Composable
fun DiaryModeSwitch(
    /** 0=训练日记 1=心情日记（饮食日历第三 Tab 已于 2026-12-27 删除，月历走首页入口） */
    selectedIndex: Int,
    onChange: (Int) -> Unit,
    /** 专项工单 2026-11-16：由 DiaryScreen 传入的**共享进度**（0=训练日记，1=心情日记）。
     *  胶囊不再自己跑一个动画实例 —— 旧版胶囊 200ms、内容 250ms 各跑各的，
     *  两边节奏对不齐，就是工单里「选中胶囊与页面内容不同步」的来源之一。
     *  现在胶囊和内容读同一个值：胶囊走到哪一帧，页面就走到哪一帧。 */
    progress: Float,
    modifier: Modifier = Modifier
) {
    // 回归工单 P1：
    // 旧版用「底部小圆点 + (cellWidth - 4.dp)/2、y=34.dp 固定偏移」表达选中，
    // 既不能完整覆盖对应的那半边，也靠魔法数字修补位置，切换时还容易看着像错位。
    // 现在改成：外层统一胶囊 + 两个等权 Tab + 一整块宽度正好等于半格的选中背景，
    // 圆角与外层一致；位置只由传入的共享进度驱动，画在 graphicsLayer 绘制层，
    // 动画每帧只重绘、不重组，连续快速切换也不会闪。
    val pillShape = RoundedCornerShape(Dimens.PillCorner)
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            // 高度固定 44dp：BoxWithConstraints 是 SubcomposeLayout，不支持 IntrinsicSize 测量，
            // 用 IntrinsicSize 会直接崩（真机复现过）；内容是固定文字，写死高度即可。
            .height(Dimens.SegmentedHeight)
            .clip(pillShape)
            .background(CardWhite)
            .padding(3.dp)
    ) {
        // padding 已经从 constraints 里扣掉，这里的 maxWidth 就是两个 Tab 的真实可用宽度
        val cellWidth = maxWidth / 2
        val cellWidthPx = with(LocalDensity.current) { cellWidth.toPx() }
        Box(
            modifier = Modifier
                .width(cellWidth)
                .fillMaxHeight()
                // 只平移绘制层，不改布局测量：选中块永远精确覆盖左/右半格
                .graphicsLayer { translationX = progress * cellWidthPx }
                .clip(pillShape)
                .background(QingJiGreenLight)
        )
        Row(modifier = Modifier.fillMaxWidth()) {
            listOf(0 to s("训练日记"), 1 to s("心情日记")).forEach { (index, label) ->
                val selected = selectedIndex == index
                // 灰色选中条的来源：clickable 默认带 Material 涟漪，按下那一瞬
                // 整个半格会先铺一层灰色按压底（还带一个灰圈），绿指示条滑过来时
                // 叠在上面就成了「灰色选中条 + 第二个绿色标签」。
                // 现在关掉涟漪，按压反馈只交给绿指示条本身的位置变化。
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onChange(index) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) QingJiGreen else TextPrimary,
                        textAlign = TextAlign.Center,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/** 首页「今日训练」卡（放在热量主卡下面）。P0 没有计划联动，只反馈当天的实际状态。 */
@Composable
fun TodayTrainingCard(
    todaySessions: List<WorkoutSession>,
    /** 当天独立运动记录（exercise_log 且无场次投影）：与运动消耗卡同一统一口径，
     *  从同卡「记一次」记的有氧也要算进这里的次数/时长，不能只认训练场次。 */
    todayExerciseLogs: List<com.qingji.app.data.local.entity.ExerciseLog> = emptyList(),
    draft: WorkoutDraft?,
    onClick: () -> Unit,
    /** P1：启用计划后显示今日安排；null = 没计划，走原来的引导文案。 */
    arrangement: com.qingji.app.ui.viewmodel.TodayArrangement? = null,
    modifier: Modifier = Modifier
) {
    SectionCard(modifier = modifier) {
        TodayTrainingContent(
            todaySessions = todaySessions,
            todayExerciseLogs = todayExerciseLogs,
            draft = draft,
            onClick = onClick,
            arrangement = arrangement
        )
    }
}

/**
 * 「今日训练」内容本体（无卡片外壳）：首页单卡的头部，独立成卡时走上面的
 * TodayTrainingCard。只保留一个入口（右侧 + 进训练日记），不做折叠；
 * 次数/分钟/千卡汇总只在卡内下半部出现一次，这里不再重复次数摘要。
 * 头部只留不重复的信息：进行中/修改中状态、计划的今日安排。
 */
@Composable
fun TodayTrainingContent(
    // 保留入参：与下半部统一口径同源传入；头部已不重复汇总，故不在此消费。
    @Suppress("UNUSED_PARAMETER") todaySessions: List<WorkoutSession>,
    @Suppress("UNUSED_PARAMETER") todayExerciseLogs: List<com.qingji.app.data.local.entity.ExerciseLog> = emptyList(),
    draft: WorkoutDraft?,
    onClick: () -> Unit,
    arrangement: com.qingji.app.ui.viewmodel.TodayArrangement? = null
) {
    // 状态行只在有不重复信息时出现：草稿进行中/修改中，或计划的今日安排。
    // 无草稿无计划时不写引导句——汇总与明细就在同一张卡下半部，不再复述。
    val status = when {
        draft != null -> if (draft.editingUuid.isNotEmpty()) s("正在修改一次训练") else s("训练进行中 · 点 + 继续")
        arrangement != null -> if (arrangement.isRest) {
            s("今天休息 · ") + arrangement.planName
        } else {
            "${arrangement.title} · ${arrangement.exercises.size}" + s(" 个动作（") + arrangement.planName + s("）")
        }
        else -> null
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // 唯一入口：右侧 + 进训练日记。标题本身不可点、无折叠箭头。
            Text(
                s("今日训练"),
                fontSize = TextSizes.CardTitle,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
                modifier = Modifier.weight(1f).padding(vertical = 2.dp)
            )
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(QingJiGreenLight)
                    .clickable { onClick() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = s("开始训练"),
                    tint = QingJiGreen,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        if (status != null) {
            Spacer(Modifier.height(4.dp))
            Text(status, fontSize = TextSizes.Caption, color = TextSecondary)
        }
        // 计划安排的动作与提示直接展示（原折叠展开内容），不再藏一层点击。
        if (arrangement != null && !arrangement.isRest && arrangement.exercises.isNotEmpty()) {
            Spacer(Modifier.height(3.dp))
            Text(
                arrangement.exercises.joinToString(if (com.qingji.app.ui.i18n.LocalUiLang.current == "en") ", " else "、") { exerciseSnapshotDisplayName(it.exerciseNameSnapshot, com.qingji.app.ui.i18n.UiLang.current) },
                fontSize = TextSizes.Tiny, color = QingJiGreen,
                maxLines = 2
            )
        }
        if (arrangement != null) {
            Spacer(Modifier.height(3.dp))
            Text(s(arrangement.notice), fontSize = TextSizes.Tiny, color = TextSecondary)
        }
    }
}

/** 训练月历：周一起始，练过的那天点一个绿点。 */
@Composable
fun TrainingCalendarCard(
    month: YearMonth,
    trainingDates: Set<LocalDate>,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onSelectDate: (LocalDate) -> Unit = {},
    /**
     * P1：心情日记复用同一套月历时传这个，格子按当天心情档位着色；
     * 不传就是训练日记原来的「练过的日子打绿点」。
     */
    dateColors: Map<LocalDate, Color>? = null,
    /**
     * A 版 emoji 心情月历：传这个则格子改成「日期在上、emoji 脸在下」，
     * 没记录的日子是空心圆圈占位；不传时训练/自律月历原样不变。
     */
    dateEmojis: Map<LocalDate, String>? = null,
    /**
     * 训练日记传当前选中日期：格子显示主题色胶囊 + 高对比文字 + 轻微缩放动画。
     * 默认 null = 不显示选中态——心情日记 / 自律历史页沿用原来的颜色表达，零影响。
     * 工单要求「不改变布局结构」：只在既有 36dp 格子上加背景/缩放，不动行列排布。
     */
    selectedDate: LocalDate? = null,
    /**
     * 右侧要给悬浮快捷按钮让出的宽度。
     * 训练日记 / 心情日记右侧有 4 颗 50dp 悬浮按钮，不留白的话
     * 周日那一列和「下个月」会被压住（360dp 小屏上尤其明显）。
     * 自律历史页没有悬浮按钮，传 0.dp 即可。
     */
    // v10：默认 0——快捷按钮已默认收起，月历不再让出右侧空隙（主人要求补齐）
    fabSafeEnd: androidx.compose.ui.unit.Dp = 0.dp,
    /** 日记双 Tab 传统一格高对齐日历卡；自律历史页传 36.dp 保持原样。 */
    cellHeight: androidx.compose.ui.unit.Dp = DiaryCalendarCellHeight,
    modifier: Modifier = Modifier
) {
    // 大字版格高加大：日期小字随字号变大，56dp 里与 emoji 贴死压字
    val effectiveCellHeight =
        if (cellHeight == DiaryCalendarCellHeight &&
            com.qingji.app.ui.components.isHugeFont()
        ) 64.dp else cellHeight
    SectionCard(modifier = modifier) {
        // 三日记统一饮食日历风格（2026-12-27 mulin）：◀ 2026/12 ▶ 居中大字，
        // 不再左标题右「上个月/下个月」文字。
        Row(
            modifier = Modifier.fillMaxWidth().padding(end = fabSafeEnd),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "◀",
                fontSize = 14.sp,
                color = TextSecondary,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { onPrevMonth() }
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            )
            Text(
                text = month.year.toString() + "/" +
                    month.monthValue.toString().padStart(2, '0'),
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Center
            )
            Text(
                text = "▶",
                fontSize = 14.sp,
                color = TextSecondary,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { onNextMonth() }
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(modifier = Modifier.fillMaxWidth().padding(end = fabSafeEnd)) {
            com.qingji.app.domain.WeekStart.weekdayLongLabels(
                com.qingji.app.ui.LocalAppSettings.current.weekStartDay
            ).forEach { d ->
                Text(s(d), fontSize = 12.sp, color = TextSecondary,
                    textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(6.dp))

        val leading = com.qingji.app.domain.WeekStart.leadingOffset(
            month, com.qingji.app.ui.LocalAppSettings.current.weekStartDay
        )
        val days = month.lengthOfMonth()
        val totalCells = ((leading + days + 6) / 7) * 7
        Column(
            modifier = Modifier.padding(end = fabSafeEnd),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            for (row in 0 until totalCells / 7) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (col in 0 until 7) {
                        val index = row * 7 + col
                        val dayNumber = index - leading + 1
                        val date = if (dayNumber in 1..days) month.atDay(dayNumber) else null
                        CalendarDayCell(
                            cellHeight = effectiveCellHeight,
                            date = date,
                            dayNumber = dayNumber,
                            trainingDates = trainingDates,
                            dateColors = dateColors,
                            dateEmojis = dateEmojis,
                            selectedDate = selectedDate,
                            onSelectDate = onSelectDate,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

/**
 * 月历单个日期格子（从 TrainingCalendarCard 抽出，便于每格独立持有动画状态）。
 *
 * 选中态只在「训练日记模式」(dateColors == null) 且传入 selectedDate 时启用：
 * animateColorAsState 背景浅绿胶囊 + 文字转主题深绿，animateFloatAsState 轻微放大，
 * 180ms / FastOutSlowInEasing，与内容切换节奏一致。训练标记绿点独立绘制，
 * 选中态不覆盖它。心情/自律历史传 dateColors，保持原颜色语义、无选中动画。
 */
@Composable
private fun CalendarDayCell(
    cellHeight: androidx.compose.ui.unit.Dp,
    date: LocalDate?,
    dayNumber: Int,
    trainingDates: Set<LocalDate>,
    dateColors: Map<LocalDate, Color>?,
    dateEmojis: Map<LocalDate, String>? = null,
    selectedDate: LocalDate?,
    onSelectDate: (LocalDate) -> Unit,
    modifier: Modifier = Modifier
) {
    val isTrainingMode = dateColors == null
    val isSelected = selectedDate != null && date == selectedDate
    val moodColor = if (dateColors != null && date != null) dateColors[date] else null
    val today = com.qingji.app.domain.AppClock.today()
    val isToday = date == today
    val isFuture = date != null && date.isAfter(today)
    // 三日记统一饮食日历格子（2026-12-27 mulin）：椭圆浅底、选中绿描边、
    // 今天浅绿描边、内容居中；心情色块语义保留为椭圆底色。
    val oval = RoundedCornerShape(percent = 50)
    val bgColor by animateColorAsState(
        targetValue = moodColor ?: if (isFuture) SurfaceVariant.copy(alpha = SurfaceVariant.alpha * 0.6f) else SurfaceVariant,
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "dayCellBg"
    )
    val numberColor by animateColorAsState(
        targetValue = when {
            isSelected -> QingJiGreenDark
            isToday -> QingJiGreen
            isTrainingMode && date != null && date in trainingDates -> QingJiGreen
            isFuture -> TextSecondary.copy(alpha = 0.45f)
            else -> TextPrimary
        },
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "dayCellText"
    )

    Box(modifier = modifier.height(cellHeight), contentAlignment = Alignment.Center) {
        if (date != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(cellHeight)
                    .clip(oval)
                    .background(bgColor)
                    .then(
                        when {
                            isSelected -> Modifier.border(2.dp, QingJiGreen, oval)
                            isToday -> Modifier.border(1.5.dp, QingJiGreen.copy(alpha = 0.65f), oval)
                            else -> Modifier
                        }
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { onSelectDate(date) },
                contentAlignment = Alignment.Center
            ) {
                val emoji = dateEmojis?.get(date)
                if (dateEmojis != null && emoji != null) {
                    // 心情有记录：emoji 居中主角（同饮食贴纸），日期小字在上不丢信息。
                    val density = LocalDensity.current
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = if (isToday) s("今日") else dayNumber.toString(),
                            fontSize = 10.sp,
                            lineHeight = 12.sp,
                            fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                            color = if (isToday) QingJiGreen else TextSecondary,
                            maxLines = 1,
                            softWrap = false
                        )
                        Text(
                            emoji,
                            // 大字版表情缩小 4dp 给日期行让位，不压右上角数字
                            fontSize = with(density) {
                                (if (com.qingji.app.ui.components.isHugeFont()) 20.dp else 24.dp).toSp()
                            },
                            lineHeight = with(density) {
                                (if (com.qingji.app.ui.components.isHugeFont()) 24.dp else 28.dp).toSp()
                            },
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                } else {
                    // 无记录 / 训练 / 自律：日期大字居中（同饮食空格），训练绿点在下。
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = dayNumber.toString(),
                            fontSize = 15.sp,
                            lineHeight = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = numberColor,
                            maxLines = 1,
                            softWrap = false
                        )
                        if (isTrainingMode && date in trainingDates) {
                            Box(
                                Modifier
                                    .padding(top = 3.dp)
                                    .size(5.dp)
                                    .clip(CircleShape)
                                    .background(QingJiGreen)
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 一个动作的一组数据：重量 / 次数 / RPE / 删除，附「+ 添加一组」。 */
@Composable
fun SetEditorCard(
    name: String,
    /** QJ UI 统一：动作 UUID，用于加载与计划/日记同款缩略图 */
    exerciseUuid: String = "",
    /** 实体自带素材路径，AI 生成 PNG 单帧靠它命中 */
    assetPath: String = "",
    sets: List<WorkoutSet>,
    unit: String,
    fromLast: Boolean,
    /** v1.4 健康体系：每一组已记部分的估算热量（做功+组间休息），空列表 = 不显示这一行 */
    setKcal: List<Double> = emptyList(),
    onUpdate: (Int, WorkoutSet) -> Unit,
    onAdd: () -> Unit,
    onRemoveSet: (Int) -> Unit,
    onRemoveExercise: () -> Unit,
    /** v1.4 健康体系：勾选 / 取消「完成此组」，勾选后自动开始组间休息 */
    onToggleComplete: (Int) -> Unit = {},
    /** v1.5.8 上次同组对比：上一次这个动作的组（空 = 无上次，不显示箭头） */
    previousSets: List<WorkoutSet> = emptyList(),
    modifier: Modifier = Modifier
) {
    val haptic = rememberQingJiHaptics()
    // v1.5.8 勾选推进：每组重量框一个焦点请求器，勾完自动聚焦下一组未完成
    val setFocusRequesters = remember(sets.size) { List(sets.size) { FocusRequester() } }
    val currentSetIndex = sets.indexOfFirst { !it.completed }
    var showWarmup by remember { mutableStateOf(false) }
    SectionCard(
        modifier = modifier,
        contentPadding = Dimens.CardPaddingCompact
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // QJ UI 统一：与计划/日记同款动作缩略图
            com.qingji.app.ui.components.TrainingExerciseThumbnail(
                exerciseUuid = exerciseUuid, fallbackName = name, assetPath = assetPath
            )
            Spacer(Modifier.width(10.dp))
            Text(exerciseSnapshotDisplayName(name), fontSize = TextSizes.CardTitle, fontWeight = FontWeight.SemiBold,
                color = TextPrimary, modifier = Modifier.weight(1f))
            if (fromLast) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(Dimens.PillCorner))
                        .background(QingJiGreenLight)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(s("上次成绩"), fontSize = TextSizes.Tiny, color = QingJiGreen)
                }
            }
            Spacer(Modifier.width(6.dp))
            Icon(Icons.Filled.Close, contentDescription = s("移除动作"), tint = TextSecondary,
                modifier = Modifier.size(18.dp).clickable { onRemoveExercise() })
        }
        if (fromLast) {
            Spacer(Modifier.height(4.dp))
            Text(s("已带出上一次每组的重量和次数，直接改成这次的就行。"),
                fontSize = TextSizes.Tiny, color = TextSecondary)
        }
        Spacer(Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(s("组"), fontSize = TextSizes.Tiny, color = TextSecondary, modifier = Modifier.width(24.dp))
            Text(s("重量(") + com.qingji.app.domain.WeightUnit.symbol(unit) + ")", fontSize = TextSizes.Tiny, color = TextSecondary, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
            Text(s("次数"), fontSize = TextSizes.Tiny, color = TextSecondary, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
            Text("RPE", fontSize = TextSizes.Tiny, color = TextSecondary, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
            Text(s("完成"), fontSize = TextSizes.Tiny, color = TextSecondary, modifier = Modifier.width(32.dp))
            Spacer(Modifier.width(28.dp))
        }
        Spacer(Modifier.height(6.dp))
        sets.forEachIndexed { index, set ->
            Row(
                modifier = Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(Dimens.TinyCorner))
                    .background(
                        if (index == currentSetIndex) QingJiGreenLight
                        else androidx.compose.ui.graphics.Color.Transparent
                    )
                    .padding(horizontal = 2.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${index + 1}",
                    fontSize = TextSizes.Body,
                    color = if (set.completed) QingJiGreen else TextSecondary,
                    fontWeight = if (set.completed) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.width(24.dp)
                )
                NumberField(
                    value = com.qingji.app.domain.WeightUnit.toDisplay(set.weightKg, unit),
                    isDecimal = true,
                    // QJ 训练联动：计划目标重量作为占位提示（实际值仍独立存 weightKg）
                    placeholder = (set.targetWeightKg?.takeIf { it > 0.0 }?.let {
                        "%.0f".format(com.qingji.app.domain.WeightUnit.toDisplay(it, unit))
                    } ?: ""),
                    onValue = { raw ->
                        val kg = com.qingji.app.domain.WeightUnit.toKg(raw, unit)
                        onUpdate(index, set.copy(weightKg = kg))
                    },
                    modifier = Modifier.weight(1f).padding(horizontal = 3.dp),
                    focusRequester = setFocusRequesters.getOrNull(index)
                )
                NumberField(
                    value = set.reps.toDouble(),
                    isDecimal = false,
                    // QJ 训练联动：计划目标次数作为占位提示
                    placeholder = (set.targetReps?.takeIf { it > 0 }?.toString() ?: ""),
                    onValue = { raw -> onUpdate(index, set.copy(reps = raw.toInt())) },
                    modifier = Modifier.weight(1f).padding(horizontal = 3.dp)
                )
                NumberField(
                    value = set.rpe.toDouble(),
                    isDecimal = false,
                    placeholder = s("可选"),
                    onValue = { raw -> onUpdate(index, set.copy(rpe = raw.toInt().coerceIn(0, 10))) },
                    modifier = Modifier.weight(1f).padding(horizontal = 3.dp)
                )
                // v1.4 健康体系：完成勾选。点了变绿，同时自动开始组间休息倒计时。
                Box(modifier = Modifier.width(32.dp), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (set.completed) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                        contentDescription = s("完成"),
                        tint = if (set.completed) QingJiGreen else TextSecondary,
                        modifier = Modifier.size(22.dp),
                        modifier = Modifier.clickable {
                            val becomingCompleted = !set.completed
                            // 勾完一组 Confirm 触感；取消勾选不震（不滥用）
                            if (becomingCompleted) haptic(HapticLevel.Confirm)
                            onToggleComplete(index)
                            if (becomingCompleted) {
                                val after = sets.mapIndexed { i, s ->
                                    if (i == index) s.copy(completed = true) else s
                                }
                                val next = com.qingji.app.domain.TrainingProgression
                                    .nextIncompleteIndex(after, index)
                                if (next != null) {
                                    runCatching {
                                        setFocusRequesters.getOrNull(next)?.requestFocus()
                                    }.onFailure {
                                        com.qingji.app.util.AppErrorLog.record(
                                            "训练勾选推进", it.message, it
                                        )
                                    }
                                }
                            }
                        }
                    )
                }
                Box(modifier = Modifier.width(28.dp), contentAlignment = Alignment.Center) {
                    Text("×", fontSize = 16.sp, color = TextSecondary,
                        modifier = Modifier.clickable { onRemoveSet(index) })
                }
            }
            // v1.5.8 上次同组对比箭头：本组 vs 上次同序号组（训练量口径）
            val prev = previousSets.getOrNull(index)
            val cmp = com.qingji.app.domain.TrainingProgression.compareSet(set, prev)
            if (prev != null && prev.reps > 0) {
                Text(
                    text = s("上次同组 ") +
                        (if (prev.weightKg > 0.0)
                            com.qingji.app.domain.WeightUnit.formatWithSymbol(
                                prev.weightKg, unit
                            ) + " × "
                        else "") + prev.reps + com.qingji.app.ui.i18n.repsUnit() +
                        when (cmp) {
                            com.qingji.app.domain.TrainingProgression.SetCompare.UP -> " ↑"
                            com.qingji.app.domain.TrainingProgression.SetCompare.DOWN -> " ↓"
                            com.qingji.app.domain.TrainingProgression.SetCompare.SAME -> " →"
                            com.qingji.app.domain.TrainingProgression.SetCompare.NONE -> ""
                        },
                    fontSize = TextSizes.Tiny,
                    color = if (cmp == com.qingji.app.domain.TrainingProgression.SetCompare.UP)
                        QingJiGreen else TextSecondary,
                    modifier = Modifier.padding(start = 26.dp)
                )
            }
            Spacer(Modifier.height(6.dp))
        }
        // v1.5.8 热身爬坡：按目标/当前最大重量生成建议，只展示不写入记录
        val warmupTarget = sets.maxOfOrNull {
            maxOf(it.targetWeightKg ?: 0.0, it.weightKg)
        } ?: 0.0
        val warmups = com.qingji.app.domain.TrainingProgression.warmupSets(warmupTarget)
        if (warmups.isNotEmpty()) {
            Text(
                text = s(if (showWarmup) "收起热身爬坡" else "热身爬坡建议"),
                fontSize = TextSizes.Caption, color = QingJiGreen,
                modifier = Modifier.clickable { showWarmup = !showWarmup }
                    .padding(vertical = 6.dp)
            )
            if (showWarmup) {
                warmups.forEach { w ->
                    Text(
                        text = w.percent.toString() + "% · " +
                            com.qingji.app.domain.WeightUnit.formatWithSymbol(w.weightKg, unit) +
                            " × " + w.reps + com.qingji.app.ui.i18n.repsUnit(),
                        fontSize = TextSizes.Caption, color = TextSecondary,
                        modifier = Modifier.padding(start = 4.dp, bottom = 2.dp)
                    )
                }
                Text(
                    s("热身组只是建议，不记进训练量和个人最佳。"),
                    fontSize = TextSizes.Tiny, color = TextSecondary
                )
                Spacer(Modifier.height(6.dp))
            }
        }
        PrimaryButton(text = s("添加一组"), icon = Icons.Filled.Add, onClick = onAdd)
        // 每组估算热量：只列已记的组（次数或重量至少填一个），数字随
        // 次数/RPE/休息时长自然变化，不是固定值；整体是估算，仅供参考。
        if (setKcal.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = s("各组热量（估算）：") + setKcal.withIndex().joinToString(" · ") { (i, kcal) ->
                    sNow("第") + (i + 1) + sNow("组 ≈ ") + com.qingji.app.domain.SessionCalorieCalculator.displayKcal(kcal) + sNow(" 千卡")
                },
                fontSize = TextSizes.Tiny,
                color = TextSecondary
            )
        }
    }
}

/** 紧凑的数字输入框。空串/非数字按 0 处理，不让一条坏输入把页面卡住。 */
@Composable
private fun NumberField(
    value: Double,
    isDecimal: Boolean,
    onValue: (Double) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    focusRequester: FocusRequester? = null
) {
    val display = if (value == 0.0) "" else if (isDecimal) {
        (Math.round(value * 100) / 100.0).toString()
    } else value.toInt().toString()
    var text by remember(value) { mutableStateOf(display) }
    BasicTextField(
        value = text,
        onValueChange = { raw ->
            val filtered = raw.filter { it.isDigit() || (isDecimal && it == '.') }
            text = filtered
            onValue(filtered.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0)
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = if (isDecimal) KeyboardType.Decimal else KeyboardType.Number),
        textStyle = TextStyle(fontSize = TextSizes.Body, color = TextPrimary, textAlign = TextAlign.Center),
        modifier = modifier
            .then(
                if (focusRequester != null) Modifier.focusRequester(focusRequester)
                else Modifier
            )
            .height(36.dp)
            .clip(RoundedCornerShape(Dimens.TinyCorner))
            .background(DividerColor.copy(alpha = 0.5f))
            .padding(vertical = 9.dp),
        decorationBox = { inner ->
            Box(contentAlignment = Alignment.Center) {
                if (text.isEmpty()) Text(placeholder.ifEmpty { "0" }, fontSize = TextSizes.Tiny, color = TextSecondary)
                inner()
            }
        }
    )
}

/**
 * 进行中训练的计时条。存的是开始时间戳，暂停时长在草稿里累计。
 * 2026-11-18：时长可以手动指定（点右边的「改时长」），补记模式下这条
 * 变成「日期 + 指定时长」两行，计时器不跑。
 */
@Composable
fun WorkoutTimerBar(
    elapsedSeconds: Long,
    paused: Boolean,
    editing: Boolean,
    onTogglePause: () -> Unit,
    modifier: Modifier = Modifier,
    /** 手动指定的时长（分钟）。0 = 没指定，按计时走。 */
    durationOverrideMin: Int = 0,
    /** 点「改时长」弹滚轮。 */
    onDurationClick: () -> Unit = {},
    /** 点「恢复计时」清掉手动指定的时长。 */
    onResetDuration: () -> Unit = {},
    /** 非空 = 补记模式，显示补记日期，不显示计时。 */
    backfillDate: String = "",
    /** 补记模式下点日期行弹日期滚轮。 */
    onDateClick: () -> Unit = {},
    /** 编辑旧记录时的原始时长（分钟），大数字直接显示它而不是 misleading 的计时。 */
    editingDurationMin: Int = 0
) {
    SectionCard(modifier = modifier, contentPadding = Dimens.CardPaddingCompact) {
        if (backfillDate.isNotBlank()) {
            // 补记：日期行 + 时长行，没有计时器
            val dateText = runCatching {
                val d = java.time.LocalDate.parse(backfillDate)
                d.format(java.time.format.DateTimeFormatter.ofPattern(sNow("yyyy年M月d日")))
            }.getOrDefault(backfillDate)
            Row(
                modifier = Modifier.fillMaxWidth().clickable { onDateClick() },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(s("补记日期"), fontSize = TextSizes.Caption, color = TextSecondary)
                    Text(dateText, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                }
                Text(s("改日期"), fontSize = TextSizes.Body, color = QingJiGreen)
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth().clickable { onDurationClick() },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(s("训练时长"), fontSize = TextSizes.Caption, color = TextSecondary)
                    Text("${durationOverrideMin.coerceAtLeast(1)}" + s(" 分钟"),
                        fontSize = 20.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                }
                Text(s("改时长"), fontSize = TextSizes.Body, color = QingJiGreen)
            }
        } else {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(
                    modifier = Modifier.weight(1f).clickable { onDurationClick() },
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(if (editing) s("修改这次训练 · 时长") else s("本次训练时长"),
                        fontSize = TextSizes.Caption, color = TextSecondary)
                    // 大数字只放纯时长，不再缀「点这里可改」小尾巴；
                    // 入口是右边的绿字「改时长」，整个大数字区域照样能点。
                    Text(
                        text = when {
                            durationOverrideMin > 0 -> "${durationOverrideMin}" + s(" 分钟")
                            editing && editingDurationMin > 0 -> "${editingDurationMin}" + s(" 分钟")
                            else -> TrainingMath.formatDuration(elapsedSeconds)
                        },
                        fontSize = 22.sp, fontWeight = FontWeight.Bold, color = TextPrimary
                    )
                }
                Text(
                    text = if (durationOverrideMin > 0) s("恢复计时") else s("改时长"),
                    fontSize = TextSizes.Body,
                    color = QingJiGreen,
                    modifier = Modifier.clickable {
                        if (durationOverrideMin > 0) onResetDuration() else onDurationClick()
                    }
                )
                if (!editing) {
                    Spacer(Modifier.width(8.dp))
                    QingJiOutlinedButton(onClick = onTogglePause) {
                        Text(if (paused) s("继续") else s("暂停"), fontSize = TextSizes.Body)
                    }
                }
            }
        }
    }
}

/**
 * v1.4 健康体系：组间休息倒计时条。
 * 剩余时间由「结束时间戳 - now」算出来，页面怎么重组都不会丢；
 * 走完后条子变成浅绿提示「休息结束」，点「知道了」关掉，
 * 不弹窗不抢焦点，不阻塞用户记组。
 */
@Composable
fun RestTimerBar(
    totalSeconds: Long,
    remainingSeconds: Long,
    paused: Boolean,
    finished: Boolean,
    onPauseResume: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier
) {
    SectionCard(modifier = modifier, contentPadding = Dimens.CardPaddingCompact) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (finished) s("休息结束，开练！") else s("组间休息"),
                    fontSize = TextSizes.Caption,
                    color = if (finished) QingJiGreen else TextSecondary
                )
                Text(
                    text = if (finished) s("搞定") else TrainingMath.formatDuration(remainingSeconds),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (finished) QingJiGreen else TextPrimary
                )
            }
            if (!finished) {
                QingJiOutlinedButton(onClick = onPauseResume) {
                    Text(if (paused) s("继续") else s("暂停"), fontSize = TextSizes.Body)
                }
                Spacer(Modifier.width(8.dp))
            }
            QingJiOutlinedButton(onClick = onSkip) {
                Text(if (finished) s("知道了") else s("跳过"), fontSize = TextSizes.Body)
            }
        }
        // 进度条：按总时长画剩余比例，总时长为 0 时不画（防除零）
        if (totalSeconds > 0 && !finished) {
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(DividerColor)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(remainingSeconds.toFloat() / totalSeconds.toFloat())
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(QingJiGreen)
                )
            }
        }
    }
}

/** 肌群胶囊筛选（7 类 + 「全部」）。 */
@Composable
fun MuscleCategoryTabs(
    selected: String?,
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        val all: List<Pair<String?, String>> =
            listOf(null to "全部") + TrainingSeed.CATEGORY_LABELS.map { it.first to it.second }
        all.forEach { (key, label) ->
            val active = selected == key
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(Dimens.PillCorner))
                    .background(if (active) QingJiGreen else QingJiGreenLight)
                    .clickable { onSelect(key) }
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(s(label), fontSize = TextSizes.Caption,
                    color = if (active) CardWhite else QingJiGreen)
            }
        }
    }
}

/**
 * 动作选择弹层：统一数据源 [options]（ExerciseViewModel.unifiedOptions）。
 * 搜索 + 类型 Tab（含收藏）+ 肌群筛选 + 自建动作；选中项原样回传，由调用方按
 * preset/action、recordType 分流落点。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExercisePickerSheet(
    options: List<UnifiedExerciseOption>,
    onPickOption: (UnifiedExerciseOption) -> Unit,
    preferredKind: CustomExerciseKind = CustomExerciseKind.STRENGTH,
    onOpenCustomCreator: (CustomExerciseKind) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf<String?>(null) }
    var typeFilter by remember { mutableStateOf<String?>(null) }
    var showCreatorTypeDialog by remember { mutableStateOf(false) }
    val q = query.trim()
    val typed = options.filter { o ->
        when (typeFilter) {
            "力量" -> o.recordType == ExerciseRecordType.STRENGTH
            "有氧" -> o.recordType == ExerciseRecordType.CARDIO
            "收藏" -> o.favorite
            else -> true
        }
    }
    val filtered = typed.filter { o ->
        (category == null || o.category == category) &&
            (exerciseNameMatches(o.name, o.englishName, q) ||
                o.primaryMuscles.contains(q, ignoreCase = true))
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SurfaceSheet,
        scrimColor = DialogScrim,
        contentColor = TextPrimary
    ) {
        Column(modifier = Modifier.padding(horizontal = Dimens.ScreenPadding)) {
            Text(s("选一个动作"), fontSize = TextSizes.CardTitle,
                fontWeight = FontWeight.Bold, color = TextPrimary)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(null, "力量", "有氧", "收藏").forEach { key ->
                    val selected = typeFilter == key
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(Dimens.PillCorner))
                            .background(if (selected) QingJiGreen else QingJiGreenLight)
                            .clickable { typeFilter = key }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = if (key == null) s("全部") else s(key),
                            fontSize = TextSizes.Tiny,
                            color = if (selected) CardWhite else QingJiGreenDark
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Dimens.ItemCorner))
                    .background(DividerColor.copy(alpha = 0.45f))
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.Search, contentDescription = null, tint = TextSecondary,
                    modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = TextStyle(fontSize = TextSizes.Body, color = TextPrimary),
                    modifier = Modifier.weight(1f),
                    decorationBox = { inner ->
                        if (query.isEmpty()) Text(s("搜动作名或肌群"), fontSize = TextSizes.Body, color = TextSecondary)
                        inner()
                    }
                )
            }
            Spacer(Modifier.height(10.dp))
            MuscleCategoryTabs(selected = category, onSelect = { category = it })
            Spacer(Modifier.height(10.dp))

            QingJiLazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 340.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(filtered, key = { it.key }) { o ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(Dimens.TinyCorner))
                            .clickable { onPickOption(o); onDismiss() }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // 64dp 统一圆角缩略图：本地 SVG 首帧，走 coil 内存/磁盘缓存不重复下载；
                        // 自建动作 / 预设 / 加载失败 / 无图时用动作名首字占位，行高不变（T01/T03/T05）
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(Dimens.ItemCorner))
                                .background(QingJiGreenLight),
                            contentAlignment = Alignment.Center
                        ) {
                            ExerciseMediaImage(
                                media = ExerciseMediaMapping.forEntity(
                                    o.exerciseUuid.orEmpty(), o.assetPath
                                ),
                                modifier = Modifier.size(64.dp)
                            ) {
                                Text(
                                    o.name.take(1),
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = QingJiGreenDark
                                )
                            }
                        }
                        Spacer(Modifier.size(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(exerciseDisplayName(o.name, o.englishName), fontSize = TextSizes.Body, color = TextPrimary)
                            Text(
                                // 原名显示，分类只做小标签；自建动作标「我的」，MET 直接可见
                                listOfNotNull(
                                    if (o.isCustom) s("我的") else null,
                                    when (o.recordType) {
                                        ExerciseRecordType.CARDIO -> s("有氧")
                                        ExerciseRecordType.STRENGTH -> s("力量")
                                        ExerciseRecordType.FLEXIBILITY -> s("柔韧")
                                        ExerciseRecordType.HIIT -> s("间歇")
                                        else -> s("其它")
                                    },
                                    o.met?.let { "MET $it" },
                                    o.primaryMuscles.takeIf { it.isNotBlank() },
                                    o.equipment.takeIf { it.isNotBlank() }
                                ).joinToString(" · "),

                                fontSize = TextSizes.Tiny, color = TextSecondary
                            )
                        }
                        if (o.favorite) Icon(Icons.Filled.Star, contentDescription = s("收藏"), tint = QingJiGreen, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(4.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = QingJiGreen,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                if (filtered.isEmpty()) {
                    item {
                        Text(s("没找到，下面可以自己加一个动作。"),
                            fontSize = TextSizes.Caption, color = TextSecondary,
                            modifier = Modifier.padding(vertical = 12.dp))
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            val creatorKind = when (typeFilter) {
                "有氧" -> CustomExerciseKind.CARDIO
                "力量" -> CustomExerciseKind.STRENGTH
                else -> preferredKind
            }
            // 生命周期 V2：全部筛选时明确选择动作类型；力量/有氧筛选直接进入对应表单。
            PrimaryButton(
                text = s("添加自定义动作"),
                icon = Icons.Filled.Add,
                onClick = {
                    if (typeFilter == null) showCreatorTypeDialog = true
                    else onOpenCustomCreator(creatorKind)
                }
            )
            Spacer(Modifier.height(20.dp))
        }
    }

    if (showCreatorTypeDialog) {
        AppDialog(title = s("添加自定义动作"), onDismiss = { showCreatorTypeDialog = false }) {
            Text(s("力量训练"), fontSize = 14.sp, color = TextPrimary,
                modifier = Modifier.fillMaxWidth().clickable {
                    showCreatorTypeDialog = false
                    onOpenCustomCreator(CustomExerciseKind.STRENGTH)
                }.padding(vertical = 10.dp))
            Text(s("有氧运动"), fontSize = 14.sp, color = TextPrimary,
                modifier = Modifier.fillMaxWidth().clickable {
                    showCreatorTypeDialog = false
                    onOpenCustomCreator(CustomExerciseKind.CARDIO)
                }.padding(vertical = 10.dp))
        }
    }
}
