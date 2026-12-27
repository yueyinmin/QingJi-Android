package com.qingji.app.ui.viewmodel

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.data.remote.AiRecognitionResult
import com.qingji.app.data.repository.QingJiRepository

/** 图片识别（M3.2）。压缩后的 Base64 由界面传进来。 */
class ImageRecordViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = QingJiRepository(app)
    private val guard = RecognitionRequestGuard()
    val busy: kotlinx.coroutines.flow.StateFlow<Boolean> = guard.busy
    fun beginRecognition(): Boolean = guard.begin()
    fun attachRecognition(job: kotlinx.coroutines.Job) = guard.attach(job)
    fun endRecognition() = guard.end()
    fun cancelRecognition() = guard.cancel()

    /** 食物修订请求守卫：与识别请求分开，防止修订连点。 */
    val refineGuard = RecognitionRequestGuard()

    suspend fun recognize(
        base64Jpeg: String,
        date: java.time.LocalDate,
        requestId: String = "",
        userHint: String = "",
        mealType: String = "",
        taskId: String = "",
        reSplit: Boolean = false
    ): Result<AiRecognitionResult> {
        val perfId = requestId.ifBlank { java.util.UUID.randomUUID().toString() }
        com.qingji.app.data.remote.RecognitionPerf.start("image", perfId)
        val result = repo.recognizeImage(
            base64Jpeg, date, perfId, userHint, mealType, taskId, reSplit
        )
        com.qingji.app.data.remote.RecognitionPerf.finish(
            perfId,
            resultCount = result.getOrNull()?.items?.size ?: -1,
            error = result.exceptionOrNull()?.javaClass?.simpleName ?: ""
        )
        return result
    }

    suspend fun recognize(
        base64Images: List<String>,
        date: java.time.LocalDate,
        requestId: String = "",
        userHint: String = "",
        mealType: String = "",
        taskId: String = "",
        reSplit: Boolean = false,
        beforeAfter: Boolean = false,
        deepRecognition: Boolean = false
    ): Result<AiRecognitionResult> {
        val perfId = requestId.ifBlank { java.util.UUID.randomUUID().toString() }
        com.qingji.app.data.remote.RecognitionPerf.start("image", perfId)
        val result = repo.recognizeImages(
            base64Images, date, perfId, userHint, mealType, taskId, reSplit, beforeAfter, deepRecognition
        )
        com.qingji.app.data.remote.RecognitionPerf.finish(
            perfId,
            resultCount = result.getOrNull()?.items?.size ?: -1,
            error = result.exceptionOrNull()?.javaClass?.simpleName ?: ""
        )
        return result
    }

    suspend fun historyPhotos(): List<String> = repo.recentMealPhotoPaths()

    /**
     * 识别占位链路阶段 1：提交即建持久化任务并回首页，不再停留在识别页等结果。
     * 上传级图（1024）落任务专属目录，留档图（800）沿用压缩时已落盘的 path；
     * 建任务失败（队列满等）清掉刚落的上传图，不留孤儿文件。
     */
    suspend fun submitImageTask(
        photos: List<com.qingji.app.data.remote.ImageRecorder.ImageResult>,
        date: java.time.LocalDate,
        mealType: String,
        userHint: String,
        settings: com.qingji.app.domain.RecognitionRequestBuilder.RecognitionSettings,
        beforeAfter: Boolean,
        reSplit: Boolean,
        requestId: String
    ): Result<com.qingji.app.data.local.entity.RecognitionTaskEntity> {
        val app = getApplication<android.app.Application>()
        // 入口 start：key 统一 requestId（taskId 只进 submit detail 对照），
        // 执行器 requestId-g代次 经归一化与这里同一条。
        com.qingji.app.data.remote.RecognitionPerf.start("image", requestId)
        val taskId = java.util.UUID.randomUUID().toString()
        val uploadDir = com.qingji.app.notify.RecognitionExecutor.uploadDir(app, taskId)
        return try {
            val refs = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                uploadDir.mkdirs()
                photos.mapIndexed { index, photo ->
                    val uploadFile = java.io.File(uploadDir, "upload_$index.jpg")
                    uploadFile.writeBytes(
                        android.util.Base64.decode(photo.base64, android.util.Base64.NO_WRAP)
                    )
                    com.qingji.app.data.recognition.RecognitionImageRef(
                        archivePath = photo.path,
                        uploadPath = uploadFile.absolutePath
                    )
                }
            }
            val task = repo.recognitionTasks.createTask(
                com.qingji.app.data.recognition.RecognitionTaskRepository.NewTask(
                    requestId = requestId,
                    id = taskId,
                    kind = "IMAGE",
                    mealType = mealType,
                    mealDate = date,
                    source = "image",
                    inputSummary = "图片识别",
                    imagePathsJson =
                        com.qingji.app.data.recognition.RecognitionImagePaths.encode(refs),
                    photoCount = photos.size,
                    beforeAfter = beforeAfter,
                    userHint = userHint,
                    settingsJson =
                        com.qingji.app.data.recognition.RecognitionSettingsJson.encode(settings),
                    reSplit = reSplit
                )
            )
            com.qingji.app.data.remote.RecognitionPerf.stage(
                requestId, "submit", "taskId=${task.id} photos=${photos.size}"
            )
            // requestId 幂等命中旧任务时，本次落的上传图是重复的，清掉
            if (task.id != taskId) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    uploadDir.deleteRecursively()
                }
            } else {
                com.qingji.app.notify.RecognitionExecutor.submit(app, task.id)
            }
            Result.success(task)
        } catch (e: Exception) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { uploadDir.deleteRecursively() }
            }
            com.qingji.app.util.AppErrorLog.record("图片识别/建任务", e.message, e)
            Result.failure(e)
        }
    }

    /** v3.4.0：拍照识别同样记名字纠错。 */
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
