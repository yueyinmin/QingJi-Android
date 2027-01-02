package com.qingji.app.ai.agent

/**
 * 会话上下文压缩增量缓存（v1.6.0）。
 *
 * 此前 AiChatViewModel 每轮对全部历史 compactChatHistory 全量重算：
 * 每条旧消息的要点片段（去 markdown/JSON 噪声、取首句）反复跑正则。
 * 现在按会话缓存每条轮次的 [HistoryCompactor.TurnDigest]：
 * - 缓存键 = 会话 id，条目与消息序列按 消息 id + 内容指纹 对齐；
 * - 新消息只增量算新条目的 digest，摘要组装只在 older 集合变化
 *   （跨过压缩阈值/窗口滑动）时按既有口径重组，封顶与触发条件不变；
 * - 历史被编辑/删除/截断时，前缀对齐在第一处不一致处截断重算，
 *   不会拿旧摘要冒充新历史；
 * - 切换会话各用各的条目、互不串；切换模型不影响缓存
 *   （摘要是本地规则产物，与模型无关，热切后继续命中）。
 *
 * 结果与 [HistoryCompactor.compact] 全量计算逐字一致（单测证明），
 * 本类只省重复计算，不改压缩口径。
 */
class HistoryCompactionCache(
    private val maxConversations: Int = 4
) {
    private data class Entry(
        val fingerprints: MutableList<Int>,
        val digests: MutableList<HistoryCompactor.TurnDigest>
    )

    // LinkedHashMap 插入序淘汰最久未新建的会话条目，防长驻内存无限涨。
    private val entries = LinkedHashMap<String, Entry>()

    /** 累计 digest 计算条数（单测证明缓存命中不重算、新消息只算增量）。 */
    internal var digestComputations: Int = 0
        private set

    /**
     * @param conversationId 会话 id；为空时不缓存、直接全量（口径不变）。
     * @param history 已按发送口径过滤的历史轮次（不含当前问题）。
     */
    fun compact(conversationId: String, history: List<ChatTurn>): HistoryCompactor.Result {
        val turns = history.filter { it.text.isNotBlank() }
        if (conversationId.isBlank() || turns.isEmpty()) {
            return HistoryCompactor.compact(turns)
        }
        val entry = entries.getOrPut(conversationId) {
            Entry(mutableListOf(), mutableListOf())
        }
        while (entries.size > maxConversations) {
            entries.remove(entries.keys.first())
        }
        // 前缀对齐：第一处指纹不一致（编辑/删除/换会话内容）起全部失效。
        var prefix = 0
        val limit = minOf(entry.fingerprints.size, turns.size)
        while (prefix < limit && entry.fingerprints[prefix] == fingerprint(turns[prefix])) {
            prefix++
        }
        while (entry.fingerprints.size > prefix) {
            entry.fingerprints.removeAt(entry.fingerprints.lastIndex)
            entry.digests.removeAt(entry.digests.lastIndex)
        }
        for (i in prefix until turns.size) {
            entry.fingerprints += fingerprint(turns[i])
            entry.digests += HistoryCompactor.digestOf(turns[i])
            digestComputations++
        }
        return HistoryCompactor.compactWithDigests(turns, entry.digests.toList())
    }

    /** 会话删除/重置时清掉条目，避免同 id 复用串到旧摘要。 */
    fun invalidate(conversationId: String) {
        entries.remove(conversationId)
    }

    private fun fingerprint(turn: ChatTurn): Int {
        var hash = turn.id.hashCode()
        hash = 31 * hash + turn.role.hashCode()
        hash = 31 * hash + turn.text.hashCode()
        return hash
    }
}
