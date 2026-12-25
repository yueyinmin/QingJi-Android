package com.qingji.app.ui.components
import com.qingji.app.ui.i18n.s

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.anchoredDraggable
import androidx.compose.foundation.gestures.animateTo
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.DeleteActionBg
import com.qingji.app.ui.theme.DeleteActionIcon
import com.qingji.app.ui.theme.DeleteActionText
import com.qingji.app.ui.theme.Dimens

/**
 * 滑动删除锚点。只有两个固定状态，禁止多级半开。
 */
enum class FoodSwipeState {
    Settled,   // 0dp，默认，删除区不可见
    Revealed   // -actionWidth，删除区完全露出
}

/**
 * ============================================================
 * 左滑删除引擎（QJ-FOOD-LOG-SWIPE-ENGINE-V4）
 * ------------------------------------------------------------
 * 核心变化（相对 V2/V3 手写 pointerInput）：
 *   1. 位移引擎换成 Compose Foundation 的 AnchoredDraggable：
 *      方向锁定/触摸斜率/速度吸附/snap 全部交给框架，不再自己逐帧算 dx。
 *   2. 两个固定锚点 Settled(0) / Revealed(-actionWidth)，无半开态。
 *   3. 位移在 graphicsLayer 的绘制 lambda 里读 state.offset —— 不触发重组、
 *      不改测量宽度；食物名/图标/营养信息不被压缩。
 *   4. 唯一业务状态在父级 expandedFoodLogId；本组件只保留锚点 state 的
 *      currentValue 作为临时位移态，不再有独立长期展开布尔态。
 *
 * 交互：左滑露出删除区、右滑收回；展开后点删除区回调 onDelete。
 *
 * 兼容性红线：
 *   - softStyle=false / 非受控（CustomFoodLibraryScreen）行为保持旧版：
 *     112dp 宽、高饱和红、内部锚点自管。
 *   - isRevealed != null 时为受控模式，父级 ID 是唯一业务状态源。
 * ============================================================
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SwipeToRevealDelete(
    modifier: Modifier = Modifier,
    onDelete: () -> Unit,
    /** 父级统一控制的展开状态；null = 非受控（锚点 state 自管） */
    isRevealed: Boolean? = null,
    /** 请求展开/关闭；受控模式下由父级更新状态 */
    onRevealChanged: ((Boolean) -> Unit)? = null,
    /** 柔和纸感样式（首页餐食条目用）；false 保持旧版高饱和红 */
    softStyle: Boolean = false,
    /** 删除区域圆角；soft 模式建议传 Dimens.ItemCorner */
    cornerRadius: Dp = Dimens.CardCorner,
    /**
     * 容器与内容底色。默认 CardWhite（首页/餐详情的内层行卡）；
     * 嵌在 SectionCard 里的扁平行（如运动消耗明细）传 Transparent，
     * 否则半透明 CardWhite 叠在卡面上会成一条更实的行带、破坏原行距观感。
     */
    backgroundColor: Color = CardWhite,
    /** 删除胶囊圆角；默认 16dp，行卡圆角不同时传行卡圆角对齐 */
    actionCornerRadius: Dp = 16.dp,
    /** 删除胶囊上下内缩；默认 4dp，传 0dp 时胶囊高度与行高完全一致 */
    actionVerticalInset: Dp = 4.dp,
    content: @Composable () -> Unit
) {
    val density = LocalDensity.current
    // soft 84dp（工单建议 72~84 取上限，删除按钮要一眼看清），旧样式保持 112dp
    val actionWidth = if (softStyle) 84.dp else 112.dp
    val maxSwipePx = with(density) { actionWidth.toPx() }

    // 锚点只在尺寸变化时重建；state 只 remember 一次。
    val anchors: DraggableAnchors<FoodSwipeState> = remember(maxSwipePx) {
        DraggableAnchors<FoodSwipeState> {
            FoodSwipeState.Settled at 0f
            FoodSwipeState.Revealed at -maxSwipePx
        }
    }
    val state: AnchoredDraggableState<FoodSwipeState> = remember {
        AnchoredDraggableState<FoodSwipeState>(
            initialValue = FoodSwipeState.Settled,
            anchors = anchors,
            positionalThreshold = { distance: Float -> distance * 0.5f },
            velocityThreshold = { 400f },
            snapAnimationSpec = spring<Float>(
                dampingRatio = 0.8f,
                stiffness = Spring.StiffnessMedium
            ),
            decayAnimationSpec = exponentialDecay<Float>(),
            confirmValueChange = { true }
        )
    }
    // 尺寸（density/宽度）变化时更新锚点，不重建 state。
    // 必须同步调用：首帧 graphicsLayer 就会读 offset，放在 LaunchedEffect 里
    // 会让首帧读到 NaN，导致上层内容布局异常。
    state.updateAnchors(anchors)

    // 受控：父级 ID 是唯一业务状态；非受控：锚点 currentValue 即内部态。
    val revealed = isRevealed ?: (state.currentValue == FoodSwipeState.Revealed)
    val currentOnRevealChanged by rememberUpdatedState(onRevealChanged)

    // 外部把展开项切走 → 旧项立即开始关闭动画。
    LaunchedEffect(revealed) {
        val target = if (revealed) FoodSwipeState.Revealed else FoodSwipeState.Settled
        if (state.currentValue != target || state.targetValue != target) {
            state.animateTo(target)
        }
    }

    // 手势 settle 完成后，锚点落点与父级期望不一致时上报一次。
    // 首次组合时必须跳过：初始 currentValue=Settled，若此时受控 isRevealed=true，
    // 直接上报会把父级刚设的展开 id 清掉（历史 V2 用例的初始展开场景）。
    // 受控模式下父级换 ID 触发的动画结束后 currentValue 与父级一致，也不会重复上报。
    var lastReportedValue by remember { mutableStateOf<FoodSwipeState?>(null) }
    LaunchedEffect(state.currentValue) {
        val current = state.currentValue
        val isFirst = lastReportedValue == null
        lastReportedValue = current
        if (isFirst) return@LaunchedEffect
        val shouldReveal = current == FoodSwipeState.Revealed
        if (isRevealed != null && shouldReveal != isRevealed) {
            currentOnRevealChanged?.invoke(shouldReveal)
        }
    }

    // 行高实测值：点击层按此定高（见下方点击层注释）。
    var rowHeightPx by remember { mutableStateOf(0) }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .onSizeChanged { rowHeightPx = it.height }
            // 容器只铺卡片底色：删除按钮是内嵌圆角胶囊（参考 iOS 邮件/微信
            // 左滑操作），不再整块实红贴边，胶囊与内容、卡片边缘都留呼吸感。
            .background(backgroundColor, RoundedCornerShape(cornerRadius))
            .clip(RoundedCornerShape(cornerRadius))
    ) {
        // ---------- 内容卡片，随锚点平移，测量宽度不变 ----------
        Box(
            modifier = Modifier
                .fillMaxWidth()
                // 横纵仲裁交给 Foundation：竖滑交还父级滚动，横滑进入拖动。
                .anchoredDraggable(state, Orientation.Horizontal)
                // 绘制阶段读 offset：不重组、不重测，跟手。
                .graphicsLayer { translationX = state.requireOffset() }
                // 白底必须在 graphicsLayer 之后（层内）：修饰符链外层先绘制，
                // background 若写在 graphicsLayer 之前则不随平移，整行白底会
                // 遮罩住右侧露出的红色删除区（真机反馈左滑无删除按钮根因）。
                .clip(RoundedCornerShape(cornerRadius))
                .background(backgroundColor)
        ) {
            content()
        }

        // ---------- 删除胶囊：视觉与点击同一层，置于内容之上 ----------
        // 旧版视觉在底层、另加透明点击层：点击层在 verticalScroll 的
        // 无限高约束下 fillMaxHeight 测成 0 高，真机点删除没反应。
        // 现在胶囊本身就是按钮：未展开时 alpha=0 且无 clickable，
        // 不拦截内容点击；露出动画随滑动进度淡入滑入；展开后直接可点。
        // 高度按 onSizeChanged 实测行高定，不依赖 fillMaxHeight。
        Row(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(actionWidth)
                .height(
                    if (rowHeightPx > 0) with(density) { rowHeightPx.toDp() }
                    else 44.dp
                )
                .testTag("swipe_delete_action")
                .graphicsLayer {
                    val progress = (-state.requireOffset() / maxSwipePx).coerceIn(0f, 1f)
                    alpha = if (progress <= 0f) 0f else 0.35f + 0.65f * progress
                    translationX = (1f - progress) * maxSwipePx * 0.35f
                    val scale = 0.85f + 0.15f * progress
                    scaleX = scale
                    scaleY = scale
                }
                // 内嵌胶囊：四周留白，圆角与卡片呼应，不再贴边整块红。
                .padding(
                    start = 6.dp, top = actionVerticalInset,
                    end = 5.dp, bottom = actionVerticalInset
                )
                .clip(RoundedCornerShape(actionCornerRadius))
                .background(DeleteActionBg)
                .then(
                    if (revealed) Modifier.clickable { onDelete() }
                    else Modifier.clearAndSetSemantics {}
                ),
            // 横排居中：首页行高只有 44dp、餐详情约 36~44dp，竖排
            // 图标+文字约 39dp 加上下留白必然溢出胶囊、文字被裁一半
            // （真机截图根因）。横排高度只取图标 18dp，任何行高都装得下。
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Delete,
                contentDescription = s("删除"),
                tint = DeleteActionIcon,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = s("删除"),
                fontSize = 13.sp,
                maxLines = 1,
                fontWeight = FontWeight.SemiBold,
                color = DeleteActionText
            )
        }
    }
}
