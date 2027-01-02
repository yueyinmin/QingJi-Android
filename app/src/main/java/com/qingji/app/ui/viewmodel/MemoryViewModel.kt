package com.qingji.app.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.qingji.app.ui.i18n.sNow
import com.qingji.app.ai.memory.MemoryManager
import com.qingji.app.data.ai.MemoryStore
import com.qingji.app.data.ai.RoomMemoryStore
import com.qingji.app.data.local.ai.AiDatabase
import com.qingji.app.data.prefs.AiMemoryPrefs
import com.qingji.app.domain.memory.MemoryCategory
import com.qingji.app.domain.memory.MemoryRecord
import com.qingji.app.domain.memory.MemoryStatus
import com.qingji.app.domain.memory.MemoryTruth
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 长期记忆管理页（阶段 I）。
 *
 * 只做「看、筛、改、失效、删、关类别」六件事，
 * 不提供任何写入新记忆的入口——新记忆只能来自用户在对话里明确说「记住…」。
 */
class MemoryViewModel private constructor(
    app: Application,
    private val store: MemoryStore,
    private val now: () -> Long
) : AndroidViewModel(app) {

    data class UiState(
        val memories: List<MemoryRecord> = emptyList(),
        val filter: MemoryCategory? = null,
        /** v1.6.0 关键词搜索，与类别筛选叠加（过滤内容与类别标签）。 */
        val query: String = "",
        val disabled: Set<MemoryCategory> = emptySet(),
        val message: String? = null,
        /** v1.6.0 刚删掉的那条：消息带撤销动作，撤销按原记录整条写回。 */
        val undoRecord: MemoryRecord? = null
    ) {
        val visible: List<MemoryRecord>
            get() = filterVisible(memories, filter, query)

        val activeCount: Int get() = memories.count { it.status == MemoryStatus.ACTIVE }

        /** 已失效计数（不含已过期，过期单独算在总数里）。 */
        val invalidatedCount: Int get() = memories.count { it.status == MemoryStatus.INVALIDATED }

        /** 推断待确认计数：AI 推断且仍生效、还没被用户确认成事实的。 */
        val pendingInferenceCount: Int
            get() = memories.count {
                it.truthType == MemoryTruth.INFERRED && it.status == MemoryStatus.ACTIVE
            }

        companion object {
            /**
             * 搜索 + 类别筛选的纯函数（可单测）：先按类别筛，再按关键词筛
             * 内容与类别标签（大小写不敏感）；关键词为空不筛。
             */
            fun filterVisible(
                memories: List<MemoryRecord>,
                filter: MemoryCategory?,
                query: String
            ): List<MemoryRecord> {
                val byCategory = if (filter == null) memories
                else memories.filter { it.category == filter }
                val keyword = query.trim().lowercase()
                if (keyword.isEmpty()) return byCategory
                return byCategory.filter { record ->
                    record.content.lowercase().contains(keyword) ||
                        record.category.label.lowercase().contains(keyword)
                }
            }
        }
    }

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState

    constructor(app: Application) : this(
        app,
        RoomMemoryStore(AiDatabase.get(app)),
        { System.currentTimeMillis() }
    )

    /** 测试注入点。 */
    constructor(app: Application, testStore: MemoryStore) : this(
        app,
        testStore,
        { System.currentTimeMillis() }
    )

    init {
        viewModelScope.launch {
            store.observeAll().collect { rows ->
                _uiState.update { it.copy(memories = rows) }
            }
        }
        viewModelScope.launch {
            AiMemoryPrefs.observeDisabled(getApplication()).collect { disabled ->
                _uiState.update { it.copy(disabled = disabled) }
            }
        }
        // 打开页面顺手清一次过期记忆；失败不影响浏览
        viewModelScope.launch { runCatching { MemoryManager.expire(store, now()) } }
        // 阶段 K：来源已被删掉（会话彻底删除 / 备份恢复后对不上）的记忆标失效，
        // 只做一次 SQL 自检，失败就当没发生——不能因为自检挂了就让人打不开记忆页
        viewModelScope.launch { runCatching { store.invalidateDangling(now()) } }
    }

    fun setFilter(category: MemoryCategory?) {
        _uiState.update { it.copy(filter = category) }
    }

    fun setQuery(query: String) {
        _uiState.update { it.copy(query = query) }
    }

    /** 「不再记住这类内容」开关：只影响以后的新记忆，已经记下的不动。 */
    fun setCategoryEnabled(category: MemoryCategory, enabled: Boolean) {
        viewModelScope.launch {
            AiMemoryPrefs.setEnabled(getApplication(), category, enabled)
            _uiState.update {
                it.copy(message = (if (enabled) sNow("以后会记住") else sNow("以后不再自动记住")) + sNow(category.label) + sNow("类内容"))
            }
        }
    }

    /** 用户确认 AI 推断：只有 INFERRED 能升级，其它情况提示无法确认。 */
    fun confirm(record: MemoryRecord) {
        viewModelScope.launch {
            val ok = runCatching { MemoryManager.confirm(store, record, now()) }.getOrDefault(false)
            _uiState.update {
                it.copy(message = if (ok) sNow("已确认为事实") else sNow("这条不是 AI 推断，无法确认"))
            }
        }
    }

    fun correct(record: MemoryRecord, newContent: String) {
        viewModelScope.launch {
            val ok = runCatching { MemoryManager.correct(store, record, newContent, now()) }.getOrDefault(false)
            _uiState.update {
                it.copy(
                    message = when {
                        ok -> sNow("已改好")
                        newContent.trim().length < MemoryManager.MIN_CONTENT_CHARS -> sNow("内容太短，至少两个字")
                        else -> sNow("已经有同样内容的记忆了")
                    }
                )
            }
        }
    }

    fun invalidate(record: MemoryRecord) {
        viewModelScope.launch {
            runCatching { MemoryManager.invalidate(store, record, now()) }
            _uiState.update { it.copy(message = sNow("已标记失效，不会再进入回答")) }
        }
    }

    /** v1.6.0 已失效恢复生效；已过期不可恢复，明示原因。 */
    fun restore(record: MemoryRecord) {
        viewModelScope.launch {
            val ok = runCatching { MemoryManager.restore(store, record, now()) }.getOrDefault(false)
            _uiState.update {
                it.copy(
                    message = when {
                        ok -> sNow("已恢复生效，会重新进入回答")
                        record.status == MemoryStatus.EXPIRED ->
                            sNow("这条已过期，不能恢复；在对话里重新说「记住…」可以再存一条")
                        else -> sNow("这条已经在生效中了")
                    }
                )
            }
        }
    }

    fun delete(record: MemoryRecord) {
        viewModelScope.launch {
            val ok = runCatching { MemoryManager.delete(store, record) }.isSuccess
            _uiState.update {
                it.copy(
                    message = sNow("已删除这条记忆，饮食/体重/训练记录不受影响"),
                    undoRecord = if (ok) record else null
                )
            }
        }
    }

    /** 删除撤销：按原记录整条写回；冲突（已存在同内容）明示，不覆盖。 */
    fun undoDelete() {
        val record = _uiState.value.undoRecord ?: return
        viewModelScope.launch {
            val ok = runCatching { MemoryManager.undoDelete(store, record) }.getOrDefault(false)
            _uiState.update {
                it.copy(
                    message = if (ok) sNow("已撤销删除，这条记忆回来了")
                    else sNow("已经有同样内容的记忆了，没有重复写回"),
                    undoRecord = null
                )
            }
        }
    }

    fun dismissMessage() {
        _uiState.update { it.copy(message = null, undoRecord = null) }
    }
}
