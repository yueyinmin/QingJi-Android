package com.qingji.app.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 全 App 滚动边缘淡出（2026-12-21 mulin 定：AI 页截断信息那层淡出应用到全部页面）。
 *
 * 做法同 AI 页原实现：不画任何颜色遮罩，只用 DstIn 把滚动内容自身在
 * 视口上/下边缘的透明度渐隐到 0，露出根层自定义背景图+蒙版（没设图时
 * 是页面底色，夜间纯黑），不出现白色硬切。DstIn 必须配 Offscreen
 * 离屏层，否则会把根层背景一起擦掉。
 *
 * 强度随滚动位置走，不是一刀切常开：
 * - 顶部：还没滚（value=0）强度 0，静止时标题/首卡不发虚；
 *   滚过一个淡出高度后强度拉满，截断处软下去。
 * - 底部：已经到底强度 0，末行完整；还没到底强度随剩余距离拉满。
 * 功能层（顶栏、底栏、悬浮按钮、输入栏、弹窗）都在滚动容器外层，
 * 不挂这个 Modifier，永远不被淡出盖住。
 *
 * 强度在 draw 阶段读滚动状态，只失效绘制不重组整页。
 */
object ScrollEdgeFadeDimens {
    val TopHeight = 28.dp
    val BottomHeight = 28.dp
}

/** 纯函数：由滚动位置算上/下淡出强度（0=不淡，1=边缘全透明）。 */
internal fun scrollEdgeFadeStrengths(
    value: Int,
    maxValue: Int,
    topHeightPx: Float,
    bottomHeightPx: Float
): Pair<Float, Float> {
    val top = if (topHeightPx <= 0f) 0f else (value / topHeightPx).coerceIn(0f, 1f)
    val bottom = when {
        bottomHeightPx <= 0f -> 0f
        // 布局完成前 maxValue 是 Int.MAX_VALUE，还不知道能不能滚，先不淡
        maxValue <= 0 || maxValue == Int.MAX_VALUE -> 0f
        else -> ((maxValue - value) / bottomHeightPx).coerceIn(0f, 1f)
    }
    return top to bottom
}

/** 纯函数：LazyList 由首个可见项算顶部强度，底部看还能不能继续滚。 */
internal fun lazyEdgeFadeStrengths(
    firstVisibleItemIndex: Int,
    firstVisibleItemScrollOffset: Int,
    canScrollForward: Boolean,
    topHeightPx: Float
): Pair<Float, Float> {
    val top = when {
        topHeightPx <= 0f -> 0f
        firstVisibleItemIndex > 0 -> 1f
        else -> (firstVisibleItemScrollOffset / topHeightPx).coerceIn(0f, 1f)
    }
    return top to if (canScrollForward) 1f else 0f
}

/**
 * 核心淡出：strengths 在 draw 阶段以 (视口高, 顶部淡出高, 底部淡出高)
 * 的 px 值为入参算强度，调用方读滚动状态也发生在 draw 阶段。
 */
fun Modifier.qingJiScrollEdgeFade(
    topHeight: Dp = ScrollEdgeFadeDimens.TopHeight,
    bottomHeight: Dp = ScrollEdgeFadeDimens.BottomHeight,
    strengths: (heightPx: Float, topHeightPx: Float, bottomHeightPx: Float) -> Pair<Float, Float>
): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val heightPx = size.height
        if (heightPx <= 0f) return@drawWithContent
        val topPx = topHeight.toPx().coerceAtMost(heightPx / 2f)
        val bottomPx = bottomHeight.toPx().coerceAtMost(heightPx / 2f)
        val (topStrength, bottomStrength) = strengths(heightPx, topPx, bottomPx)
        if (topStrength <= 0f && bottomStrength <= 0f) return@drawWithContent
        val topFraction = (topPx / heightPx).coerceIn(0f, 0.5f)
        val bottomFraction = (bottomPx / heightPx).coerceIn(0f, 0.5f)
        drawRect(
            brush = Brush.verticalGradient(
                colorStops = arrayOf(
                    0f to Color.Black.copy(alpha = 1f - topStrength.coerceIn(0f, 1f)),
                    topFraction to Color.Black,
                    (1f - bottomFraction) to Color.Black,
                    1f to Color.Black.copy(alpha = 1f - bottomStrength.coerceIn(0f, 1f))
                )
            ),
            blendMode = BlendMode.DstIn
        )
    }

/** ScrollState 版淡出，挂在 verticalScroll 外层（链上写在它前面）。 */
fun Modifier.qingJiScrollEdgeFade(
    state: ScrollState,
    topHeight: Dp = ScrollEdgeFadeDimens.TopHeight,
    bottomHeight: Dp = ScrollEdgeFadeDimens.BottomHeight
): Modifier = qingJiScrollEdgeFade(topHeight, bottomHeight) { _, topPx, bottomPx ->
    scrollEdgeFadeStrengths(state.value, state.maxValue, topPx, bottomPx)
}

/** LazyListState 版淡出，挂在 LazyColumn 外层。 */
fun Modifier.qingJiScrollEdgeFade(
    state: LazyListState,
    topHeight: Dp = ScrollEdgeFadeDimens.TopHeight,
    bottomHeight: Dp = ScrollEdgeFadeDimens.BottomHeight
): Modifier = qingJiScrollEdgeFade(topHeight, bottomHeight) { _, topPx, _ ->
    lazyEdgeFadeStrengths(
        firstVisibleItemIndex = state.firstVisibleItemIndex,
        firstVisibleItemScrollOffset = state.firstVisibleItemScrollOffset,
        canScrollForward = state.canScrollForward,
        topHeightPx = topPx
    )
}

/**
 * verticalScroll + 边缘淡出合一，全 App 纵向滚动统一走这里，
 * 不再裸写 verticalScroll。state 不传时内部 remember。
 */
@Composable
fun Modifier.qingJiVerticalScrollWithEdgeFade(
    state: ScrollState = rememberScrollState(),
    topHeight: Dp = ScrollEdgeFadeDimens.TopHeight,
    bottomHeight: Dp = ScrollEdgeFadeDimens.BottomHeight
): Modifier = this
    .qingJiScrollEdgeFade(state, topHeight, bottomHeight)
    .verticalScroll(state)

/**
 * LazyColumn + 边缘淡出合一，全 App 懒列表统一走这里。
 * 参数与 LazyColumn 对齐，只多顶部/底部淡出高度。
 */
@Composable
fun QingJiLazyColumn(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    reverseLayout: Boolean = false,
    verticalArrangement: Arrangement.Vertical =
        if (!reverseLayout) Arrangement.Top else Arrangement.Bottom,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    userScrollEnabled: Boolean = true,
    flingBehavior: FlingBehavior = ScrollableDefaults.flingBehavior(),
    topFadeHeight: Dp = ScrollEdgeFadeDimens.TopHeight,
    bottomFadeHeight: Dp = ScrollEdgeFadeDimens.BottomHeight,
    content: LazyListScope.() -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .qingJiScrollEdgeFade(state, topFadeHeight, bottomFadeHeight)
            .then(modifier),
        state = state,
        contentPadding = contentPadding,
        reverseLayout = reverseLayout,
        verticalArrangement = verticalArrangement,
        horizontalAlignment = horizontalAlignment,
        userScrollEnabled = userScrollEnabled,
        flingBehavior = flingBehavior,
        content = content
    )
}
