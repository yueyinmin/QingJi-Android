package com.qingji.app.ui.screen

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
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
 * v1.5.7 饮食日历（日记第三 Tab，照片墙 A 版定版）。
 *
 * 月历圆格：有记录的日子格内放代表贴纸（无贴纸用食物 emoji 占位，
 * 墙和数据对得上），右上绿色角标是当天餐数；生理期小点沿用共用组件，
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
    /** 重力贴纸堆（第四批）挂这里；null 时不显示。 */
    gravityPile: (@Composable () -> Unit)? = null,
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

    Column(
        modifier = modifier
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
                                FoodCalendarCell(
                                    date = date,
                                    logs = byDate[date].orEmpty(),
                                    isToday = date == today,
                                    isSelected = date == selected,
                                    isFuture = date.isAfter(today),
                                    cycleMark = cycleMarks?.markOn(date),
                                    stickerSizeDp = foodCalendarStickerSize(byDate.size),
                                    onClick = { selected = date }
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
            }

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

        if (gravityPile != null) {
            Spacer(Modifier.height(12.dp))
            gravityPile()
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
                        FoodStickerThumb(log = log, sizeDp = 44)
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
        Spacer(Modifier.height(116.dp))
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
    onClick: () -> Unit
) {
    val representative = remember(logs) { foodDayRepresentative(logs) }
    val mealCount = remember(logs) { foodMealCount(logs) }
    val oval = RoundedCornerShape(percent = 50)
    Box(contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.78f)
                .clip(oval)
                .background(SurfaceVariant.copy(alpha = if (isFuture) 0.3f else 0.5f))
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
            if (logs.isNotEmpty() && representative != null) {
                // 有餐：贴纸/emoji 居中替代日期，尺寸按本月记录天数自适应
                FoodStickerThumb(
                    log = representative,
                    sizeDp = stickerSizeDp,
                    circular = true,
                    emojiIfNoSticker = true
                )
            } else {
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
        if (mealCount > 0) {
            // 餐数角标（2026-12-25 mulin 真机重做）：旧版 16dp 实心绿圆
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
                    text = mealCount.toString(),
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
 * 贴纸小图共用件：有贴纸显贴纸；没贴纸时默认显原图（首页/详情/小票），
 * [emojiIfNoSticker] 为 true 时（月历圆格/贴纸堆）不显原图、直接食物 emoji；
 * 都没有一律食物 emoji 占位（复用 FoodIcon 全仓同款映射），不再菜名首字。
 * 圆格时贴纸也 Crop 填满正圆，不留横 pill 空边。
 */
@Composable
fun FoodStickerThumb(
    log: FoodLog,
    sizeDp: Int,
    circular: Boolean = false,
    emojiIfNoSticker: Boolean = false
) {
    val lang = LocalUiLang.current
    val sticker = log.stickerPath?.takeIf { it.isNotBlank() && File(it).exists() }
    val image = if (emojiIfNoSticker) null
        else log.imagePath?.takeIf { it.isNotBlank() && File(it).exists() }
    val shape = if (circular) CircleShape else RoundedCornerShape((sizeDp / 4).dp)
    when {
        sticker != null -> AsyncImage(
            model = File(sticker),
            contentDescription = log.displayName(lang),
            contentScale = if (circular) ContentScale.Crop else ContentScale.Fit,
            modifier = Modifier.size(sizeDp.dp).clip(shape)
        )
        image != null -> AsyncImage(
            model = File(image),
            contentDescription = log.displayName(lang),
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(sizeDp.dp).clip(shape)
        )
        // emoji 只保留 emoji 本身形状，不套规整圆底/方底（2026-12-25 mulin 定）
        else -> Box(
            modifier = Modifier.size(sizeDp.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = FoodIcon.emoji(log.foodName),
                fontSize = (sizeDp * 0.88f).sp
            )
        }
    }
}
