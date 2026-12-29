package com.qingji.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.ui.theme.Motion
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * ============================================================
 * 入场动画（v2.3）
 * ------------------------------------------------------------
 * 列表和卡片不要「啪」地一下全出来。让它们错开 45ms 依次浮上来，
 * 眼睛就有节奏可循，比整体一闪要柔和得多。
 *
 * tabfix：改成「内容始终占位、只淡入透明度」。
 * 旧实现用 AnimatedVisibility，visible=false 时卡片根本不参与测量，
 * 随着 index 的 delay 一张张插进 Column，整页高度一帧一变；
 * 再叠上每张卡片 1/8 自身高度的 slideInVertically 和 NavHost 的页面位移，
 * 就是切 Tab 时看到的「卡片往上跳、页面跟着抖」。
 * 现在淡入只改 alpha，布局尺寸从头到尾恒定，滚动条也不会跳。
 *
 * 用法：
 * ```
 * items.forEachIndexed { index, item ->
 *     AppearItem(index = index) { MyCard(item) }
 * }
 * ```
 * 错开只算到第 5 项（见 Motion.MaxStaggerIndex），冷启动首屏播一次，
 * 卡片带 10dp 上移与 0.985 轻缩放同步落位（只走绘制层不改布局），
 * 切 Tab 不重播，不和页面转场叠成残影。
 * ============================================================
 */
@Composable
fun AppearItem(
    modifier: Modifier = Modifier,
    index: Int = 0,
    content: @Composable () -> Unit
) {
    // 残影修复：入场淡入整个进程只播一次。切 Tab 回来页面重建时
    // 若再逐张淡入，会和页面转场叠成拖影；之后直接显示终态。
    var visible by remember { mutableStateOf(AppearOnce.played) }

    LaunchedEffect(Unit) {
        // 不能用 played 做门控：首个卡片播完置 true 后，后组合的卡片
        // 会永远停在 alpha=0（冷启动首页大块空白）。只要自己还没显示就播。
        if (!visible) {
            val wait = index.coerceAtMost(Motion.MaxStaggerIndex) * Motion.StaggerStep
            if (wait > 0) delay(wait)
            visible = true
            AppearOnce.played = true
        }
    }

    // 单一进度驱动透明度 + 上移 + 轻缩放，三者同步落位才有空间连续感；
    // 分开三条动画各走各的时长，卡片会先显形再飘到位，看着散。
    val progress by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(durationMillis = Motion.AppearDuration, easing = Motion.decelerate),
        label = "appearProgress"
    )

    // graphicsLayer 只影响绘制，不影响测量：content 永远在布局里，
    // 上移与缩放都不改布局高度，滚动条和下方卡片不跟着跳（tabfix 口径）。
    Box(
        modifier = modifier.graphicsLayer {
            alpha = progress
            translationY = (1f - progress) * Motion.CardRiseDp.dp.toPx()
            val scale = Motion.CardAppearScale + (1f - Motion.CardAppearScale) * progress
            scaleX = scale
            scaleY = scale
        }
    ) {
        content()
    }
}

/**
 * 数字变化时真滚动：从旧值逐格数到新值（记一餐后剩余额度
 * 1926 → 1754 能看清往下掉的因果），不是旧新两串文字交叉淡变。
 *
 * 旧版整行上下滑动 + 淡化叠加显糊（残影修复时删掉），现改为
 * 单个 Animatable 驱动数值本身：同一串文字原地数变，无重影；
 * 等宽数字（tnum）让每位宽度恒定，滚动时后缀不左右抖。
 * 时长按变化量分档（Motion.numberRollDurationMs），中途再变
 * 从当前显示值接着滚，不跳回旧值。首帧直接显终值不从 0 数，
 * 冷启动不制造假变化。
 */
@Composable
fun AnimatedNumber(
    value: Int,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    suffix: String = ""
) {
    val animated = remember { Animatable(value.toFloat()) }
    LaunchedEffect(value) {
        val delta = abs(value - animated.value).roundToInt()
        // 冷启动运动同步后到会让剩余热量一次修正数百千卡：大跳变直接
        // 落位，不滚动穿过一串假中间值（根因是同步数据后到，不是动画）。
        if (delta > 300) {
            animated.snapTo(value.toFloat())
        } else if (delta > 0) {
            animated.animateTo(
                targetValue = value.toFloat(),
                animationSpec = tween(
                    durationMillis = Motion.numberRollDurationMs(delta),
                    easing = Motion.decelerate
                )
            )
        }
    }
    Row(modifier = modifier, verticalAlignment = Alignment.Bottom) {
        Text(
            text = "${animated.value.roundToInt()}",
            style = style.copy(fontFeatureSettings = "tnum"),
            color = color
        )
        if (suffix.isNotBlank()) {
            Text(
                text = suffix,
                fontSize = 13.sp,
                color = color.copy(alpha = 0.7f),
                modifier = Modifier.padding(bottom = 4.dp),
                fontWeight = FontWeight.Normal
            )
        }
    }
}

/** 入场动画进程级开关：只在冷启动首屏播一次，避免切 Tab 重播造成残影。 */
private object AppearOnce {
    var played: Boolean = false
}

/**
 * 非首屏重区块延迟组合：切 Tab 时整页 Column 全量组合与 180ms
 * 转场同帧抢主线程，是硬切/掉帧主因。首屏以下区块等转场播完
 * （200ms）再组合，占位高度先撑住滚动范围；已深滚返回时
 * enabled=false 直接组合，不让滚动位置因高度塌陷跳动。
 * 数据加载时机不变，只是重组件晚一帧进组合树。
 */
@Composable
fun DeferredTabSection(
    enabled: Boolean,
    placeholderHeight: androidx.compose.ui.unit.Dp,
    content: @Composable () -> Unit
) {
    var ready by remember { mutableStateOf(!enabled) }
    LaunchedEffect(Unit) {
        if (!ready) {
            delay(200)
            ready = true
        }
    }
    if (ready) {
        content()
    } else {
        Spacer(Modifier.fillMaxWidth().height(placeholderHeight))
    }
}
