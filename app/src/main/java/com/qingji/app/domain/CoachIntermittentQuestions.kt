package com.qingji.app.domain

import com.qingji.app.domain.memory.MemoryCategory

/**
 * AI 间歇询问（v1.5.8）：不做长问卷，管家在对话间歇顺带问一个健康档案问题。
 *
 * 纯逻辑，只定「问什么、什么时候能问、问过不再提」；状态存取在
 * AiMemoryPrefs，展示在 AI 管家页。答案不自动写入：用户回答后先变成
 * 记忆候选，点确认才走 MemoryManager.captureConfirmedCandidate 落长期记忆，
 * 与既有「先提议、确认后存」同一条链路。人格只影响卡片上的称呼，
 * 问题本身与事实口径不随人格变。
 */
object CoachIntermittentQuestions {

    /** 两次提问至少间隔 3 天：间歇顺带问，不是连环问卷。 */
    const val COOLDOWN_MS: Long = 3L * 24 * 60 * 60 * 1000

    /** 答案拼进记忆候选后的总长上限，与 MemoryManager.MAX_CONTENT_CHARS 对齐。 */
    const val MAX_CANDIDATE_CHARS = 120

    data class Question(
        val id: String,
        val category: MemoryCategory,
        /** 中文原文即 L10n 键，界面用 s() 取英文。 */
        val questionZh: String,
        /** 答案前拼的系统前缀（按界面语言生成，不翻译用户答案本身）。 */
        val memoryPrefixZh: String
    )

    /** 问题池：围绕教练排计划/配餐真正用得上的档案，一次只问一个。 */
    val POOL: List<Question> = listOf(
        Question(
            id = "goal_focus",
            category = MemoryCategory.GOAL,
            questionZh = "你现在最想先达成的是减脂、增肌，还是保持状态？",
            memoryPrefixZh = "当前主要目标："
        ),
        Question(
            id = "equipment",
            category = MemoryCategory.TRAINING,
            questionZh = "你平时能用什么器械？比如健身房、哑铃，还是只能徒手？",
            memoryPrefixZh = "可用器械："
        ),
        Question(
            id = "injury",
            category = MemoryCategory.TRAINING,
            questionZh = "有没有哪里受过伤、或者一练就疼，需要避开的？没有也可以直说没有。",
            memoryPrefixZh = "伤病与需避开的部位："
        ),
        Question(
            id = "diet_avoid",
            category = MemoryCategory.NUTRITION,
            questionZh = "饮食上有什么忌口、过敏，或者特别不爱吃的？",
            memoryPrefixZh = "饮食忌口与偏好："
        ),
        Question(
            id = "weekly_schedule",
            category = MemoryCategory.TRAINING,
            questionZh = "你一周大概能练几天、每次能留出多久？",
            memoryPrefixZh = "每周可训练时间："
        ),
        Question(
            id = "diet_pattern",
            category = MemoryCategory.NUTRITION,
            questionZh = "你平时吃饭是自己做多，还是外卖和食堂多？",
            memoryPrefixZh = "日常吃饭方式："
        )
    )

    /**
     * 本地维护的提问状态：问过（含跳过）与答过的都不再提，
     * 用户点了「以后别问了」整体关闭，lastAskedAtMs 管冷却。
     */
    data class State(
        val askedIds: Set<String> = emptySet(),
        val answeredIds: Set<String> = emptySet(),
        val optedOut: Boolean = false,
        val lastAskedAtMs: Long = 0L
    )

    /**
     * 现在能不能问、问哪一个。克制触发：
     * - 用户关掉、正在生成、有待确认候选/提案等忙碌态（busy）都不问；
     * - 还没有一轮完整对话（hasCompletedExchange=false）不问，不打断记录流程；
     * - 距上次提问没过冷却不问；池里都问过/答过就不再问。
     */
    fun nextQuestion(
        state: State,
        nowMs: Long,
        hasCompletedExchange: Boolean,
        busy: Boolean
    ): Question? {
        if (state.optedOut || busy || !hasCompletedExchange) return null
        if (state.lastAskedAtMs > 0L && nowMs - state.lastAskedAtMs < COOLDOWN_MS) return null
        return POOL.firstOrNull { it.id !in state.askedIds && it.id !in state.answeredIds }
    }

    /** 跳过：记为已问（不再提这一题），冷却从这次算。 */
    fun markSkipped(state: State, questionId: String, nowMs: Long): State =
        state.copy(askedIds = state.askedIds + questionId, lastAskedAtMs = nowMs)

    /** 回答：记为已答（不再提），冷却从这次算；答案本身不存进状态。 */
    fun markAnswered(state: State, questionId: String, nowMs: Long): State =
        state.copy(
            askedIds = state.askedIds + questionId,
            answeredIds = state.answeredIds + questionId,
            lastAskedAtMs = nowMs
        )

    /** 以后别问了：整体关闭，之后 nextQuestion 恒为 null。 */
    fun optOut(state: State): State = state.copy(optedOut = true)

    /**
     * 答案 → 记忆候选文案。空白答案返回 null（不生成候选）；
     * 前缀由调用方按界面语言传入，用户答案原样保留、只做长度上限。
     */
    fun candidateContent(question: Question, answer: String, localizedPrefix: String): String? {
        val trimmed = answer.trim().trimEnd('。', '.', '！', '!')
        if (trimmed.isBlank()) return null
        return (localizedPrefix + trimmed).take(MAX_CANDIDATE_CHARS)
    }

    /** 状态里的 id 集合与存储字符串互转（逗号分隔，只认池内 id，坏数据丢弃）。 */
    fun encodeIds(ids: Set<String>): String =
        POOL.map { it.id }.filter { it in ids }.joinToString(",")

    fun decodeIds(raw: String?): Set<String> {
        val known = POOL.map { it.id }.toSet()
        return raw.orEmpty().split(',').map { it.trim() }.filter { it in known }.toSet()
    }
}
