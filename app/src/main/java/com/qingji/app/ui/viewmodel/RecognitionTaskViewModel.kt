package com.qingji.app.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.qingji.app.data.local.ImageLifecycle
import com.qingji.app.data.local.ai.AiDatabase
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.local.entity.RecognitionCandidateEntity
import com.qingji.app.data.local.entity.RecognitionTaskEntity
import com.qingji.app.data.recognition.RecognitionImagePaths
import com.qingji.app.data.recognition.RecognitionSettingsJson
import com.qingji.app.data.recognition.RecognitionTaskRepository
import com.qingji.app.data.repository.QingJiRepository
import com.qingji.app.domain.RecognitionRequestBuilder.RecognitionSettings
import com.qingji.app.notify.RecognitionExecutor
import com.qingji.app.ui.i18n.sNow
import com.qingji.app.ui.screen.record.EditableItem
import com.qingji.app.ui.screen.record.toCandidatePayload
import com.qingji.app.util.AppErrorLog
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * 识别占位链路阶段 1：任务页 ViewModel。
 * 任务/候选全部以 Room 为事实来源（Flow 订阅），确认走阶段 0 事务核心，
 * 逐张确认/放弃、确认全部、取消/重试/重新识别（代次保护）都在这里编排。
 */
class RecognitionTaskViewModel(
    app: Application,
    private val taskId: String
) : AndroidViewModel(app) {

    private val repo = QingJiRepository(app)
    private val tasks = repo.recognitionTasks

    val task: StateFlow<RecognitionTaskEntity?> = tasks.observeTask(taskId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val candidates: StateFlow<List<RecognitionCandidateEntity>> =
        tasks.observeCandidates(taskId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _message = MutableStateFlow("")
    val message: StateFlow<String> = _message.asStateFlow()

    fun clearMessage() {
        _message.value = ""
    }

    /** 用户编辑候选：只有 PENDING 能落库（DAO 条件更新），已确认不回写。 */
    fun updateCandidate(item: EditableItem) {
        viewModelScope.launch {
            runCatching { tasks.updateCandidateEditable(item.clientId, item.toCandidatePayload()) }
                .onFailure {
                    AppErrorLog.record("识别任务", "保存候选编辑失败 taskId=$taskId stage=edit", it)
                }
        }
    }

    fun confirmCandidate(candidateId: String) {
        viewModelScope.launch {
            runCatching { repo.confirmRecognitionCandidate(candidateId) }
                .onSuccess { result ->
                    when (result) {
                        is RecognitionTaskRepository.ConfirmResult.Confirmed ->
                            _message.value = sNow("已记录")
                        is RecognitionTaskRepository.ConfirmResult.GateRejected ->
                            _message.value = result.reason.ifBlank { sNow("请先核对标红的数据") }
                        else -> Unit
                    }
                }
                .onFailure { e ->
                    AppErrorLog.record("识别任务", "确认候选失败 taskId=$taskId stage=confirm", e)
                    _message.value = e.message ?: sNow("确认失败，请重试")
                }
        }
    }

    fun confirmAll() {
        viewModelScope.launch {
            runCatching { repo.confirmAllRecognitionCandidates(taskId) }
                .onSuccess { result ->
                    when (result) {
                        is RecognitionTaskRepository.ConfirmAllResult.Confirmed ->
                            _message.value = sNow("已全部记录")
                        is RecognitionTaskRepository.ConfirmAllResult.GateRejected ->
                            _message.value = result.reason.ifBlank { sNow("请先核对标红的数据") }
                        else -> Unit
                    }
                }
                .onFailure { e ->
                    AppErrorLog.record("识别任务", "确认全部失败 taskId=$taskId stage=confirm-all", e)
                    _message.value = e.message ?: sNow("确认失败，请重试")
                }
        }
    }

    fun discardCandidate(candidateId: String) {
        viewModelScope.launch {
            runCatching { tasks.discardCandidate(candidateId) }
                .onFailure {
                    AppErrorLog.record("识别任务", "放弃候选失败 taskId=$taskId stage=discard", it)
                }
        }
    }

    /** 放弃整个任务未确认部分；已确认餐食不受影响，上传图随之清理。 */
    fun dismissTask(onDone: () -> Unit) {
        viewModelScope.launch {
            runCatching {
                tasks.dismissTask(taskId)
                cleanupUploadImages()
            }.onFailure {
                AppErrorLog.record("识别任务", "放弃任务失败 taskId=$taskId stage=dismiss", it)
                _message.value = eMessage(it)
            }
            onDone()
        }
    }

    /**
     * 删除任务：先删库（候选级联），再清上传图；留档图走引用扫描，
     * 已确认餐食仍引用的绝不删（补充修订条款 5）。
     */
    fun deleteTask(onDone: () -> Unit) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            runCatching {
                val deleted = tasks.deleteTask(taskId)
                RecognitionExecutor.uploadDir(app, taskId).deleteRecursively()
                deleted?.let { task ->
                    val db = AppDatabase.get(app)
                    val aiDb = AiDatabase.get(app)
                    RecognitionImagePaths.decode(task.imagePathsJson)
                        .map { it.archivePath }.distinct()
                        .forEach { ImageLifecycle.deleteIfUnreferenced(app, it, db, aiDb) }
                }
            }.onFailure {
                AppErrorLog.record("识别任务", "删除任务失败 taskId=$taskId stage=delete", it)
                _message.value = eMessage(it)
            }
            onDone()
        }
    }

    fun cancelTask() {
        RecognitionExecutor.cancel(getApplication(), taskId)
    }

    /** 重试（失败）/ 重新识别（待确认改参数）：保存参数快照 → 代次 +1 回队列 → 执行。 */
    fun retry(settings: RecognitionSettings, userHint: String, reSplit: Boolean = false) {
        viewModelScope.launch {
            runCatching {
                tasks.updateSettings(
                    taskId,
                    RecognitionSettingsJson.encode(settings),
                    userHint,
                    reSplit
                )
                val generation = tasks.requeueTask(taskId)
                if (generation == null) {
                    _message.value = sNow("当前状态不能重新识别")
                } else {
                    RecognitionExecutor.submit(getApplication(), taskId)
                }
            }.onFailure { e ->
                AppErrorLog.record("识别任务", "重试失败 taskId=$taskId stage=retry", e)
                _message.value = eMessage(e)
            }
        }
    }

    fun updateMealSlot(mealType: String, mealDate: LocalDate) {
        viewModelScope.launch {
            runCatching { tasks.updateMealSlot(taskId, mealType, mealDate) }
                .onFailure {
                    AppErrorLog.record("识别任务", "改餐次日期失败 taskId=$taskId stage=slot", it)
                }
        }
    }

    /** 上传图清理后同步清 uploadPath，不留失效路径。 */
    private suspend fun cleanupUploadImages() {
        val app = getApplication<Application>()
        runCatching { RecognitionExecutor.uploadDir(app, taskId).deleteRecursively() }
            .onFailure {
                AppErrorLog.record("识别任务", "清上传图失败 taskId=$taskId stage=cleanup", it)
            }
        tasks.clearUploadPaths(taskId)
    }

    private fun eMessage(e: Throwable): String = e.message ?: sNow("操作失败，请重试")

    class Factory(
        private val app: Application,
        private val taskId: String
    ) : androidx.lifecycle.ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T =
            RecognitionTaskViewModel(app, taskId) as T
    }
}
