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
import kotlinx.coroutines.flow.onEach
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

    /** 任务流是否已发出首个真实值：区分「还在加载」与「任务不存在」。 */
    private val _taskLoaded = MutableStateFlow(false)
    val taskLoaded: StateFlow<Boolean> = _taskLoaded.asStateFlow()

    val task: StateFlow<RecognitionTaskEntity?> = tasks.observeTask(taskId)
        .onEach { _taskLoaded.value = true }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private var reviveKey: String? = null

    /**
     * 打开任务页复活孤儿任务：QUEUED/RUNNING 但本进程没有执行协程时
     * 重新 submit（CAS 认领防双跑，恢复 Worker 同步入队）。
     * 此前打开页面只订阅不提交，提交丢失/进程被杀后等待页永远卡住。
     * 同一代次只复活一次，续租引起的任务流更新不重复提交。
     */
    fun ensureRunning(task: RecognitionTaskEntity) {
        val key = "${task.id}:${task.generation}:${task.startedAt}"
        if (reviveKey == key) return
        if (!RecognitionExecutor.shouldReviveOnOpen(
                task.executionStatus,
                RecognitionExecutor.isActiveInProcess(task.id)
            )
        ) return
        reviveKey = key
        AppErrorLog.record(
            "识别任务",
            "打开任务页复活孤儿任务 taskId=${task.id} status=${task.executionStatus} stage=revive-on-open",
            null
        )
        RecognitionExecutor.submit(getApplication(), task.id)
    }

    val candidates: StateFlow<List<RecognitionCandidateEntity>> =
        tasks.observeCandidates(taskId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _message = MutableStateFlow("")
    val message: StateFlow<String> = _message.asStateFlow()

    fun clearMessage() {
        _message.value = ""
    }

    /**
     * 候选编辑串行队列：防抖合并连续编辑、按 revision 只写最新值、
     * 串行落库不并发。确认（单张/全部）前先 flush 等落库，
     * 不再出现编辑还没写完就确认、读到旧 payload 入账。
     */
    private val editQueue = com.qingji.app.domain.CandidateEditQueue<EditableItem>(
        scope = viewModelScope,
        debounceMs = 300L
    ) { candidateId, item ->
        try {
            tasks.updateCandidateEditable(candidateId, item.toCandidatePayload())
        } catch (e: Exception) {
            AppErrorLog.record("识别任务", "保存候选编辑失败 taskId=$taskId stage=edit", e)
            throw e
        }
    }

    /** 用户编辑候选：只有 PENDING 能落库（DAO 条件更新），已确认不回写。 */
    fun updateCandidate(item: EditableItem) {
        editQueue.submit(item.clientId, item)
    }

    fun confirmCandidate(candidateId: String) {
        viewModelScope.launch {
            runCatching {
                editQueue.flush()
                repo.confirmRecognitionCandidate(candidateId)
            }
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
                    _message.value = com.qingji.app.util.UserErrorMessage.generic(e, "确认失败，候选还保留着。检查后再点一次确认")
                }
        }
    }

    fun confirmAll() {
        viewModelScope.launch {
            runCatching {
                // 确认全部前 await 编辑刷盘；刷盘失败抛错中止确认，
                // 不拿旧 payload 入账。
                editQueue.flush()
                repo.confirmAllRecognitionCandidates(taskId)
            }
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
                    _message.value = com.qingji.app.util.UserErrorMessage.generic(e, "确认失败，候选还保留着。检查后再点一次确认")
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

    private fun eMessage(e: Throwable): String =
        com.qingji.app.util.UserErrorMessage.generic(e, "操作失败，数据没有改动。稍后重试")

    class Factory(
        private val app: Application,
        private val taskId: String
    ) : androidx.lifecycle.ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T =
            RecognitionTaskViewModel(app, taskId) as T
    }
}
