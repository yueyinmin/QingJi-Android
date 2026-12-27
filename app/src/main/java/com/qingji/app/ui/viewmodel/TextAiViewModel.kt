package com.qingji.app.ui.viewmodel

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.data.remote.AiRecognitionResult
import com.qingji.app.data.repository.QingJiRepository
import java.time.LocalDate

/** 文字 AI 识别页。识别结果的可编辑列表放在界面里，这里只管发请求和落库。 */
class TextAiViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = QingJiRepository(app)
    private val guard = RecognitionRequestGuard()
    val busy: kotlinx.coroutines.flow.StateFlow<Boolean> = guard.busy
    fun beginRecognition(): Boolean = guard.begin()
    fun attachRecognition(job: kotlinx.coroutines.Job) = guard.attach(job)
    fun endRecognition() = guard.end()
    fun cancelRecognition() = guard.cancel()

    /** 食物修订请求守卫：与识别请求分开，防止修订连点。 */
    val refineGuard = RecognitionRequestGuard()

    suspend fun recognize(input: String, date: LocalDate, requestId: String = ""): Result<AiRecognitionResult> {
        // 识别耗时入口 start：key 统一 requestId，仓库 network/parse/match
        // stage 才对得上（此前没人 start，stage 全被静默丢弃）。
        val perfId = requestId.ifBlank { java.util.UUID.randomUUID().toString() }
        com.qingji.app.data.remote.RecognitionPerf.start("text", perfId)
        val result = repo.recognizeText(input, date, perfId)
        com.qingji.app.data.remote.RecognitionPerf.finish(
            perfId,
            resultCount = result.getOrNull()?.items?.size ?: -1,
            error = result.exceptionOrNull()?.javaClass?.simpleName ?: ""
        )
        return result
    }

    /**
     * 阶段 3：文字/语音提交建持久化任务后回首页占位，执行走同一队列执行器。
     * 原文/转写完整落库（请求层仍按 800 字截断），source 区分 text/voice 不丢。
     */
    suspend fun submitTextTask(
        kind: String,
        text: String,
        date: LocalDate,
        mealType: String,
        requestId: String
    ): Result<com.qingji.app.data.local.entity.RecognitionTaskEntity> {
        val app = getApplication<android.app.Application>()
        // 入口 start（文字/语音共用）：执行器以 requestId-g代次 调仓库，
        // RecognitionPerf 归一化后与这里同一条；taskId 只进 detail 对照。
        com.qingji.app.data.remote.RecognitionPerf.start(
            if (kind == "VOICE") "voice" else "text", requestId
        )
        return try {
            val task = repo.recognitionTasks.createTask(
                com.qingji.app.data.recognition.RecognitionTaskRepository.NewTask(
                    requestId = requestId,
                    kind = kind,
                    mealType = mealType,
                    mealDate = date,
                    source = if (kind == "VOICE") "voice" else "text",
                    textInput = text,
                    inputSummary = text.take(30),
                    settingsJson = com.qingji.app.data.recognition.RecognitionSettingsJson.encode(
                        com.qingji.app.domain.RecognitionRequestBuilder.RecognitionSettings()
                    )
                )
            )
            com.qingji.app.data.remote.RecognitionPerf.stage(
                requestId, "submit", "taskId=${task.id} kind=$kind"
            )
            com.qingji.app.notify.RecognitionExecutor.submit(app, task.id)
            Result.success(task)
        } catch (e: Exception) {
            com.qingji.app.util.AppErrorLog.record(
                if (kind == "VOICE") "语音识别/建任务" else "文字识别/建任务", e.message, e
            )
            Result.failure(e)
        }
    }

    /** v3.4.0：保存这一餐时顺手记下用户改过的名字，下次识别自动套用。 */
    suspend fun save(
        logs: List<FoodLog>,
        nameCorrections: List<Pair<String, String>> = emptyList(),
        calibration: List<com.qingji.app.data.recognition.RecognitionCandidatePayload> = emptyList()
    ) {
        repo.rememberAiNameCorrections(nameCorrections)
        calibration.forEach { repo.rememberPortionCalibration(it) }
        repo.addFoodLogs(logs)
    }
}
