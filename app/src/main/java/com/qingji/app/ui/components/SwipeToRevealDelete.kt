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
import androidx.compose.ui.unit.Dp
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
 * 左滑删除：方向锁定版（QJ-HOME-MEAL-CARD-SWIPE-V3）
 * ------------------------------------------------------------
 * 交互：手指左滑 → 右侧露出红色删除按钮 → 点按钮弹确认；右滑或点内容收回。
 *
 * 为什么之前首页滑不出来（根因，别再踩）：
 *   首页餐次卡嵌在整页 verticalScroll 里。旧版逐帧判断 |dx|>|dy|，
 *   第一帧若是斜着动（dy 略大）就不消费事件，父级滚动立刻抢走手势，
 *   之后再横滑已经来不及 —— 删除区永远露不出来。
 *   自定义食物库用的是 LazyColumn，自带嵌套滚动协调，所以同一个组件在那里能用。
 *
 * 本版修法（GitHub / 官方 AnchoredDraggable 的通用做法）：
 *   1. 方向锁定：按下后累计位移超过 touchSlop 时只判定一次方向，
 *      之后整个手势锁死为「横向」或「竖向」，不再逐帧改判。
 *   2. 锁定横向后消费所有后续事件，父级 verticalScroll 看不到，抢不走手势。
 *   3. 锁定竖向则完全不消费，事件原样交还给父级滚动列表。
 *   4. 位移不再乘 0.55 衰减，跟手；松手按位移阈值吸附全开或回弹。
 *   5. 手势里只做串行浮点累加，位移/回弹交给唯一消费者，避免协程并发覆盖。
 * ============================================================
 */
@Composable
fun SwipeToRevealDelete(
    modifier: Modifier = Modifier,
    onDelete: () -> Unit,
    /** 删除按钮的圆角跟随外层卡片风格 */
    cornerRadius: Dp = 14.dp,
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
                    // touchSlop 从 pointerInput 作用域取（项目 foundation 版本无 LocalViewConfiguration）
                    val touchSlop = viewConfiguration.touchSlop.toFloat()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var dragX = offsetX.value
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
                                // 横向：消费事件，父级 verticalScroll 抢不走。
                                moved = true
                                change.consume()
                                dragX = (dragX + dx).coerceIn(-maxSwipePx, 0f)
                                events.trySend(SwipeEvent.Drag(dragX))
                            }
                            // orientation == 2 时什么都不做：不消费，让父级列表正常滚动。
                        }
                        // 未产生位移的轻点：已露出则收回，未露出保持。
                        val target = if (!moved && dragX < 0f) 0f else dragX
                        events.trySend(SwipeEvent.Settle(target))
                    }
                }
        ) {
            content()
        }

        // ---------- 删除按钮：露出时放到最上层，保证一定点得到、一定看得见 ----------
        // 之前把 clickable 挂在底层红色 Box 上，前景节点的命中区域会吞掉点击，
        // 导致“按钮看得见但点不动”。这里单独放一个最上层 Box，只在 revealed 时存在。
        // 2026-12-07 修复：这个 Box 之前没有背景色，全靠底层红色 Box 透出来，
        // 真机上出现「能点出删除确认、但看不到红色区」。这里自带红色背景做双保险。
        if (revealed) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .width(112.dp)
                    .background(
                        Color(0xFFD64545),
                        RoundedCornerShape(
                            topStart = 0.dp,
                            bottomStart = 0.dp,
                            topEnd = cornerRadius,
                            bottomEnd = cornerRadius
                        )
                    )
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
