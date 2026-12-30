package com.qingji.app.ui.screen.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.data.local.entity.RecognitionTaskEntity
import com.qingji.app.data.local.entity.displayName
import com.qingji.app.domain.MealRules
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.i18n.LocalUiLang
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.screen.FoodStickerThumb
import com.qingji.app.ui.screen.RecognitionPlaceholderRow
import com.qingji.app.ui.theme.DividerColor
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.foodStickerSharedElement
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private val HOME_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/** 人格层问候语按钟点：早上/中午/下午/晚上好（中文原文为键）。 */
internal fun homeGreetingKey(hour: Int): String = when (hour) {
    in 5..10 -> "早上好"
    in 11..13 -> "中午好"
    in 14..17 -> "下午好"
    else -> "晚上好"
}

/** 首页时间轴一行：同图多道菜合并展示，贴纸只出现一次，千卡克数求和。 */
internal data class HomeTimelineGroup(
    val logs: List<FoodLog>,
    val representative: FoodLog,
    val totalKcal: Double,
    val totalGrams: Double,
    val latestAt: Long
)

/**
 * 同图合并（2026-12-25 mulin 真机：白灼鸡腿/西兰花同图在时间轴重复两行）。
 * 按 imagePath 分组（无图各自一行），组内代表优先有贴纸的，组按最新时间倒序。
 * 数据仍分条存，这里只合并展示，点行进同一餐详情。
 */
internal fun homeTimelineGroups(logs: List<FoodLog>): List<HomeTimelineGroup> =
    logs.groupBy { log ->
        log.imagePath?.takeIf { it.isNotBlank() }?.let { "image:$it" } ?: "log:${log.id}"
    }.values.map { group ->
        HomeTimelineGroup(
            logs = group,
            representative = group.firstOrNull {
                !it.stickerPath.isNullOrBlank()
            } ?: group.first(),
            totalKcal = group.sumOf { it.kcal },
            totalGrams = group.sumOf { it.grams },
            latestAt = group.maxOf { it.createdAt }
        )
    }.sortedByDescending { it.latestAt }

/**
 * v1.5.7 首页今日饮食时间轴（示意图定版）：不分早午餐分段，
 * 按记录时间倒序一条流水；左侧时间轴（圆点+竖线）、时间菜名餐次小字，
 * 右侧贴纸、千卡压贴纸下沿。记录时仍记餐次，这里只作小字参考。
 * 识别占位行排在流水最前（阶段+已等待），点行进餐详情改这一条。
 */
@Composable
fun HomeFoodTimeline(
    date: LocalDate,
    logs: List<FoodLog>,
    recognitionTasks: List<RecognitionTaskEntity>,
    onOpenMealDetail: (LocalDate, String, Long) -> Unit,
    onOpenRecognitionTask: (String) -> Unit,
    onAddToMeal: (LocalDate, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val lang = LocalUiLang.current
    val groups = remember(logs) { homeTimelineGroups(logs) }
    SectionCard(modifier = modifier, containerColor = com.qingji.app.ui.theme.HomeCardWhite) {
        recognitionTasks.forEach { task ->
            RecognitionPlaceholderRow(
                task = task,
                onClick = { onOpenRecognitionTask(task.id) }
            )
            Spacer(Modifier.height(10.dp))
        }
        if (groups.isEmpty() && recognitionTasks.isEmpty()) {
            Text(
                text = s("这天还没有饮食记录"),
                fontSize = 14.sp,
                color = TextSecondary
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = s("记一餐，贴纸会出现在这里"),
                fontSize = 12.sp,
                color = TextSecondary
            )
        }
        groups.forEachIndexed { index, group ->
            val log = group.representative
            // 不用 IntrinsicSize.Min 撑时间轴竖线：子级含 SubcomposeLayout
            // 时内在测量会崩（2026-12-26）。竖线改 Box 叠层 match 行高。
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onOpenMealDetail(log.date, log.mealType, log.id) }
                    .padding(vertical = 6.dp)
            ) {
              Row(verticalAlignment = Alignment.Top) {
                Spacer(Modifier.width(30.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = HOME_TIME_FMT.format(
                            java.time.Instant.ofEpochMilli(group.latestAt)
                                .atZone(java.time.ZoneId.systemDefault())
                        ),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = QingJiGreen
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = group.logs.joinToString(" · ") { it.displayName(lang) },
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = s(MealRules.label(log.mealType)) +
                            " · ${group.totalGrams.roundToInt()}" + s("克"),
                        fontSize = 13.sp,
                        color = TextSecondary
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    // 点行进详情：贴纸共享元素放大 morph 到详情大图，返回缩回
                    FoodStickerThumb(
                        log = log, sizeDp = 84,
                        modifier = Modifier.foodStickerSharedElement(log.id, source = "home")
                    )
                    Text(
                        text = "${group.totalKcal.roundToInt()}" + s("千卡"),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = QingJiGreen,
                        modifier = Modifier.padding(top = 1.dp)
                    )
                }
              }
                // 左侧时间轴叠层：圆点 + 竖线（最后一行线收短），高度随行高
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .width(22.dp)
                        .fillMaxHeight()
                ) {
                    Spacer(Modifier.height(5.dp))
                    Box(
                        Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(QingJiGreen)
                    )
                    if (index < groups.lastIndex) {
                        Box(
                            Modifier
                                .width(1.5.dp)
                                .weight(1f)
                                .background(DividerColor)
                        )
                    }
                }
            }
            if (index < groups.lastIndex) Spacer(Modifier.height(8.dp))
        }

        // 记录仍记餐次：四餐添加入口收成一行小胶囊，不再分段占屏
        Spacer(Modifier.height(12.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            MealRules.ALL.forEach { type ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 3.dp)
                        .clip(RoundedCornerShape(50))
                        // 同类胶囊统一轻断食配色（卡内同未开始态）：
                        // 全透明底透出卡面 + 深灰字 + 字色 22% 细描边，
                        // 不再主题色调底+主题字
                        .background(androidx.compose.ui.graphics.Color.Transparent)
                        .border(
                            1.dp,
                            TextSecondary.copy(alpha = 0.22f),
                            RoundedCornerShape(50)
                        )
                        .clickable { onAddToMeal(date, type) }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "+ " + s(MealRules.label(type)),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextSecondary,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
