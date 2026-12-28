package com.qingji.app.data.sticker

import android.content.Context
import com.qingji.app.util.AppErrorLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 首次缺失离线模型的一键确认下载引导（2026-12-28 工单 C）。
 *
 * 触发口径：贴纸已降级拍立得、ML Kit 不可用/冷却（无 GMS 等）、
 * 离线模型未下载，且用户 7 天内没点过「暂不」。有 GMS 且 ML Kit
 * 正常的用户永远不会看到这个弹窗。
 *
 * 状态流由主界面宿主（QingJiAppRoot）观察并弹窗；确认下载成功后
 * 宿主回调仓库对 [Prompt.logId] 自动重抠，替换拍立得方图。
 */
object OfflineCutoutPrompt {

    data class Prompt(val logId: Long, val imagePath: String)

    private const val PREFS_NAME = "food_sticker"
    private const val PREF_DISMISSED_UNTIL = "offline_model_prompt_dismissed_until"
    const val DISMISS_COOLDOWN_MS = 7L * 24 * 60 * 60 * 1000

    private val _state = MutableStateFlow<Prompt?>(null)
    val state: StateFlow<Prompt?> = _state

    /** 纯逻辑判定（可单测）：是否该弹引导。 */
    internal fun shouldPrompt(
        modelDownloaded: Boolean,
        mlKitMayRun: Boolean,
        dismissedUntilMs: Long,
        nowMs: Long
    ): Boolean =
        !modelDownloaded && !mlKitMayRun && nowMs >= dismissedUntilMs

    /**
     * 贴纸降级后调用：满足条件才发出待引导事件（同图重复触发只留最新）。
     * [mlKitMayRun] 由生成器按 ML Kit 状态机判定后传入。
     */
    fun maybeRequest(
        context: Context,
        logId: Long,
        imagePath: String,
        mlKitMayRun: Boolean
    ) {
        val dismissedUntil = context
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(PREF_DISMISSED_UNTIL, 0L)
        if (!shouldPrompt(
                modelDownloaded = U2NetpModel.isDownloaded(context),
                mlKitMayRun = mlKitMayRun,
                dismissedUntilMs = dismissedUntil,
                nowMs = System.currentTimeMillis()
            )
        ) return
        AppErrorLog.record(
            "离线抠图模型",
            "ML Kit 不可用且离线模型未下载，发出下载引导 logId=$logId " +
                "tier=${CutoutModelSpec.current.tier} " +
                "sizeBytes=${CutoutModelSpec.current.sizeBytes}",
            null
        )
        _state.value = Prompt(logId, imagePath)
    }

    /** 用户点「暂不」：7 天内不再自动弹，设置页入口保留。 */
    fun dismiss(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(
                PREF_DISMISSED_UNTIL,
                System.currentTimeMillis() + DISMISS_COOLDOWN_MS
            )
            .apply()
        _state.value = null
        AppErrorLog.record("离线抠图模型", "用户暂不下载离线模型，7 天内不再自动引导", null)
    }

    /** 弹窗已处理（确认下载/下载结束）后清状态，不记冷却。 */
    fun consume() {
        _state.value = null
    }
}
