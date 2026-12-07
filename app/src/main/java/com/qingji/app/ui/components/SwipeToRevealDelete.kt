package com.qingji.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.DeleteActionBg
import com.qingji.app.ui.theme.DeleteActionIcon
import com.qingji.app.ui.theme.DeleteActionText
import com.qingji.app.ui.theme.Dimens
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * ============================================================
 * 左滑删除（QJ-FOOD-LOG-SWIPE-DELETE-UX-V3）
 * ------------------------------------------------------------
 * 交互：左滑露出删除区、右滑收回；点删除区回调 onDelete。
 *
 * V3 布局重构（核心）：
 *   旧版有三层：底层红色 Box + 前景内容 + 顶层删除按钮 Box。
 *   顶层按钮 Box 绝对定位在 CenterEnd/88dp，盖住前景右侧 —— 食物行尾部
 *   的热量文字/间距正好落在覆盖区，滑动时显得"拥挤、被裁切"。
 *   V3 改为标准两层：
 *     - 底层：删除区（背景 + 图标 + 文字 + 点击），固定不动，始终存在。
 *     - 上层：完整内容卡片，随手势 offset 平移，测量宽度不变（内容不被压缩）。
 *   前景左移后自然露出底层删除区；食物名/图标/营养靠左，仍在可见区内。
 *
 * 保留 V2 成果：
 *   1. 受控展开 isRevealed/onRevealChanged（父级全局唯一 id）。
 *   2. softStyle 柔和视觉，默认 false 不影响自定义食物库。
 *   3. 位移用 FloatState 直接写，无 Channel 跨协程；方向锁定横滑消费/竖滑交还。
 *
 * 圆角/宽度：soft 模式用 Dimens.ItemCorner(10dp) + 76dp 宽（工单 72~84dp），
 * 图标上、文字下垂直排列，与卡片纸感风格一致。
 * ============================================================
 */
@Composable
fun SwipeToRevealDelete(
    modifier: Modifier = Modifier,
    onDelete: () -> Unit,
    /** 父级统一控制的展开状态；null = 非受控（退化为组件内部 remember） */
    isRevealed: Boolean? = null,
    /** 请求展开/关闭；受控模式下由父级更新状态 */
    onRevealChanged: ((Boolean) -> Unit)? = null,
    /** 柔和纸感样式（首页餐食条目用）；false 保持旧版高饱和红 */
    softStyle: Boolean = false,
    /** 删除区域圆角；soft 模式建议传 Dimens.ItemCorner */
    cornerRadius: Dp = Dimens.CardCorner,
    content: @Composable () -> Unit
) {
    val density = LocalDensity.current
    // soft 76dp（工单建议 72~84），旧样式保持 112dp 不影响其他页面
    val actionWidth = if (softStyle) 76.dp else 112.dp
    val maxSwipePx = with(density) { actionWidth.toPx() }
    val revealThreshold = maxSwipePx * 0.45f
    val offsetPx = remember { mutableFloatStateOf(0f) }
    var internalRevealed by remember { mutableStateOf(false) }
    val revealed = isRevealed ?: internalRevealed
    var settleTick by remember { mutableIntStateOf(0) }
    // pointerInput 只注册一次，用 rememberUpdatedState 读最新值，避免右滑收不回。
    val currentRevealed by rememberUpdatedState(revealed)
    val currentOnRevealChanged by rememberUpdatedState(onRevealChanged)

    fun requestReveal(value: Boolean) {
        val cb = currentOnRevealChanged
        if (cb != null) cb(value) else internalRevealed = value
    }

    // 吸附动画：松手或外部改变展开项时；用独立 Animatable 每帧写入 FloatState。
    LaunchedEffect(revealed, settleTick) {
        val target = if (revealed) -maxSwipePx else 0f
        if (abs(offsetPx.floatValue - target) > 0.5f) {
            Animatable(offsetPx.floatValue).animateTo(
                targetValue = target,
                animationSpec = spring(
                    dampingRatio = 0.8f,
                    stiffness = Spring.StiffnessMedium
                )
            ) { offsetPx.floatValue = value }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(cornerRadius))
    ) {
        // ---------- 底层：删除区（固定，前景平移后露出） ----------
        // V3：删除按钮直接画在这一层，不再叠顶层 Box 覆盖前景。
        // clickable 只在 revealed 时可用（未展开时前景盖住，点不到也无妨）。
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    if (softStyle) DeleteActionBg else Color(0xFFD64545),
                    RoundedCornerShape(cornerRadius)
                )
                // 未展开时从无障碍语义树移除：既不被朗读到隐藏的「删除」，
                // 也让 UI 测试能用节点是否存在判断是否展开。
                .then(if (!revealed) Modifier.clearAndSetSemantics {} else Modifier)
                .clickable(enabled = revealed) { onDelete() },
            contentAlignment = Alignment.CenterEnd
        ) {
            // 删除图标+文字固定在右侧 actionWidth 区域内，垂直排列。
            Column(
                modifier = Modifier.width(actionWidth).fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center
            ) {
                Icon(
                    imageVector = if (softStyle) Icons.Outlined.Delete else Icons.Filled.Delete,
                    contentDescription = "删除",
                    tint = if (softStyle) DeleteActionIcon else Color.White,
                    modifier = if (softStyle) Modifier.size(20.dp) else Modifier
                )
                Spacer(Modifier.height(if (softStyle) 4.dp else 2.dp))
                Text(
                    text = "删除",
                    fontSize = if (softStyle) 12.sp else 14.sp,
                    fontWeight = if (softStyle) FontWeight.Normal else FontWeight.Medium,
                    color = if (softStyle) DeleteActionText else Color.White
                )
            }
        }

        // ---------- 上层：完整内容卡片，随手势平移，测量宽度不变 ----------
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(CardWhite)
                .offset { IntOffset(offsetPx.floatValue.roundToInt(), 0) }
                .pointerInput(Unit) {
                    val touchSlop = viewConfiguration.touchSlop.toFloat()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var dragX = offsetPx.floatValue
                        var totalDx = 0f
                        var totalDy = 0f
                        var orientation = 0
                        var moved = false
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            val dx = change.position.x - change.previousPosition.x
                            val dy = change.position.y - change.previousPosition.y
                            totalDx += dx
                            totalDy += dy
                            if (orientation == 0 &&
                                (abs(totalDx) >= touchSlop || abs(totalDy) >= touchSlop)
                            ) {
                                orientation = if (abs(totalDx) > abs(totalDy)) 1 else 2
                            }
                            if (orientation == 1) {
                                moved = true
                                change.consume()   // 横滑消费，父级 verticalScroll 抢不走
                                dragX = (dragX + dx).coerceIn(-maxSwipePx, 0f)
                                offsetPx.floatValue = dragX
                            }
                            // orientation == 2：不消费，交还父级纵向滚动
                        }
                        if (moved) {
                            val shouldReveal = dragX <= -revealThreshold
                            if (shouldReveal != currentRevealed) {
                                requestReveal(shouldReveal)
                            } else {
                                // 值没变也要吸附回位（如已关闭时小幅滑动后松手）
                                settleTick++
                            }
                        }
                    }
                }
        ) {
            content()
        }

        // ---------- 透明点击捕获层（展开时才存在） ----------
        // Compose 的 offset 不改命中区域，前景 Box 仍覆盖整行、会吞掉右侧点击。
        // 放一个最上层透明层专门接点击；视觉由底层删除区负责，
        // 不再像 V2 那样画独立背景+图标盖住前景造成「拥挤」。
        if (revealed) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .width(actionWidth)
                    .clickable { onDelete() }
            )
        }
    }
}
