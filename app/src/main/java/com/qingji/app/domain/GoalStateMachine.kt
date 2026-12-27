package com.qingji.app.domain

/**
 * v1.5.8 Goal 状态机最小版（自律目标）。
 *
 * 现有模型：SelfDisciplineGoalEntity 只有 isEnabled（进行中/已暂停），
 * 周期表有 active/ended + endReason。最小增量不升 Room：状态 token
 * 存现有的 self_discipline_settings 键值表（key = goal_state_<id>，
 * 备份本来就带 settings 段，状态跟着备份走），isEnabled 继续做
 * 「是否进行中」的同步镜像——首页、主要目标、设置页现有的 isEnabled
 * 过滤不用改，完成/放弃的目标自动不再突出显示。
 *
 * 流转规则：
 * - 进行中 → 暂停 / 完成 / 放弃
 * - 已暂停 → 进行中（恢复）/ 完成 / 放弃
 * - 已完成 → 进行中（恢复，历史保留）
 * - 已放弃 → 进行中（恢复，历史保留）
 * - 已完成/已放弃不能直接变暂停或互相转换，要先恢复进行中，
 *   避免「完成」和「放弃」被误触改来改去分不清。
 * - 同状态流转是无操作（幂等），不报错。
 */
enum class GoalState(val token: String) {
    ACTIVE("active"),
    PAUSED("paused"),
    COMPLETED("completed"),
    ABANDONED("abandoned");

    /** 是否算「进行中」：与 goal.isEnabled 镜像同步的唯一口径。 */
    val isEnabledMirror: Boolean get() = this == ACTIVE

    companion object {
        fun fromToken(token: String?): GoalState? =
            entries.firstOrNull { it.token == token?.trim()?.lowercase() }
    }
}

object GoalStateMachine {

    /** settings 表里存状态的 key 前缀。 */
    const val SETTING_KEY_PREFIX = "goal_state_"

    fun settingKey(goalId: Long): String = SETTING_KEY_PREFIX + goalId

    /** 从 settings key 反解 goalId，不是状态 key 返回 null。 */
    fun goalIdFromSettingKey(key: String): Long? =
        if (key.startsWith(SETTING_KEY_PREFIX)) {
            key.removePrefix(SETTING_KEY_PREFIX).toLongOrNull()
        } else {
            null
        }

    /**
     * 解析目标当前状态：有存量 token 以 token 为准；
     * 老数据/老备份没有 token，按 isEnabled 推导（启用=进行中，
     * 停用=已暂停），不把老暂停误判成完成/放弃。
     */
    fun resolve(storedToken: String?, isEnabled: Boolean): GoalState =
        GoalState.fromToken(storedToken)
            ?: if (isEnabled) GoalState.ACTIVE else GoalState.PAUSED

    /** 允许的流转（不含同状态无操作）。 */
    fun canTransition(from: GoalState, to: GoalState): Boolean = when (from) {
        GoalState.ACTIVE -> to != GoalState.ACTIVE
        GoalState.PAUSED -> to != GoalState.PAUSED
        GoalState.COMPLETED, GoalState.ABANDONED -> to == GoalState.ACTIVE
    }

    /**
     * 校验并返回流转结果：同状态返回原状态（幂等无操作），
     * 不允许的流转返回 null，调用方明说失败、不写库。
     */
    fun transition(from: GoalState, to: GoalState): GoalState? = when {
        from == to -> from
        canTransition(from, to) -> to
        else -> null
    }

    /** 界面可点的下一步动作（顺序即展示顺序）。 */
    fun nextStates(from: GoalState): List<GoalState> = when (from) {
        GoalState.ACTIVE -> listOf(GoalState.PAUSED, GoalState.COMPLETED, GoalState.ABANDONED)
        GoalState.PAUSED -> listOf(GoalState.ACTIVE, GoalState.COMPLETED, GoalState.ABANDONED)
        GoalState.COMPLETED, GoalState.ABANDONED -> listOf(GoalState.ACTIVE)
    }
}
