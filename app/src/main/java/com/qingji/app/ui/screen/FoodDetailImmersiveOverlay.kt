package com.qingji.app.ui.screen

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenLight
import kotlinx.coroutines.delay

/**
 * 沉浸式食物详情装饰层 A+B（2026-12-26 mulin 定混合方案）：
 * 独立 Overlay 只画背景氛围与径向光晕，不复制食物图片、不参与
 * SharedTransition，避免双影与共享元素冲突。粒子为后阶段，本文件不做。
 * 光晕中心即本 Canvas 中心，调用处把 Canvas 与大图同容器居中叠放，
 * 中心天然跟随 MealStickerHero 实际位置，不写死屏幕坐标。
 * 时序：背景 0-350ms 渐入，光晕 180-650ms 展开，之后仅透明度呼吸，
 * 页面退出组合销毁即释放无限动画。光晕跟随当前主题色（QingJiGreen 三档随主题切换），深色底只调透明度不反色。
 */
@Composable
fun FoodDetailImmersiveOverlay(modifier: Modifier = Modifier) {
    val dark = PageBackground.luminance() < 0.35f
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(180)
        enter.animateTo(1f, tween(durationMillis = 470))
    }
    val breathTransition = rememberInfiniteTransition(label = "foodGlowBreath")
    val breath by breathTransition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2600, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "foodGlowAlpha"
    )
    // 光晕改主题色（mulin 2026-12-26）：中心主题浅底、中间主题主色、
    // 背景氛围主题浅底，不再固定暖白米金；换主题光晕一起变。
    val center = QingJiGreenLight
    val mid = QingJiGreen
    val ambient = QingJiGreenLight
    Canvas(modifier = modifier) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val glowRadius = size.minDimension / 2f
        // LAYER 01 背景氛围：大范围主题色径向，低透明不抢卡片底
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    ambient.copy(alpha = 0.55f * enter.value),
                    ambient.copy(alpha = 0.18f * enter.value),
                    Color.Transparent
                ),
                center = c,
                radius = glowRadius * 1.15f
            ),
            radius = glowRadius * 1.15f,
            center = c
        )
        // LAYER 02 食物光晕：主体约 1.45 倍，主题浅底到主题主色到透明，垫图后
        val alpha = (if (dark) 0.34f else 0.30f) * enter.value * breath
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    center.copy(alpha = alpha),
                    mid.copy(alpha = alpha * 0.55f),
                    Color.Transparent
                ),
                center = c,
                radius = glowRadius
            ),
            radius = glowRadius,
            center = c
        )
    }
}
