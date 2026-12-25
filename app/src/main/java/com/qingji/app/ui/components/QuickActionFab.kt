package com.qingji.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.DirectionsWalk
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Mood
import androidx.compose.material.icons.outlined.MonitorWeight
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.QrCode
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.data.prefs.QuickActionIds
import com.qingji.app.data.prefs.SettingsStore
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.MultiColor
import com.qingji.app.ui.theme.OutlineVariantColor
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.SurfaceFloating
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.pressable
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * 悬浮快捷钮列（2026-12-25 mulin 录屏定版）：恢复之前的悬浮按键形态，
 * 侧边栏小窗太丑且只能点把手唤出不方便，撤掉。
 *
 * 保留：长按顶部小把手拖动换位、松手吸最近边；下滑浏览收起、上滑唤出。
 * 新增：左右滑唤出/收起——展开时往边缘外滑收起只留一截，收起真正缩小成一颗 46dp 小球不占大面积，
 * 在小球上往屏内滑唤出（点小球也能唤出兜底）。手势与动画全用官方件：
 * draggable 横向拖拽 + Animatable spring 落位、AnimatedVisibility
 * 滑入淡出，不手搓曲线。收起露出的一截距屏幕边缘留 12dp 边距，
 * 滑动起点不在系统侧边返回手势的极边区，减少冲突；真机若仍冲突，
 * 点露出一截同样能唤出。
 */

private data class QuickActionItem(
    val id: String,
    val icon: ImageVector,
    val color: Color,
    val label: String,
    val onClick: () -> Unit
)

/** 松手吸边：列中心在左半屏吸左、右半屏吸右。 */
internal fun quickWindowSnapSide(centerX: Float, containerWidth: Float): String =
    if (centerX < containerWidth / 2f) "left" else "right"

/**
 * 下滑浏览收起、上滑唤出：累计同向滚动超过阈值才切换，防抖。
 * delta>0 内容上滚（往下滑看下面）收起，delta<0 唤出。
 */
internal fun quickWindowNextHidden(hidden: Boolean, accumulatedDeltaPx: Float): Boolean = when {
    accumulatedDeltaPx > 48f -> true
    accumulatedDeltaPx < -48f -> false
    else -> hidden
}

/** 纵向位置百分比夹取：避开状态栏与底栏 Dock。 */
internal fun quickWindowClampYPercent(percent: Int): Int = percent.coerceIn(8, 78)

/**
 * 横滑松手判定展开/收起：offset 已过半程或甩动速度朝展开方向就展开。
 * side=right 时展开 offset=0、收起为正；left 相反。
 */
internal fun quickColumnShouldExpand(
    side: String,
    offsetPx: Float,
    collapsedOffsetPx: Float,
    velocityPxPerSec: Float
): Boolean {
    if (collapsedOffsetPx == 0f) return true
    val fraction = (offsetPx / collapsedOffsetPx).coerceIn(0f, 1f)
    val flingExpand = if (side == "right") velocityPxPerSec < -400f
        else velocityPxPerSec > 400f
    val flingCollapse = if (side == "right") velocityPxPerSec > 400f
        else velocityPxPerSec < -400f
    return when {
        flingExpand -> true
        flingCollapse -> false
        else -> fraction < 0.5f
    }
}

@Composable
fun QuickActionColumn(
    onWater: () -> Unit,
    onWeight: () -> Unit,
    onOpenFoodLibrary: () -> Unit,
    onPhoto: () -> Unit,
    onOpenAiChat: () -> Unit = {},
    onVoice: () -> Unit = {},
    onTextAi: () -> Unit = {},
    onBarcode: () -> Unit = {},
    onCheckin: () -> Unit = {},
    onSleep: () -> Unit = {},
    onAerobic: () -> Unit = {},
    onStartTraining: () -> Unit = {},
    onMood: () -> Unit = {},
    /** 页面滚动中：整列淡到 35% 让出内容，停稳恢复。 */
    scrolling: Boolean = false,
    /** 页面滚动偏移（像素）：下滑收起、上滑唤出；null 不启用。 */
    scrollOffsetPx: (() -> Int)? = null,
    /** 首页紧凑排：按钮 44dp。 */
    compact: Boolean = false,
    maxColumnHeightDp: Int? = null,
    modifier: Modifier = Modifier
) {
    val settings = com.qingji.app.ui.LocalAppSettings.current
    val visible = settings.quickActionVisibleIds
    if (visible.isEmpty()) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val configuration = LocalConfiguration.current
    val narrow = configuration.screenWidthDp < 380
    val buttonSize = when {
        compact -> 44.dp
        narrow -> 50.dp
        else -> 56.dp
    }
    val iconSize = when {
        compact -> 22.dp
        narrow -> 24.dp
        else -> 28.dp
    }

    val items = listOf(
        QuickActionItem(QuickActionIds.WATER, Icons.Outlined.WaterDrop,
            MultiColor.QuickWater, s("记录喝水"), onWater),
        QuickActionItem(QuickActionIds.FOOD_LIBRARY, Icons.AutoMirrored.Outlined.MenuBook,
            MultiColor.QuickBook, s("食物库"), onOpenFoodLibrary),
        QuickActionItem(QuickActionIds.PHOTO, Icons.Outlined.PhotoCamera,
            MultiColor.QuickCamera, s("拍照识别"), onPhoto),
        QuickActionItem(QuickActionIds.AI_CHAT, Icons.Outlined.SmartToy,
            MultiColor.TextAi, s("AI 管家"), onOpenAiChat),
        QuickActionItem(QuickActionIds.VOICE, Icons.Outlined.Mic,
            MultiColor.Voice, s("语音输入"), onVoice),
        QuickActionItem(QuickActionIds.TEXT, Icons.Outlined.EditNote,
            MultiColor.TextAi, s("文字录入"), onTextAi),
        QuickActionItem(QuickActionIds.BARCODE, Icons.Outlined.QrCode,
            MultiColor.Barcode, s("扫条形码"), onBarcode),
        QuickActionItem(QuickActionIds.CHECKIN, Icons.Outlined.TaskAlt,
            MultiColor.QuickWeight, s("每日打卡"), onCheckin),
        QuickActionItem(QuickActionIds.SLEEP, Icons.Outlined.Bedtime,
            MultiColor.FastingText, s("睡眠记录"), onSleep),
        QuickActionItem(QuickActionIds.AEROBIC, Icons.Outlined.DirectionsWalk,
            MultiColor.QuickWater, s("记录有氧"), onAerobic),
        QuickActionItem(QuickActionIds.TRAINING, Icons.Outlined.FitnessCenter,
            MultiColor.Exercise, s("开始训练"), onStartTraining),
        QuickActionItem(QuickActionIds.WEIGHT, Icons.Outlined.MonitorWeight,
            MultiColor.QuickWeight, s("记录体重"), onWeight),
        QuickActionItem(QuickActionIds.MOOD, Icons.Outlined.Mood,
            MultiColor.Breakfast, s("记录心情"), onMood)
    ).filter { it.id in visible }
    if (items.isEmpty()) return

    var side by remember { mutableStateOf(settings.floatingQuickSide) }
    var yPercent by remember { mutableStateOf(settings.floatingQuickYPercent) }
    var expanded by remember { mutableStateOf(settings.floatingQuickExpanded) }
    var dragOffset by remember { mutableStateOf<Offset?>(null) }
    var ballDragX by remember { mutableFloatStateOf(0f) }
    var scrollHidden by remember { mutableStateOf(false) }
    val scrollOffsetState = rememberUpdatedState(scrollOffsetPx)
    LaunchedEffect(Unit) {
        var last: Int? = null
        var accumulated = 0f
        snapshotFlow { scrollOffsetState.value?.invoke() }.collect { offset ->
            if (offset == null) { last = null; accumulated = 0f; return@collect }
            val prev = last
            last = offset
            if (prev == null) return@collect
            val delta = (offset - prev).toFloat()
            if ((delta > 0 && accumulated < 0) || (delta < 0 && accumulated > 0)) {
                accumulated = 0f
            }
            accumulated += delta
            val next = quickWindowNextHidden(scrollHidden, accumulated)
            if (next != scrollHidden) { scrollHidden = next; accumulated = 0f }
            if (offset <= 0) scrollHidden = false
        }
    }

    fun persist() {
        scope.launch {
            SettingsStore.setFloatingQuickWindow(context, side, yPercent, expanded)
        }
    }

    val columnAlpha by animateFloatAsState(
        targetValue = if (scrolling && dragOffset == null) 0.35f else 1f,
        animationSpec = tween(220),
        label = "quickColumnAlpha"
    )

    BoxWithConstraints(modifier = modifier.fillMaxSize().imePadding()) {
        val containerWidthPx = with(density) { maxWidth.toPx() }
        val containerHeightPx = with(density) { maxHeight.toPx() }
        val buttonPx = with(density) { buttonSize.toPx() }
        val edgeMarginPx = with(density) { 12.dp.toPx() }
        // 收起只露一截：位移 = 钮宽 - 露出 16dp
        val collapsedOffset = (buttonPx - with(density) { 16.dp.toPx() }) *
            if (side == "right") 1f else -1f
        val offsetX = remember { Animatable(if (expanded) 0f else collapsedOffset) }
        LaunchedEffect(expanded, side) {
            offsetX.animateTo(
                targetValue = if (expanded) 0f else collapsedOffset,
                animationSpec = spring(
                    dampingRatio = 0.9f,
                    stiffness = Spring.StiffnessMedium
                )
            )
        }
        val dragState = rememberDraggableState { delta ->
            val range = if (side == "right") 0f..collapsedOffset
                else collapsedOffset..0f
            scope.launch {
                offsetX.snapTo((offsetX.value + delta).coerceIn(range))
            }
        }

        val ballDragState = rememberDraggableState { delta ->
            ballDragX += delta
        }

        val estimatedColumnHeightPx = with(density) {
            (items.size * (buttonSize.value + 8f) + 28f).dp.toPx()
        }
        val baseX = if (side == "right") {
            containerWidthPx - buttonPx - edgeMarginPx
        } else {
            edgeMarginPx
        }
        // yPercent 是列顶位置；列太高时上提，保证底部不压底栏
        val baseY = minOf(
            containerHeightPx * yPercent / 100f,
            (containerHeightPx - estimatedColumnHeightPx -
                with(density) { 104.dp.toPx() }).coerceAtLeast(0f)
        )
        val drag = dragOffset
        val maxColumnHeight = (maxColumnHeightDp
            ?: (configuration.screenHeightDp - 220).coerceAtLeast(200)).dp

        AnimatedVisibility(
            visible = !scrollHidden || dragOffset != null,
            enter = slideInHorizontally(
                animationSpec = spring(
                    dampingRatio = 0.9f,
                    stiffness = Spring.StiffnessMedium
                )
            ) { if (side == "right") it else -it } + fadeIn(),
            exit = slideOutHorizontally(
                animationSpec = spring(
                    dampingRatio = 0.9f,
                    stiffness = Spring.StiffnessMedium
                )
            ) { if (side == "right") it else -it } + fadeOut()
        ) {
            // 收起真正缩小：只剩一颗小球；展开才恢复按键列。官方 AnimatedContent 缩放淡入淡出
            AnimatedContent(
                targetState = expanded,
                transitionSpec = {
                    (scaleIn(
                        initialScale = 0.7f,
                        animationSpec = spring(
                            dampingRatio = 0.9f,
                            stiffness = Spring.StiffnessMedium
                        )
                    ) + fadeIn()) togetherWith
                        (scaleOut(
                            targetScale = 0.7f,
                            animationSpec = spring(
                                dampingRatio = 0.9f,
                                stiffness = Spring.StiffnessMedium
                            )
                        ) + fadeOut())
                },
                label = "quickColumnExpandCollapse"
            ) { showColumn ->
            if (showColumn) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (baseX + offsetX.value + (drag?.x ?: 0f)).roundToInt(),
                            (baseY + (drag?.y ?: 0f))
                                .coerceIn(
                                    0f,
                                    (containerHeightPx - 120f).coerceAtLeast(0f)
                                )
                                .roundToInt()
                        )
                    }
                    .width(buttonSize)
                    .draggable(
                        state = dragState,
                        orientation = Orientation.Horizontal,
                        onDragStopped = { velocity ->
                            val target = quickColumnShouldExpand(
                                side, offsetX.value, collapsedOffset, velocity
                            )
                            if (target != expanded) {
                                expanded = target
                                persist()
                            } else {
                                scope.launch {
                                    offsetX.animateTo(
                                        if (expanded) 0f else collapsedOffset,
                                        spring(
                                            dampingRatio = 0.9f,
                                            stiffness = Spring.StiffnessMedium
                                        )
                                    )
                                }
                            }
                        }
                    )
                    .graphicsLayer {
                        alpha = columnAlpha
                        val scale = if (drag != null) 1.04f else 1f
                        scaleX = scale
                        scaleY = scale
                    }
            ) {
                // 顶部小把手：长按拖动整列换位，松手吸最近边
                Box(
                    modifier = Modifier
                        .width(36.dp)
                        .height(18.dp)
                        .clip(CircleShape)
                        .background(SurfaceFloating)
                        .border(1.dp, OutlineVariantColor, CircleShape)
                        .pointerInput(side, yPercent) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = {
                                    haptics.performHapticFeedback(
                                        HapticFeedbackType.LongPress
                                    )
                                    dragOffset = Offset.Zero
                                },
                                onDrag = { change, amount ->
                                    change.consume()
                                    dragOffset = (dragOffset ?: Offset.Zero) + amount
                                },
                                onDragEnd = {
                                    val current = dragOffset ?: Offset.Zero
                                    val centerX = baseX + current.x + buttonPx / 2f
                                    side = quickWindowSnapSide(centerX, containerWidthPx)
                                    yPercent = quickWindowClampYPercent(
                                        ((baseY + current.y) / containerHeightPx * 100f)
                                            .roundToInt()
                                    )
                                    dragOffset = null
                                    expanded = true
                                    persist()
                                },
                                onDragCancel = { dragOffset = null }
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "⠿",
                        fontSize = 10.sp,
                        color = TextSecondary
                    )
                }
                Column(
                    modifier = Modifier
                        .heightIn(max = maxColumnHeight)
                        .qingJiVerticalScrollWithEdgeFade(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items.forEach { item ->
                        QuickActionButton(
                            icon = item.icon,
                            color = item.color,
                            buttonSize = buttonSize,
                            iconSize = iconSize,
                            label = item.label,
                            onClick = {
                                if (expanded) {
                                    item.onClick()
                                } else {
                                    // 收起时点露出一截唤出，不误触记录
                                    expanded = true
                                    persist()
                                }
                            }
                        )
                    }
                }
            }
            } else {
                // 收起态小球：46dp 只占一颗钮大小，左右滑/点按唤出，长按拖动换位
                Box(
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                (baseX + (buttonPx - with(density) { 46.dp.toPx() }) / 2f +
                                    ballDragX + (drag?.x ?: 0f)).roundToInt(),
                                (baseY + (drag?.y ?: 0f))
                                    .coerceIn(
                                        0f,
                                        (containerHeightPx - 120f).coerceAtLeast(0f)
                                    )
                                    .roundToInt()
                            )
                        }
                        .size(46.dp)
                        .draggable(
                            state = ballDragState,
                            orientation = Orientation.Horizontal,
                            onDragStopped = { velocity ->
                                val inward = if (side == "right") {
                                    ballDragX < -with(density) { 24.dp.toPx() } ||
                                        velocity < -400f
                                } else {
                                    ballDragX > with(density) { 24.dp.toPx() } ||
                                        velocity > 400f
                                }
                                ballDragX = 0f
                                if (inward) {
                                    expanded = true
                                    persist()
                                }
                            }
                        )
                        .shadow(6.dp, CircleShape)
                        .clip(CircleShape)
                        .background(SurfaceFloating)
                        .border(1.dp, OutlineVariantColor, CircleShape)
                        .pointerInput(side, yPercent) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = {
                                    haptics.performHapticFeedback(
                                        HapticFeedbackType.LongPress
                                    )
                                    dragOffset = Offset.Zero
                                },
                                onDrag = { change, amount ->
                                    change.consume()
                                    dragOffset = (dragOffset ?: Offset.Zero) + amount
                                },
                                onDragEnd = {
                                    val current = dragOffset ?: Offset.Zero
                                    val centerX = baseX + current.x + buttonPx / 2f
                                    side = quickWindowSnapSide(centerX, containerWidthPx)
                                    yPercent = quickWindowClampYPercent(
                                        ((baseY + current.y) / containerHeightPx * 100f)
                                            .roundToInt()
                                    )
                                    dragOffset = null
                                    persist()
                                },
                                onDragCancel = { dragOffset = null }
                            )
                        }
                        .pressable(cornerRadius = 23.dp) {
                            expanded = true
                            persist()
                        }
                        .graphicsLayer { alpha = columnAlpha },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = s("快捷记录"),
                        tint = QingJiGreen,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
            }
        }
    }
}

/** 一颗悬浮快捷钮：之前的形态，圆角方钮+语义色浅底+Outlined 图标。 */
@Composable
private fun QuickActionButton(
    icon: ImageVector,
    color: Color,
    buttonSize: androidx.compose.ui.unit.Dp,
    iconSize: androidx.compose.ui.unit.Dp,
    label: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(buttonSize)
            .shadow(elevation = 4.dp, shape = RoundedCornerShape(15.dp))
            .clip(RoundedCornerShape(15.dp))
            .background(SurfaceFloating)
            .border(1.dp, OutlineVariantColor, RoundedCornerShape(15.dp))
            .pressable(cornerRadius = 15.dp) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(15.dp))
                .background(color.copy(alpha = 0.16f))
        )
        Box(
            modifier = Modifier.size(iconSize),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = color,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}
