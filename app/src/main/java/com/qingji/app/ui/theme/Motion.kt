package com.qingji.app.ui.theme

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.composed
import androidx.compose.ui.Modifier
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * ============================================================
 * 动画规范（v2.3）
 * ------------------------------------------------------------
 * 为什么要有这个文件：
 * 以前每个页面各写各的 —— 这里 tween(400)、那里 tween(180)、
 * 有的用默认缓动、有的完全没有。结果就是「动是动了，但感觉散」：
 * 快慢不统一、方向不一致，看着就像拼起来的。
 *
 * 现在把时长、缓动、位移量全部收在这里，全 App 只认这一套：
 *
 *   时长    Instant 90 / Fast 150 / Normal 220 / Slow 320
 *   缓动    进入用「先快后慢」(decelerate)，退出用「先慢后快」(accelerate)
 *   位移    卡片 1/6 自身高度；**页面转场零位移**（见 101 行说明）
 *
 * 三条原则：
 * 1. **进场慢一点、退场快一点** —— 退场拖沓会让人觉得卡（仅用于非页面元素）。
 * 2. **位移要小** —— 超过 1/10 屏高的滑动会晃眼；底部 Tab 切换已改成零位移。
 * 3. **同屏多个元素错开 20ms** —— 一起动像「闪一下」，错开才有层次。
 * ============================================================
 */
object Motion {

    // ---------- 时长（毫秒） ----------
    /** 按下、微反馈这种，几乎要「无感」 */
    const val Instant = 90

    /** 颜色、透明度变化 */
    const val Fast = 150

    /** 常规尺寸/位置变化 */
    const val Normal = 220

    /** 整页切换这种大范围位移 */
    const val Slow = 320

    /**
     * 同屏多个元素之间的错开间隔。
     * tabfix：原 45ms × 最多 7 项 = 315ms，再加 320ms 入场，
     * 页面切完近半秒内容还在陆续冒出来，和页面转场叠在一起就是「抖」。
     * 现错峰只在冷启动首屏播一次（AppearOnce，切 Tab 不重播），
     * 间隔放回 35ms 让层次可感知：最多 4 项 × 35ms = 140ms 错开，
     * 加单卡 260ms 入场，总长 400ms 内收尾，不拖尾。
     */
    const val StaggerStep = 35L

    /** 最多错开到第几项（再多就不加了，避免最后几项等太久） */
    const val MaxStaggerIndex = 4

    /** 单卡错峰入场时长：透明度、上移、轻缩放共用同一进度同步落位。 */
    const val AppearDuration = 260

    /** 卡片入场上移距离（dp）：只走绘制层 translationY，不改布局高度。 */
    const val CardRiseDp = 10f

    /** 卡片入场起始缩放：0.985 → 1，尺寸变化只做轻微呼吸感不整页缩放。 */
    const val CardAppearScale = 0.985f

    /**
     * 数字滚动时长按变化量分档：小变化快落位不拖沓，
     * 大变化（如记一餐剩余额度掉几百）给足时间看清因果，
     * 上限 600ms 不让用户等数字。0 变化不播。
     */
    fun numberRollDurationMs(delta: Int): Int = when {
        delta == 0 -> 0
        delta <= 10 -> 240
        delta <= 100 -> 360
        delta <= 500 -> 480
        else -> 600
    }

    // ---------- 缓动 ----------
    /** 进出场的标准缓动：起步快、收尾稳 */
    val standard: Easing = FastOutSlowInEasing

    /** 入场专用：减速进入，落位更自然 */
    val decelerate: Easing = LinearOutSlowInEasing

    /** 退场专用：加速离开，显得利落 */
    val accelerate: Easing = FastOutLinearInEasing

    // ---------- 常用规格 ----------
    fun <T> fast(): FiniteAnimationSpec<T> = tween(durationMillis = Fast, easing = standard)

    fun <T> normal(): FiniteAnimationSpec<T> = tween(durationMillis = Normal, easing = standard)

    /** 带回一点弹性的弹簧，用在 Tab 选中、按钮回弹 */
    fun <T> bouncy(): FiniteAnimationSpec<T> = spring(
        dampingRatio = 0.55f,
        stiffness = Spring.StiffnessMediumLow
    )

    /** 平滑弹簧，用在尺寸/位置这类不该弹的地方 */
    fun <T> smooth(): FiniteAnimationSpec<T> = spring(
        dampingRatio = 0.9f,
        stiffness = Spring.StiffnessMediumLow
    )

    // ---------- 页面转场 ----------
    // tabfix：底部 Tab 切换改成「原地淡入淡出」。
    //
    // 旧参数：进场 fadeIn 220 + slideInVertically 320（1/28 屏高），
    //         退场只有 fadeOut 150 且完全没有位移。
    // 三个问题叠在一起就是录屏里的抖动：
    //   1) 旧页 150ms 就淡没了，新页还要再滑 170ms，中间露出底层背景 → 闪一下；
    //   2) 进入有位移、退出没有，两页在转场期间位置错开 → 重影；
    //   3) slide 的位移量按「内容区高度 / 28」算，而 Scaffold 的 insets
    //      在切换瞬间会变（见 QingJiAppRoot），高度一变目标位移也跟着变 → 跳。
    //
    // 现在：进出同为 150ms 线性淡变、零位移、零缩放、无弹簧过冲，
    // 两页始终占同一块区域；pop（返回）也复用同一套，方向感不做特殊处理。
    /** 页面淡变统一用线性缓动：进出曲线完全对称，叠加时亮度不塌。 */
    private val pageFade: Easing = LinearEasing

    val pageEnter: EnterTransition =
        fadeIn(animationSpec = tween(durationMillis = Fast, easing = pageFade))

    val pageExit: ExitTransition =
        fadeOut(animationSpec = tween(durationMillis = Fast, easing = pageFade))

    // 返回时不再做「从上方落回 / 往下沉」的方向动画，进出节奏完全一致。
    val popEnter: EnterTransition = pageEnter
    val popExit: ExitTransition = pageExit
}

// ============================================================
// 按压反馈
// ============================================================

/**
 * 按压反馈 A 版（2026-12-20 mulin 选定）：浅主题绿底 + 轻缩 1.5%。
 *
 * 灰色方块根源是裸 clickable 的水波纹按矩形边界铺满、没按圆角裁。
 * 这里 indication = null 不出水波纹，按压时在自身范围内叠一层浅绿
 * （调用方先 clip 圆角时只在圆角内，没 clip 时按 12dp 圆角画），
 * 同时轻缩到 98.5% 回弹。选中态靠底色/描边/对勾长期表达，
 * 不靠按压灰块。禁用态无反馈。
 */
fun Modifier.pressable(
    enabled: Boolean = true,
    cornerRadius: androidx.compose.ui.unit.Dp = 12.dp,
    scaleOnPress: Boolean = true,
    overlayAboveContent: Boolean = false,
    onClick: () -> Unit
): Modifier = composed {
    val interaction = androidx.compose.runtime.remember {
        androidx.compose.foundation.interaction.MutableInteractionSource()
    }
    val pressed by interaction.collectIsPressedAsState()
    val active = pressed && enabled
    val scale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (active && scaleOnPress) 0.985f else 1f,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMedium),
        label = "pressScale"
    )
    val overlayAlpha by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (active) 0.16f else 0f,
        animationSpec = tween(durationMillis = 120),
        label = "pressOverlay"
    )
    val overlay = QingJiGreen
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }.then(
        // 整卡按压时底色要压在卡面之上（卡面近不透明时 drawBehind
        // 会被盖住只剩缩放）；普通行/钮仍画在内容之后不罩文字图标。
        if (overlayAboveContent) Modifier.drawWithContent {
            drawContent()
            if (overlayAlpha > 0f) {
                val r = minOf(cornerRadius.toPx(), size.minDimension / 2f)
                drawRoundRect(
                    color = overlay.copy(alpha = overlayAlpha),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(r)
                )
            }
        } else Modifier
    ).drawBehind {
        if (!overlayAboveContent && overlayAlpha > 0f) {
            // 圆角与元素自身形状一致（卡 20dp/胶囊全圆），不再一律 12dp
            // 露出方角灰边（2026-12-22 mulin 首页各卡灰方块）。
            val r = minOf(cornerRadius.toPx(), size.minDimension / 2f)
            drawRoundRect(
                color = overlay.copy(alpha = overlayAlpha),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(r)
            )
        }
    }.clickable(
        interactionSource = interaction,
        indication = null,
        enabled = enabled,
        onClick = onClick
    )
}

/**
 * 行点击：与 pressable 同一套 A 版反馈（浅绿底 + 轻缩 1.5%）。
 * 旧版纯去涟漪、点了没反应；名字保留不动几十处调用，行为统一。
 */
fun Modifier.clickableNoRipple(enabled: Boolean = true, onClick: () -> Unit): Modifier =
    this.pressable(enabled = enabled, onClick = onClick)

/**
 * 柔和行点击：先按行形状裁圆角，再走 A 版按压（浅绿底 + 轻缩）。
 * 整行裸 clickable 的涟漪是无圆角矩形，压在白卡上像灰色选中卡片。
 */
fun Modifier.softRowClickable(
    shape: Shape = RoundedCornerShape(12.dp),
    enabled: Boolean = true,
    onClick: () -> Unit
): Modifier = this.clip(shape).pressable(enabled = enabled, onClick = onClick)
