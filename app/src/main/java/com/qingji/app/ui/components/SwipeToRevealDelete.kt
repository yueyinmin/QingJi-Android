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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.ui.theme.CardWhite
import kotlinx.coroutines.channels.Channel
import kotlin.math.abs
import kotlin.math.roundToInt

private sealed interface SwipeEvent {
    data class Drag(val x: Float) : SwipeEvent
    data class Settle(val x: Float) : SwipeEvent
}

/**
 * ============================================================
 * 左滑删除：稳定版
 * ------------------------------------------------------------
 * 用户在账本里见到的交互：手指左滑 → 右侧露出红色「删除」按钮 → 点击确认。
 * 首页餐次卡此前多次返工仍“看不到删除按钮”，根因有两处：
 *
 * 1. 旧实现用 `scope.launch { offsetX.snapTo(...) }` 处理每一次拖动事件。
 *    快速滑动时多个协程并发写入同一个 Animatable，读到的都是旧值，位移互相覆盖，
 *    最终 offset 可能仍接近 0，松手后 settle 直接弹回，看起来就是“没反应”。
 *    现在手势里只做串行浮点累加，位移/回弹事件交给唯一消费者串行处理。
 * 2. 旧实现用 `detectHorizontalDragGestures`，手机上稍有上下抖动就会判为无效手势。
 *    现在只在 |dx| > |dy| 时接管横向位移；竖向位移留给父级列表滚动。
 *
 * 行为：左滑超过 45% 吸附全开并露出删除按钮；右滑或点内容收回；点红色区域删除。
 * ============================================================
 */
@Composable
fun SwipeToRevealDelete(
    modifier: Modifier = Modifier,
    onDelete: () -> Unit,
    /** 删除按钮的圆角跟随外层卡片风格 */
    cornerRadius: androidx.compose.ui.unit.Dp = 14.dp,
    content: @Composable () -> Unit
) {
    val density = LocalDensity.current
    val maxSwipePx = with(density) { 112.dp.toPx() }
    val revealThreshold = maxSwipePx * 0.45f
    val offsetX = remember { Animatable(0f) }
    // 手势回调处于 Compose 的 restricted suspension 作用域，不能直接 snapTo/animateTo。
    // CONFLATED Channel 只保留最新事件；单一消费者串行写入，彻底消除协程竞态。
    val events = remember { Channel<SwipeEvent>(Channel.CONFLATED) }
    var revealed by remember { mutableStateOf(false) }

    suspend fun settle(from: Float) {
        offsetX.snapTo(from)
        val target = if (from <= -revealThreshold) -maxSwipePx else 0f
        offsetX.animateTo(
            targetValue = target,
            animationSpec = spring(
                dampingRatio = 0.75f,
                stiffness = Spring.StiffnessMediumLow
            )
        )
        revealed = target != 0f
        if (target == 0f) offsetX.snapTo(0f)
    }

    LaunchedEffect(Unit) {
        for (event in events) {
            when (event) {
                is SwipeEvent.Drag -> {
                    offsetX.snapTo(event.x)
                    revealed = event.x <= -revealThreshold
                }
                is SwipeEvent.Settle -> settle(event.x)
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(cornerRadius))
    ) {
        // ---------- 背景：右侧红色删除区（被内容盖住，左滑露出） ----------
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Color(0xFFD64545),
                    RoundedCornerShape(cornerRadius)
                )
        )

        // ---------- 前景：内容本体，横向拖动 ----------
        // 前景必须自带不透明底色（CardWhite），否则红色删除区会恒透出来。
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(CardWhite)
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                // 前景不再挂 clickable：它会盖住露出的红色区域，点「删除」被吞掉。
                // 露出后点内容收回改由下面的手势识别（无拖动的 tap）处理。
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        // 普通局部变量串行累加，彻底避开 Animatable 的并发读写。
                        var dragX = offsetX.value
                        var moved = false
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            val dx = change.position.x - change.previousPosition.x
                            val dy = change.position.y - change.previousPosition.y
                            if (abs(dx) > abs(dy)) {
                                moved = true
                                change.consume()
                                dragX = (dragX + dx * 0.55f).coerceIn(-maxSwipePx, 0f)
                                events.trySend(SwipeEvent.Drag(dragX))
                            }
                        }
                        // 露出状态下轻点内容 = 收回；真正拖动则按位移吸附。
                        val target = if (!moved && dragX < 0f) 0f else dragX
                        events.trySend(SwipeEvent.Settle(target))
                    }
                }
        ) {
            content()
        }

        // ---------- 删除按钮：露出时放到最上层，保证一定点得到 ----------
        // 之前把 clickable 挂在底层红色 Box 上，前景节点的命中区域会吞掉点击，
        // 导致“按钮看得见但点不动”。这里单独放一个最上层 Box，只在 revealed 时存在。
        if (revealed) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .width(112.dp)
                    .clickable { onDelete() },
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = "删除",
                        tint = Color.White
                    )
                    Spacer(Modifier.padding(horizontal = 3.dp))
                    Text(
                        text = "删除",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White
                    )
                }
            }
        }
    }
}
