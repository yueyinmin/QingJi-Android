package com.qingji.app.ui.screen

import android.provider.Settings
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
import androidx.compose.ui.platform.LocalContext
import com.qingji.app.ui.LocalAppSettings
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.personaSharedTransitionEnabled
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 沉浸式食物详情装饰层 A+B+C（2026-12-26 mulin 定混合方案，
 * 2026-12-27 确认补粒子/时序/减少动画）：
 * 独立 Overlay 只画背景氛围、径向光晕与星点粒子，不复制食物
 * 图片、不参与 SharedTransition，避免双影与共享元素冲突。
 * 光晕中心即本 Canvas 中心，调用处把 Canvas 与大图同容器居中
 * 叠放，中心天然跟随 MealStickerHero 实际位置，不写死屏幕坐标。
 * 时序：背景氛围 0-350ms 渐入，光晕 180-650ms 展开，粒子随
 * 光晕一起淡入后缓慢闪烁，光晕透明度呼吸；页面退出组合销毁
 * 即释放无限动画。光晕跟随当前主题色（QingJiGreen 三档随主题
 * 切换），深色底只调透明度不反色。
 * 减少动画：应用内关页面切换动画或系统动画缩放为 0 时，全部
 * 直接落位——背景/光晕静态满显、粒子静态微光、不呼吸不闪烁，
 * 与共享转场同一判定（personaSharedTransitionEnabled）。
 */

/** 一颗星点粒子：角度/半径占比/大小占比/闪烁相位，确定性生成不随机跳。 */
internal data class FoodGlowParticle(
    val angleRad: Float,
    val radiusFraction: Float,
    val sizeFraction: Float,
    val phase: Float
)

/**
 * 粒子布局：黄金角散布在光晕外圈（半径 0.58~0.92），大小与相位
 * 按序号确定性错开，同一详情每次进来长一样，不闪烁重排。
 */
internal fun foodGlowParticles(count: Int = 18): List<FoodGlowParticle> =
    List(count.coerceAtLeast(0)) { i ->
        FoodGlowParticle(
            angleRad = (i * 2.399963f) % (2f * PI.toFloat()),
            radiusFraction = 0.58f + 0.34f * ((i * 37 % 10) / 9f),
            sizeFraction = 0.010f + 0.010f * ((i * 53 % 7) / 6f),
            phase = (i * 0.618034f) % 1f
        )
    }

/** 光晕动效开关：与共享转场同一口径，关页面动画或系统关动画即静态。 */
internal fun foodGlowMotionEnabled(
    pageTransition: Boolean,
    animatorDurationScale: Float
): Boolean = personaSharedTransitionEnabled(pageTransition, animatorDurationScale)

@Composable
fun FoodDetailImmersiveOverlay(modifier: Modifier = Modifier) {
    val dark = PageBackground.luminance() < 0.35f
    val settings = LocalAppSettings.current
    val context = LocalContext.current
    val animatorScale = remember(context) {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        )
    }
    val motionEnabled = foodGlowMotionEnabled(settings.pageTransition, animatorScale)
    // 背景与光晕分开计时：背景先铺（0-350ms），光晕后展开
    // （180-650ms）；减少动画时初值即 1，直接落位不播。
    val bgEnter = remember(motionEnabled) { Animatable(if (motionEnabled) 0f else 1f) }
    val glowEnter = remember(motionEnabled) { Animatable(if (motionEnabled) 0f else 1f) }
    LaunchedEffect(motionEnabled) {
        if (!motionEnabled) return@LaunchedEffect
        launch { bgEnter.animateTo(1f, tween(durationMillis = 350)) }
        delay(180)
        glowEnter.animateTo(1f, tween(durationMillis = 470))
    }
    val breath = if (motionEnabled) {
        val transition = rememberInfiniteTransition(label = "foodGlowBreath")
        val value by transition.animateFloat(
            initialValue = 0.92f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2600, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "foodGlowAlpha"
        )
        value
    } else {
        1f
    }
    val twinklePhase = if (motionEnabled) {
        val transition = rememberInfiniteTransition(label = "foodGlowTwinkle")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = (2f * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 3600, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "foodGlowTwinklePhase"
        )
        value
    } else {
        0f
    }
    val particles = remember { foodGlowParticles() }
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
                    ambient.copy(alpha = 0.55f * bgEnter.value),
                    ambient.copy(alpha = 0.18f * bgEnter.value),
                    Color.Transparent
                ),
                center = c,
                radius = glowRadius * 1.15f
            ),
            radius = glowRadius * 1.15f,
            center = c
        )
        // LAYER 02 食物光晕：主体约 1.45 倍，主题浅底到主题主色到透明，垫图后
        val alpha = (if (dark) 0.34f else 0.30f) * glowEnter.value * breath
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
        // LAYER 03 星点粒子：光晕外圈四角星+圆点，随光晕淡入、
        // 相位错开闪烁；减少动画时静态微光。只画装饰不压食物图
        // （粒子在半径 0.58 倍以外，贴纸主体在中心）。
        particles.forEach { particle ->
            val distance = glowRadius * particle.radiusFraction
            val pos = Offset(
                c.x + cos(particle.angleRad) * distance,
                c.y + sin(particle.angleRad) * distance
            )
            val twinkle = if (motionEnabled) {
                0.35f + 0.65f * (0.5f + 0.5f * sin(
                    twinklePhase + particle.phase * 2f * PI.toFloat()
                ))
            } else {
                0.55f
            }
            val particleAlpha =
                (if (dark) 0.75f else 0.55f) * glowEnter.value * twinkle
            if (particleAlpha <= 0.01f) return@forEach
            val r = glowRadius * particle.sizeFraction
            val color = mid.copy(alpha = particleAlpha)
            drawCircle(color = color, radius = r * 0.45f, center = pos)
            drawLine(
                color = color,
                start = Offset(pos.x - r, pos.y),
                end = Offset(pos.x + r, pos.y),
                strokeWidth = r * 0.28f
            )
            drawLine(
                color = color,
                start = Offset(pos.x, pos.y - r),
                end = Offset(pos.x, pos.y + r),
                strokeWidth = r * 0.28f
            )
        }
    }
}
