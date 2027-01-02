package com.qingji.app.ai.agent

/**
 * AI 管家上下文压缩（本地规则摘要）。
 *
 * 以前只有滑动窗口：只带最近 8 条、单条截 600 字，早期说过的事直接丢，
 * 体感就是「聊久了就忘」。现在超过阈值时，把旧轮次压成一条系统上下文摘要，
 * 最近几轮保留原文，总长度封顶。
 *
 * 原则：
 * - 本地规则摘要优先，不额外调用 AI（不花 token、不等网络、结果确定）。
 * - 摘要只进本次请求的上下文，不落库、不写业务数据；候选卡确认原则不变。
 * - 摘要里明确标注「压缩摘要、可能不完整」，模型不得把摘要当精确事实，
 *   涉及具体数值时应以工具/事实材料为准。
 * - 压缩后仍丢弃了大量内容（stillOverLimit）时，界面应提醒用户开新对话，
 *   不静默失败。
 */
object HistoryCompactor {

    /** 不超过这个条数且总长不超限时不压缩，保持原滑动窗口行为。 */
    const val TRIGGER_TURNS = 8

    /** 总字符数超过这个值也触发压缩（条数少但每条很长时）。 */
    const val TRIGGER_CHARS = 4800

    /** 压缩后保留原文的最近条数。 */
    const val RECENT_KEEP = 6

    /** 摘要字符上限。 */
    const val SUMMARY_MAX_CHARS = 1200

    /** 单条原文进上下文的字符上限（与 ContextBuilder 的截断口径一致）。 */
    const val TURN_MAX_CHARS = 600

    /** 历史总预算：摘要 + 最近原文，封顶。 */
    const val TOTAL_MAX_CHARS = SUMMARY_MAX_CHARS + RECENT_KEEP * TURN_MAX_CHARS

    data class Result(
        /** 早期对话摘要；null = 未触发压缩。 */
        val summary: String?,
        /** 保留原文的最近轮次。 */
        val recent: List<ChatTurn>,
        /** 被压缩掉的条数。 */
        val compactedCount: Int = 0,
        /**
         * 压缩后仍超限：摘要预算装不下早期要点、丢弃了很多内容。
         * 界面据此提醒用户开新对话窗口。
         */
        val stillOverLimit: Boolean = false
    ) {
        /** 进上下文的历史总字符数（摘要 + 原文按单条上限截断后）。 */
        val totalChars: Int
            get() = (summary?.length ?: 0) +
                recent.sumOf { minOf(it.text.trim().length, TURN_MAX_CHARS) }
    }

    /**
     * 单条轮次的压缩素材（要点片段 + 长度）。增量缓存按条缓存它，
     * 新消息只算新条目，摘要组装口径与全量完全一致。
     */
    internal data class TurnDigest(
        val role: String,
        val snippet: String?,
        val trimmedLength: Int
    )

    internal fun digestOf(turn: ChatTurn): TurnDigest = TurnDigest(
        role = turn.role,
        snippet = snippetOf(turn),
        trimmedLength = turn.text.trim().length
    )

    fun compact(history: List<ChatTurn>): Result {
        val turns = history.filter { it.text.isNotBlank() }
        return compactWithDigests(turns, turns.map { digestOf(it) })
    }

    internal fun compactWithDigests(
        turns: List<ChatTurn>,
        digests: List<TurnDigest>
    ): Result {
        if (turns.isEmpty()) return Result(summary = null, recent = emptyList())

        val totalChars = digests.sumOf { it.trimmedLength }
        if (turns.size <= TRIGGER_TURNS && totalChars <= TRIGGER_CHARS) {
            return Result(summary = null, recent = turns.takeLast(TRIGGER_TURNS))
        }

        val recent = turns.takeLast(RECENT_KEEP)
        val older = turns.dropLast(RECENT_KEEP)
        if (older.isEmpty()) return Result(summary = null, recent = recent)

        val (summary, dropped) = summarize(digests.dropLast(RECENT_KEEP))
        return Result(
            summary = summary,
            recent = recent,
            compactedCount = older.size,
            // 丢弃要点多说明早期信息已经压不住了，继续聊只会越忘越多。
            stillOverLimit = dropped >= 10 || older.size >= 60
        )
    }

    /**
     * 本地规则摘要：用户原话优先（偏好、纠正、目标都在里面），
     * 助手只留结论首句。去重、限长，超预算的条目计数为 dropped。
     */
    private fun summarize(older: List<TurnDigest>): Pair<String, Int> {
        val userCount = older.count { it.role != "assistant" }
        val assistantCount = older.size - userCount
        val header = "早期对话摘要（本地压缩，共 ${older.size} 条：用户 $userCount / 助手 $assistantCount；" +
            "可能不完整，不得当作精确事实，具体数值以工具与事实材料为准）："

        val lines = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        var dropped = 0
        var used = header.length

        // 先用户、后助手；同角色内保持时间顺序。
        val ordered = older.filter { it.role != "assistant" } + older.filter { it.role == "assistant" }
        for (turn in ordered) {
            val snippet = turn.snippet ?: continue
            if (!seen.add(snippet)) continue
            val line = if (turn.role == "assistant") "- 助手曾答：$snippet" else "- 用户曾说：$snippet"
            if (used + line.length + 1 > SUMMARY_MAX_CHARS) {
                dropped++
                continue
            }
            lines += line
            used += line.length + 1
        }
        if (dropped > 0) {
            val note = "- （另有 $dropped 条早期内容因长度上限未纳入摘要）"
            if (used + note.length + 1 <= SUMMARY_MAX_CHARS) lines += note
        }
        return (header + "\n" + lines.joinToString("\n")).take(SUMMARY_MAX_CHARS) to dropped
    }

    /** 抽一条的要点：去 markdown/JSON 噪声，取首句，限长。 */
    private fun snippetOf(turn: ChatTurn): String? {
        val cleaned = turn.text
            .replace(Regex("```[\\s\\S]*?```"), " ")
            .replace(Regex("[#>*`_\\[\\]{}]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (cleaned.length < 2) return null
        val maxLen = if (turn.role == "assistant") 70 else 90
        val firstSentence = cleaned.split(Regex("(?<=[。！？!?；;])")).firstOrNull()?.trim().orEmpty()
        val base = if (firstSentence.length in 4..maxLen) firstSentence else cleaned
        return if (base.length <= maxLen) base else base.take(maxLen) + "…"
    }

    /** 是否为输出截断类错误（连续出现时提醒开新对话）。 */
    fun isTruncationError(message: String?): Boolean {
        if (message.isNullOrBlank()) return false
        return message.contains("截断") ||
            message.contains("Token 上限") ||
            message.contains("token 上限") ||
            message.contains("finish_reason=length") ||
            message.contains("输出被") && message.contains("上限")
    }
}
