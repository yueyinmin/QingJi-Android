package com.qingji.app.ui.screen

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.domain.AppClock
import com.qingji.app.domain.WaterQuickAdd
import com.qingji.app.domain.input.NumericEmptyPolicy
import com.qingji.app.domain.input.NumericInputState
import com.qingji.app.ui.components.CycleActualRingColor
import com.qingji.app.ui.components.CyclePeriodMark
import com.qingji.app.ui.components.CyclePredictedRingColor
import com.qingji.app.ui.components.RecordDateDialog
import com.qingji.app.ui.components.rememberCyclePeriodMarks
import com.qingji.app.ui.components.RecordDateTimeRow
import com.qingji.app.ui.components.RecordTimeDialog
import com.qingji.app.ui.components.SheetActionBar
import com.qingji.app.ui.components.SheetScaffoldContent
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.SurfaceSheet
import com.qingji.app.ui.theme.DialogScrim
import com.qingji.app.ui.theme.DividerColor
import com.qingji.app.ui.theme.MultiColor
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.OnBackgroundAccent
import com.qingji.app.ui.theme.OnBackgroundTextPrimary
import com.qingji.app.ui.theme.OnBackgroundTextSecondary
import com.qingji.app.ui.theme.OnBackgroundTextShadow
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.pressable
import com.qingji.app.ui.viewmodel.HomeUiState
import java.time.LocalDate

/** 饮水弹层的默认待记录水量（工单沿用 200ml）。 */
private const val DEFAULT_WATER_ML = 200


/**
 * 记录饮水（V2 工单 · 确认式）：首页水杯、四个一级页面的悬浮水滴、
 * 「＋」面板的喝水入口共用这一个弹层。
 *
 * 关键行为（工单第六部分）：
 * - 打开弹层**不写库**，只是把默认 200ml 摆出来；
 * - 快捷档位（100/200/300 累加）、[-][+]（±50）、数字键盘都只改「待记录」的数值，不落库；
 * - 只有点「确认记录」才回调 onAdd（一次），随后关闭；
 * - 点「取消」、下拉关闭、点遮罩都不写任何数据；
 * - submitted 标志防止极快的连续点击产生两条记录。
 *
 * onOpenDetail 传 null 时隐藏「查看今日饮水详情」——非首页的调用方
 * 没有对应的详情弹层，宁可不显示也不接一个空回调。
 * 容器色/遮罩/把手和 AppBottomSheet 完全一致，不写死任何蓝色。
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun QuickWaterSheet(
    waterMl: Int,
    goalMl: Int,
    onAdd: (Int, LocalDate, java.time.LocalTime) -> Unit,
    onDismiss: () -> Unit,
    onOpenDetail: (() -> Unit)? = null
) {
    // QJ-RECORD-INPUT-UNIFIED-V3 / B3：待记录水量交给统一数字状态机。
    // min = 1 沿用 WaterQuickAdd 口径；空值策略 = 恢复原值 ——
    // 清空后「完成」/失焦回到 200，绝不把空值偷偷变成 1ml（旧实现的毛病）。
    var mlState by remember {
        mutableStateOf(
            NumericInputState.of(
                value = DEFAULT_WATER_ML.toDouble(),
                min = WaterQuickAdd.MIN_ML.toDouble(),
                max = WaterQuickAdd.MAX_ML.toDouble(),
                decimals = 0,
                emptyPolicy = NumericEmptyPolicy.RESTORE_ORIGINAL,
                emptyFallback = DEFAULT_WATER_ML.toDouble()
            )
        )
    }
    var submitted by remember { mutableStateOf(false) }
    // QJ-HEALTH-DATE-WATER-004：日期默认今天、时间默认当前（走 AppClock 时区）；
    // 用户可用滚轮改历史日期与具体时间，取消不写库。
    var pendingDate by remember { mutableStateOf(AppClock.today()) }
    var pendingTime by remember { mutableStateOf(AppClock.now().toLocalTime().withSecond(0).withNano(0)) }
    var showDateWheel by remember { mutableStateOf(false) }
    var showTimeWheel by remember { mutableStateOf(false) }

    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        // 一打开就展开到内容需要的高度：默认的半屏会把底部操作区挤出屏幕
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(
            skipPartiallyExpanded = true
        ),
        containerColor = SurfaceSheet,
        contentColor = TextPrimary,
        scrimColor = DialogScrim,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 10.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(DividerColor)
            )
        }
    ) {
        // 三段式：标题固定 / 中间可滚 / 底部固定。
        // Insets 由 ModalBottomSheet 自己消费，这里绝不再叠 imePadding。
        SheetScaffoldContent(
            header = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(text = "💧", fontSize = 18.sp)
                    Spacer(Modifier.size(6.dp))
                    Text(
                        text = s("记录饮水"),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = s("已喝 ") + "$waterMl" + s(" / 目标 ") + "${goalMl}ml",
                        fontSize = 11.sp,
                        color = TextSecondary
                    )
                }
                Spacer(Modifier.height(14.dp))
            },
            content = {

            // ---------- 当前待记录的水量（大字 + 加减） ----------
            Text(text = s("今日饮水"), fontSize = 12.sp, color = TextSecondary)
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(QingJiGreenLight)
                        .pressable {
                            // 加减沿用 WaterQuickAdd.step 的 1..3000 夹紧口径，不重写业务规则；
                            // 基准值取当前文本，文本为空时退回最近一次确认值（不会从 0 起算）。
                            val base = mlState.value?.toInt() ?: mlState.committedValue.toInt()
                            mlState = mlState.setValue(WaterQuickAdd.step(base, -50).toDouble())
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text("−", fontSize = 20.sp, color = QingJiGreenDark)
                }
                // 中间数字整体可点：进入编辑态并自动全选，直接打 350 就是 350（不再是 200350）
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (mlState.isEditing) QingJiGreenLight else Color.Transparent)
                        .pressable { mlState = mlState.beginEdit() }
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = mlState.text.ifEmpty { "0" },
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold,
                        color = MultiColor.WaterText
                    )
                    Text("ml", fontSize = 12.sp, color = TextSecondary)
                }
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(QingJiGreenLight)
                        .pressable {
                            val base = mlState.value?.toInt() ?: mlState.committedValue.toInt()
                            mlState = mlState.setValue(WaterQuickAdd.step(base, 50).toDouble())
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(s("+"), fontSize = 20.sp, color = QingJiGreenDark)
                }
            }
            // 空值/越界时给明确反馈：确认按钮同步置灰，不写库、不静默失败
            if (!mlState.canSubmit) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = s("请输入 1–3000 之间的饮水量"),
                    fontSize = 11.sp,
                    color = com.qingji.app.ui.theme.DangerRed
                )
            }

            Spacer(Modifier.height(14.dp))

            // ---------- 常用档位：QJ-WATER-SHEET-V2.1 的「累加」口径原样保留 ----------
            Text(text = s("常用饮水量"), fontSize = 12.sp, color = TextSecondary)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(100, 200, 300).forEach { ml ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(QingJiGreenLight)
                            .pressable {
                                // 累加到当前待记录值（WaterQuickAdd 负责 1..3000 夹紧与非法基准兜底）
                                mlState = mlState.setValue(WaterQuickAdd.add(mlState.text, ml).toDouble())
                            }
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "+$ml ml",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = QingJiGreenDark,
                            maxLines = 1
                        )
                    }
                }
            }

            // ---------- 整数数字键盘，仅编辑态显示；点「完成」即归一化退出 ----------
            if (mlState.isEditing) {
                Spacer(Modifier.height(10.dp))
                WaterNumberKeypad(
                    value = mlState.text,
                    onValueChange = { mlState = mlState.onTextChange(it) },
                    // 完成时统一收尾：空值/越界恢复原值（不是 1ml），合法值提交
                    onDone = { mlState = mlState.endEdit() }
                )
            }

            Spacer(Modifier.height(12.dp))
            // 日期/时间统一走 RecordDateTimeRow（与食物记录弹层同一套组件与格式）
            RecordDateTimeRow(
                date = pendingDate,
                time = pendingTime,
                onPickDate = { showDateWheel = true },
                onPickTime = { showTimeWheel = true }
            )
            },
            footer = {
                // 固定底部：取消 / 确认。这是本弹层唯一的写库时机。
                SheetActionBar(
                    confirmText = s("确认记录"),
                    onConfirm = {
                        if (submitted) return@SheetActionBar
                        // 合法值才提交；按钮已按 canSubmit 置灰，这里再兜一层防重复
                        val committed = mlState.commit() ?: return@SheetActionBar
                        submitted = true
                        mlState = committed
                        onAdd(committed.committedValue.toInt(), pendingDate, pendingTime)
                        onDismiss()
                    },
                    confirmEnabled = mlState.canSubmit && !submitted,
                    cancelText = s("取消"),
                    onCancel = onDismiss,
                    tertiaryText = if (onOpenDetail != null) s("查看饮水详情") else null,
                    onTertiary = onOpenDetail?.let { open ->
                        {
                            onDismiss()
                            open.invoke()
                        }
                    }
                )
            }
        )
    }

    // ---------- 日期 / 时间滚轮：统一组件（禁未来 + 最近一年 + 非法日期拦截） ----------
    if (showDateWheel) {
        RecordDateDialog(
            initialDate = pendingDate,
            onDismiss = { showDateWheel = false },
            onConfirm = { picked ->
                pendingDate = picked
                showDateWheel = false
            }
        )
    }

    if (showTimeWheel) {
        RecordTimeDialog(
            initialTime = pendingTime,
            onDismiss = { showTimeWheel = false },
            onConfirm = { picked ->
                pendingTime = picked
                showTimeWheel = false
            }
        )
    }
}


/**
 * 一周日期条：参考吃有数的样式 —— 没选中的是虚线圆圈，选中那天
 * 变成主题浅色的圆角方块，下面带一颗主题色小点。
 * 颜色全部取主题色，切换主题时一起变。
 *
 * 左右滑切换周（形态不变只加滑动）：右滑上一周、左滑下一周（不超今天），
 * 选中日保持同一星期几；想看上周不用再打开日期选择器。
 * 手势在日期条上消费掉，不会误触发一级页面左右滑切 Tab（子组件优先，
 * 与 Root 滑动切页同一约定）；点选某天照旧。
 */
@Composable
internal fun DateStrip(
    state: HomeUiState,
    onSelect: (LocalDate) -> Unit
) {
    val weekStartDay = com.qingji.app.ui.LocalAppSettings.current.weekStartDay
    val weekLabels = com.qingji.app.domain.WeekStart.weekdayLongLabels(weekStartDay).map { s(it) }
    val monday = com.qingji.app.domain.WeekStart.weekStart(state.date, weekStartDay)
    val today = AppClock.today()

    // drawBehind 的 lambda 不是 @Composable，颜色要在这里先取出来。
    // 虚线圈不能用 DividerColor：它太淡，压在顶部浅色渐变上等于没画；
    // 选中块也不能用 QingJiGreenLight：和渐变背景同色，看不出方块。
    // 周条直接压在背景图上：颜色随顶部采样深浅翻面（见 BackgroundContrast），
    // 虚线圈/选中底同口径，不再固定绿在深壁纸上糊成一团。
    val onBgPrimary = OnBackgroundTextPrimary
    val onBgSecondary = OnBackgroundTextSecondary
    // 虚线圆 + 选中圆角方块都保留，配色改回原来（2026-12-21 mulin 定）：
    // 与 main 原口径一致，虚线主题绿 42%、选中主题绿 16% 底 + 深绿字。
    val dashColor = QingJiGreen.copy(alpha = 0.42f)
    // 生理期红圈（仅开启生理期时）：实际实线红圈、预测虚线红圈。
    val cycleMarks = rememberCyclePeriodMarks()
    val actualRing = CycleActualRingColor
    val predictedRing = CyclePredictedRingColor
    val selectedBg = QingJiGreen.copy(alpha = 0.16f)
    val selectedText = QingJiGreenDark
    val dotColor = QingJiGreen

    // 与 Root 一级页面左右滑同一触发口径：拖满 72dp，或 28dp 内 260ms 快滑。
    val density = LocalDensity.current
    val triggerPx = with(density) { 72.dp.toPx() }
    val flickPx = with(density) { 28.dp.toPx() }
    // 手势回调里读最新日期/回调，避免 pointerInput 因日期变化重启丢手势。
    val currentDate by rememberUpdatedState(state.date)
    val currentOnSelect by rememberUpdatedState(onSelect)

    AnimatedContent(
        targetState = monday,
        transitionSpec = {
            // 翻到下一周新周从右进、旧周向左出；上一周反之。只滑 1/3 宽 + 淡变，
            // 不整条横移，避免与页面背景叠出撕裂感。
            val forward = targetState.isAfter(initialState)
            (slideInHorizontally(tween(220)) { if (forward) it / 3 else -it / 3 } +
                fadeIn(tween(220))) togetherWith
                (slideOutHorizontally(tween(220)) { if (forward) -it / 3 else it / 3 } +
                    fadeOut(tween(160)))
        },
        modifier = Modifier
            .fillMaxWidth()
            .clipToBounds()
            .pointerInput(triggerPx, flickPx) {
                var total = 0f
                var startedAt = 0L
                detectHorizontalDragGestures(
                    onDragStart = {
                        total = 0f
                        startedAt = System.currentTimeMillis()
                    },
                    onDragCancel = { total = 0f },
                    onHorizontalDrag = { change, dragAmount ->
                        total += dragAmount
                        // 消费掉横滑：Root 的切 Tab 手势不会再启动，
                        // 日期格子的点击也会被取消，不会滑完顺手选中某天。
                        change.consume()
                    },
                    onDragEnd = {
                        val elapsed = System.currentTimeMillis() - startedAt
                        val passed = kotlin.math.abs(total) >= triggerPx ||
                            (kotlin.math.abs(total) >= flickPx && elapsed <= 260)
                        if (passed) {
                            // 右滑看上一周，左滑看下一周。
                            val weeks = if (total > 0) -1 else 1
                            shiftedWeekDate(currentDate, AppClock.today(), weeks)
                                ?.let { currentOnSelect(it) }
                        }
                    }
                )
            },
        label = "dateStripWeek"
    ) { weekMonday ->
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            weekLabels.forEachIndexed { index, label ->
                val date = weekMonday.plusDays(index.toLong())
                val selected = date == state.date
                val isFuture = date.isAfter(today)
                val cycleMark = cycleMarks?.markOn(date)

                Column(
                    modifier = Modifier
                        // 固定宽度：个位数（8）和两位数（18）原本宽度不同，
                        // 翻周时会左右抽动，固定住就不抖了
                        .width(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = !isFuture) { onSelect(date) }
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = label,
                        fontSize = 11.sp,
                        color = when {
                            isFuture -> onBgSecondary.copy(alpha = 0.45f)
                            selected -> selectedText
                            else -> onBgSecondary
                        },
                        style = androidx.compose.ui.text.TextStyle(
                            shadow = androidx.compose.ui.graphics.Shadow(
                                color = OnBackgroundTextShadow,
                                offset = androidx.compose.ui.geometry.Offset(0f, 1f),
                                blurRadius = 5f
                            )
                        )
                    )
                    Spacer(Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            // 选中是圆角方块、未选虚线圆（原形态，配色见上）
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) selectedBg else Color.Transparent)
                            .drawBehind {
                                // 生理期红圈优先于普通虚线圈；选中方块底保留，
                                // 红圈叠在方块内同样看得清。实际实线、预测虚线。
                                when (cycleMark) {
                                    CyclePeriodMark.ACTUAL -> drawCircle(
                                        color = actualRing,
                                        radius = (size.minDimension - 2.dp.toPx()) / 2,
                                        style = Stroke(width = 2.dp.toPx())
                                    )
                                    CyclePeriodMark.PREDICTED -> drawCircle(
                                        color = predictedRing,
                                        radius = (size.minDimension - 2.dp.toPx()) / 2,
                                        style = Stroke(
                                            width = 1.6.dp.toPx(),
                                            pathEffect = PathEffect.dashPathEffect(
                                                floatArrayOf(5f, 4f)
                                            )
                                        )
                                    )
                                    null -> if (!selected) drawCircle(
                                        color = dashColor,
                                        radius = (size.minDimension - 2.dp.toPx()) / 2,
                                        style = Stroke(
                                            width = 1.2.dp.toPx(),
                                            pathEffect = PathEffect.dashPathEffect(
                                                floatArrayOf(6f, 5f)
                                            )
                                        )
                                    )
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${date.dayOfMonth}",
                            fontSize = 15.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            color = when {
                                isFuture -> onBgSecondary.copy(alpha = 0.45f)
                                selected -> selectedText
                                else -> onBgPrimary
                            },
                            style = androidx.compose.ui.text.TextStyle(
                                shadow = androidx.compose.ui.graphics.Shadow(
                                    color = OnBackgroundTextShadow,
                                    offset = androidx.compose.ui.geometry.Offset(0f, 1f),
                                    blurRadius = 5f
                                )
                            )
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .size(4.dp)
                            .clip(CircleShape)
                            .background(if (selected) dotColor else Color.Transparent)
                    )
                }
            }
        }
    }
}

/**
 * 左右滑翻周的目标日期：保持同一星期几。
 * 上一周恒可去；下一周不超今天（未来日期本就不可选），
 * 已在今天再左滑返回 null，原地不动。
 */
internal fun shiftedWeekDate(date: LocalDate, today: LocalDate, weeks: Int): LocalDate? {
    val target = date.plusWeeks(weeks.toLong())
    val clamped = if (target.isAfter(today)) today else target
    return if (clamped == date) null else clamped
}
