package com.qingji.app.ui.components

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import com.qingji.app.ui.LocalAppSettings

/**
 * 触感分级（v1.5.8）：全 App 触感只走这里，不再各页直调 LongPress/TextHandleMove。
 * 语义级而非强度堆叠：轻=刻度/点按，确认=保存/勾选/长按拿起，
 * 警告=删除等危险确认，完成=训练保存成功/成就解锁。
 * 用平台 HapticFeedbackConstants（成熟方案，不手搓波形）；
 * performHapticFeedback 默认尊重系统触感开关（不传 IGNORE_GLOBAL_SETTING），
 * 应用内开关在设置「动效与性能 · 触感反馈」可关。
 */
enum class HapticLevel { Light, Confirm, Warning, Complete }

/** 分级到平台常量的映射（纯函数可单测）；CONFIRM/REJECT 为 API 30+，低版本回落。 */
internal fun hapticConstant(level: HapticLevel, sdkInt: Int): Int = when (level) {
    HapticLevel.Light -> HapticFeedbackConstants.CLOCK_TICK
    HapticLevel.Confirm ->
        if (sdkInt >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM
        else HapticFeedbackConstants.VIRTUAL_KEY
    HapticLevel.Warning ->
        if (sdkInt >= Build.VERSION_CODES.R) HapticFeedbackConstants.REJECT
        else HapticFeedbackConstants.LONG_PRESS
    HapticLevel.Complete ->
        if (sdkInt >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM
        else HapticFeedbackConstants.LONG_PRESS
}

/** 在 View 上触发一级触感；enabled=false（应用内关）直接不震。 */
fun View.performQingJiHaptic(level: HapticLevel, enabled: Boolean) {
    if (!enabled) return
    performHapticFeedback(hapticConstant(level, Build.VERSION.SDK_INT))
}

/**
 * Composable 取触感触发器：读应用内开关，调用方只报语义级。
 * 返回的 lambda 可在手势/指针输入回调里调用（捕获 View 与开关快照）。
 */
@Composable
fun rememberQingJiHaptics(): (HapticLevel) -> Unit {
    val view = LocalView.current
    val enabled = LocalAppSettings.current.hapticsEnabled
    return remember(view, enabled) {
        { level: HapticLevel -> view.performQingJiHaptic(level, enabled) }
    }
}
