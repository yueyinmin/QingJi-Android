package com.qingji.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.qingji.app.data.prefs.QuickActionIds
import com.qingji.app.ui.theme.MultiColor
import com.qingji.app.ui.theme.OutlineVariantColor
import com.qingji.app.ui.theme.SurfaceFloating
import com.qingji.app.ui.theme.pressable
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * ============================================================
 * 右侧悬浮快捷列：候选 = 「记一笔」全部记录入口，逐颗可选
 * ------------------------------------------------------------
 * 首页、进展、日记三个页面共用同一套，长得一样、行为一样。
 * 默认三颗：记录喝水 / 食物库 / 拍照识别（AI 管家已是首页主角区入口，
 * 默认不再重复放一颗，设置里可加回）；其余（语音、文字、扫码、
 * 打卡、睡眠、有氧、训练、体重、心情）在设置 → 首页布局 →
 * 快捷按钮显示单独页里逐个开关，选几颗画几颗。
 * 图标统一 Outlined 风格、同一尺寸、同一浅色底（语义色 16%），
 * 不用 emoji，避免一列里风格打架。
 * 选太多超过屏幕高度时整列可上下滚，最下面一颗始终够得着。
 * 页面滚动时整列变淡到 35% 不完全消失、仍可点，停稳恢复。
 *
 * 拖动与收起（2026-12-25/26 mulin 真机反馈后定）：
 * - 展开态长按任意一颗，整列可上下左右自由拖动（官方
 *   detectDragGesturesAfterLongPress，不手搓手势），松手停在原地；
 *   拖到左/右边缘松手，收成贴边竖条，不再是小球/小方块。
 *   竖条 2026-12-26 mulin 真机反馈太大了也太厚了、侧滑触发系统
 *   返回：可见条缩到 12x64dp 并离屏边留 6dp 缝（不齐边贴死），
 *   触摸区向内扩到 36dp 好点按，并给触摸区登记官方
 *   Modifier.systemGestureExclusion()——Android 官方给贴边元素
 *   的解法，把这块矩形从系统返回手势里排除（系统上限竖向
 *   200dp，本条 64dp 在限内），从竖条上向内滑展开不再被
 *   系统当返回；点按展开照常（点按本就保证送达）。
 * - 竖条点按或向内拖出恢复展开；沿边缘上下拖可换高度，拖动中
 *   接管后不再被自动逻辑收走。手动收起的竖条停稳不自动展开。
 * - 页面往下滑浏览时整列先飞向最近一侧边缘、再收成贴边竖条；
 *   滚动停稳约 0.7 秒后飞回浏览前的位置恢复展开（飞入飞出）。
 * - 收起/展开/飞入飞出全走官方动画：位置 animateFloatAsState
 *   spring，形态 AnimatedContent 缩放+淡入淡出，不手搓物理。
 * 位置以右下角为锚点记，收起/展开时竖条与整列中心对齐，不跳位；
 * 位置只记在页面状态里（rememberSaveable），不落盘。
 */

/** 一颗快捷按钮的定义：id 决定显隐，图标/颜色/文案/动作一套绑死。 */
private data class QuickActionItem(
    val id: String,
    val icon: ImageVector,
    val color: Color,
    val label: String,
    val onClick: () -> Unit
)

/**
 * 下滑浏览自动贴边：累计同向滚动超过阈值才触发，防手指抖动误收。
 * delta>0 内容上滚（往下滑看下面）；上滑不触发，停稳后恢复展开。
 */
internal fun quickActionShouldAutoDock(accumulatedDeltaPx: Float): Boolean =
    accumulatedDeltaPx > 48f

/** 自动贴边去最近一侧：整列中心在容器左半去左边，否则去右边。 */
internal fun quickActionNearestEdgeSide(
    anchorRightPx: Float,
    widthPx: Float,
    containerWidthPx: Float
): Int = if (anchorRightPx - widthPx / 2f < containerWidthPx / 2f) -1 else 1

/**
 * 手动拖贴边判定（松手时）：贴到边缘（间隙≤flushGap）直接收；
 * 或明显朝某侧拖（位移≥intent）且结束位置已靠边（间隙≤nearGap）也收。
 * 默认位置本就离右缘 16dp，只上下拖换高度、没朝边缘使劲时不误收。
 * 返回 -1 收左边、1 收右边、0 不收。
 */
internal fun quickActionDockSideOnRelease(
    startRightPx: Float,
    endRightPx: Float,
    widthPx: Float,
    containerWidthPx: Float,
    flushGapPx: Float,
    nearGapPx: Float,
    intentPx: Float
): Int {
    val leftGap = endRightPx - widthPx
    val rightGap = containerWidthPx - endRightPx
    val dx = endRightPx - startRightPx
    val dockLeft = leftGap <= flushGapPx || (leftGap <= nearGapPx && dx <= -intentPx)
    val dockRight = rightGap <= flushGapPx || (rightGap <= nearGapPx && dx >= intentPx)
    return when {
        dockLeft && dockRight -> if (leftGap <= rightGap) -1 else 1
        dockLeft -> -1
        dockRight -> 1
        else -> 0
    }
}

/** 锚点夹取：拖到任何方向都不出屏；容器比按钮还小时下限优先。 */
internal fun quickActionClampAnchor(value: Float, min: Float, max: Float): Float =
    value.coerceIn(min, max.coerceAtLeast(min))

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
    /** 页面内容滚动中：整列变淡让出内容，停稳后恢复（主人 2026-12-20 指定）。 */
    scrolling: Boolean = false,
    /** 页面滚动偏移（像素）：下滑自动贴边收竖条、停稳飞回展开；null 不启用。 */
    scrollOffsetPx: (() -> Int)? = null,
    /** 首页主角区右侧紧凑排：按钮收到 44dp（热区下限），不压水杯卡。 */
    compact: Boolean = false,
    /** 整列限高（dp）；首页传主角区高度，选太多在列内滚，不往下压卡片。 */
    maxColumnHeightDp: Int? = null,
    modifier: Modifier = Modifier
) {
    // 图标稍微放大（主人 2026-12-20 指定）：常规 50→56dp、图标 24→28dp；
    // 360dp 小屏 44→50dp、图标 21→24dp，仍给内容留出宽度。
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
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
    // 收起的贴边竖条：可见宽 12dp、高 64dp（2026-12-26 缩小，
    // 原 20x108 太大太厚）；触摸区向内扩到 36dp，贴边也好点按/
    // 拖出；可见条离屏边留 6dp 缝，不齐边贴死。紧凑排同比例略小。
    val tabVisibleWidth = if (compact) 10.dp else 12.dp
    val tabTouchWidth = if (compact) 32.dp else 36.dp
    val tabHeight = if (compact) 56.dp else 64.dp
    val tabEdgeGap = 6.dp
    // TASK-05：统一从 LocalAppSettings 取，不再单独订阅 SettingsStore。
    val settings = com.qingji.app.ui.LocalAppSettings.current
    // 设置 → 首页布局 → 快捷按钮显示：逐颗勾选，只画选中的；
    // 一颗都没选时整列不占位（连底部让位一起去掉）。
    val visible = settings.quickActionVisibleIds
    if (visible.isEmpty()) return
    // 悬浮底栏会盖住列的底部：默认位置让出 Dock 高度（60 + 底悬 10 +
    // 手势条 24 + 间距 4）才能让最下面一颗露在 Dock 上方；
    // 经典款底栏由页面 innerPadding 让位，默认只留 20dp。
    val bottomGap = if (!compact && settings.floatingBottomBar) 98.dp else 20.dp
    // 全部候选按 QuickActionIds.ALL 顺序排，默认三颗在最前；
    // 图标/颜色与记一笔面板同源（MultiColor 语义色），风格一致。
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
    // 选太多时整列限高可滚：上限留出状态栏与底栏，默认三颗远够不着上限、不受影响。
    val maxColumnHeight = (maxColumnHeightDp
        ?: (configuration.screenHeightDp - 220).coerceAtLeast(200)).dp

    // 收起态与位置锚点（右下角，像素）；NaN = 还没拖过，用默认右下位置。
    // dockedSide：竖条贴哪侧（-1 左 / 1 右，展开时记上次贴边侧给动画定向）；
    // autoDocked：下滑浏览自动收的（停稳飞回展开），手动收的不自动展开；
    // pendingAutoSide：已开始飞向边缘、还没收成竖条的自动贴边。
    var collapsed by rememberSaveable { mutableStateOf(false) }
    var dockedSide by rememberSaveable { mutableIntStateOf(1) }
    var autoDocked by rememberSaveable { mutableStateOf(false) }
    var pendingAutoSide by remember { mutableIntStateOf(0) }
    var anchorRightPx by rememberSaveable { mutableFloatStateOf(Float.NaN) }
    var anchorBottomPx by rememberSaveable { mutableFloatStateOf(Float.NaN) }
    // 自动贴边前的位置，停稳后飞回这里恢复展开。
    var preAutoRightPx by rememberSaveable { mutableFloatStateOf(Float.NaN) }
    var preAutoBottomPx by rememberSaveable { mutableFloatStateOf(Float.NaN) }
    var dragging by remember { mutableStateOf(false) }
    // 位置动画走官方 Animatable（2026-12-26 点击/拖动卡顿修复）：
    // 旧版锚点是 Compose state，拖动每个 move 事件写 state 触发
    // 整列重组（items 列表、全部按钮一起重跑），跟手发涩。现在
    // 拖动 snapTo、飞入飞出 animateTo，offset lambda 在布局阶段
    // 读 Animatable 值，只重排不重组。anchorRightPx/BottomPx 只作
    // rememberSaveable 位置镜像，落点时写一次，拖动中不写。
    val animRight = remember { Animatable(0f) }
    val animBottom = remember { Animatable(0f) }
    var anchorInit by rememberSaveable { mutableStateOf(false) }
    val flyScope = rememberCoroutineScope()
    var flyJob by remember { mutableStateOf<Job?>(null) }
    // 拖动目标累加器（非 state）：snapTo 协程落地前下一个 move
    // 事件也能在上一个目标上累加，不丢位移。
    val dragTarget = remember { FloatArray(2) { Float.NaN } }
    val tabInteractionSource = remember { MutableInteractionSource() }
    var dragStartRightPx by remember { mutableFloatStateOf(Float.NaN) }
    // 拖动松手时指针还在按钮范围内，clickable 可能补发一次点击：
    // 松手后 250ms 内的点击一律吞掉，免得拖完误触发记录入口/误展开。
    var suppressClickUntilMs by remember { mutableLongStateOf(0L) }
    fun clickSuppressed(): Boolean = System.currentTimeMillis() < suppressClickUntilMs
    // 滚动时整列淡到 35% 不完全消失、仍可点；开始飞向边缘收竖条后
    // 恢复不透明，飞出过程看得清；竖条本身不淡，贴边也找得到。
    val columnAlpha by animateFloatAsState(
        targetValue = if (scrolling && !collapsed && pendingAutoSide == 0) 0.35f else 1f,
        animationSpec = tween(durationMillis = 150),
        label = "quickActionAlpha"
    )

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val containerWidthPx = with(density) { maxWidth.toPx() }
        val containerHeightPx = with(density) { maxHeight.toPx() }
        val marginPx = with(density) { 8.dp.toPx() }
        val insetPx = with(density) { 16.dp.toPx() }
        val buttonSizePx = with(density) { buttonSize.toPx() }
        val tabTouchWidthPx = with(density) { tabTouchWidth.toPx() }
        val tabHeightPx = with(density) { tabHeight.toPx() }
        val tabEdgeGapPx = with(density) { tabEdgeGap.toPx() }
        val spacingPx = with(density) { 8.dp.toPx() }
        val columnHeightPx = minOf(
            items.size * buttonSizePx + (items.size - 1).coerceAtLeast(0) * spacingPx,
            with(density) { maxColumnHeight.toPx() }
        )
        val currentWidthPx = if (collapsed) tabTouchWidthPx else buttonSizePx
        val currentHeightPx = if (collapsed) tabHeightPx else columnHeightPx
        val defaultAnchorRightPx = containerWidthPx - insetPx
        val defaultAnchorBottomPx = containerHeightPx - with(density) { bottomGap.toPx() }
        fun currentAnchorRightPx(): Float =
            if (!dragTarget[0].isNaN()) dragTarget[0] else animRight.value
        fun currentAnchorBottomPx(): Float =
            if (!dragTarget[1].isNaN()) dragTarget[1] else animBottom.value
        // 飞向目标锚点：官方 Animatable.animateTo spring（刚度 900，
        // 旧 StiffnessMediumLow=400 飞得拖沓像卡）。竖条目标离边
        // 留 6dp 缝，展开列目标由调用方夹在屏内。
        fun flyTo(rightPx: Float, bottomPx: Float) {
            dragTarget[0] = rightPx
            dragTarget[1] = bottomPx
            anchorRightPx = rightPx
            anchorBottomPx = bottomPx
            flyJob?.cancel()
            flyJob = flyScope.launch {
                launch {
                    animRight.animateTo(
                        rightPx, spring(dampingRatio = 0.85f, stiffness = 900f)
                    )
                }
                animBottom.animateTo(
                    bottomPx, spring(dampingRatio = 0.85f, stiffness = 900f)
                )
            }
        }
        // 首帧把 Animatable 放到保存位置/默认右下（收起态放贴边位），
        // 之后容器尺寸变化时夹回屏内；只 snap 不动画，不闪位。
        LaunchedEffect(containerWidthPx, containerHeightPx) {
            if (containerWidthPx <= 0f || containerHeightPx <= 0f) {
                return@LaunchedEffect
            }
            if (!anchorInit) {
                val initRight = when {
                    collapsed && dockedSide < 0 -> tabTouchWidthPx + tabEdgeGapPx
                    collapsed -> containerWidthPx - tabEdgeGapPx
                    anchorRightPx.isNaN() -> defaultAnchorRightPx
                    else -> quickActionClampAnchor(
                        anchorRightPx, currentWidthPx + marginPx,
                        containerWidthPx - marginPx
                    )
                }
                val initBottom = quickActionClampAnchor(
                    if (anchorBottomPx.isNaN()) defaultAnchorBottomPx
                    else anchorBottomPx,
                    currentHeightPx + marginPx, containerHeightPx - marginPx
                )
                dragTarget[0] = initRight
                dragTarget[1] = initBottom
                animRight.snapTo(initRight)
                animBottom.snapTo(initBottom)
                anchorInit = true
            } else if (animRight.value > containerWidthPx ||
                animBottom.value > containerHeightPx
            ) {
                val clampedRight = quickActionClampAnchor(
                    animRight.value, currentWidthPx + marginPx,
                    containerWidthPx - marginPx
                )
                val clampedBottom = quickActionClampAnchor(
                    animBottom.value, currentHeightPx + marginPx,
                    containerHeightPx - marginPx
                )
                dragTarget[0] = clampedRight
                dragTarget[1] = clampedBottom
                animRight.snapTo(clampedRight)
                animBottom.snapTo(clampedBottom)
            }
        }

        // 收成贴边竖条：竖条中心对齐整列中心，收起不上下跳。
        fun dockToEdge(side: Int, auto: Boolean) {
            val centerBottomPx = currentAnchorBottomPx() - columnHeightPx / 2f
            collapsed = true
            dockedSide = side
            autoDocked = auto
            pendingAutoSide = 0
            if (!auto) { preAutoRightPx = Float.NaN; preAutoBottomPx = Float.NaN }
            flyTo(
                if (side < 0) tabTouchWidthPx + tabEdgeGapPx
                else containerWidthPx - tabEdgeGapPx,
                quickActionClampAnchor(
                    centerBottomPx + tabHeightPx / 2f,
                    tabHeightPx + marginPx, containerHeightPx - marginPx
                )
            )
        }
        // 竖条点按/向内拖出：在贴的那侧展开，整列中心对齐竖条中心，
        // spring 从边缘滑入。用户主动展开后自动逻辑不再接管。
        fun expandAtEdge() {
            val side = dockedSide
            val centerBottomPx = currentAnchorBottomPx() - tabHeightPx / 2f
            dragging = false
            collapsed = false
            autoDocked = false
            pendingAutoSide = 0
            preAutoRightPx = Float.NaN
            preAutoBottomPx = Float.NaN
            flyTo(
                if (side < 0) buttonSizePx + insetPx else containerWidthPx - insetPx,
                quickActionClampAnchor(
                    centerBottomPx + columnHeightPx / 2f,
                    columnHeightPx + marginPx, containerHeightPx - marginPx
                )
            )
        }
        // 自动贴边停稳/回顶：飞回浏览前的位置恢复展开。
        fun restoreFromAuto() {
            collapsed = false
            autoDocked = false
            pendingAutoSide = 0
            flyTo(
                if (preAutoRightPx.isNaN()) defaultAnchorRightPx else preAutoRightPx,
                if (preAutoBottomPx.isNaN()) defaultAnchorBottomPx else preAutoBottomPx
            )
            preAutoRightPx = Float.NaN
            preAutoBottomPx = Float.NaN
        }
        // 下滑浏览：先飞向最近一侧边缘（整列形态），到位后再收竖条。
        fun startAutoDock() {
            if (collapsed || pendingAutoSide != 0 || dragging) return
            val baseRightPx = currentAnchorRightPx()
            val baseBottomPx = currentAnchorBottomPx()
            preAutoRightPx = baseRightPx
            preAutoBottomPx = baseBottomPx
            val side = quickActionNearestEdgeSide(baseRightPx, buttonSizePx, containerWidthPx)
            dockedSide = side
            pendingAutoSide = side
            flyTo(
                if (side < 0) buttonSizePx + marginPx else containerWidthPx - marginPx,
                baseBottomPx
            )
        }

        val scrollingState = rememberUpdatedState(scrolling)
        val draggingState = rememberUpdatedState(dragging)
        val collapsedState = rememberUpdatedState(collapsed)
        val pendingState = rememberUpdatedState(pendingAutoSide)
        val autoDockedState = rememberUpdatedState(autoDocked)
        // 下滑累计超阈值自动贴边；回顶立即恢复。手动收的竖条不受影响。
        val scrollOffsetState = rememberUpdatedState(scrollOffsetPx)
        LaunchedEffect(containerWidthPx, containerHeightPx) {
            var last: Int? = null
            var accumulated = 0f
            snapshotFlow { scrollOffsetState.value?.invoke() }.collect { offset ->
                if (offset == null) { last = null; accumulated = 0f; return@collect }
                val prev = last
                last = offset
                if (prev == null || draggingState.value) return@collect
                val delta = (offset - prev).toFloat()
                // 换向清零累计，只认持续同向滚动
                if ((delta > 0 && accumulated < 0) || (delta < 0 && accumulated > 0)) {
                    accumulated = 0f
                }
                accumulated += delta
                if (quickActionShouldAutoDock(accumulated)) {
                    accumulated = 0f
                    if (!collapsedState.value && pendingState.value == 0) startAutoDock()
                }
                if (offset <= 0 && (autoDockedState.value || pendingState.value != 0)) {
                    accumulated = 0f
                    restoreFromAuto()
                }
            }
        }
        // 飞向边缘约 340ms 后收成竖条；这期间已停稳就直接飞回，不白收一次。
        LaunchedEffect(pendingAutoSide) {
            if (pendingAutoSide != 0) {
                delay(340L)
                if (pendingAutoSide != 0) {
                    if (scrollingState.value) dockToEdge(pendingAutoSide, auto = true)
                    else restoreFromAuto()
                }
            }
        }
        // 自动收的竖条：滚动停稳约 0.7 秒后飞回原位展开；
        // 停稳前又开始滚则取消这次恢复，继续贴边。
        LaunchedEffect(scrolling, autoDocked) {
            if (!scrolling && autoDocked) {
                delay(700L)
                if (autoDocked && !scrollingState.value) restoreFromAuto()
            }
        }

        // 上下左右自由拖：位移累加到拖动目标、snapTo 跟手，只在
        // 屏边夹取；不写 Compose state，拖动中整列不重组。
        fun moveBy(amount: androidx.compose.ui.geometry.Offset) {
            val targetRight = quickActionClampAnchor(
                currentAnchorRightPx() + amount.x,
                currentWidthPx + marginPx, containerWidthPx - marginPx
            )
            val targetBottom = quickActionClampAnchor(
                currentAnchorBottomPx() + amount.y,
                currentHeightPx + marginPx, containerHeightPx - marginPx
            )
            dragTarget[0] = targetRight
            dragTarget[1] = targetBottom
            flyScope.launch {
                animRight.snapTo(targetRight)
                animBottom.snapTo(targetBottom)
            }
        }
        fun onExpandedDragStart() {
            // 抓住正在飞出/待恢复的整列即接管：取消自动贴边，
            // 锚点同步到当前展示位置，拖动不跳位。
            if (pendingAutoSide != 0) {
                pendingAutoSide = 0
                autoDocked = false
                preAutoRightPx = Float.NaN
                preAutoBottomPx = Float.NaN
            }
            flyJob?.cancel()
            dragTarget[0] = animRight.value
            dragTarget[1] = animBottom.value
            dragStartRightPx = animRight.value
            dragging = true
        }
        fun onExpandedDragFinished() {
            dragging = false
            anchorRightPx = currentAnchorRightPx()
            anchorBottomPx = currentAnchorBottomPx()
            suppressClickUntilMs = System.currentTimeMillis() + 250L
            // 拖到左/右边缘松手收成贴边竖条；没贴边停原地。
            val side = quickActionDockSideOnRelease(
                startRightPx = dragStartRightPx,
                endRightPx = currentAnchorRightPx(),
                widthPx = buttonSizePx,
                containerWidthPx = containerWidthPx,
                flushGapPx = with(density) { 12.dp.toPx() },
                nearGapPx = with(density) { 32.dp.toPx() },
                intentPx = with(density) { 24.dp.toPx() }
            )
            if (side != 0) dockToEdge(side, auto = false)
        }

        Box(
            modifier = Modifier
                .offset {
                    IntOffset(
                        (animRight.value - currentWidthPx).roundToInt(),
                        (animBottom.value - currentHeightPx).roundToInt()
                    )
                }
                .graphicsLayer {
                    alpha = columnAlpha
                    val scale = if (dragging) 1.04f else 1f
                    scaleX = scale
                    scaleY = scale
                }
        ) {
            // 形态切换官方动画：朝贴边侧中心缩放+淡入淡出，
            // 尺寸直接到位（位置由上面的 spring 负责飞入飞出）。
            val origin = TransformOrigin(if (dockedSide < 0) 0f else 1f, 0.5f)
            AnimatedContent(
                targetState = collapsed,
                transitionSpec = {
                    (fadeIn(tween(durationMillis = 140)) + scaleIn(
                        animationSpec = spring(
                            dampingRatio = 0.85f, stiffness = 2500f
                        ),
                        initialScale = 0.55f,
                        transformOrigin = origin
                    )) togetherWith (fadeOut(tween(durationMillis = 100)) + scaleOut(
                        animationSpec = tween(durationMillis = 120),
                        targetScale = 0.55f,
                        transformOrigin = origin
                    )) using SizeTransform(clip = false) { _, _ -> snap() }
                },
                contentAlignment = if (dockedSide < 0) {
                    Alignment.CenterStart
                } else {
                    Alignment.CenterEnd
                },
                label = "quickActionCollapse"
            ) { isCollapsed ->
                if (isCollapsed) {
                    // 贴边竖条：可见条离边 6dp、触摸区向内扩；点按
                    // 展开，向内拖出展开，沿边缘上下拖换高度。四角
                    // 全圆角细条，不再是齐边厚板。
                    val tabShape = RoundedCornerShape(6.dp)
                    Box(
                        modifier = Modifier
                            .size(width = tabTouchWidth, height = tabHeight)
                            // 官方解法：把竖条触摸区从系统返回手势
                            // 里排除，从条上向内滑不再触发系统返回
                            // （竖向 64dp 在系统 200dp 上限内）。
                            .systemGestureExclusion()
                            .pointerInput(containerWidthPx, containerHeightPx, dockedSide, items.size) {
                                var inwardTotalPx = 0f
                                var expandedByDrag = false
                                detectDragGestures(
                                    onDragStart = {
                                        inwardTotalPx = 0f
                                        expandedByDrag = false
                                        // 用户碰了竖条即接管：自动收的也转手动，
                                        // 停稳不再飞走。
                                        if (autoDocked) {
                                            autoDocked = false
                                            preAutoRightPx = Float.NaN
                                            preAutoBottomPx = Float.NaN
                                        }
                                        flyJob?.cancel()
                                        dragTarget[0] = animRight.value
                                        dragTarget[1] = animBottom.value
                                        dragging = true
                                    },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        if (!expandedByDrag) {
                                            inwardTotalPx += if (dockedSide < 0) {
                                                amount.x
                                            } else {
                                                -amount.x
                                            }
                                            val targetBottom = quickActionClampAnchor(
                                                currentAnchorBottomPx() + amount.y,
                                                tabHeightPx + marginPx,
                                                containerHeightPx - marginPx
                                            )
                                            dragTarget[1] = targetBottom
                                            flyScope.launch {
                                                animBottom.snapTo(targetBottom)
                                            }
                                            if (inwardTotalPx > 16.dp.toPx()) {
                                                expandedByDrag = true
                                                suppressClickUntilMs =
                                                    System.currentTimeMillis() + 250L
                                                expandAtEdge()
                                            }
                                        }
                                    },
                                    onDragEnd = {
                                        dragging = false
                                        anchorBottomPx = currentAnchorBottomPx()
                                        suppressClickUntilMs =
                                            System.currentTimeMillis() + 250L
                                    },
                                    onDragCancel = {
                                        dragging = false
                                        anchorBottomPx = currentAnchorBottomPx()
                                        suppressClickUntilMs =
                                            System.currentTimeMillis() + 250L
                                    }
                                )
                            }
                            .clickable(
                                interactionSource = tabInteractionSource,
                                indication = null
                            ) {
                                if (!clickSuppressed()) expandAtEdge()
                            },
                        contentAlignment = if (dockedSide < 0) {
                            Alignment.CenterStart
                        } else {
                            Alignment.CenterEnd
                        }
                    ) {
                        Box(
                            modifier = Modifier
                                .width(tabVisibleWidth)
                                .height(tabHeight)
                                .shadow(elevation = 3.dp, shape = tabShape)
                                .clip(tabShape)
                                .background(SurfaceFloating)
                                .border(1.dp, OutlineVariantColor, tabShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Add,
                                contentDescription = com.qingji.app.ui.i18n.s("展开快捷按钮"),
                                tint = MultiColor.QuickCamera,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .heightIn(max = maxColumnHeight)
                            // 只有选太多超高时才内滚；默认三颗不挂滚动，
                            // 免得内滚和长按拖整列抢竖向手势。
                            .then(
                                if (items.size * buttonSizePx +
                                    (items.size - 1).coerceAtLeast(0) * spacingPx >
                                    with(density) { maxColumnHeight.toPx() }
                                ) {
                                    Modifier.qingJiVerticalScrollWithEdgeFade()
                                } else {
                                    Modifier
                                }
                            ),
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
                                // 长按任意一颗拖整列：上下左右自由移动，
                                // 拖到边缘松手收竖条，没贴边停原地。
                                dragModifier = Modifier.pointerInput(
                                    containerWidthPx, containerHeightPx, items.size
                                ) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            haptics.performHapticFeedback(
                                                HapticFeedbackType.LongPress
                                            )
                                            onExpandedDragStart()
                                        },
                                        onDrag = { change, amount ->
                                            change.consume()
                                            moveBy(amount)
                                        },
                                        onDragEnd = { onExpandedDragFinished() },
                                        onDragCancel = { onExpandedDragFinished() }
                                    )
                                },
                                onClick = { if (!clickSuppressed()) item.onClick() }
                            )
                        }
                    }
                }
            }
        }
    }
}
/**
 * 一颗圆形快捷按钮。
 *
 * 三层结构，每层的尺寸来源都只有一处：
 *   ① 外层 52dp 白圆 —— 点击区域就是整颗，和以前完全一样
 *   ② 中层 fillMaxSize 的浅色底（16% 透明度）
 *   ③ 内层 24dp 绘制框 + Alignment.Center，图标填满这个框
 */
@Composable
private fun QuickActionButton(
    icon: ImageVector,
    color: Color,
    buttonSize: androidx.compose.ui.unit.Dp,
    iconSize: androidx.compose.ui.unit.Dp,
    label: String,
    dragModifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(buttonSize)
            .shadow(elevation = 4.dp, shape = RoundedCornerShape(15.dp))
            .clip(RoundedCornerShape(15.dp))
            .background(SurfaceFloating)
            .border(1.dp, OutlineVariantColor, RoundedCornerShape(15.dp))
            .then(dragModifier)
            .pressable(cornerRadius = 15.dp) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        // 浅色底跟着外层走，不再重复写 52dp
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(15.dp))
                .background(color.copy(alpha = 0.16f))
        )
        // 固定绘制框：四个图标共用同一个尺寸和同一个对齐方式，
        // 剩下能造成"看起来歪"的只剩图标自己的形状，不会再有布局因素
        Box(
            modifier = Modifier.size(iconSize),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = color,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
