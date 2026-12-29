package com.qingji.app.ui.viewmodel

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import com.qingji.app.data.local.entity.WeightLog
import com.qingji.app.data.repository.QingJiRepository
import java.time.LocalDate
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 体重记录页。 */
class WeightViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = QingJiRepository(app)

    suspend fun latest(): WeightLog? = repo.latestWeight()

    /** 历史体重（日期倒序）：单条改/删入口，走势统计读同一 Flow。 */
    val logs: StateFlow<List<WeightLog>> = repo.observeWeightLogs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _undoWeight = MutableStateFlow<WeightLog?>(null)
    val undoWeight: StateFlow<WeightLog?> = _undoWeight.asStateFlow()
    private var undoJob: kotlinx.coroutines.Job? = null

    /** 单条体重删除（二次确认在界面）：删完留 8 秒撤销。 */
    fun delete(log: WeightLog) {
        viewModelScope.launch {
            undoJob?.cancel()
            _undoWeight.value = if (repo.deleteWeight(log.date)) log else null
            if (_undoWeight.value != null) {
                undoJob = viewModelScope.launch {
                    kotlinx.coroutines.delay(8_000L)
                    _undoWeight.value = null
                }
            }
        }
    }

    fun undoDelete() {
        val deleted = _undoWeight.value ?: return
        undoJob?.cancel()
        _undoWeight.value = null
        viewModelScope.launch { repo.restoreWeight(deleted) }
    }

    suspend fun save(weightKg: Double, bodyFat: Double?, note: String, date: LocalDate) {
        repo.saveWeight(
            WeightLog(
                date = date,
                weightKg = weightKg,
                bodyFat = bodyFat,
                note = note.ifBlank { null }
            )
        )
    }
}
