package com.qingji.app.ui.components
import com.qingji.app.ui.i18n.sNow
import com.qingji.app.ui.i18n.s

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.domain.AppClock
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.SurfaceSheet
import com.qingji.app.ui.theme.DialogScrim
import com.qingji.app.ui.theme.DividerColor
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.pressable
import java.time.LocalDateTime

/**
 * ============================================================
 * 运动模块的两个滚轮弹层（v3.3.0）
 * ------------------------------------------------------------
 * 复用了 WheelTimePicker 里「中间高亮 + 上下渐隐 + 松手吸附」的那一套，
 * 但那边只有时/分两列、分钟还按 5 分钟跳；这里要：
 *   · 选运动时长（1~180 分钟，步进 1）—— 参考图 6
 *   · 选记录发生的日期时间（日期 / 时 / 分三列）—— 参考图 5
 * 所以抽出一个能传任意文本列表的公共单列滚轮 NumberWheelColumn。
 * 弹层容器、遮罩、把手都跟全 App 的 AppBottomSheet 保持同一套配色。
 * ============================================================
 */

/**
 * 单列滚轮：labels 是要显示的文本，onSelected 回传当前停在中间那一项的下标。
 *
 * 前后各补 2 个空格子，是为了让第 0 项和最后一项也能滚到正中间。
 * 早期那版（WheelTimePicker 的私有 WheelColumn，v3.3.1 已删除）用
 * 「firstVisibleItemIndex + 2」当中项，首尾会偏 2 格：选 30 分钟会跳成 32，
 * 日期默认会落到「前天」。这里改成补位写法，中心项就是 firstVisibleItemIndex。
 * v3.3.1 起设置里的提醒时间（WheelTimePicker）也改用本组件，
 * 全 App 只剩这一套滚轮逻辑，不再有两份实现各自维护。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NumberWheelColumn(
    labels: List<String>,
    initialIndex: Int,
    modifier: Modifier = Modifier,
    /** 外部定位请求（快捷胶囊）：下标 to 序号，序号变化才滚动，同值重复点也能定位。 */
    scrollTo: Pair<Int, Long>? = null,
    onSelected: (Int) -> Unit
) {
    val itemHeight = 40.dp
    val pad = 2
    val lastIndex = (labels.size - 1).coerceAtLeast(0)
    val state = rememberLazyListState(
        initialFirstVisibleItemIndex = initialIndex.coerceIn(0, lastIndex)
    )
    val haptic = LocalHapticFeedback.current
    val itemHeightPx = with(LocalDensity.current) { itemHeight.toPx() }

    // 连续中心位置（含滚动分数）：缩放/透明度随距离平滑变化，不等停下才跳变。
    val centerPosition by remember {
        derivedStateOf {
            val fraction = if (itemHeightPx > 0f) {
                state.firstVisibleItemScrollOffset / itemHeightPx
            } else 0f
            (state.firstVisibleItemIndex + fraction).coerceIn(0f, lastIndex.toFloat())
        }
    }
    val centerIndex by remember {
        derivedStateOf { wheelNearestIndex(centerPosition, lastIndex) }
    }

    // 刻度震动：滚动中每跨一档轻震一下，静止/初次组合不震。
    var lastTickIndex by remember { mutableStateOf(centerIndex) }
    var programmaticScroll by remember { mutableStateOf(false) }
    LaunchedEffect(centerIndex) {
        if (state.isScrollInProgress && !programmaticScroll && centerIndex != lastTickIndex) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        lastTickIndex = centerIndex
    }

    // 快捷胶囊等外部定位：滚到目标档，停下后走同一条 onSelected 回传。
    LaunchedEffect(scrollTo) {
        val target = scrollTo?.first ?: return@LaunchedEffect
        programmaticScroll = true
        try {
            state.animateScrollToItem(target.coerceIn(0, lastIndex))
        } finally {
            programmaticScroll = false
        }
    }

    // 惯性吸附由 snap fling 负责（松手滑行后吸附到最近一档）；
    // 这里只在完全停下后回传最近档，避免滚动中途反复写偏好/重排闹钟。
    LaunchedEffect(state.isScrollInProgress) {
        if (!state.isScrollInProgress) {
            onSelected(wheelNearestIndex(centerPosition, lastIndex))
        }
    }

    Box(
        modifier = modifier
            .height(itemHeight * (pad * 2 + 1))
            .clip(RoundedCornerShape(12.dp))
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .height(itemHeight)
                .clip(RoundedCornerShape(10.dp))
                .background(PageBackground)
        )
        LazyColumn(
            state = state,
            flingBehavior = rememberSnapFlingBehavior(state),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth()
        ) {
            items(count = pad) {
                Spacer(modifier = Modifier.fillMaxWidth().height(itemHeight))
            }
            items(count = labels.size) { index ->
                val distance = kotlin.math.abs(index - centerPosition)
                val isCenter = index == centerIndex
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(itemHeight),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = labels[index],
                        // 选中放大加粗：基准 17sp，中心再放大到约 20sp；离中心越远越小越淡。
                        fontSize = 17.sp,
                        fontWeight = if (isCenter) FontWeight.Bold else FontWeight.Normal,
                        color = if (isCenter) QingJiGreenDark else TextSecondary,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        modifier = Modifier.graphicsLayer {
                            val scale = wheelItemScale(distance)
                            scaleX = scale
                            scaleY = scale
                            alpha = wheelItemAlpha(distance)
                        }
                    )
                }
            }
            items(count = pad) {
                Spacer(modifier = Modifier.fillMaxWidth().height(itemHeight))
            }
        }
        // 上下渐隐：边缘两档淡入卡片底色，视线自然落到中心档。
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(itemHeight * pad)
                .background(
                    Brush.verticalGradient(
                        listOf(CardWhite, CardWhite.copy(alpha = 0f))
                    )
                )
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(itemHeight * pad)
                .background(
                    Brush.verticalGradient(
                        listOf(CardWhite.copy(alpha = 0f), CardWhite)
                    )
                )
        )
    }
}

/** 最近一档：中心位置四舍五入并钳制到合法范围。 */
internal fun wheelNearestIndex(centerPosition: Float, lastIndex: Int): Int =
    kotlin.math.round(centerPosition).toInt().coerceIn(0, lastIndex.coerceAtLeast(0))

/** 离中心距离 → 缩放：中心约 1.18（17sp→20sp），两档外收敛到 0.82。 */
internal fun wheelItemScale(distance: Float): Float =
    (1.18f - distance.coerceIn(0f, 2f) * 0.18f).coerceAtLeast(0.82f)

/** 离中心距离 → 透明度：中心全显，两档外淡到 0.25，与上下渐隐叠加。 */
internal fun wheelItemAlpha(distance: Float): Float =
    (1f - distance.coerceIn(0f, 2f) * 0.375f).coerceAtLeast(0.25f)

/** 统一的弹层把手，跟 AppDialogs 里的样式一致。 */
@Composable
private fun SheetHandle() {
    Box(
        modifier = Modifier
            .padding(vertical = 10.dp)
            .size(width = 36.dp, height = 4.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(DividerColor)
    )
}

/**
 * 图 6：点「自定义」后弹出的数字滚轮，顶部「取消 / 确定」。
 * 四种记录方式共用：时长传 1~180、千卡 10~2000、步数 100~30000（步进 100）、公里 1~100。
 * values 由调用方给，组件只负责显示和回传，不掺和业务口径。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExerciseNumberWheelSheet(
    values: List<Int>,
    initialValue: Int,
    unitLabel: String,
    onConfirm: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val safeInitial = values.indexOf(initialValue).coerceAtLeast(0)
    var pickedIndex by remember { mutableStateOf(safeInitial) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        // 默认全展开，不停在半屏档（同 AppBottomSheet 口径）
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SurfaceSheet,
        contentColor = TextPrimary,
        scrimColor = DialogScrim,
        dragHandle = { SheetHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = s("取消"),
                    fontSize = 14.sp,
                    color = TextSecondary,
                    modifier = Modifier
                        .pressable { onDismiss() }
                        .padding(vertical = 8.dp, horizontal = 4.dp)
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = s("确定"),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = QingJiGreenDark,
                    modifier = Modifier
                        .pressable {
                            onConfirm(values[pickedIndex.coerceIn(0, values.size - 1)])
                            onDismiss()
                        }
                        .padding(vertical = 8.dp, horizontal = 4.dp)
                )
            }
            Spacer(Modifier.height(4.dp))
            NumberWheelColumn(
                labels = values.map { "$it $unitLabel" },
                initialIndex = safeInitial,
                modifier = Modifier.fillMaxWidth()
            ) { idx -> pickedIndex = idx.coerceIn(0, values.size - 1) }
        }
    }
}

/**
 * 图 5：底部日期时间入口，三列滚轮（日期 / 时 / 分），底部大「确定」。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExerciseDateTimeWheelSheet(
    initial: LocalDateTime,
    onConfirm: (LocalDateTime) -> Unit,
    onDismiss: () -> Unit,
    /** 弹层标题。默认沿用运动页文案，其它页面（如自由断食）可传入自己的标题。 */
    title: String = "选择运动时间",
    /**
     * 允许往后选几天。
     * 自由断食传 7：今天放滚轮中间，向上滚是未来（预约开始时间）。
     */
    futureDays: Int = 0,
    /** 允许往前选几天；0 = 不能选今天以前（断食开始时间的要求）。 */
    pastDays: Int = 6
) {
    val today = AppClock.today()
    val days = (futureDays downTo 1).map { today.plusDays(it.toLong()) } +
        listOf(today) +
        (1..pastDays).map { today.minusDays(it.toLong()) }
    val weekdayCn = listOf("一", "二", "三", "四", "五", "六", "日")
    // 标签按「真实日期差」算，不能按列表位置差 —— pastDays 和 futureDays 双向都有时，
    // 位置差会把「明天」错标成「昨天」（2026-11-12 修）
    val dayLabels = days.mapIndexed { _, d ->
        when ((d.toEpochDay() - today.toEpochDay()).toInt()) {
            0 -> sNow("今天")
            -1 -> sNow("昨天")
            1 -> sNow("明天")
            2 -> sNow("后天")
            else -> d.format(java.time.format.DateTimeFormatter.ofPattern(sNow("M月d日"))) + sNow("周" + weekdayCn[d.dayOfWeek.value - 1])
        }
    }
    val initialDay = days.indexOf(initial.toLocalDate()).coerceAtLeast(0)
    var dayIndex by remember { mutableStateOf(initialDay) }
    var hour by remember { mutableStateOf(initial.hour.coerceIn(0, 23)) }
    var minute by remember { mutableStateOf(initial.minute.coerceIn(0, 59)) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        // 默认全展开，不停在半屏档（同 AppBottomSheet 口径）
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SurfaceSheet,
        contentColor = TextPrimary,
        scrimColor = DialogScrim,
        dragHandle = { SheetHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = s(title),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = s("取消"),
                    fontSize = 13.sp,
                    color = TextSecondary,
                    modifier = Modifier
                        .pressable { onDismiss() }
                        .padding(vertical = 8.dp, horizontal = 4.dp)
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                NumberWheelColumn(
                    labels = dayLabels,
                    initialIndex = initialDay,
                    modifier = Modifier.weight(1.6f)
                ) { dayIndex = it }
                NumberWheelColumn(
                    labels = (0..23).map { "%02d".format(it) },
                    initialIndex = hour,
                    modifier = Modifier.weight(0.8f)
                ) { hour = it }
                NumberWheelColumn(
                    labels = (0..59).map { "%02d".format(it) },
                    initialIndex = minute,
                    modifier = Modifier.weight(0.8f)
                ) { minute = it }
            }
            Spacer(Modifier.height(18.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(QingJiGreen)
                    .pressable {
                        val pickedDay = days[dayIndex.coerceIn(0, days.size - 1)]
                        onConfirm(pickedDay.atTime(hour, minute))
                        onDismiss()
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = s("确定"),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
            }
        }
    }
}
