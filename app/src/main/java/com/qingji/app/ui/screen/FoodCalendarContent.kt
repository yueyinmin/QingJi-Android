package com.qingji.app.ui.screen

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.qingji.app.data.prefs.FoodCalendarDisplayMode
import com.qingji.app.ui.components.HapticLevel
import com.qingji.app.ui.components.rememberQingJiHaptics
import com.qingji.app.ui.theme.pressable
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
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.SurfaceElevated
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
 * 代表贴纸：优先有贴纸的；没有贴纸就取第一条走食物 emoji 占位
 * （2026-12-25 mulin 定：无贴纸图用 emoji，不再拿原图横 pill 和菜名首字凑墙）。
 */
internal fun foodDayRepresentative(logs: List<FoodLog>): FoodLog? =
    logs.firstOrNull { !it.stickerPath.isNullOrBlank() && File(it.stickerPath).exists() }
        ?: logs.firstOrNull()

/**
 * 自适应贴纸尺寸（2026-12-25 mulin 定）：记录天数少就大图大表情，
 * 多了缩小只显代表图+角标，满月不挤。按本月有记录天数分三档。
 */
internal fun foodCalendarStickerSize(recordedDays: Int): Int = when {
    recordedDays <= 7 -> 40
    recordedDays <= 14 -> 34
    else -> 28
}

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

/**
 * v1.5.7 饮食日历（首页点日期进独立页，照片墙 A 版定版；日记第三 Tab 已删）。
 *
 * 月历圆格：有记录的日子格内放代表贴纸（无贴纸用食物 emoji 占位，
 * 墙和数据对得上），右上绿色角标是日期（几号）；生理期小点沿用共用组件，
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
    /** 格子形态：默认拍立得照片墙，可切贴纸；仅切格内渲染。 */
    displayMode: FoodCalendarDisplayMode = FoodCalendarDisplayMode.POLAROID,
    onDisplayModeChange: (FoodCalendarDisplayMode) -> Unit = {},
    /** 拍立得浮层点图进今日小票。 */
    onOpenReceipt: (LocalDate) -> Unit = {},
    /** 重力贴纸堆（第四批）挂这里；null 时不显示。 */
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
        SectionCard {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "◀",
                    fontSize = 14.sp,
                    color = TextSecondary,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { onMonthChange(month.minusMonths(1)) }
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
                val canNext = month.isBefore(YearMonth.from(today))
                Text(
                    text = "▶",
                    fontSize = 14.sp,
                    color = if (canNext) TextSecondary else TextSecondary.copy(alpha = 0.35f),
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(enabled = canNext) { onMonthChange(month.plusMonths(1)) }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
            Spacer(Modifier.height(10.dp))
            // 模式切换胶囊：拍立得（默认）/ 贴纸，仅切格子渲染形态
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                val modeDesc = s("饮食日历显示模式")
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(percent = 50))
                        .background(SurfaceVariant)
                        .padding(3.dp)
                        .semantics { contentDescription = modeDesc }
                ) {
                    listOf(
                        FoodCalendarDisplayMode.POLAROID to "拍立得",
                        FoodCalendarDisplayMode.STICKER to "贴纸"
                    ).forEach { (mode, label) ->
                        val active = displayMode == mode
                        val switchDesc = s(
                            if (mode == FoodCalendarDisplayMode.POLAROID)
                                "切换到拍立得模式" else "切换到贴纸模式"
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(percent = 50))
                                .background(if (active) SurfaceElevated else Color.Transparent)
                                .then(
                                    if (active) Modifier.border(
                                        1.dp, QingJiGreen.copy(alpha = 0.55f),
                                        RoundedCornerShape(percent = 50)
                                    ) else Modifier
                                )
                                .semantics { contentDescription = switchDesc }
                                .pressable(cornerRadius = 999.dp) {
                                    if (!active) {
                                        haptics(HapticLevel.Light)
                                        onDisplayModeChange(mode)
                                    }
                                }
                                .padding(horizontal = 18.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = s(label),
                                fontSize = 13.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) QingJiGreenDark else TextSecondary,
                                maxLines = 1
                            )
                        }
                    }
                }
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
                                if (displayMode == FoodCalendarDisplayMode.POLAROID) {
                                    FoodCalendarPolaroidCell(
                                        date = date,
                                        logs = byDate[date].orEmpty(),
                                        isToday = date == today,
                                        isSelected = date == selected,
                                        isFuture = date.isAfter(today),
                                        cycleMark = cycleMarks?.markOn(date),
                                        onClick = {
                                            selected = date
                                            val dayLogs = byDate[date].orEmpty()
                                                .sortedWith(
                                                    compareBy<FoodLog> { it.createdAt }
                                                        .thenBy { it.id }
                                                )
                                            if (dayLogs.isNotEmpty()) {
                                                haptics(HapticLevel.Light)
                                                preview = FoodCalendarPreviewState(
                                                    date = date,
                                                    logs = dayLogs,
                                                    initialIndex = 0,
                                                    sourceRotationDeg =
                                                        polaroidCellRotationDeg(
                                                            dayLogs.first().id, 0
                                                        )
                                                )
                                            }
                                        }
                                    )
                                } else {
                                    FoodCalendarCell(
                                        date = date,
                                        logs = byDate[date].orEmpty(),
                                        isToday = date == today,
                                        isSelected = date == selected,
                                        isFuture = date.isAfter(today),
                                        cycleMark = cycleMarks?.markOn(date),
                                        stickerSizeDp = foodCalendarStickerSize(byDate.size),
                                        dropRow = row,
                                        dropCol = col,
                                        dropReplayKey = dropReplayKey,
                                        onClick = { selected = date }
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
            }

        }

        // 拍立得模式彻底关下方贴纸堆掉落/跳动；贴纸模式保留原样
        if (gravityPile != null && displayMode == FoodCalendarDisplayMode.STICKER) {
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
private fun FoodCalendarPolaroidCell(
    date: LocalDate,
    logs: List<FoodLog>,
    isToday: Boolean,
    isSelected: Boolean,
    isFuture: Boolean,
    cycleMark: com.qingji.app.ui.components.CyclePeriodMark?,
    onClick: () -> Unit
) {
    val summary = remember(logs) { buildDayPolaroidSummary(logs) }
    val oval = RoundedCornerShape(percent = 50)
    Box(contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.78f)
                .clip(oval)
                .background(
                    if (isFuture) SurfaceVariant.copy(alpha = SurfaceVariant.alpha * 0.6f)
                    else SurfaceVariant
                )
                .then(
                    when {
                        isSelected -> Modifier.border(2.dp, QingJiGreen, oval)
                        isToday -> Modifier.border(1.5.dp, QingJiGreen.copy(alpha = 0.65f), oval)
                        else -> Modifier
                    }
                )
                .clickable(enabled = !isFuture) { onClick() },
            contentAlignment = Alignment.Center
        ) {
            if (logs.isEmpty()) {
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
            if (cycleMark != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 5.dp)
                ) {
                    CyclePeriodDot(mark = cycleMark)
                }
            }
        }
        // 叠放最多 3 张：后一张先画压在下面，确定性微倾+小偏移
        summary.visibleLogs.asReversed().forEachIndexed { revIndex, log ->
            val slot = summary.visibleLogs.size - 1 - revIndex
            PolaroidCard(
                log = log,
                expanded = false,
                modifier = Modifier
                    .width(34.dp)
                    .offset(x = ((slot - 1) * 3).dp, y = ((slot - 1) * 2).dp)
                    .graphicsLayer {
                        rotationZ = polaroidCellRotationDeg(log.id, slot)
                    }
                    .pressable(enabled = !isFuture, cornerRadius = 4.dp) { onClick() }
            )
        }
        if (logs.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 2.dp, end = 2.dp)
                    .defaultMinSize(minWidth = 15.dp, minHeight = 15.dp)
                    .clip(CircleShape)
                    .background(SurfaceElevated)
                    .border(1.dp, QingJiGreen.copy(alpha = 0.55f), CircleShape)
                    .padding(horizontal = 3.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = date.dayOfMonth.toString(),
                    fontSize = 9.sp, lineHeight = 9.sp,
                    fontWeight = FontWeight.Bold,
                    color = QingJiGreenDark,
                    textAlign = TextAlign.Center
                )
            }
        }
        // 超过 3 餐：角标显实际餐食总数（两位数撑胶囊不裁切）
        summary.overflowBadgeCount?.let { count ->
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(bottom = 2.dp, end = 2.dp)
                    .defaultMinSize(minWidth = 16.dp, minHeight = 16.dp)
                    .clip(CircleShape)
                    .background(QingJiGreen)
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = count.toString(),
                    fontSize = 9.sp, lineHeight = 9.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun FoodCalendarCell(
    date: LocalDate,
    logs: List<FoodLog>,
    isToday: Boolean,
    isSelected: Boolean,
    isFuture: Boolean,
    cycleMark: com.qingji.app.ui.components.CyclePeriodMark?,
    stickerSizeDp: Int,
    dropRow: Int = 0,
    dropCol: Int = 0,
    dropReplayKey: Int = 0,
    onClick: () -> Unit
) {
    val representative = remember(logs) { foodDayRepresentative(logs) }
    val oval = RoundedCornerShape(percent = 50)
    // 贴纸从最上方掉进格子（2026-12-26 mulin 批准竞品链路）：官方 spring
    // 低阻尼带回弹，落格时弹一下；按行列错峰、越靠下掉得越远，
    // 像从日历顶部逐个落下。关页面切换动画时直接落位不掉。
    // 重播信号：进饮食月历页 / 翻月 / 代表贴纸变化都重新掉一次。
    val dropEnabled = LocalAppSettings.current.pageTransition
    val dropProgress = remember(representative?.id, dropReplayKey, date.year, date.monthValue) {
        Animatable(if (dropEnabled) 0f else 1f)
    }
    LaunchedEffect(dropProgress) {
        if (dropEnabled && dropProgress.value < 1f) {
            kotlinx.coroutines.delay(
                ((dropRow + dropCol) * 36L).coerceAtMost(288L)
            )
            dropProgress.animateTo(
                1f,
                spring(dampingRatio = 0.68f, stiffness = Spring.StiffnessMediumLow)
            )
        }
    }
    val density = LocalDensity.current
    val dropDistancePx = with(density) { (96 + dropRow * 40).dp.toPx() }
    Box(contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.78f)
                .clip(oval)
                .background(if (isFuture) SurfaceVariant.copy(alpha = SurfaceVariant.alpha * 0.6f) else SurfaceVariant)
                .then(
                    when {
                        isSelected -> Modifier.border(2.dp, QingJiGreen, oval)
                        isToday -> Modifier.border(
                            1.5.dp, QingJiGreen.copy(alpha = 0.65f), oval
                        )
                        else -> Modifier
                    }
                )
                .clickable(enabled = !isFuture) { onClick() },
            contentAlignment = Alignment.Center
        ) {
            if (logs.isEmpty() || representative == null) {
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
            if (cycleMark != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 5.dp)
                ) {
                    CyclePeriodDot(mark = cycleMark)
                }
            }
        }
        if (logs.isNotEmpty() && representative != null) {
            // 贴纸层在椭圆裁剪之外：掉落途中压过上方格子与卡片顶部，
            // 不被椭圆 clip 切掉（卡片圆角仍裁，贴纸从卡顶边缘落入）。
            // 有餐贴纸居中替代日期，尺寸按本月记录天数自适应。
            Box(
                modifier = Modifier.graphicsLayer {
                    val p = dropProgress.value
                    translationY = (1f - p) * -dropDistancePx
                    alpha = (p * 2.2f).coerceIn(0f, 1f)
                    rotationZ = (1f - p) * if (dropCol % 2 == 0) -4f else 4f
                    val s = 0.92f + 0.08f * p.coerceIn(0f, 1f)
                    scaleX = s; scaleY = s
                }
            ) {
                FoodStickerThumb(
                    log = representative,
                    sizeDp = stickerSizeDp
                )
            }
        }
        if (logs.isNotEmpty() && representative != null) {
            // 日期角标（2026-12-27 mulin 定：角标改日期不是餐食数）：
            // 有贴纸时日期被贴纸替代，右上小角标补回几号；旧版 16dp 实心绿圆
            // 向外 offset 探出格子、压椭圆右上且数字偏下。改小巧浅底
            // 描边圆，完全收在格内右上空角（椭圆曲面外、贴纸主体外），
            // 不探出不压贴纸/emoji；lineHeight=字号让数字真居中，
            // 两位数自动撑成小胶囊不挤字。
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 2.dp, end = 2.dp)
                    .defaultMinSize(minWidth = 15.dp, minHeight = 15.dp)
                    .clip(CircleShape)
                    .background(SurfaceElevated)
                    .border(1.dp, QingJiGreen.copy(alpha = 0.55f), CircleShape)
                    .padding(horizontal = 3.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = date.dayOfMonth.toString(),
                    fontSize = 9.sp,
                    lineHeight = 9.sp,
                    fontWeight = FontWeight.Bold,
                    color = QingJiGreenDark,
                    textAlign = TextAlign.Center
                )
            }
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
@Composable
fun FoodStickerThumb(
    log: FoodLog,
    sizeDp: Int,
    modifier: Modifier = Modifier
) {
    val lang = LocalUiLang.current
    // 描边档位全局一处读：贴纸/方图/emoji 三形态同档，设置里切换全处生效
    val outlineStyle = com.qingji.app.ui.components.StickerOutlineStyle.fromKey(
        com.qingji.app.ui.LocalAppSettings.current.stickerOutlineStyle
    )
    val sticker = log.stickerPath?.takeIf { it.isNotBlank() && File(it).exists() }
    val image = log.imagePath?.takeIf { it.isNotBlank() && File(it).exists() }
    val contentDp = foodStickerContentDp(sizeDp)
    Box(
        modifier = modifier.size(sizeDp.dp),
        contentAlignment = Alignment.Center
    ) {
        when {
            // 抠图贴纸无底呈现：Fit 进内容框，不 clip 圆角
            // （旧版 clip 槽位 1/4 圆角会切掉近方形贴纸的白描边角，
            // 日历圆格 Crop 成圆更把贴纸形态裁没了）。
            sticker != null -> com.qingji.app.ui.components.StickerOutlineImage(
                file = File(sticker),
                contentDescription = log.displayName(lang),
                modifier = Modifier.size(contentDp.dp)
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
                AsyncImage(
                    model = File(image),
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
