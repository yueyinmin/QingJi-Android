package com.qingji.app.ai.memory

import com.qingji.app.data.ai.MemoryStore
import com.qingji.app.domain.memory.MemoryCategory
import com.qingji.app.domain.memory.MemoryRecord
import com.qingji.app.domain.memory.MemorySource
import com.qingji.app.domain.memory.MemoryStatus
import com.qingji.app.domain.memory.MemoryTruth
import com.qingji.app.ui.viewmodel.MemoryViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.6.0 记忆可视化补齐：关键词搜索与类别筛选叠加、摘要计数、
 * 已失效恢复生效（已过期不可恢复）、删除撤销整条写回（冲突不覆盖）。
 */
class MemoryVisibilityTest {

    private val now = 1_800_000_000_000L

    private fun record(
        id: String,
        content: String,
        category: MemoryCategory = MemoryCategory.NUTRITION,
        truth: MemoryTruth = MemoryTruth.USER_FACT,
        status: MemoryStatus = MemoryStatus.ACTIVE
    ) = MemoryRecord(
        id = id,
        category = category,
        content = content,
        truthType = truth,
        source = MemorySource.USER_INPUT,
        dedupeKey = "key-$id",
        createdAt = now,
        updatedAt = now,
        status = status
    )

    private class FakeStore : MemoryStore {
        val items = mutableListOf<MemoryRecord>()
        override fun observeActive(): Flow<List<MemoryRecord>> =
            flowOf(items.filter { it.status == MemoryStatus.ACTIVE })
        override fun observeAll(): Flow<List<MemoryRecord>> = flowOf(items.toList())
        override suspend fun all(): List<MemoryRecord> = items.toList()
        override suspend fun activeByCategories(
            categories: Set<MemoryCategory>,
            limit: Int
        ): List<MemoryRecord> = items
            .filter { it.status == MemoryStatus.ACTIVE && it.category in categories }
            .take(limit)
        override suspend fun findById(id: String): MemoryRecord? = items.firstOrNull { it.id == id }
        override suspend fun findByDedupeKey(dedupeKey: String): MemoryRecord? =
            items.firstOrNull { it.dedupeKey == dedupeKey }
        override suspend fun findBySourceRef(sourceRef: String): List<MemoryRecord> =
            items.filter { it.sourceRef == sourceRef }
        override suspend fun insert(record: MemoryRecord): Boolean {
            if (items.any { it.id == record.id || it.dedupeKey == record.dedupeKey }) return false
            items += record
            return true
        }
        override suspend fun updateContent(
            id: String, content: String, category: MemoryCategory, truth: MemoryTruth,
            source: MemorySource, dedupeKey: String, updatedAt: Long
        ) = Unit
        override suspend fun updateStatus(id: String, status: MemoryStatus, updatedAt: Long) {
            val index = items.indexOfFirst { it.id == id }
            if (index >= 0) items[index] = items[index].copy(status = status, updatedAt = updatedAt)
        }
        override suspend fun upgradeTruth(
            id: String, truth: MemoryTruth, source: MemorySource, updatedAt: Long
        ) = Unit
        override suspend fun delete(id: String) { items.removeAll { it.id == id } }
        override suspend fun deleteBySourceRefs(sourceRefs: List<String>) = Unit
        override suspend fun invalidateBySourceRefs(sourceRefs: List<String>, now: Long) = Unit
        override suspend fun invalidateDangling(now: Long): Int = 0
        override suspend fun clearAll() = items.clear()
        override suspend fun expireOverdue(now: Long): Int = 0
    }

    @Test
    fun `搜索过滤内容与类别标签并与类别筛选叠加`() {
        val memories = listOf(
            record("1", "我不吃香菜", MemoryCategory.NUTRITION),
            record("2", "膝盖不好少深蹲", MemoryCategory.TRAINING),
            record("3", "喜欢吃香菜拌牛肉", MemoryCategory.PREFERENCE)
        )
        // 内容命中
        assertEquals(
            listOf("1", "3"),
            MemoryViewModel.UiState.filterVisible(memories, null, "香菜").map { it.id }
        )
        // 类别标签命中
        assertEquals(
            listOf("2"),
            MemoryViewModel.UiState.filterVisible(memories, null, "训练").map { it.id }
        )
        // 与类别筛选叠加
        assertEquals(
            listOf("1"),
            MemoryViewModel.UiState.filterVisible(memories, MemoryCategory.NUTRITION, "香菜")
                .map { it.id }
        )
        // 空关键词不筛
        assertEquals(3, MemoryViewModel.UiState.filterVisible(memories, null, "  ").size)
        assertTrue(MemoryViewModel.UiState.filterVisible(memories, null, "不存在").isEmpty())
    }

    @Test
    fun `摘要计数生效已失效推断待确认`() {
        val state = MemoryViewModel.UiState(
            memories = listOf(
                record("1", "生效事实"),
                record("2", "已失效", status = MemoryStatus.INVALIDATED),
                record("3", "推断待确认", truth = MemoryTruth.INFERRED),
                record("4", "推断已失效", truth = MemoryTruth.INFERRED, status = MemoryStatus.INVALIDATED),
                record("5", "已过期", status = MemoryStatus.EXPIRED)
            )
        )
        assertEquals(2, state.activeCount)
        assertEquals(2, state.invalidatedCount)
        assertEquals(1, state.pendingInferenceCount)
    }

    @Test
    fun `已失效可恢复生效已过期不可恢复`() = runTest {
        val store = FakeStore()
        val invalidated = record("1", "旧目标", status = MemoryStatus.INVALIDATED)
        val expired = record("2", "过期目标", status = MemoryStatus.EXPIRED)
        val active = record("3", "生效中")
        store.items += listOf(invalidated, expired, active)

        assertTrue(MemoryManager.restore(store, invalidated, now + 1))
        assertEquals(MemoryStatus.ACTIVE, store.findById("1")!!.status)

        assertFalse(MemoryManager.restore(store, expired, now + 1))
        assertEquals(MemoryStatus.EXPIRED, store.findById("2")!!.status)

        assertFalse(MemoryManager.restore(store, active, now + 1))
    }

    @Test
    fun `删除撤销按原记录整条写回冲突不覆盖`() = runTest {
        val store = FakeStore()
        val original = record("1", "我不吃香菜", status = MemoryStatus.INVALIDATED)
        store.items += original

        MemoryManager.delete(store, original)
        assertTrue(store.items.isEmpty())

        assertTrue(MemoryManager.undoDelete(store, original))
        assertEquals(original, store.findById("1"))

        // 再撤销一次：同 id 已存在，冲突返回 false 且不覆盖
        assertFalse(MemoryManager.undoDelete(store, original.copy(content = "改过的内容")))
        assertEquals("我不吃香菜", store.findById("1")!!.content)

        // 同内容不同 id（dedupeKey 冲突）同样不写回
        val duplicate = original.copy(id = "2")
        assertFalse(MemoryManager.undoDelete(store, duplicate))
        assertEquals(1, store.items.size)
    }
}
