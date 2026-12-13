package com.qingji.app.domain

/**
 * QJ-ONBOARDING-3STEP-V1 三步引导状态机（纯逻辑，可单测）。
 * 状态存 DataStore 字符串：pending=首次设置完成待展示，in_progress=进行中，
 * completed/skipped=终态不再自动弹。null=老用户升级前无此键，永不自动弹（只可设置重看）。
 */
object Guide3StepRules {
    const val PENDING = "pending"
    const val IN_PROGRESS = "in_progress"
    const val COMPLETED = "completed"
    const val SKIPPED = "skipped"
    const val STEP_COUNT = 3

    fun shouldAutoShow(state: String?): Boolean = state == PENDING || state == IN_PROGRESS

    fun onStarted(state: String?): String? =
        if (shouldAutoShow(state)) IN_PROGRESS else state

    fun onSkipped(state: String?): String? =
        if (shouldAutoShow(state)) SKIPPED else state

    fun onCompleted(state: String?): String? =
        if (shouldAutoShow(state)) COMPLETED else state

    fun clampStep(step: Int): Int = step.coerceIn(0, STEP_COUNT - 1)
}
