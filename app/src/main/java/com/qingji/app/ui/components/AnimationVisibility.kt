package com.qingji.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.isActive

/**
 * 循环动效可见性闸门（水杯波浪 / 进度条特效共用）。
 *
 * 以前只看生命周期 RESUMED：切 Tab、退后台能停，但同一页里滚出屏幕的
 * 水杯/进度条仍在组合中，会继续逐帧绘制，白占 CPU 与内存分配。
 * 现在三条件全满足才动：用户开关开 + 页面在前台（RESUMED，
 * 切 Tab 后 NavBackStackEntry 降到 STARTED 即停）+ 组件本体与窗口有交集
 * （滚出屏幕、被整页盖住即停，滚回来自动恢复，相位不重置）。
 *
 * 返回 (是否可动, 要挂到组件上的 Modifier)。位置回调只在可见性翻转时写状态，
 * 滚动过程中不逐帧重组。
 */
@Composable
fun rememberAnimationActive(enabled: Boolean): Pair<Boolean, Modifier> {
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumed by remember(lifecycleOwner) {
        mutableStateOf(
            lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        )
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> resumed = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> resumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var onScreen by remember { mutableStateOf(true) }
    val modifier = remember {
        Modifier.onGloballyPositioned { coords ->
            var rootCoords = coords
            while (rootCoords.parentCoordinates != null) {
                rootCoords = rootCoords.parentCoordinates!!
            }
            val root = rootCoords.size
            val b = coords.boundsInRoot()
            val visible = coords.isAttached && isBoundsVisible(
                left = b.left, top = b.top, right = b.right, bottom = b.bottom,
                rootWidth = root.width.toFloat(), rootHeight = root.height.toFloat()
            )
            if (visible != onScreen) onScreen = visible
        }
    }
    return (enabled && resumed && onScreen) to modifier
}

/** 组件矩形与窗口矩形是否有交集（纯函数，可单测）。 */
internal fun isBoundsVisible(
    left: Float, top: Float, right: Float, bottom: Float,
    rootWidth: Float, rootHeight: Float
): Boolean {
    if (rootWidth <= 0f || rootHeight <= 0f) return false
    return right > 0f && bottom > 0f && left < rootWidth && top < rootHeight
}

/**
 * 循环相位推进：约 30 帧/秒封顶，不跟 90/120Hz 刷新率逐帧重绘。
 * 波浪/流光都是慢速循环，30 帧视觉无差，绘制与分配直接减半以上。
 * [periodMillis] 为一个完整周期；相位 0→1 后归零（调用方保证首尾视觉一致）。
 * 协程被取消（离页/离屏）即停，恢复时从冻结相位续跑不跳。
 */
internal suspend fun runCappedPhaseLoop(
    periodMillis: Long,
    currentPhase: () -> Float,
    setPhase: suspend (Float) -> Unit
) {
    var lastFrame = 0L
    while (kotlinx.coroutines.currentCoroutineContext().isActive) {
        val frame = withFrameMillis { it }
        if (lastFrame == 0L) {
            lastFrame = frame
        } else {
            val elapsed = frame - lastFrame
            if (elapsed >= PHASE_FRAME_INTERVAL_MS) {
                lastFrame = frame
                setPhase((currentPhase() + elapsed.toFloat() / periodMillis.toFloat()) % 1f)
            }
        }
    }
}

/** 相位推进最小间隔：约 30fps。 */
internal const val PHASE_FRAME_INTERVAL_MS = 33L
