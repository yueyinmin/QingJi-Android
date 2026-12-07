package com.qingji.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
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
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * ============================================================
 * 左滑删除（QJ-FOOD-LOG-SWIPE-DELETE-UX-V2）
 * ------------------------------------------------------------
 * 交互：左滑露出删除区、右滑收回；点击删除按钮回调 onDelete。
 *
 * 三类改动（对应工单阶段 B / C / D）：
 * 1. 受控展开状态：isRevealed / onRevealChanged 由父级统一控制。
 *    父级不传时退化为内部 remember（兼容自定义食物库等旧调用方，行为不变）。
 *    首页传入全局唯一 expandedFoodLogId，实现「同一时间只展开一条」。
 * 2. 柔和视觉：softStyle=true 时用纸感浅暖红 + 线性垃圾桶 + 小字，宽度收窄；
 *    默认 false 保持旧版高饱和红，避免影响其他使用方。
 * 3. 性能：位移改用 FloatState，手势里直接赋值（不再是 Channel 跨协程 →
 *    Animatable → 重组一整跳）；.offset{} 在布局阶段读取，只触发重排不触发重组。
 *    方向锁定保留：首次超 touchSlop 判方向后锁死，横滑消费、竖滑交还父级。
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
    /** 删除区域圆角跟随外层卡片风格 */
    cornerRadius: Dp = 14.dp,
    content: @Composable () -> Unit
) {
    val density = LocalDensity.current
    // 柔和样式收窄到 88dp；旧样式保持 112dp 不影响其他页面
    val actionWidth = if (softStyle) 88.dp else 112.dp
    val maxSwipePx = with(density) { actionWidth.toPx() }
    val revealThreshold = maxSwipePx * 0.45f
    val offsetPx = remember { mutableFloatStateOf(0f) }
    var internalRevealed by remember { mutableStateOf(false) }
    val revealed = isRevealed ?: internalRevealed
    var dragRevealed by remember { mutableStateOf(false) }
    var settleTick by remember { mutableIntStateOf(0) }
    // pointerInput 的 lambda 只注册一次，必须用 rememberUpdatedState 读到最新的
    // revealed / onRevealChanged，否则手势里判断用的是首次组合的旧值（右滑收不回）。
    val currentRevealed by rememberUpdatedState(revealed)
    val currentOnRevealChanged by rememberUpdatedState(onRevealChanged)

    fun requestReveal(value: Boolean) {
        val cb = currentOnRevealChanged
        if (cb != null) cb(value) else internalRevealed = value
    }

    // 吸附动画：手势结束或外部状态变化时触发。用独立 Animatable 每帧写入 FloatState，
    // 不会把 Animatable 的快照状态暴露给整个组件树。
    LaunchedEffect(settleTick) {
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
        if (!revealed) dragRevealed = false
    }

    // 外部（首页统一状态）改变展开项时触发吸附
    LaunchedEffect(revealed) {
        settleTick++
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(cornerRadius))
    ) {
        // ---------- 背景：删除区（被内容盖住，左滑露出） ----------
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    if (softStyle) DeleteActionBg else Color(0xFFD64545),
                    RoundedCornerShape(cornerRadius)
                )
        )

        // ---------- 前景：内容本体 ----------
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
                        // 0 = 未定；1 = 横向（自己处理）；2 = 竖向（交还父级滚动）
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

                            // 只在第一次超过 touchSlop 时判定方向，之后锁死。
                            if (orientation == 0 &&
                                (abs(totalDx) >= touchSlop || abs(totalDy) >= touchSlop)
                            ) {
                                orientation = if (abs(totalDx) > abs(totalDy)) 1 else 2
                            }

                            if (orientation == 1) {
                                moved = true
                                // 横向：消费事件，父级 verticalScroll 抢不走。
                                change.consume()
                                dragX = (dragX + dx).coerceIn(-maxSwipePx, 0f)
                                // 直接写 FloatState：无协程跳转，跟手、不重组整页。
                                offsetPx.floatValue = dragX
                                val nowRevealed = dragX <= -revealThreshold
                                if (nowRevealed != dragRevealed) dragRevealed = nowRevealed
                            }
                            // orientation == 2 时什么都不做：不消费，交还父级滚动。
                        }
                        if (moved) {
                            val shouldReveal = dragX <= -revealThreshold
                            // 值变了交给父级（触发吸附）；没变则自己触发一次吸附回位。
                            if (shouldReveal == currentRevealed) settleTick++ else requestReveal(shouldReveal)
                        }
                    }
                }
        ) {
            content()
        }

        // ---------- 删除按钮：露出时放最上层，保证点得到、看得见 ----------
        if (revealed || dragRevealed) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .width(actionWidth)
                    .background(
                        if (softStyle) DeleteActionBg else Color(0xFFD64545),
                        RoundedCornerShape(
                            topStart = 0.dp,
                            bottomStart = 0.dp,
                            topEnd = cornerRadius,
                            bottomEnd = cornerRadius
                        )
                    )
                    // 拖动过程中透明度随位移平滑变化；只改绘制层，不触发重组。
                    .graphicsLayer {
                        alpha = ((-offsetPx.floatValue) / revealThreshold).coerceIn(0f, 1f)
                    }
                    .clickable(enabled = revealed) { onDelete() },
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (softStyle) Icons.Outlined.Delete else Icons.Filled.Delete,
                        contentDescription = "删除",
                        tint = if (softStyle) DeleteActionIcon else Color.White,
                        modifier = if (softStyle) Modifier.size(19.dp) else Modifier
                    )
                    Spacer(Modifier.padding(horizontal = if (softStyle) 5.dp else 3.dp))
                    Text(
                        text = "删除",
                        fontSize = if (softStyle) 12.sp else 14.sp,
                        fontWeight = if (softStyle) FontWeight.Normal else FontWeight.Medium,
                        color = if (softStyle) DeleteActionText else Color.White
                    )
                }
            }
        }
    }
}
