package com.qingji.app.ai.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.6.0 会话缓存增量：增量结果与全量逐字一致、命中不重算、
 * 新消息只算增量、会话隔离、历史编辑失效。
 */
class HistoryCompactionCacheTest {

    private fun turns(count: Int, prefix: String = "m"): List<ChatTurn> =
        (1..count).map { i ->
            if (i % 2 == 1) {
                ChatTurn("user", "我第 $i 次说：目标体重 70 公斤，不吃香菜。", "$prefix-$i")
            } else {
                ChatTurn("assistant", "好的，已记下第 $i 条。后续还有很多解释文字。", "$prefix-$i")
            }
        }

    @Test
    fun incremental_matchesFullCompaction() {
        val cache = HistoryCompactionCache()
        var history = turns(4)
        assertEquals(HistoryCompactor.compact(history), cache.compact("c1", history))
        // 逐轮追加，跨过压缩阈值后摘要出现，每一步都与全量一致
        for (count in 6..30 step 2) {
            history = turns(count)
            assertEquals(
                "count=$count",
                HistoryCompactor.compact(history),
                cache.compact("c1", history)
            )
        }
        assertTrue(cache.compact("c1", history).summary != null)
    }

    @Test
    fun cacheHit_doesNotRecompute_andAppendOnlyComputesNew() {
        val cache = HistoryCompactionCache()
        val history = turns(20)
        cache.compact("c1", history)
        val afterFirst = cache.digestComputations
        assertEquals(20, afterFirst)
        // 同一历史再算（候选重试/热切模型后下一条前）：零重算
        cache.compact("c1", history)
        assertEquals(afterFirst, cache.digestComputations)
        // 追加一轮两条：只算新增两条
        cache.compact("c1", turns(22))
        assertEquals(afterFirst + 2, cache.digestComputations)
    }

    @Test
    fun conversations_doNotShareEntries() {
        val cache = HistoryCompactionCache()
        val a = turns(20, "a")
        val b = (1..20).map { i ->
            ChatTurn("user", "另一个会话的第 $i 条完全不同的内容。", "b-$i")
        }
        assertEquals(HistoryCompactor.compact(a), cache.compact("conv-a", a))
        assertEquals(HistoryCompactor.compact(b), cache.compact("conv-b", b))
        // 回到 A 仍命中自己的条目，不串 B 的摘要
        val before = cache.digestComputations
        assertEquals(HistoryCompactor.compact(a), cache.compact("conv-a", a))
        assertEquals(before, cache.digestComputations)
    }

    @Test
    fun editedHistory_invalidatesFromEditPoint() {
        val cache = HistoryCompactionCache()
        val history = turns(20)
        cache.compact("c1", history)
        val edited = history.toMutableList().also {
            it[3] = it[3].copy(text = "改过的内容：目标改成 65 公斤。")
        }
        val before = cache.digestComputations
        assertEquals(HistoryCompactor.compact(edited), cache.compact("c1", edited))
        // 编辑点之后全部重算（20-3 条），编辑点之前命中
        assertEquals(before + 17, cache.digestComputations)
    }

    @Test
    fun blankConversation_fallsBackToFull() {
        val cache = HistoryCompactionCache()
        val history = turns(20)
        assertEquals(HistoryCompactor.compact(history), cache.compact("", history))
        assertEquals(0, cache.digestComputations)
    }
}
