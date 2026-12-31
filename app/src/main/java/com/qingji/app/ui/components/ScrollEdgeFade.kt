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
 * 全 App 滚动边缘淡出（2026-12-21 mulin 定，2026-12-21 晚修订）：
 * 只保留顶部淡出，下半截不再淡（底部淡出没必要，末行/下半屏完整露出）；
 * AI 页顶部专属淡出保留，输入栏上方底部淡出同口径去掉。
 *
 * 做法：不画任何颜色遮罩，只用 DstIn 把滚动内容自身在视口上边缘的
 * 透明度渐隐到 0，露出根层自定义背景图+蒙版（没设图时是页面底色，
 * 夜间纯黑），不出现白色硬切。DstIn 必须配 Offscreen 离屏层，
 * 否则会把根层背景一起擦掉。
 *
 * 柔和化（修顶部白色渐变割裂带）：旧版 28dp 线性渐变，近白卡片在
 * 淡出带里被线性稀释成一条乳白带，且渐变两端斜率突变、带边有硬界。
 * 现改为 40dp + smoothstep（两端斜率为 0）多段停靠点，透明度曲线
 * 平滑进出，与背景融合，不再有一条能看清边界的带子。
 *
 * 强度随滚动位置走：还没滚（value=0）强度 0，静止时标题/首卡不发虚；
 * 滚过一个淡出高度后强度拉满，截断处软下去。
 * 功能层（顶栏、底栏、悬浮按钮、输入栏、弹窗）都在滚动容器外层，
 * 不挂这个 Modifier，永远不被淡出盖住。
 *
 * 强度在 draw 阶段读滚动状态，只失效绘制不重组整页。
 */
object ScrollEdgeFadeDimens {
    val TopHeight = 40.dp
}

/** 纯函数：由滚动位置算顶部淡出强度（0=不淡，1=上边缘全透明）。 */
internal fun scrollEdgeFadeStrength(value: Int, topHeightPx: Float): Float =
    if (topHeightPx <= 0f) 0f else (value / topHeightPx).coerceIn(0f, 1f)

/** 纯函数：LazyList 由首个可见项算顶部淡出强度。 */
internal fun lazyEdgeFadeStrength(
    firstVisibleItemIndex: Int,
    firstVisibleItemScrollOffset: Int,
    topHeightPx: Float
): Float = when {
    topHeightPx <= 0f -> 0f
    firstVisibleItemIndex > 0 -> 1f
    else -> (firstVisibleItemScrollOffset / topHeightPx).coerceIn(0f, 1f)
}

/**
 * 纯函数：淡出带内某位置（t=0 上边缘，t=1 淡出带下沿）的内容保留
 * 透明度。smoothstep 曲线两端斜率为 0，与背景和完整内容都平滑衔接，
 * 不像线性渐变那样在带边留一条看得见的界。
 */
internal fun topFadeAlphaAt(t: Float, strength: Float): Float {
    val x = t.coerceIn(0f, 1f)
    val smooth = x * x * (3f - 2f * x)
    return 1f - strength.coerceIn(0f, 1f) * (1f - smooth)
}

/**
 * 核心顶部淡出：strength 在 draw 阶段以 (视口高, 顶部淡出高) 的 px
 * 值为入参算强度，调用方读滚动状态也发生在 draw 阶段。
 */
fun Modifier.qingJiScrollEdgeFade(
    topHeight: Dp = ScrollEdgeFadeDimens.TopHeight,
    strength: (heightPx: Float, topHeightPx: Float) -> Float
): Modifier = this
    // 2026-12-31 微调：Offscreen 只在真的滚出淡出带时开。旧版常开，
    // Tab 转场双页同屏 = 两层全屏离屏合成再叠 alpha/横滑，首帧掉帧。
    // strength 在 layer 块读滚动状态，只失效 layer 属性不重组。
    .graphicsLayer {
        compositingStrategy = if (strength(size.height, topHeight.toPx()) > 0f) {
            CompositingStrategy.Offscreen
        } else {
            CompositingStrategy.Auto
        }
    }
    .drawWithContent {
        drawContent()
        val heightPx = size.height
        if (heightPx <= 0f) return@drawWithContent
        val topPx = topHeight.toPx().coerceAtMost(heightPx / 2f)
        val topStrength = strength(heightPx, topPx).coerceIn(0f, 1f)
        if (topStrength <= 0f || topPx <= 0f) return@drawWithContent
        val topFraction = (topPx / heightPx).coerceIn(0f, 0.5f)
        // smoothstep 多段停靠点：0 / 1/4 / 1/2 / 3/4 / 带下沿，之后恒 1。
        val stops = arrayOf(
            0f to Color.Black.copy(alpha = topFadeAlphaAt(0f, topStrength)),
            topFraction * 0.25f to
                Color.Black.copy(alpha = topFadeAlphaAt(0.25f, topStrength)),
            topFraction * 0.5f to
                Color.Black.copy(alpha = topFadeAlphaAt(0.5f, topStrength)),
            topFraction * 0.75f to
                Color.Black.copy(alpha = topFadeAlphaAt(0.75f, topStrength)),
            topFraction to Color.Black,
            1f to Color.Black
        )
        drawRect(
            brush = Brush.verticalGradient(colorStops = stops),
            blendMode = BlendMode.DstIn
        )
    }

/** ScrollState 版顶部淡出，挂在 verticalScroll 外层（链上写在它前面）。 */
fun Modifier.qingJiScrollEdgeFade(
    state: ScrollState,
    topHeight: Dp = ScrollEdgeFadeDimens.TopHeight
): Modifier = qingJiScrollEdgeFade(topHeight) { _, topPx ->
    scrollEdgeFadeStrength(state.value, topPx)
}

/** LazyListState 版顶部淡出，挂在 LazyColumn 外层。 */
fun Modifier.qingJiScrollEdgeFade(
    state: LazyListState,
    topHeight: Dp = ScrollEdgeFadeDimens.TopHeight
): Modifier = qingJiScrollEdgeFade(topHeight) { _, topPx ->
    lazyEdgeFadeStrength(
        firstVisibleItemIndex = state.firstVisibleItemIndex,
        firstVisibleItemScrollOffset = state.firstVisibleItemScrollOffset,
        topHeightPx = topPx
    )
}

/**
 * verticalScroll + 顶部淡出合一，全 App 纵向滚动统一走这里，
 * 不再裸写 verticalScroll。state 不传时内部 remember。
 */
@Composable
fun Modifier.qingJiVerticalScrollWithEdgeFade(
    state: ScrollState = rememberScrollState(),
    topHeight: Dp = ScrollEdgeFadeDimens.TopHeight
): Modifier = this
    .qingJiScrollEdgeFade(state, topHeight)
    .verticalScroll(state)

/**
 * LazyColumn + 顶部淡出合一，全 App 懒列表统一走这里。
 * 参数与 LazyColumn 对齐，只多顶部淡出高度。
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
    content: LazyListScope.() -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .qingJiScrollEdgeFade(state, topFadeHeight)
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
