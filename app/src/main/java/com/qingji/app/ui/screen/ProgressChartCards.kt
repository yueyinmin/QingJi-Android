package com.qingji.app.ui.screen

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.data.local.entity.WeightLog
import com.qingji.app.domain.AppClock
import com.qingji.app.domain.ChartMath
import com.qingji.app.domain.DiaryRules
import com.qingji.app.ui.components.LegendDot
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.i18n.monthDayLabel
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.SurfaceElevated
import com.qingji.app.ui.theme.DangerRed
import com.qingji.app.ui.theme.DividerColor
import com.qingji.app.ui.theme.SurfaceElevated
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.WarnOrange
import java.time.LocalDate


/** 时间范围切换：点了真的会过滤曲线数据。 */
@Composable
internal fun TimeRangeChips(
    selectedDays: Int?,
    onSelect: (Int?) -> Unit
) {
    val options = listOf(
        "近一周" to 7,
        "近一个月" to 30,
        "近90天" to 90,
        "全部" to null
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(999.dp))
            .background(CardWhite)
            .padding(4.dp),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        options.forEach { (label, days) ->
            val selected = selectedDays == days
            Text(
                text = s(label),
                fontSize = 13.sp,
                color = if (selected) QingJiGreenDark else TextSecondary,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (selected) QingJiGreenLight else Color.Transparent)
                    .clickable { onSelect(days) }
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            )
        }
    }
}


/**
 * 体重曲线（M4 补齐）：
 * 实线 = 实测体重；深绿斜虚线 = 目标轨迹（起始体重 → 目标体重线性插值）；
 * 浅绿横线 = 目标体重基准；手指点按能看某一天的具体数值。
 *
 * 所有坐标换算走 ChartMath（纯 Kotlin、有单元测试），包括「只有 1 条记录」
 * 这种容易崩的边界，界面这里不自己算数。
 */
@Composable
internal fun WeightChart(
    logs: List<WeightLog>,
    startWeight: Double,
    targetWeight: Double,
    /** 一条记录都没有时（例如刚引导完 / 清除过记录），用档案里的当前体重当起点 */
    fallbackWeight: Double = 0.0,
    unit: String = "kg"
) {
    var selectedIndex by remember { mutableStateOf<Int?>(null) }
    // 换了时间范围导致条数变化，清掉旧选中，避免指向不存在的下标
    LaunchedEffect(logs.size) { selectedIndex = null }

    // 进场时曲线从左往右「画」出来（0 → 1），跟手写一遍曲线一样
    var chartEntered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { chartEntered = true }
    val reveal by animateFloatAsState(
        targetValue = if (chartEntered) 1f else 0f,
        animationSpec = tween(durationMillis = 900, easing = FastOutSlowInEasing),
        label = "chartReveal"
    )

    val values = logs.map { it.weightKg.toFloat() }.ifEmpty {
        if (fallbackWeight > 0.0) listOf(fallbackWeight.toFloat()) else emptyList()
    }

    val textMeasurer = rememberTextMeasurer()
    SectionCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = s("体重走势"), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
            Text(text = "${s("共 ")}${logs.size}${s(" 条记录")}", fontSize = 12.sp, color = TextSecondary)
        }
        Spacer(Modifier.height(12.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(196.dp),
            contentAlignment = Alignment.Center
        ) {
            if (logs.isEmpty()) {
                Text(
                    text = s("这个时间范围还没有体重记录"),
                    fontSize = 13.sp,
                    color = TextSecondary
                )
            } else {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(196.dp)
                        .pointerInput(logs.size) {
                            detectTapGestures { offset ->
                                val axisW = 38.dp.toPx()
                                val insetX = 14.dp.toPx()
                                selectedIndex = ChartMath.nearestIndex(
                                    offset.x - axisW - insetX, logs.size,
                                    (size.width - axisW - insetX * 2).coerceAtLeast(1f)
                                )
                            }
                        }
                ) {
                    val axisW = 38.dp.toPx()
                    val insetX = 14.dp.toPx()
                    val topPad = 22.dp.toPx()
                    val bottomPad = 10.dp.toPx()
                    val plotW = (size.width - axisW - insetX * 2).coerceAtLeast(1f)
                    val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
                    // 纵轴只按实测数据收窄；目标远离时不撑轴（见 ChartMath.paddedBounds）
                    val bounds = ChartMath.paddedBounds(values)
                    fun yOf(v: Float) = topPad + ChartMath.yOf(v, bounds, plotH)
                    val points = ChartMath.points(values, bounds, plotW, plotH)
                        .map { Offset(axisW + insetX + it.x, topPad + it.y) }
                    val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                    val axisStyle = TextStyle(fontSize = 10.sp, color = TextSecondary)

                    // 纵轴刻度 + 横向网格线（4 档）
                    for (i in 0..3) {
                        val v = bounds.min + bounds.span * i / 3f
                        val y = yOf(v)
                        drawLine(
                            color = DividerColor.copy(alpha = 0.35f),
                            start = Offset(axisW, y), end = Offset(size.width, y),
                            strokeWidth = 1.dp.toPx()
                        )
                        val label = com.qingji.app.domain.WeightUnit.format(v.toDouble(), unit, 0)
                        val measured = textMeasurer.measure(label, axisStyle)
                        drawText(
                            measured,
                            topLeft = Offset(
                                (axisW - 6.dp.toPx() - measured.size.width).coerceAtLeast(0f),
                                y - measured.size.height / 2f
                            )
                        )
                    }

                    // 目标体重基准线：只在进入纵轴可见范围时画，远目标不硬塞
                    if (targetWeight > 0 &&
                        targetWeight.toFloat() in bounds.min..bounds.max
                    ) {
                        val y = yOf(targetWeight.toFloat())
                        drawLine(
                            color = QingJiGreenLight.copy(alpha = 0.55f),
                            start = Offset(axisW, y), end = Offset(size.width, y),
                            strokeWidth = 1.dp.toPx(), pathEffect = dash
                        )
                    }

                    // 目标轨迹虚线：弱化并裁剪到绘图区，超出纵轴的部分不画，
                    // 不再一条斜线劈过整图抢实测曲线
                    if (startWeight > 0 && targetWeight > 0 && points.size >= 2) {
                        val trajectory = ChartMath.targetTrajectory(
                            startWeight.toFloat(), targetWeight.toFloat(), points.size
                        ).mapIndexed { index, value -> Offset(points[index].x, yOf(value)) }
                        clipRect(
                            left = axisW, top = topPad,
                            right = size.width, bottom = topPad + plotH
                        ) {
                            for (i in 1 until trajectory.size) {
                                drawLine(
                                    color = QingJiGreenDark.copy(alpha = 0.22f),
                                    start = trajectory[i - 1], end = trajectory[i],
                                    strokeWidth = 1.2.dp.toPx(), pathEffect = dash
                                )
                            }
                        }
                    }

                    // 平滑曲线（Catmull-Rom 转三次贝塞尔）+ 渐变面积
                    clipRect(left = axisW, right = axisW + insetX + plotW * reveal + insetX) {
                        if (points.size >= 2) {
                            val curve = Path().apply {
                                moveTo(points[0].x, points[0].y)
                                for (i in 0 until points.size - 1) {
                                    val p0 = points[(i - 1).coerceAtLeast(0)]
                                    val p1 = points[i]
                                    val p2 = points[i + 1]
                                    val p3 = points[(i + 2).coerceAtMost(points.size - 1)]
                                    cubicTo(
                                        p1.x + (p2.x - p0.x) / 6f, p1.y + (p2.y - p0.y) / 6f,
                                        p2.x - (p3.x - p1.x) / 6f, p2.y - (p3.y - p1.y) / 6f,
                                        p2.x, p2.y
                                    )
                                }
                            }
                            val area = Path().apply {
                                addPath(curve)
                                lineTo(points.last().x, topPad + plotH)
                                lineTo(points.first().x, topPad + plotH)
                                close()
                            }
                            drawPath(
                                area,
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        QingJiGreen.copy(alpha = 0.18f),
                                        QingJiGreen.copy(alpha = 0.0f)
                                    ),
                                    startY = points.minOf { it.y },
                                    endY = topPad + plotH
                                )
                            )
                            drawPath(
                                curve, color = QingJiGreen,
                                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                            )
                        }

                        // 数据点：白边圆点 + 数值标签（点多时只标首/末/极值/选中）
                        val labelIdx = if (points.size <= 8) points.indices.toSet() else buildSet {
                            add(0); add(points.size - 1)
                            add(values.indices.minByOrNull { values[it] } ?: 0)
                            add(values.indices.maxByOrNull { values[it] } ?: 0)
                            selectedIndex?.let { add(it) }
                        }
                        val labelStyle = TextStyle(
                            fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary
                        )
                        points.forEachIndexed { index, point ->
                            val active = selectedIndex == index
                            if (active) {
                                drawCircle(
                                    QingJiGreen.copy(alpha = 0.18f), 11.dp.toPx(), point
                                )
                            }
                            drawCircle(Color.White, if (active) 7.dp.toPx() else 5.5.dp.toPx(), point)
                            drawCircle(
                                QingJiGreen, if (active) 4.5.dp.toPx() else 3.5.dp.toPx(), point
                            )
                            if (index in labelIdx) {
                                val label = com.qingji.app.domain.WeightUnit.format(
                                    values[index].toDouble(), unit, 0
                                )
                                val measured = textMeasurer.measure(label, labelStyle)
                                val labelX = (point.x - measured.size.width / 2f)
                                    .coerceIn(axisW, size.width - measured.size.width)
                                // 点太靠上时标签放点下方，避免顶出图外
                                val labelY = if (point.y - 12.dp.toPx() - measured.size.height >= 0f) {
                                    point.y - 12.dp.toPx() - measured.size.height
                                } else {
                                    point.y + 12.dp.toPx()
                                }
                                // 白底衬：标签压在曲线/面积上也读得清
                                drawRoundRect(
                                    color = Color.White.copy(alpha = 0.85f),
                                    topLeft = Offset(
                                        labelX - 4.dp.toPx(), labelY - 1.dp.toPx()
                                    ),
                                    size = androidx.compose.ui.geometry.Size(
                                        measured.size.width + 8.dp.toPx(),
                                        measured.size.height + 2.dp.toPx()
                                    ),
                                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(
                                        6.dp.toPx(), 6.dp.toPx()
                                    )
                                )
                                drawText(measured, topLeft = Offset(labelX, labelY))
                            }
                        }
                    }
                }

                // 点按后显示那一天的具体数值
                selectedIndex?.let { index ->
                    logs.getOrNull(index)?.let { log ->
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(SurfaceElevated)
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "${log.date} · ${
                                    com.qingji.app.domain.WeightUnit.formatWithSymbol(log.weightKg, unit)
                                }",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = QingJiGreenDark
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = logs.firstOrNull()?.date?.toString().orEmpty(),
                fontSize = 11.sp,
                color = TextSecondary
            )
            Row {
                LegendDot(color = QingJiGreen, label = s("实际"))
                Spacer(Modifier.padding(6.dp))
                if (targetWeight > 0) LegendDot(color = QingJiGreenDark.copy(alpha = 0.35f), label = s("目标轨迹"))
            }
            Text(
                text = logs.lastOrNull()?.date?.toString().orEmpty(),
                fontSize = 11.sp,
                color = TextSecondary
            )
        }

        Spacer(Modifier.height(12.dp))
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(DividerColor))
        Spacer(Modifier.height(12.dp))

        // 最新体重 + 区间变化量（需求 M4）
        Row(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = s("最新"), fontSize = 12.sp, color = TextSecondary)
                Text(
                    text = values.lastOrNull()?.let {
                        com.qingji.app.domain.WeightUnit.formatWithSymbol(it.toDouble(), unit)
                    } ?: "--",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
            }
            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                Text(text = s("本区间变化"), fontSize = 12.sp, color = TextSecondary)
                Text(
                    text = run {
                        val first = values.firstOrNull()
                        val last = values.lastOrNull()
                        when {
                            first == null || last == null -> "--"
                            kotlin.math.abs(last - first) < 0.05f -> s("持平")
                            else -> com.qingji.app.domain.WeightUnit
                                .changeText((last - first).toDouble(), unit) +
                                if (last < first) " ↓" else " ↑"
                        }
                    },
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = QingJiGreen
                )
            }
        }
        if (logs.size == 1) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = s("只有 1 条记录，再记几次就能连成曲线"),
                fontSize = 11.sp,
                color = TextSecondary
            )
        }
    }
}



// ============================================================
// 以下是本轮新增的五个模块（近一周饮水 / 营养摄入 / 运动消耗 /
// 身体维度 / 进度照片）。都放在进展页，共用 SectionCard 的样式。
// ============================================================

/** 七根柱子：近一周每天的饮水量。 */
/**
 * 饮食 30 天热力图（2026-11-12，对标竞品「吃有数」）。
 *
 * 网格排法复用日记模块的 DiaryRules.cells（近 30 天滚动、周一开头、前后补位），
 * 着色按当天摄入 / 目标热量：
 *   没记录 = 灰；0-80% = 绿（吃得偏少）；80-120% = 黄（贴着预算）；120% 以上 = 红（超了）。
 * 点一天，下方显示那天的摄入和目标。
 */
@Composable
fun DietHeatmapCard(
    logs: List<com.qingji.app.data.local.entity.FoodLog>,
    dailyGoal: Double
) {
    val today = AppClock.today()
    val kcalByDate = remember(logs) {
        logs.groupBy { it.date }.mapValues { entry -> entry.value.sumOf { it.kcal } }
    }
    var selected by remember { mutableStateOf<LocalDate?>(null) }

    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = s("饮食 · 近 30 天"),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
            Spacer(Modifier.width(6.dp))
            // v1.4（工单 8.2）：明确标识这是「连续 30 天滚动窗口」，不是自然月历——
            // 两种视图不得混用同一标题造成误解。
            Text(
                text = s("连续 30 天滚动视图"),
                fontSize = 10.sp,
                color = TextSecondary,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(DividerColor.copy(alpha = 0.5f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }

        Spacer(Modifier.height(10.dp))

        val cells = DiaryRules.cells(today, 30)
        val leading = cells.first().dayOfWeek.value - 1
        // v1.4：尾部也补齐到 7 的倍数。否则最后一行格子数不满 7 时，
        // weight(1f) 会把这几个格子拉宽，跟上面的行对不齐（工单 8.2 排列真实性问题）。
        val grid: List<LocalDate?> =
            List(leading) { null } + cells + List((7 - (leading + cells.size) % 7) % 7) { null }

        // 搬到训练日记后，右侧有 4 颗悬浮按钮（50dp + 右留 16dp）。
        // 给网格整体留 44dp 安全边距，最后一列才不会被按钮挡住点不到。
        Column(
            modifier = Modifier,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf("一", "二", "三", "四", "五", "六", "日").forEach { label ->
                    Text(
                        text = s(label),
                        fontSize = 10.sp,
                        color = TextSecondary,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            grid.chunked(7).forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    row.forEach { date ->
                        if (date == null) {
                            Spacer(Modifier.weight(1f))
                            return@forEach
                        }
                        val eaten = kcalByDate[date] ?: 0.0
                        val hasRecord = eaten > 0.0
                        val isSelected = date == selected
                        val bg = when {
                            isSelected -> QingJiGreen
                            !hasRecord -> DividerColor.copy(alpha = 0.5f)
                            eaten < dailyGoal * 0.8 -> QingJiGreen
                            eaten <= dailyGoal * 1.2 -> WarnOrange
                            else -> DangerRed
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(16.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(bg)
                                .clickable { selected = if (isSelected) null else date },
                            contentAlignment = Alignment.Center
                        ) {
                            if (isSelected) {
                                Text(
                                    text = "${date.dayOfMonth}",
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = androidx.compose.ui.graphics.Color.White
                                )
                            }
                        }
                    }
                }
            }
        }

        // 图例：四种颜色（含灰=未记录），wrapContent 居中，不随宽度拉伸
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            LegendDot(color = QingJiGreen, label = "0-80%")
            Spacer(Modifier.width(10.dp))
            LegendDot(color = WarnOrange, label = "80-120%")
            Spacer(Modifier.width(10.dp))
            LegendDot(color = DangerRed, label = "120%+")
            Spacer(Modifier.width(10.dp))
            LegendDot(color = DividerColor.copy(alpha = 0.5f), label = s("未记录"))
        }

        selected?.let { day ->
            Spacer(Modifier.height(8.dp))
            val eaten = kcalByDate[day] ?: 0.0
            Text(
                text = if (eaten > 0.0) {
                    "${monthDayLabel(day)} · ${s("摄入")} ${eaten.toInt()} ${s("千卡")} / ${s("目标")} ${dailyGoal.toInt()} ${s("千卡")}"
                } else {
                    "${monthDayLabel(day)} · ${s("当天没有饮食记录")}"
                },
                fontSize = 11.sp,
                color = TextSecondary
            )
        }
    }
}
