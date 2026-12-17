package com.qingji.app.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.LocalSize
import androidx.glance.GlanceModifier
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.qingji.app.data.repository.TrainingRepository
import com.qingji.app.domain.AppClock
import com.qingji.app.domain.WeekStart
import com.qingji.app.domain.ExerciseRecordType
import com.qingji.app.ui.i18n.sNow
import com.qingji.app.ui.screen.training.trainingCategoryLabels
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.YearMonth

/**
 * 日历小组件（2026-12-17 mulin 选 A 版「仿截图整月」，并明确不要节假日）：
 * 单层浅蓝圆角底 + 细分隔线 + 整月 42 格，训练日挂两字胶囊（腿部/有氧…），
 * 今天实心圆，左右箭头切月，点月份标题回本月，右上角「＋」记一笔，
 * 点任意日期进日记页（隐私锁照常走 DiaryPrivacyGate，不绕过）。
 *
 * 数据只读轻记自己的训练记录，不读系统日历（不新增读日历权限），
 * 不内置节假日/调休。周起始跟单位设置（周一/周日）。
 * 当前月份按小组件实例存 Glance Preferences，多个实例互不影响。
 */
class CalendarWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Single
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val trace = WidgetPerf.begin("provideGlance", "CALENDAR")
        val appearance = loadWidgetAppearance(context)
        val settings = try {
            WidgetSettingsCache.get(context)
        } catch (e: Exception) {
            null
        }
        val weekStartDay = WeekStart.normalize(settings?.weekStartDay)
        val today = AppClock.today()
        // 先按本月取数，切月后 provideGlance 会重跑并按新月份取数；
        // 取数范围覆盖 42 格（含上下月补位日），一次查全量再内存过滤，
        // 与训练日记页同一数据源（sessions + 动作明细 + 动作库分类）。
        val loaded = loadCalendarLabels(context)
        WidgetPerf.end(trace, cache = if (loaded.failed) "failed" else "fresh")
        provideContent {
            val prefs = currentState<Preferences>()
            val month = CalendarWidgetLogic.displayedMonth(
                prefs[CalendarWidgetLogic.MONTH_KEY], today
            )
            CalendarContent(
                context = context,
                month = month,
                today = today,
                weekStartDay = weekStartDay,
                labelsByDate = loaded.labelsByDate,
                loadFailed = loaded.failed,
                alphaPercent = appearance.alphaPercent
            )
        }
    }
}

private data class CalendarLoaded(
    val labelsByDate: Map<LocalDate, List<String>>,
    val failed: Boolean
)

/** 现查训练记录并按日生成两字胶囊；失败明确标记，不拿空日历冒充没训练。 */
private suspend fun loadCalendarLabels(context: Context): CalendarLoaded = try {
    val repo = TrainingRepository(context)
    val sessions = repo.observeSessions().first()
    if (sessions.isEmpty()) {
        CalendarLoaded(emptyMap(), failed = false)
    } else {
        val exercises = repo.observeAllWorkoutExercises().first()
        val library = repo.observeExercises().first()
        val items = repo.observeAllSessionItems().first()
        val categoryByUuid = library.associate { it.uuid to it.category }
        val exercisesBySession = exercises.groupBy { it.sessionUuid }
        val itemsBySession = items.groupBy { it.sessionUuid }
        val labels = sessions.groupBy { it.date }.mapValues { (_, daySessions) ->
            val categories = daySessions.flatMap { session ->
                exercisesBySession[session.uuid].orEmpty()
                    .map { categoryByUuid[it.exerciseUuid].orEmpty() }
            }
            val itemTypes = daySessions.flatMap { session ->
                itemsBySession[session.uuid].orEmpty().map { it.recordType }
            }
            CalendarWidgetLogic.shortLabels(
                // 只有真有力量动作才兜底「力量」；健康同步有氧靠 itemTypes 标「有氧」
                categoryLabels = trainingCategoryLabels(categories, hasTraining = categories.isNotEmpty()),
                itemTypes = itemTypes
            )
        }
        CalendarLoaded(labels, failed = false)
    }
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (e: Exception) {
    com.qingji.app.util.AppErrorLog.record("CalendarWidget", "日历小组件训练记录读取失败", e)
    CalendarLoaded(emptyMap(), failed = true)
}

/** 切月 / 回本月：只改本实例的月份状态，然后重绘本实例，不打开 App。 */
class CalendarMonthAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        val delta = parameters[CalendarWidgetLogic.DELTA_KEY] ?: 0
        val today = AppClock.today()
        updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
            prefs.toMutablePreferences().apply {
                val current = CalendarWidgetLogic.displayedMonth(
                    this[CalendarWidgetLogic.MONTH_KEY], today
                )
                val next = if (delta == 0) YearMonth.from(today)
                else CalendarWidgetLogic.clampMonth(current.plusMonths(delta.toLong()), today)
                this[CalendarWidgetLogic.MONTH_KEY] = next.toString()
            }
        }
        CalendarWidget().update(context, glanceId)
    }
}

/** 纯逻辑（可单测）：42 格、月份解析/钳制、两字胶囊、月份标题。 */
internal object CalendarWidgetLogic {
    val MONTH_KEY = stringPreferencesKey("calendar_widget_month")
    val DELTA_KEY = ActionParameters.Key<Int>("calendar_month_delta")

    /** 切月范围：本月前后各 24 个月，避免连点翻到无意义的远年。 */
    const val MAX_MONTH_OFFSET = 24L

    // 布局定尺寸（dp）：格子宽高按 LocalSize 算死，不靠权重挤。
    // 旧版网格 Column 用 fillMaxSize 排在标题下方，高度溢出把最后一行
    // 挤出小组件；格子最小宽度又把周六/周日挤出（mulin 真机截图）。
    const val H_PADDING_DP = 10f
    const val V_PADDING_DP = 8f
    const val HEADER_H_DP = 30f
    const val WEEKDAY_H_DP = 16f
    const val HEADER_GAP_DP = 4f
    const val WEEKDAY_GAP_DP = 2f
    const val FAILED_H_DP = 14f
    const val DIVIDER_DP = 1f

    /** 每格宽高（dp）：总宽高减内边距/标题/表头/分隔线后 7 列 6 行均分。 */
    fun cellSizeDp(widthDp: Float, heightDp: Float, loadFailed: Boolean): Pair<Float, Float> {
        val contentW = (widthDp - H_PADDING_DP * 2).coerceAtLeast(70f)
        val chromeH = V_PADDING_DP * 2 + HEADER_H_DP + HEADER_GAP_DP +
            WEEKDAY_H_DP + WEEKDAY_GAP_DP + if (loadFailed) FAILED_H_DP else 0f
        val gridH = (heightDp - chromeH).coerceAtLeast(60f)
        val cellW = (contentW - DIVIDER_DP * 6) / 7f
        val cellH = (gridH - DIVIDER_DP * 5) / 6f
        return cellW to cellH
    }

    /** 格高不够时少挂胶囊，避免内容把整行撑出小组件：两行需约 38dp，一行约 27dp。 */
    fun maxChips(cellHeightDp: Float): Int = when {
        cellHeightDp >= 38f -> 2
        cellHeightDp >= 27f -> 1
        else -> 0
    }

    private val MONTH_NAMES = listOf(
        "一月", "二月", "三月", "四月", "五月", "六月",
        "七月", "八月", "九月", "十月", "十一月", "十二月"
    )

    fun displayedMonth(stored: String?, today: LocalDate): YearMonth {
        val parsed = stored?.let { runCatching { YearMonth.parse(it) }.getOrNull() }
            ?: return YearMonth.from(today)
        return clampMonth(parsed, today)
    }

    fun clampMonth(month: YearMonth, today: LocalDate): YearMonth {
        val base = YearMonth.from(today)
        return month.coerceIn(base.minusMonths(MAX_MONTH_OFFSET), base.plusMonths(MAX_MONTH_OFFSET))
    }

    /** 整月 42 格（6 行 × 7 列），含上下月补位日，首格按周起始对齐。 */
    fun gridDates(month: YearMonth, weekStartDay: Int): List<LocalDate> {
        val first = month.atDay(1).minusDays(WeekStart.leadingOffset(month, weekStartDay).toLong())
        return (0 until 42).map { first.plusDays(it.toLong()) }
    }

    /** 标题月份名 key（走 sNow 翻译）：本年只写「十二月」（仿截图）。 */
    fun monthNameKey(month: YearMonth): String = MONTH_NAMES[month.monthValue - 1]

    /** 跨年时标题带年份后缀，避免看不出是哪年；本年为空。 */
    fun monthYearSuffix(month: YearMonth, today: LocalDate): String =
        if (month.year == today.year) "" else " ${month.year}"

    /**
     * 两字胶囊：分类标签「腿部训练」→「腿部」，力量兜底→「力量」；
     * 非力量项目按类型补「有氧/HIIT/柔韧/运动」。
     * 最多 2 个，超出第二个位置显示 +N，格宽只有 1/7 屏宽，长词必截断。
     * 返回中文 key，展示层走 sNow 翻译。
     */
    fun shortLabels(categoryLabels: List<String>, itemTypes: List<ExerciseRecordType>): List<String> {
        val labels = LinkedHashSet<String>()
        categoryLabels.forEach { label ->
            val short = label.removeSuffix("训练").take(2)
            if (short.isNotBlank() && !short.startsWith("+")) labels += short
        }
        itemTypes.forEach { type ->
            when (type) {
                ExerciseRecordType.STRENGTH -> Unit // 力量已由分类标签表达，不重复挂胶囊
                ExerciseRecordType.CARDIO -> labels += "有氧"
                ExerciseRecordType.HIIT -> labels += "HIIT"
                ExerciseRecordType.FLEXIBILITY -> labels += "柔韧"
                ExerciseRecordType.OTHER -> labels += "运动"
            }
        }
        val list = labels.toList()
        return if (list.size <= 2) list else listOf(list[0], "+${list.size - 1}")
    }
}

@Composable
private fun CalendarContent(
    context: Context,
    month: YearMonth,
    today: LocalDate,
    weekStartDay: Int,
    labelsByDate: Map<LocalDate, List<String>>,
    loadFailed: Boolean,
    alphaPercent: Int
) {
    val alpha = alphaPercent.coerceIn(WidgetSpec.ALPHA_MIN, WidgetSpec.ALPHA_MAX) /
        WidgetSpec.ALPHA_MAX.toFloat()
    // 只铺一层底：旧版外层底 + 网格底 + 每格底三层叠加，半透明时内层
    // 叠成一块直角矩形浮在圆角外框里（mulin 指出的圆角怪）。
    val bg = ColorProvider(WidgetSpec.CALENDAR_BG.copy(alpha = alpha))
    val gridLine = ColorProvider(WidgetSpec.CALENDAR_GRID.copy(alpha = alpha))
    val dates = CalendarWidgetLogic.gridDates(month, weekStartDay)
    val size = LocalSize.current
    val (cellW, cellH) = CalendarWidgetLogic.cellSizeDp(
        size.width.value, size.height.value, loadFailed
    )

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(bg)
            .cornerRadius(WidgetSpec.CALENDAR_CORNER_DP.dp)
            .padding(
                horizontal = CalendarWidgetLogic.H_PADDING_DP.dp,
                vertical = CalendarWidgetLogic.V_PADDING_DP.dp
            )
    ) {
        // 头部：月份标题（点回本月）+ 切月箭头 + 「＋」记一笔胶囊
        Row(
            modifier = GlanceModifier.fillMaxWidth()
                .height(CalendarWidgetLogic.HEADER_H_DP.dp),
            verticalAlignment = Alignment.Vertical.CenterVertically
        ) {
            Text(
                text = sNow(CalendarWidgetLogic.monthNameKey(month)) +
                    CalendarWidgetLogic.monthYearSuffix(month, today),
                style = TextStyle(
                    color = ColorProvider(WidgetSpec.CALENDAR_TEXT),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                ),
                modifier = GlanceModifier
                    .defaultWeight()
                    .clickable(
                        actionRunCallback<CalendarMonthAction>(
                            actionParametersOf(CalendarWidgetLogic.DELTA_KEY to 0)
                        )
                    )
                    .padding(vertical = 2.dp)
            )
            MonthArrow("‹", -1)
            Spacer(GlanceModifier.width(4.dp))
            MonthArrow("›", 1)
            Spacer(GlanceModifier.width(8.dp))
            Box(
                modifier = GlanceModifier
                    .background(ColorProvider(WidgetSpec.CALENDAR_ACCENT))
                    .cornerRadius(999.dp)
                    .clickable(
                        actionStartActivity(
                            openApp(context, WidgetRefresher.TARGET_TEXT_AI),
                            actionParametersOf(TARGET_KEY to WidgetRefresher.TARGET_TEXT_AI)
                        )
                    )
                    .padding(horizontal = 14.dp, vertical = 3.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "+",
                    style = TextStyle(
                        color = ColorProvider(Color.White),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                )
            }
        }
        if (loadFailed) {
            Text(
                text = sNow(WidgetSpec.LABEL_NO_DATA),
                style = TextStyle(
                    color = ColorProvider(WidgetSpec.CALENDAR_SUB),
                    fontSize = 10.sp
                ),
                modifier = GlanceModifier.height(CalendarWidgetLogic.FAILED_H_DP.dp)
            )
        }
        Spacer(GlanceModifier.height(CalendarWidgetLogic.HEADER_GAP_DP.dp))
        // 星期表头（跟单位设置的周起始）：与格子同宽同分隔，列严格对齐
        Row(
            modifier = GlanceModifier.fillMaxWidth()
                .height(CalendarWidgetLogic.WEEKDAY_H_DP.dp)
        ) {
            WeekStart.weekdayLabels(weekStartDay).forEachIndexed { colIndex, label ->
                if (colIndex > 0) {
                    Spacer(GlanceModifier.width(CalendarWidgetLogic.DIVIDER_DP.dp))
                }
                Text(
                    text = sNow(label),
                    style = TextStyle(
                        color = ColorProvider(WidgetSpec.CALENDAR_TEXT),
                        fontSize = 11.sp,
                        textAlign = TextAlign.Center
                    ),
                    modifier = GlanceModifier.width(cellW.dp)
                )
            }
        }
        Spacer(GlanceModifier.height(CalendarWidgetLogic.WEEKDAY_GAP_DP.dp))
        // 网格：格子透明，只画 1dp 分隔线，不再有内层直角矩形；
        // 每格宽高定死（cellW/cellH），42 格必然完整落在小组件内。
        Column(modifier = GlanceModifier.fillMaxWidth()) {
            dates.chunked(7).forEachIndexed { rowIndex, week ->
                if (rowIndex > 0) {
                    Spacer(
                        GlanceModifier.fillMaxWidth()
                            .height(CalendarWidgetLogic.DIVIDER_DP.dp)
                            .background(gridLine)
                    )
                }
                Row(modifier = GlanceModifier.fillMaxWidth().height(cellH.dp)) {
                    week.forEachIndexed { colIndex, date ->
                        if (colIndex > 0) {
                            Spacer(
                                GlanceModifier.width(CalendarWidgetLogic.DIVIDER_DP.dp)
                                    .height(cellH.dp)
                                    .background(gridLine)
                            )
                        }
                        CalendarCell(
                            context = context,
                            date = date,
                            inMonth = YearMonth.from(date) == month,
                            isToday = date == today,
                            labels = labelsByDate[date].orEmpty()
                                .take(CalendarWidgetLogic.maxChips(cellH)),
                            modifier = GlanceModifier.width(cellW.dp).height(cellH.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthArrow(symbol: String, delta: Int) {
    Box(
        modifier = GlanceModifier
            .size(28.dp)
            .clickable(
                actionRunCallback<CalendarMonthAction>(
                    actionParametersOf(CalendarWidgetLogic.DELTA_KEY to delta)
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = symbol,
            style = TextStyle(
                color = ColorProvider(WidgetSpec.CALENDAR_TEXT),
                fontSize = 18.sp
            )
        )
    }
}

@Composable
private fun CalendarCell(
    context: Context,
    date: LocalDate,
    inMonth: Boolean,
    isToday: Boolean,
    labels: List<String>,
    modifier: GlanceModifier
) {
    Column(
        modifier = modifier
            .clickable(
                actionStartActivity(
                    openApp(context, WidgetRefresher.TARGET_DIARY),
                    actionParametersOf(TARGET_KEY to WidgetRefresher.TARGET_DIARY)
                )
            )
            .padding(horizontal = 1.dp, vertical = 1.dp),
        horizontalAlignment = Alignment.Horizontal.CenterHorizontally
    ) {
        if (isToday) {
            Box(
                modifier = GlanceModifier
                    .size(18.dp)
                    .background(ColorProvider(WidgetSpec.CALENDAR_ACCENT))
                    .cornerRadius(999.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = date.dayOfMonth.toString(),
                    style = TextStyle(
                        color = ColorProvider(Color.White),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                )
            }
        } else {
            Text(
                text = date.dayOfMonth.toString(),
                style = TextStyle(
                    color = ColorProvider(
                        if (inMonth) WidgetSpec.CALENDAR_TEXT else WidgetSpec.CALENDAR_SUB
                    ),
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center
                ),
                modifier = GlanceModifier.height(18.dp)
            )
        }
        labels.forEach { label ->
            Spacer(GlanceModifier.height(1.dp))
            Box(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .background(
                        ColorProvider(
                            if (inMonth) WidgetSpec.CALENDAR_CHIP_BG
                            else WidgetSpec.CALENDAR_CHIP_BG.copy(alpha = 0.45f)
                        )
                    )
                    .cornerRadius(999.dp)
                    .padding(horizontal = 1.dp, vertical = 0.dp),
                contentAlignment = Alignment.Center
            ) {
                // 不带 ✓：格宽只有约 1/7 屏宽，多一个符号就把两字挤变形
                Text(
                    text = if (label.startsWith("+")) label else sNow(label),
                    style = TextStyle(
                        color = ColorProvider(Color.White),
                        fontSize = 8.sp,
                        textAlign = TextAlign.Center
                    ),
                    maxLines = 1
                )
            }
        }
    }
}
