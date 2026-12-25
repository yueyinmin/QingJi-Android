package com.qingji.app.ui.screen.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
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
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/** 首页问候语按钟点：早上/中午/下午/晚上好（中文原文为键）。 */
internal fun homeGreetingKey(hour: Int): String = when (hour) {
    in 5..10 -> "早上好"
    in 11..13 -> "中午好"
    in 14..17 -> "下午好"
    else -> "晚上好"
}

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
    onOpenMealDetail: (LocalDate, String) -> Unit,
    onOpenRecognitionTask: (String) -> Unit,
    onAddToMeal: (LocalDate, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val lang = LocalUiLang.current
    val sorted = logs.sortedByDescending { it.createdAt }
    SectionCard(modifier = modifier) {
        recognitionTasks.forEach { task ->
            RecognitionPlaceholderRow(
                task = task,
                onClick = { onOpenRecognitionTask(task.id) }
            )
            Spacer(Modifier.height(10.dp))
        }
        if (sorted.isEmpty() && recognitionTasks.isEmpty()) {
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
        sorted.forEachIndexed { index, log ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onOpenMealDetail(log.date, log.mealType) }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.Top
            ) {
                // 左侧时间轴：圆点 + 竖线（最后一行线收短）
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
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
                    if (index < sorted.lastIndex) {
                        Box(
                            Modifier
                                .width(1.5.dp)
                                .weight(1f)
                                .background(DividerColor)
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = DateTimeFormatter.ofPattern("HH:mm").format(
                            java.time.Instant.ofEpochMilli(log.createdAt)
                                .atZone(java.time.ZoneId.systemDefault())
                        ),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = QingJiGreen
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = log.displayName(lang),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = s(MealRules.label(log.mealType)) +
                            " · ${log.grams.roundToInt()}" + s("克"),
                        fontSize = 13.sp,
                        color = TextSecondary
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    FoodStickerThumb(log = log, sizeDp = 84)
                    Text(
                        text = "${log.kcal.roundToInt()}" + s("千卡"),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = QingJiGreen,
                        modifier = Modifier.padding(top = 1.dp)
                    )
                }
            }
            if (index < sorted.lastIndex) Spacer(Modifier.height(8.dp))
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
                        .background(DividerColor.copy(alpha = 0.35f))
                        .clickable { onAddToMeal(date, type) }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "+ " + s(MealRules.label(type)),
                        fontSize = 12.sp,
                        color = TextPrimary,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
