package com.qingji.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.anchoredDraggable
import androidx.compose.foundation.gestures.animateTo
import androidx.compose.foundation.gestures.snapTo
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.data.prefs.QuickActionIds
import com.qingji.app.data.prefs.SettingsStore
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.MultiColor
import com.qingji.app.ui.theme.OutlineVariantColor
import com.qingji.app.ui.theme.SurfaceFloating
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.pressable
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * v1.5.7 悬浮菜单 B 版：底栏不动，右下快捷列改系统智能侧边栏式小窗。
 *
 * 选型（报告存目标 files/floating-menu-b-selection.md）：成熟方案是
 * Compose 官方 anchoredDraggable（M3 抽屉同款引擎，吸附/甩动/回弹
 * 官方状态机管，BOM 2024.12 已含稳定版，零新依赖）；第三方悬浮窗库
 * 全是 View 时代跨应用 overlay 库（EasyFloat/EnFloatingView/FloatWindow
 * 停更、要套壳桥接），Compose 原生新库体量太小，都不如官方引擎。
 * 长按拖窗换位用官方 detectDragGesturesAfterLongPress + spring 吸边，
 * 自己写的只有「松手吸哪边」判断，不手搓动画曲线。
 *
 * 形态照录屏：贴边细把手（可见约 8dp、热区 48dp）、展开是悬浮圆角
 * 面板（宽约屏宽 42%、高随颗数自适应封顶屏高 62% 内滚、2 列图标
 * 网格带小字标签、无遮罩压暗）、约 200ms 干脆落位带淡入。
 * 长按把手/面板头拖动换位，松手吸最近边并收起；位置与展开态存
 * DataStore，重启/切页保持。快捷项数据与点击回调与旧竖列完全一致。
 */

private data class QuickActionItem(
    val id: String,
    val icon: ImageVector,
    val color: Color,
    val label: String,
    val onClick: () -> Unit
)

private enum class QuickWindowState { Collapsed, Expanded }

/** 松手吸边：面板中心在左半屏吸左、右半屏吸右。 */
internal fun quickWindowSnapSide(centerX: Float, containerWidth: Float): String =
    if (centerX < containerWidth / 2f) "left" else "right"

/**
 * 下滑浏览收起、上滑唤出（mulin 2026-12-25）：累计同向滚动超过阈值才切换，
 * 防手指抖动反复闪。delta>0 内容上滚（往下滑看下面）收起，delta<0 唤出。
 * 动画走官方 AnimatedVisibility + spring 位移淡入淡出，不手搓曲线。
 */
internal fun quickWindowNextHidden(hidden: Boolean, accumulatedDeltaPx: Float): Boolean = when {
    accumulatedDeltaPx > 48f -> true
    accumulatedDeltaPx < -48f -> false
    else -> hidden
}

/** 纵向位置百分比夹取：避开状态栏与底栏 Dock。 */
internal fun quickWindowClampYPercent(percent: Int): Int = percent.coerceIn(8, 78)

@OptIn(ExperimentalFoundationApi::class)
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
    /** 页面滚动中：把手淡到 35% 让出内容，展开态不淡。 */
    scrolling: Boolean = false,
    /** 页面滚动偏移（像素）：下滑收起小窗、上滑唤出；null 不启用。 */
    scrollOffsetPx: (() -> Int)? = null,
    /** 旧紧凑排参数保留兼容调用方，小窗形态不再区分。 */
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

    val items = listOf(
        QuickActionItem(QuickActionIds.WATER, Icons.Outlined.WaterDrop,
            MultiColor.QuickWater, com.qingji.app.ui.i18n.s("记录喝水"), onWater),
        QuickActionItem(QuickActionIds.FOOD_LIBRARY, Icons.AutoMirrored.Outlined.MenuBook,
            MultiColor.QuickBook, com.qingji.app.ui.i18n.s("食物库"), onOpenFoodLibrary),
        QuickActionItem(QuickActionIds.PHOTO, Icons.Outlined.PhotoCamera,
            MultiColor.QuickCamera, com.qingji.app.ui.i18n.s("拍照识别"), onPhoto),
        QuickActionItem(QuickActionIds.AI_CHAT, Icons.Outlined.SmartToy,
            MultiColor.TextAi, com.qingji.app.ui.i18n.s("AI 管家"), onOpenAiChat),
        QuickActionItem(QuickActionIds.VOICE, Icons.Outlined.Mic,
            MultiColor.Voice, com.qingji.app.ui.i18n.s("语音输入"), onVoice),
        QuickActionItem(QuickActionIds.TEXT, Icons.Outlined.EditNote,
            MultiColor.TextAi, com.qingji.app.ui.i18n.s("文字录入"), onTextAi),
        QuickActionItem(QuickActionIds.BARCODE, Icons.Outlined.QrCode,
            MultiColor.Barcode, com.qingji.app.ui.i18n.s("扫条形码"), onBarcode),
        QuickActionItem(QuickActionIds.CHECKIN, Icons.Outlined.TaskAlt,
            MultiColor.QuickWeight, com.qingji.app.ui.i18n.s("每日打卡"), onCheckin),
        QuickActionItem(QuickActionIds.SLEEP, Icons.Outlined.Bedtime,
            MultiColor.FastingText, com.qingji.app.ui.i18n.s("睡眠记录"), onSleep),
        QuickActionItem(QuickActionIds.AEROBIC, Icons.Outlined.DirectionsWalk,
            MultiColor.QuickWater, com.qingji.app.ui.i18n.s("记录有氧"), onAerobic),
        QuickActionItem(QuickActionIds.TRAINING, Icons.Outlined.FitnessCenter,
            MultiColor.Exercise, com.qingji.app.ui.i18n.s("开始训练"), onStartTraining),
        QuickActionItem(QuickActionIds.WEIGHT, Icons.Outlined.MonitorWeight,
            MultiColor.QuickWeight, com.qingji.app.ui.i18n.s("记录体重"), onWeight),
        QuickActionItem(QuickActionIds.MOOD, Icons.Outlined.Mood,
            MultiColor.Breakfast, com.qingji.app.ui.i18n.s("记录心情"), onMood)
    ).filter { it.id in visible }

    var side by remember { mutableStateOf(settings.floatingQuickSide) }
    var yPercent by remember { mutableStateOf(settings.floatingQuickYPercent) }
    var expanded by remember { mutableStateOf(settings.floatingQuickExpanded) }
    // 长按拖窗中的自由位移（像素）；null = 没在拖
    var dragOffset by remember { mutableStateOf<androidx.compose.ui.geometry.Offset?>(null) }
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
            // 换向清零累计，只认持续同向滚动
            if ((delta > 0 && accumulated < 0) || (delta < 0 && accumulated > 0)) accumulated = 0f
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

    val handleAlpha by animateFloatAsState(
        targetValue = if (scrolling && !expanded) 0.35f else 1f,
        animationSpec = tween(220),
        label = "quickWindowHandleAlpha"
    )

    BoxWithConstraints(modifier = modifier.fillMaxSize().imePadding()) {
        val containerWidthPx = with(density) { maxWidth.toPx() }
        val containerHeightPx = with(density) { maxHeight.toPx() }
        val panelWidthDp = (maxWidth.value * 0.42f).coerceIn(150f, 184f).dp
        val panelWidthPx = with(density) { panelWidthDp.toPx() }
        val handleVisiblePx = with(density) { 18.dp.toPx() }
        val edgeMarginPx = with(density) { 8.dp.toPx() }
        val collapsedOffset = if (side == "right") {
            panelWidthPx - handleVisiblePx + edgeMarginPx
        } else {
            -(panelWidthPx - handleVisiblePx + edgeMarginPx)
        }
        val anchors = remember(collapsedOffset) {
            DraggableAnchors<QuickWindowState> {
                QuickWindowState.Expanded at 0f
                QuickWindowState.Collapsed at collapsedOffset
            }
        }
        val windowState = remember {
            AnchoredDraggableState<QuickWindowState>(
                initialValue = if (expanded) QuickWindowState.Expanded
                    else QuickWindowState.Collapsed,
                anchors = anchors,
                positionalThreshold = { distance: Float -> distance * 0.4f },
                velocityThreshold = { 400f },
                snapAnimationSpec = spring<Float>(
                    dampingRatio = 0.9f,
                    stiffness = Spring.StiffnessMedium
                ),
                decayAnimationSpec = exponentialDecay<Float>(),
                confirmValueChange = { true }
            )
        }
        windowState.updateAnchors(anchors)
        LaunchedEffect(windowState.currentValue) {
            val nowExpanded = windowState.currentValue == QuickWindowState.Expanded
            if (nowExpanded != expanded) {
                expanded = nowExpanded
                persist()
            }
        }

        fun setExpanded(target: Boolean) {
            scope.launch {
                windowState.animateTo(
                    if (target) QuickWindowState.Expanded else QuickWindowState.Collapsed
                )
            }
        }

        // 展开时点面板外收起（无遮罩压暗，透明层只接点击）
        if (expanded && dragOffset == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember {
                            androidx.compose.foundation.interaction.MutableInteractionSource()
                        },
                        indication = null
                    ) { setExpanded(false) }
            )
        }

        val rows = (items.size + 1) / 2
        val panelHeightDp = (rows * 78 + 54).dp
            .coerceAtMost((maxHeight.value * 0.62f).dp)
        val baseX = if (side == "right") {
            containerWidthPx - panelWidthPx - edgeMarginPx
        } else {
            edgeMarginPx
        }
        val baseY = containerHeightPx * yPercent / 100f
        val drag = dragOffset

        AnimatedVisibility(
            visible = !scrollHidden || expanded || dragOffset != null,
            enter = slideInHorizontally(
                animationSpec = spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMedium)
            ) { if (side == "right") it else -it } + fadeIn(),
            exit = slideOutHorizontally(
                animationSpec = spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMedium)
            ) { if (side == "right") it else -it } + fadeOut()
        ) {
        Box(
            modifier = Modifier
                .offset {
                    IntOffset(
                        (baseX + (drag?.x ?: 0f)).roundToInt(),
                        (baseY + (drag?.y ?: 0f))
                            .coerceIn(0f, (containerHeightPx - 120f).coerceAtLeast(0f))
                            .roundToInt()
                    )
                }
                .width(panelWidthDp)
                .heightIn(max = panelHeightDp)
                .anchoredDraggable(windowState, Orientation.Horizontal)
                .graphicsLayer {
                    translationX = if (drag != null) 0f else windowState.requireOffset()
                    val fraction = if (collapsedOffset == 0f) 1f else {
                        1f - (windowState.requireOffset() / collapsedOffset)
                            .coerceIn(0f, 1f)
                    }
                    alpha = if (drag != null) 1f else 0.35f + 0.65f * fraction
                    val scale = if (drag != null) 1.04f else 1f
                    scaleX = scale
                    scaleY = scale
                }
                .shadow(10.dp, RoundedCornerShape(24.dp))
                .clip(RoundedCornerShape(24.dp))
                .background(SurfaceFloating)
                .border(1.dp, OutlineVariantColor, RoundedCornerShape(24.dp))
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                // 面板头：标题 + 长按拖动提示区
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerInput(side, yPercent) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = {
                                    haptics.performHapticFeedback(
                                        HapticFeedbackType.LongPress
                                    )
                                    dragOffset = androidx.compose.ui.geometry.Offset.Zero
                                },
                                onDrag = { change, amount ->
                                    change.consume()
                                    dragOffset = (dragOffset
                                        ?: androidx.compose.ui.geometry.Offset.Zero) + amount
                                },
                                onDragEnd = {
                                    val current = dragOffset
                                        ?: androidx.compose.ui.geometry.Offset.Zero
                                    val centerX = baseX + current.x + panelWidthPx / 2f
                                    side = quickWindowSnapSide(centerX, containerWidthPx)
                                    yPercent = quickWindowClampYPercent(
                                        ((baseY + current.y) / containerHeightPx * 100f)
                                            .roundToInt()
                                    )
                                    dragOffset = null
                                    expanded = false
                                    scope.launch {
                                        windowState.snapTo(QuickWindowState.Collapsed)
                                    }
                                    persist()
                                },
                                onDragCancel = { dragOffset = null }
                            )
                        }
                        .padding(vertical = 4.dp)
                ) {
                    Text(
                        text = s("快捷记录"),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "⠿",
                        fontSize = 14.sp,
                        color = TextSecondary
                    )
                }
                Spacer(Modifier.height(8.dp))
                Column(
                    modifier = Modifier
                        .heightIn(max = panelHeightDp - 54.dp)
                        .qingJiVerticalScrollWithEdgeFade(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items.chunked(2).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            rowItems.forEach { item ->
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(16.dp))
                                        .pressable(cornerRadius = 16.dp) {
                                            item.onClick()
                                            setExpanded(false)
                                        }
                                        .padding(vertical = 10.dp, horizontal = 2.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(46.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(item.color.copy(alpha = 0.16f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = item.icon,
                                            contentDescription = item.label,
                                            tint = item.color,
                                            modifier = Modifier.size(26.dp)
                                        )
                                    }
                                    Spacer(Modifier.height(5.dp))
                                    Text(
                                        text = item.label,
                                        fontSize = 11.sp,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                            if (rowItems.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }

            // 贴边把手：细 pill + 箭头，热区 48dp；点按开合，长按同样可拖
            Box(
                modifier = Modifier
                    .align(
                        if (side == "right") Alignment.CenterStart
                        else Alignment.CenterEnd
                    )
                    .width(48.dp)
                    .height(88.dp)
                    .graphicsLayer { alpha = handleAlpha }
                    .pointerInput(side, yPercent, expanded) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                dragOffset = androidx.compose.ui.geometry.Offset.Zero
                            },
                            onDrag = { change, amount ->
                                change.consume()
                                dragOffset = (dragOffset
                                    ?: androidx.compose.ui.geometry.Offset.Zero) + amount
                            },
                            onDragEnd = {
                                val current = dragOffset
                                    ?: androidx.compose.ui.geometry.Offset.Zero
                                val centerX = baseX + current.x + panelWidthPx / 2f
                                side = quickWindowSnapSide(centerX, containerWidthPx)
                                yPercent = quickWindowClampYPercent(
                                    ((baseY + current.y) / containerHeightPx * 100f)
                                        .roundToInt()
                                )
                                dragOffset = null
                                expanded = false
                                scope.launch {
                                    windowState.snapTo(QuickWindowState.Collapsed)
                                }
                                persist()
                            },
                            onDragCancel = { dragOffset = null }
                        )
                    }
                    .clickable(
                        interactionSource = remember {
                            androidx.compose.foundation.interaction.MutableInteractionSource()
                        },
                        indication = null
                    ) { setExpanded(!expanded) },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(8.dp)
                        .height(52.dp)
                        .clip(RoundedCornerShape(50))
                        .background(TextSecondary.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (side == "right") {
                            if (expanded) "›" else "‹"
                        } else {
                            if (expanded) "‹" else "›"
                        },
                        fontSize = 10.sp,
                        color = Color.White
                    )
                }
            }
        }
        }
    }
}
