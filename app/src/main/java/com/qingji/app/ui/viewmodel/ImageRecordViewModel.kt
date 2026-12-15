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
    ): Result<AiRecognitionResult> = repo.recognizeImage(
        base64Jpeg, date, requestId, userHint, mealType, taskId, reSplit
    )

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
    ): Result<AiRecognitionResult> = repo.recognizeImages(
        base64Images, date, requestId, userHint, mealType, taskId, reSplit, beforeAfter, deepRecognition
    )

    suspend fun historyPhotos(): List<String> = repo.recentMealPhotoPaths()

    /** v3.4.0：拍照识别同样记名字纠错。 */
    suspend fun save(
        logs: List<FoodLog>,
        nameCorrections: List<Pair<String, String>> = emptyList()
    ) {
        repo.rememberAiNameCorrections(nameCorrections)
        repo.addFoodLogs(logs)
    }
}
