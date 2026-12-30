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
import androidx.glance.layout.fillMaxHeight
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
class CalendarWidget : QingJiGlanceWidget() {
    // 必须 Exact：Single 下 LocalSize 恒为 provider 的 minWidth/minHeight
    // （250×250dp），与用户实际拉成的尺寸无关——a63bc55 按 LocalSize
    // 定格子尺寸，格子永远按 250dp 算，拉高拉宽后网格只占左上、
    // 右侧与下方大片空白（2026-12-18 mulin 真机截图）。
    // Exact 在尺寸变化时按实际尺寸重组；网格几何再用权重均分实际
    // 容器（见 CalendarContent），LocalSize 只用来估格高决定挂几个胶囊，
    // 即使个别启动器报的尺寸略有出入，7 列 6 行也不会被挤掉。
    override val sizeMode: SizeMode = SizeMode.Exact
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val trace = WidgetPerf.begin("provideGlance", "CALENDAR")
        // 壳先行：外观/周起始只窥探缓存，标签用进程缓存；未命中先画空日历，
        // 后台现查填缓存后重绘，首帧不等 DataStore/Room。
        val appearance = widgetAppearanceShell(context, "calendar:$id") { CalendarWidget().update(context, id) }
        val settings = WidgetSettingsCache.peek(context)
        val weekStartDay = WeekStart.normalize(settings?.weekStartDay)
        val today = AppClock.today()
        val loaded = CalendarWidgetCache.peek(context, today) ?: CalendarLoaded(emptyMap(), failed = false)
        if (CalendarWidgetCache.peek(context, today) == null) {
            WidgetShellRefresh.schedule("calendar:$id") {
                WidgetSettingsCache.warmUp(context)
                CalendarWidgetCache.put(context, today, loadCalendarLabels(context))
                CalendarWidget().update(context, id)
            }
        }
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

internal object CalendarWidgetCache {
    @Volatile private var entry: Pair<LocalDate, CalendarLoaded>? = null
    // 进程缓存未命中读同步镜像：首帧就有训练胶囊，不等后台现查
    // （进程被冻结时后台重绘可能迟迟不来，胶囊就一直缺席）。
    fun peek(context: Context, today: LocalDate): CalendarLoaded? =
        entry?.takeIf { it.first == today }?.second ?: readMirror(context, today)
    fun put(context: Context, today: LocalDate, loaded: CalendarLoaded) {
        entry = today to loaded
        runCatching {
            val encoded = loaded.labelsByDate.entries.joinToString(";") { (d, labels) ->
                "$d:${labels.joinToString(",")}"
            }
            context.applicationContext.getSharedPreferences(MIRROR, Context.MODE_PRIVATE).edit()
                .putString("date", today.toString()).putString("labels", encoded).apply()
        }
    }
    fun clear() { entry = null }
    private fun readMirror(context: Context, today: LocalDate): CalendarLoaded? = runCatching {
        val p = context.applicationContext.getSharedPreferences(MIRROR, Context.MODE_PRIVATE)
        if (p.getString("date", null) != today.toString()) null else {
            val raw = p.getString("labels", "").orEmpty()
            val map = if (raw.isBlank()) emptyMap() else raw.split(";").associate { part ->
                val d = LocalDate.parse(part.substringBefore(":"))
                d to part.substringAfter(":", "").split(",").filter { it.isNotBlank() }
            }
            CalendarLoaded(map, failed = false)
        }
    }.getOrNull()
    private const val MIRROR = "widget_calendar_mirror"
}

internal data class CalendarLoaded(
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

    // 布局尺寸（dp）：网格几何由权重均分实际容器（不写死格宽格高），
    // 这里的常量只用于由 LocalSize 估算格高、决定每格挂几个胶囊。
    const val COLUMNS = 7
    const val ROWS = 6

    /**
     * Glance 的 Row/Column/Box 最多 10 个直接子元素，超出的会被静默截断
     * （官方 Row 文档：supports up to 10 child elements, additional
     * elements will be truncated）。
     *
     * 这正是 2026-12-18 真机只剩周一至周五、只剩 5 行的根因：
     * 旧版星期行与每周一行都是「7 格 + 6 个分隔 Spacer」= 13 个子元素，
     * 截断后只剩前 5 格（周六/周日不见，日期 4 跳 7、11 跳 14）；
     * 网格 Column 是「6 行 + 5 个分隔 Spacer」= 11 个子元素，
     * 第 6 行被截断。分隔线因此改画在格子/行内部（每格左侧 1dp 竖线、
     * 每行顶部 1dp 横线），任何容器都不再超过 10 个子元素。
     */
    const val GLANCE_MAX_CONTAINER_CHILDREN = 10

    /** 各容器的直接子元素数（与 CalendarContent 的实际结构一一对应，单测锁住 ≤10）。 */
    fun weekdayRowChildCount(): Int = COLUMNS
    fun weekRowChildCount(): Int = COLUMNS
    fun gridColumnChildCount(): Int = ROWS
    fun rootColumnChildCount(loadFailed: Boolean): Int = if (loadFailed) 6 else 5
    fun cellColumnChildCount(chipCount: Int): Int = 1 + chipCount * 2

    const val H_PADDING_DP = 10f
    const val V_PADDING_DP = 8f
    const val HEADER_H_DP = 30f
    const val WEEKDAY_H_DP = 16f
    const val HEADER_GAP_DP = 4f
    const val WEEKDAY_GAP_DP = 2f
    const val FAILED_H_DP = 14f
    const val DIVIDER_DP = 1f

    /**
     * 每格宽高估算（dp）：总宽高减内边距/标题/表头后 7 列 6 行均分。
     * 分隔线画在格内（左侧 1dp / 顶部 1dp），不再额外占格外宽度。
     * 尺寸未知（≤0，如个别启动器未报尺寸）时按 provider 最小尺寸
     * 250×250 估算，只影响胶囊个数，不影响权重均分的网格几何。
     */
    fun cellSizeDp(widthDp: Float, heightDp: Float, loadFailed: Boolean): Pair<Float, Float> {
        val w = if (widthDp > 0f) widthDp else 250f
        val h = if (heightDp > 0f) heightDp else 250f
        val contentW = (w - H_PADDING_DP * 2).coerceAtLeast(70f)
        val chromeH = V_PADDING_DP * 2 + HEADER_H_DP + HEADER_GAP_DP +
            WEEKDAY_H_DP + WEEKDAY_GAP_DP + if (loadFailed) FAILED_H_DP else 0f
        val gridH = (h - chromeH).coerceAtLeast(60f)
        return (contentW / COLUMNS) to (gridH / ROWS)
    }

    /**
     * 格高不够时少挂胶囊，避免胶囊被格子下沿裁掉：
     * 格内纵向 = 上下内边距 2 + 日期 16 +（间隔 1 + 胶囊约 10）×N，
     * 一行约需 29dp、两行约需 40dp。
     */
    fun maxChips(cellHeightDp: Float): Int = when {
        cellHeightDp >= 40f -> 2
        cellHeightDp >= 29f -> 1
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
    // LocalSize（Exact = 实际尺寸）只估格高决定胶囊个数；
    // 网格宽高由下面的权重均分实际容器，尺寸报偏也不会挤掉列/行。
    val cellH = CalendarWidgetLogic.cellSizeDp(
        size.width.value, size.height.value, loadFailed
    ).second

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
            MonthArrow(com.qingji.app.R.drawable.ic_chevron_left, -1)
            Spacer(GlanceModifier.width(4.dp))
            MonthArrow(com.qingji.app.R.drawable.ic_chevron_right, 1)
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
        // 星期表头（跟单位设置的周起始）：7 个子元素权重均分，
        // 每项内含与格子相同的 1dp 左侧占位，表头中心与日期中心严格对齐。
        // 不能把分隔 Spacer 夹在格子之间：7 格 + 6 Spacer = 13 个子元素，
        // 超过 Glance 容器 10 个上限，周六/周日会被静默截断（真机根因）。
        Row(
            modifier = GlanceModifier.fillMaxWidth()
                .height(CalendarWidgetLogic.WEEKDAY_H_DP.dp)
        ) {
            WeekStart.weekdayLabels(weekStartDay).forEach { label ->
                Row(modifier = GlanceModifier.defaultWeight().fillMaxHeight()) {
                    Spacer(GlanceModifier.width(CalendarWidgetLogic.DIVIDER_DP.dp))
                    Text(
                        text = sNow(label),
                        style = TextStyle(
                            color = ColorProvider(WidgetSpec.CALENDAR_TEXT),
                            fontSize = 11.sp,
                            textAlign = TextAlign.Center
                        ),
                        modifier = GlanceModifier.defaultWeight()
                    )
                }
            }
        }
        Spacer(GlanceModifier.height(CalendarWidgetLogic.WEEKDAY_GAP_DP.dp))
        // 网格：格子透明，只画 1dp 分隔线，不再有内层直角矩形。
        // 几何全靠权重：网格 Column 占满标题/表头以下全部高度，
        // 6 行均分高度、每行 7 格均分宽度，任意实际尺寸下 42 格完整；
        // 横线画在每行顶部、竖线画在每格左侧，容器子元素数分别为
        // 网格 6、每行 7，都在 Glance 的 10 个上限之内。
        Column(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
            dates.chunked(CalendarWidgetLogic.COLUMNS).forEachIndexed { rowIndex, week ->
                Column(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
                    // 每行顶部 1dp 横线（首行透明占位，保证各行格高一致）
                    Spacer(
                        if (rowIndex > 0) {
                            GlanceModifier.fillMaxWidth()
                                .height(CalendarWidgetLogic.DIVIDER_DP.dp)
                                .background(gridLine)
                        } else {
                            GlanceModifier.fillMaxWidth()
                                .height(CalendarWidgetLogic.DIVIDER_DP.dp)
                        }
                    )
                    Row(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
                        week.forEachIndexed { colIndex, date ->
                            CalendarCell(
                                context = context,
                                date = date,
                                inMonth = YearMonth.from(date) == month,
                                isToday = date == today,
                                labels = labelsByDate[date].orEmpty()
                                    .take(CalendarWidgetLogic.maxChips(cellH)),
                                showDivider = colIndex > 0,
                                gridLine = gridLine,
                                modifier = GlanceModifier.defaultWeight().fillMaxHeight()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthArrow(iconRes: Int, delta: Int) {
    // Glance 头部行高 30dp（chrome 高度按此算），触控区宽拉到 44dp、高受行高限 30dp；
    // App 内同类箭头已统一 44dp（NavArrowButton），小组件此为布局约束例外。
    Box(
        modifier = GlanceModifier
            .width(44.dp)
            .height(30.dp)
            .clickable(
                actionRunCallback<CalendarMonthAction>(
                    actionParametersOf(CalendarWidgetLogic.DELTA_KEY to delta)
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        androidx.glance.Image(
            provider = androidx.glance.ImageProvider(iconRes),
            contentDescription = sNow(if (delta < 0) "上个月" else "下个月"),
            modifier = GlanceModifier.size(20.dp)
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
    showDivider: Boolean,
    gridLine: ColorProvider,
    modifier: GlanceModifier
) {
    // 竖分隔线画在格内左侧（首列透明占位对齐表头），
    // 不再作为周行容器的独立子元素，避免子元素数超 10 被截断。
    Row(modifier = modifier) {
        Spacer(
            if (showDivider) {
                GlanceModifier.width(CalendarWidgetLogic.DIVIDER_DP.dp)
                    .fillMaxHeight()
                    .background(gridLine)
            } else {
                GlanceModifier.width(CalendarWidgetLogic.DIVIDER_DP.dp)
                    .fillMaxHeight()
            }
        )
        Column(
            modifier = GlanceModifier.defaultWeight().fillMaxHeight()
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
                        .size(16.dp)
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
                    modifier = GlanceModifier.height(16.dp)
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
}

