package com.qingji.app.ui.screen

import com.qingji.app.ui.guide.guideAnchor

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.qingji.app.ui.components.HapticLevel
import com.qingji.app.ui.components.rememberQingJiHaptics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import com.qingji.app.ui.LocalAppSettings
import com.qingji.app.ui.theme.foodStickerSharedElement
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.data.local.entity.displayName
import com.qingji.app.domain.AppClock
import com.qingji.app.domain.FoodIcon
import com.qingji.app.domain.MealRules
import com.qingji.app.ui.components.CyclePeriodDot
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade
import com.qingji.app.ui.components.rememberCyclePeriodMarks
import com.qingji.app.ui.i18n.LocalUiLang
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.Dimens
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.SurfaceVariant
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/** 一天记了几餐：按餐次去重（同一餐多道菜算一餐），角标与本月统计共用。 */
internal fun foodMealCount(logs: List<FoodLog>): Int =
    logs.map { it.date to it.mealType }.distinct().size

/**
 * 本月统计：本月餐数 / 日均餐数 / 日均千卡。
 * 日均分母是本月已过的天数（当月到今天、整月取整月天数），
 * 和参考形态「本月 2 餐 · 日均 0.1 餐」同口径，不只算有记录的天。
 */
internal data class FoodMonthStats(
    val meals: Int,
    val mealsPerDay: Double,
    val kcalPerDay: Int
)

internal fun foodMonthStats(
    logs: List<FoodLog>,
    month: YearMonth,
    today: LocalDate
): FoodMonthStats {
    val elapsedDays = when {
        month == YearMonth.from(today) -> today.dayOfMonth
        month.isBefore(YearMonth.from(today)) -> month.lengthOfMonth()
        else -> month.lengthOfMonth()
    }.coerceAtLeast(1)
    val meals = foodMealCount(logs)
    return FoodMonthStats(
        meals = meals,
        mealsPerDay = meals.toDouble() / elapsedDays,
        kcalPerDay = (logs.sumOf { it.kcal } / elapsedDays).roundToInt()
    )
}

/** 日历自生长规格：首载/切月后格内微升，不再从上方长距离掉落。 */
internal data class CalendarGrowthSpec(
    val delayMs: Long,
    val durationMs: Int,
    val riseDp: Float,
    val initialScale: Float,
    val initialAlpha: Float
)

/**
 * 自生长门控（纯函数）：避开四 Tab 180ms 转场，行列错峰封顶；
 * 极简/坏图降级不参与，应用内关动画或系统动画缩放为 0 时静态落位。
 */
internal fun calendarGrowthSpec(
    row: Int,
    col: Int,
    pageTransition: Boolean,
    animatorDurationScale: Float,
    source: PolaroidSource
): CalendarGrowthSpec? {
    if (!pageTransition || animatorDurationScale == 0f) return null
    // 极简图标与历史抠图兼容源都静态落位，只有原图拍立得参与自生长。
    if (source !is PolaroidSource.Photo) return null
    val stagger = ((row.coerceAtLeast(0) + col.coerceAtLeast(0)) * 18L).coerceAtMost(126L)
    return CalendarGrowthSpec(
        delayMs = 190L + stagger,
        durationMs = 360,
        riseDp = 6f,
        initialScale = 0.92f,
        initialAlpha = 0.25f
    )
}

/** 选中/今天只画单层克制边框：选中略粗，今天细一档，不再双框叠加。 */
internal fun calendarSelectionOutlineWidthDp(isSelected: Boolean, isToday: Boolean): Float = when {
    isSelected -> 1.5f
    isToday -> 1f
    else -> 0f
}

/**
 * v1.5.7 饮食日历（首页点日期进独立页，照片墙 A 版定版；日记第三 Tab 已删）。
 *
 * 月历格：有记录的日子格内叠放拍立得（原图优先、无原图图标），
 * 日期小字在相纸顶部白边内左上、右上角蓝角标只显照片数量（单张不显，
 * A 版 2026-12-30）；空日日期正常字色居中，未来日弱化。生理期小点沿用共用组件，
 * 未来日期不可点（不可记口径保留）。玻璃卡材质跟轻记调性，
 * 不照搬参考的米白实心。点日期下方出当天明细，点条目进餐详情。
 * 底部重力贴纸堆是下一批（第四批），本批先落月历与明细。
 */
@Composable
fun FoodCalendarContent(
    month: YearMonth,
    monthLogs: List<FoodLog>,
    onMonthChange: (YearMonth) -> Unit,
    onOpenMealDetail: (LocalDate, String, Long) -> Unit,
    /** 预览浮层点图进当天小票。 */
    onOpenReceipt: (LocalDate) -> Unit = {},
    /** 重力贴纸堆挂这里；null 时不显示。 */
    gravityPile: (@Composable () -> Unit)? = null,
    /** 掉落重播信号：每次进饮食月历页 +1，贴纸从上方重新掉进格子。 */
    dropReplayKey: Int = 0,
    modifier: Modifier = Modifier
) {
    val today = AppClock.today()
    var selected by remember(month) {
        mutableStateOf(
            if (month == YearMonth.from(today)) today else month.atDay(1)
        )
    }
    val byDate = remember(monthLogs) { monthLogs.groupBy { it.date } }
    val stats = remember(monthLogs, month, today) { foodMonthStats(monthLogs, month, today) }
    val cycleMarks = rememberCyclePeriodMarks()
    val lang = LocalUiLang.current
    var preview by remember { mutableStateOf<FoodCalendarPreviewState?>(null) }
    val haptics = rememberQingJiHaptics()

    Box(modifier = modifier.fillMaxSize()) {

    Column(
        modifier = Modifier
            .fillMaxSize()
            .qingJiVerticalScrollWithEdgeFade(rememberScrollState())
            .padding(horizontal = Dimens.ScreenPadding)
    ) {
        // 引导只圈日历网格卡，不连贴纸堆与统计整页（2026-12-30 mulin 真机）
        SectionCard(modifier = Modifier.guideAnchor("food_calendar_grid")) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                com.qingji.app.ui.components.NavArrowButton(
                    forward = false,
                    contentDescription = s("上个月"),
                    onClick = { onMonthChange(month.minusMonths(1)) }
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
                val canNext = month.isBefore(YearMonth.from(today))
                com.qingji.app.ui.components.NavArrowButton(
                    forward = true,
                    contentDescription = s("下个月"),
                    enabled = canNext,
                    onClick = { onMonthChange(month.plusMonths(1)) }
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日").forEach { label ->
                    Text(
                        text = s(label),
                        fontSize = 12.sp,
                        color = TextSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))

            val firstDay = month.atDay(1)
            val leadingBlanks = firstDay.dayOfWeek.value - 1 // 周一为一周之首
            val cells = leadingBlanks + month.lengthOfMonth()
            val rows = (cells + 6) / 7
            for (row in 0 until rows) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    for (col in 0 until 7) {
                        val dayNumber = row * 7 + col - leadingBlanks + 1
                        Box(modifier = Modifier.weight(1f)) {
                            if (dayNumber in 1..month.lengthOfMonth()) {
                                val date = month.atDay(dayNumber)
                                FoodCalendarMixedCell(
                                    date = date,
                                    logs = byDate[date].orEmpty(),
                                    isToday = date == today,
                                    isSelected = date == selected,
                                    isFuture = date.isAfter(today),
                                    cycleMark = cycleMarks?.markOn(date),
                                    dropRow = row,
                                    dropCol = col,
                                    dropReplayKey = dropReplayKey,
                                    onClick = {
                                        selected = date
                                        val dayLogs = byDate[date].orEmpty()
                                            .sortedWith(
                                                compareBy<FoodLog> { it.createdAt }
                                                    .thenBy { it.id }
                                            )
                                        if (dayLogs.isNotEmpty()) {
                                            haptics(HapticLevel.Light)
                                            val summary = buildDayPolaroidSummary(dayLogs)
                                            val topLog = summary.visibleLogs.lastOrNull()
                                            preview = FoodCalendarPreviewState(
                                                date = date,
                                                logs = dayLogs,
                                                initialIndex = topLog?.let { top ->
                                                    dayLogs.indexOfFirst { it.id == top.id }
                                                }?.coerceAtLeast(0) ?: 0,
                                                sourceRotationDeg = topLog?.let {
                                                    mixedLayerRotationDeg(
                                                        it.id,
                                                        summary.layers.lastIndex.coerceAtLeast(0),
                                                        summary.layers.lastOrNull()?.source
                                                            ?: PolaroidSource.MinimalIcon
                                                    )
                                                } ?: 0f
                                            )
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
            }

        }

        if (gravityPile != null) {
            Spacer(Modifier.height(12.dp))
            gravityPile()
        }

        Spacer(Modifier.height(12.dp))
        SectionCard {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(s("本月"), fontSize = 13.sp, color = TextSecondary)
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = stats.meals.toString(),
                            fontSize = 34.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            s("餐"),
                            fontSize = 13.sp,
                            color = TextSecondary,
                            modifier = Modifier.padding(bottom = 6.dp)
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(48.dp)
                        .background(SurfaceVariant)
                )
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(s("日均"), fontSize = 13.sp, color = TextSecondary)
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = String.format(
                                java.util.Locale.US, "%.1f", stats.mealsPerDay
                            ),
                            fontSize = 34.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            s("餐"),
                            fontSize = 13.sp,
                            color = TextSecondary,
                            modifier = Modifier.padding(bottom = 6.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = s("日均") + " ${stats.kcalPerDay} " + s("千卡"),
                fontSize = 12.sp,
                color = TextSecondary
            )
        }

        Spacer(Modifier.height(12.dp))
        SectionCard {
            Text(
                text = selected.toString() + " · " + s("当天饮食"),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
            Spacer(Modifier.height(8.dp))
            val dayLogs = byDate[selected].orEmpty()
                .sortedBy { it.createdAt }
            if (dayLogs.isEmpty()) {
                Text(
                    text = s("这天还没有饮食记录"),
                    fontSize = 13.sp,
                    color = TextSecondary
                )
            } else {
                dayLogs.forEach { log ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onOpenMealDetail(log.date, log.mealType, log.id) }
                            .padding(vertical = 6.dp, horizontal = 4.dp)
                    ) {
                        FoodStickerThumb(
                            log = log, sizeDp = 44,
                            modifier = Modifier.foodStickerSharedElement(log.id, source = "calendar")
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = log.displayName(lang),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = s(MealRules.label(log.mealType)) + " · " +
                                    DateTimeFormatter.ofPattern("HH:mm")
                                        .format(
                                            java.time.Instant.ofEpochMilli(log.createdAt)
                                                .atZone(java.time.ZoneId.systemDefault())
                                        ),
                                fontSize = 12.sp,
                                color = TextSecondary
                            )
                        }
                        Text(
                            text = "${log.kcal.roundToInt()} " + s("千卡"),
                            fontSize = 13.sp,
                            color = TextSecondary
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(Dimens.BottomSafeSpace))
    }
    preview?.let { state ->
        FoodCalendarPolaroidPreview(
            state = state,
            onDismiss = { preview = null },
            onOpenReceipt = onOpenReceipt
        )
    }
    }
}

@Composable
private fun FoodCalendarMixedCell(
    date: LocalDate,
    logs: List<FoodLog>,
    isToday: Boolean,
    isSelected: Boolean,
    isFuture: Boolean,
    cycleMark: com.qingji.app.ui.components.CyclePeriodMark?,
    dropRow: Int = 0,
    dropCol: Int = 0,
    dropReplayKey: Int = 0,
    onClick: () -> Unit
) {
    val summary = remember(logs) { buildDayPolaroidSummary(logs) }
    val emptyDayShape = RoundedCornerShape(14.dp)
    val context = LocalContext.current
    val animatorScale = remember(context) {
        runCatching {
            android.provider.Settings.Global.getFloat(
                context.contentResolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            )
        }.getOrDefault(1f)
    }
    val pageTransition = LocalAppSettings.current.pageTransition
    val usableLayerIds = remember(summary.layers) {
        summary.layers.filter { layer ->
            when (val source = layer.source) {
                is PolaroidSource.Sticker -> isUsableCalendarImage(source.path)
                is PolaroidSource.Photo -> isUsableCalendarImage(source.path)
                PolaroidSource.MinimalIcon -> false
            }
        }.map { it.log.id }.toSet()
    }
    val growthSpec = summary.layers.firstNotNullOfOrNull { layer ->
        if (layer.log.id !in usableLayerIds) null else
            calendarGrowthSpec(dropRow, dropCol, pageTransition, animatorScale, layer.source)
    }
    val growthProgress = remember(
        summary.layers.map { it.log.id }, dropReplayKey, date.year, date.monthValue, growthSpec
    ) {
        Animatable(if (growthSpec != null) 0f else 1f)
    }
    LaunchedEffect(growthProgress, growthSpec) {
        if (growthSpec != null && growthProgress.value < 1f) {
            // 先等四 Tab 180ms 转场结束，再逐格微升，避免首帧与切页抢主线程。
            kotlinx.coroutines.delay(growthSpec.delayMs)
            growthProgress.animateTo(
                1f,
                tween(growthSpec.durationMs, easing = com.qingji.app.ui.theme.Motion.decelerate)
            )
        }
    }
    val density = LocalDensity.current
    val risePx = with(density) { (growthSpec?.riseDp ?: 0f).dp.toPx() }
    val cellDesc = if (logs.isEmpty()) {
        date.toString()
    } else {
        date.toString() + " · " + logs.size + s(" 条饮食记录")
    }
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(0.78f)
            .zIndex(if (isSelected) 2f else if (isToday) 1f else 0f)
            .semantics { contentDescription = cellDesc }
            .clickable(enabled = !isFuture) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        // 有素材日隐藏空日骨架；空日日期正常字色居中（不灰弱化），未来日才弱化。
        if (summary.showDayOval) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(2.dp)
                    .clip(emptyDayShape)
                    .background(
                        if (isFuture) SurfaceVariant.copy(alpha = SurfaceVariant.alpha * 0.6f)
                        else SurfaceVariant
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = date.dayOfMonth.toString(),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = when {
                        isFuture -> TextSecondary.copy(alpha = 0.45f)
                        isToday -> QingJiGreen
                        else -> TextPrimary
                    }
                )
            }
        }
        if (summary.layers.isNotEmpty()) {
            val layerWidth = (maxWidth * 0.78f).coerceIn(26.dp, 36.dp)
            Box(contentAlignment = Alignment.Center) {
                // 绘制顺序即叠放顺序：底层先画、最上层最后画。
                // 旧版 asReversed 把带日期的最上层先画，后画的下层偏移盖住日期，
                // 多餐日左上角日期消失（2026-12-31 真机）。
                summary.layers.forEachIndexed { slot, layer ->
                    val (offsetX, offsetY) = mixedLayerOffsetDp(slot, summary.layers.size)
                    val participates = growthSpec != null &&
                        layer.log.id in usableLayerIds
                    val layerModifier = Modifier
                        .offset(x = offsetX.dp, y = offsetY.dp)
                        .graphicsLayer {
                            rotationZ = mixedLayerRotationDeg(layer.log.id, slot, layer.source)
                            if (participates) {
                                val p = growthProgress.value.coerceIn(0f, 1f)
                                translationY = (1f - p) * risePx
                                alpha = growthSpec!!.initialAlpha +
                                    (1f - growthSpec.initialAlpha) * p
                                val scale = growthSpec.initialScale +
                                    (1f - growthSpec.initialScale) * p
                                scaleX = scale
                                scaleY = scale
                            }
                        }
                    // 格内统一拍立得形态：原图/图标/历史兼容同框，不再贴纸裸叠。
                    when (layer.source) {
                        is PolaroidSource.Sticker,
                        is PolaroidSource.Photo,
                        PolaroidSource.MinimalIcon -> PolaroidCard(
                            log = layer.log,
                            expanded = false,
                            modifier = layerModifier.width(layerWidth),
                            // 每层预留顶部白边，只有最后画的最上层印日期；
                            // 格内不挂数量蓝角标，叠层本身已表多餐，计数在放大浮层看
                            dateLabel = if (slot == summary.layers.lastIndex) {
                                date.dayOfMonth.toString()
                            } else {
                                null
                            },
                            photoCountBadgeCount = null,
                            reserveDateStrip = true
                        )
                    }
                }
            }
        }
        if (cycleMark != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 4.dp)
            ) {
                CyclePeriodDot(mark = cycleMark)
            }
        }
        // Rev.2（2026-12-30 mulin 改定）：选中单层克制边框最后画置顶，
        // 不用手绘红圈；今天未选中细绿框，选中且今天边框加左下绿点。
        if (isSelected) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(1.dp)
                    .border(
                        width = calendarSelectionOutlineWidthDp(true, isToday).dp,
                        color = QingJiGreen,
                        shape = RoundedCornerShape(16.dp)
                    )
            )
            if (isToday) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 5.dp, bottom = 5.dp)
                        .size(6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(QingJiGreen)
                )
            }
        } else if (isToday) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(1.dp)
                    .border(
                        width = calendarSelectionOutlineWidthDp(false, true).dp,
                        color = QingJiGreen.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(16.dp)
                    )
            )
        }
    }
}

/**
 * 贴纸/emoji/方图混排统一规格（2026-12-25 mulin 真机：首页时间轴
 * 大 emoji 与方实拍图混排违和）。三形态共用同一正方形槽位、同一中心：
 * - 抠图贴纸与 emoji 都是无底贴纸形态，不套圆底/方底、不裁圆角；
 * - 贴纸长边与方图边长同为槽位的 [FOOD_STICKER_CONTENT_FRACTION]，
 *   四周留一圈呼吸边，白描边在卡面上看得见；
 * - emoji 字形是实心满格的，字号只占槽位 [FOOD_EMOJI_FONT_FRACTION]
 *   视觉量才与不规则抠图贴纸相当（旧 0.88 显得巨大）；
 * - 方图降级（还没生成贴纸的实拍图）加白描边 + 圆角，与生成器
 *   降级方图同口径（圆角 18%、白边约边长 4.5%），不再裸方图满槽。
 * 首页时间轴/日历圆格与当天明细/详情大图与缩略图条/小票/贴纸堆/
 * 日级详情餐卡全部走这一件，改比例只改这里。
 */
internal const val FOOD_STICKER_CONTENT_FRACTION = 0.90f
internal const val FOOD_EMOJI_FONT_FRACTION = 0.70f
internal const val FOOD_SQUARE_CORNER_FRACTION = 0.18f

/** 贴纸长边 / 方图边长（dp）：槽位内居中。 */
internal fun foodStickerContentDp(sizeDp: Int): Float =
    sizeDp * FOOD_STICKER_CONTENT_FRACTION

/** emoji 字号（按 dp 计，见下方换算：不随字号档位涨）。 */
internal fun foodEmojiFontDp(sizeDp: Int): Float =
    sizeDp * FOOD_EMOJI_FONT_FRACTION

/** 方图细白描边宽（dp）：与生成器降级方图的白边同量级，封顶防大图粗边。 */
internal fun foodSquarePhotoBorderDp(sizeDp: Int): Float =
    com.qingji.app.ui.components.stickerSquareBorderDp(
        com.qingji.app.ui.components.StickerOutlineStyle.THIN_WHITE,
        foodStickerContentDp(sizeDp)
    )

/** 方图圆角（dp）：与生成器降级方图 radius=边长×0.18 一致。 */
internal fun foodSquarePhotoCornerDp(sizeDp: Int): Float =
    foodStickerContentDp(sizeDp) * FOOD_SQUARE_CORNER_FRACTION

/**
 * 贴纸小图共用件：有贴纸显贴纸；没贴纸但有原图一律显原图圆角
 * 降级（首页/详情/小票/日历/贴纸堆同口径，2026-12-27 修详情
 * 在贴纸生成/降级期间回退默认 emoji、与首页方图不一致）；
 * 无图记录才食物 emoji 占位（复用 FoodIcon 全仓同款映射）。
 * 三形态尺寸对齐口径见上方统一规格注释。
 */
/**
 * 详情横置判定（2026-12-31 mulin）：明显竖椭圆的碗盘锅类横过来更和谐；
 * 糖葫芦/串类长条保持竖展示，不一刀切旋转。
 * 宽高比只认椭圆区间（高/宽 1.15–1.9），长条（>1.9）不转。
 */
internal fun shouldRotateStickerHorizontal(foodName: String, width: Int, height: Int): Boolean {
    if (width <= 0 || height <= 0) return false
    val aspect = height.toFloat() / width
    if (aspect < 1.15f || aspect > 1.9f) return false
    val longStrip = listOf("糖葫芦", "串", "签", "棒", "长条")
    if (longStrip.any { foodName.contains(it) }) return false
    val bowlLike = listOf("砂锅", "碗", "盘", "锅", "粥", "汤", "面", "饭", "盆", "煲")
    return bowlLike.any { foodName.contains(it) }
}

@Composable
fun FoodStickerThumb(
    log: FoodLog,
    sizeDp: Int,
    modifier: Modifier = Modifier,
    maxDecodePx: Int = 0,
    rotateDeg: Float = 0f
) {
    val lang = LocalUiLang.current
    // 描边档位全局一处读：贴纸/方图/emoji 三形态同档，设置里切换全处生效
    val outlineStyle = com.qingji.app.ui.components.StickerOutlineStyle.fromKey(
        com.qingji.app.ui.LocalAppSettings.current.stickerOutlineStyle
    )
    // 文件存在性只在路径变化时查：贴纸堆物理帧重组时不再逐帧打磁盘
    val sticker = remember(log.stickerPath) {
        log.stickerPath?.takeIf { it.isNotBlank() && File(it).exists() }
    }
    val image = remember(log.imagePath) {
        log.imagePath?.takeIf { it.isNotBlank() && File(it).exists() }
    }
    val contentDp = foodStickerContentDp(sizeDp)
    Box(
        modifier = modifier.size(sizeDp.dp)
            .graphicsLayer { rotationZ = rotateDeg },
        contentAlignment = Alignment.Center
    ) {
        when {
            // 抠图贴纸无底呈现：Fit 进内容框，不 clip 圆角
            // （旧版 clip 槽位 1/4 圆角会切掉近方形贴纸的白描边角，
            // 日历圆格 Crop 成圆更把贴纸形态裁没了）。
            sticker != null -> com.qingji.app.ui.components.StickerOutlineImage(
                file = File(sticker),
                contentDescription = log.displayName(lang),
                modifier = Modifier.size(contentDp.dp),
                maxDecodePx = maxDecodePx
            )
            // 方图降级：与贴纸同边长同中心，描边跟全局档位
            // （无描边/阴影不描边，阴影档加投影），圆角贴纸化，
            // 不再满槽裸方图压过旁边的 emoji/贴纸。
            image != null -> {
                val shape = RoundedCornerShape(foodSquarePhotoCornerDp(sizeDp).dp)
                val borderDp = com.qingji.app.ui.components.stickerSquareBorderDp(
                    outlineStyle, contentDp
                )
                val borderColor = if (
                    outlineStyle == com.qingji.app.ui.components.StickerOutlineStyle.THEME
                ) QingJiGreen else Color.White
                val imageModifier = if (outlineStyle ==
                    com.qingji.app.ui.components.StickerOutlineStyle.SHADOW
                ) {
                    Modifier.size(contentDp.dp).shadow(
                        elevation = (contentDp * 0.06f).dp,
                        shape = shape,
                        clip = false
                    )
                } else {
                    Modifier.size(contentDp.dp)
                }
                val thumbContext = LocalContext.current
                AsyncImage(
                    model = remember(image, sizeDp) {
                        coil.request.ImageRequest.Builder(thumbContext)
                            .data(File(image))
                            .size(192)
                            .crossfade(false)
                            .build()
                    },
                    contentDescription = log.displayName(lang),
                    contentScale = ContentScale.Crop,
                    modifier = imageModifier
                        .clip(shape)
                        .then(
                            if (borderDp > 0f) {
                                Modifier.border(borderDp.dp, borderColor, shape)
                            } else {
                                Modifier
                            }
                        )
                )
            }
            // 无实拍贴纸：食物 emoji 无底占位（自绘标准化贴纸
            // 2026-12-26 mulin 真机看后定删，还不如 emoji；
            // 实拍抠图保留为第一优先）。字号占槽位 0.70 与
            // 贴纸/方图同槽同中心，见上方统一规格。
            else -> Text(
                text = FoodIcon.emoji(log.foodName),
                fontSize = foodEmojiFontDp(sizeDp).sp
            )
        }
    }
}
