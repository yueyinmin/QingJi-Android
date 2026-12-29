package com.qingji.app.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.data.remote.AiFoodItem
import com.qingji.app.data.remote.AiRecognitionResult
import com.qingji.app.data.repository.QingJiRepository
import com.qingji.app.domain.AppClock
import com.qingji.app.domain.MealRules
import com.qingji.app.domain.RecognitionRequestBuilder.RecognitionSettings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * 用餐详情页的一屏数据：哪一天、哪一餐、这一餐吃了什么。
 * 总热量和三大营养素在界面层直接从 logs 加出来，不额外查库。
 */
data class MealDetailState(
    val date: LocalDate = AppClock.today(),
    val mealType: String = MealRules.BREAKFAST,
    val logs: List<FoodLog> = emptyList(),
    /** 已确认识别任务的全部留档图（多角度/多菜特写保全，详情轮播合并）。 */
    val taskImagePaths: List<String> = emptyList(),
    val dayKcal: Double = 0.0
) {
    val kcal: Double get() = logs.sumOf { it.kcal }
    val protein: Double get() = logs.sumOf { it.proteinG }
    val carb: Double get() = logs.sumOf { it.carbG }
    val fat: Double get() = logs.sumOf { it.fatG }
    // v3.5.0：营养素细分。来源（食物库 / AI）暂时都没有这三项数值，多为 0；
    // 界面据此显示「暂无数据」而不是误导性的 0
    val fiber: Double get() = logs.sumOf { it.fiberG }
    val sodiumMg: Double get() = logs.sumOf { it.sodiumMg }
    val calciumMg: Double get() = logs.sumOf { it.calciumMg }
    val hasMicronutrient: Boolean get() = fiber > 0.0 || sodiumMg > 0.0 || calciumMg > 0.0

    /** 这一餐里有没有 AI 识别出来的条目（决定要不要显示「AI 生成」角标）。 */
    val hasAi: Boolean
        get() = logs.any { it.source == "text" || it.source == "image" || it.source == "voice" }
}

/**
 * 用餐详情页的数据管家。
 *
 * 为什么不把日期和餐次塞进构造参数：AndroidViewModel 是系统自动创建的，
 * 拿不到导航参数。所以界面进来后调一次 bind() 把参数喂进来。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MealDetailViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = QingJiRepository(app)
    private val _date = MutableStateFlow(AppClock.today())
    private val _mealType = MutableStateFlow(MealRules.BREAKFAST)

    val state: StateFlow<MealDetailState> = combine(_date, _mealType) { date, meal ->
        date to meal
    }.flatMapLatest { (date, meal) ->
        combine(repo.observeFoodLogs(date), repo.recognitionTasks.observeTasksByDate(date)) { list, tasks ->
            MealDetailState(
                date, meal,
                list.filter { it.mealType == meal }.sortedBy { it.id },
                tasks.filter {
                    it.mealType == meal &&
                        it.executionStatus == com.qingji.app.data.local.entity.RecognitionTaskStatus.SUCCEEDED
                }.flatMap { task ->
                    com.qingji.app.data.recognition.RecognitionImagePaths
                        .decode(task.imagePathsJson).map { it.archivePath }
                }.filter { it.isNotBlank() }.distinct(),
                dayKcal = list.sumOf { it.kcal }
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MealDetailState())

    /** v3.5.0：纤维 / 钠 / 钙的目标值来自档案表。 */
    val profile: StateFlow<com.qingji.app.data.local.entity.UserProfile?> =
        repo.observeProfile().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun bind(date: LocalDate, mealType: String) {
        _date.value = date
        _mealType.value = mealType
    }

    /**
     * 详情打开时按需重抠：旧记录一图多道菜共用整图贴纸的整组分件。
     * 仓库层自带去重/已试标记，界面重复调用无副作用。
     */
    fun ensureStickers(logs: List<FoodLog>) {
        repo.ensureStickersForDetail(logs)
    }

    /** 刚删掉、还能撤销的那条（详情页底部撤销条读它）。 */
    private val _undoDeleted =
        MutableStateFlow<QingJiRepository.DeletedFoodLog?>(null)
    val undoDeleted: StateFlow<QingJiRepository.DeletedFoodLog?> =
        _undoDeleted.asStateFlow()
    private var undoJob: kotlinx.coroutines.Job? = null

    /**
     * 详情页删除：删完留 8 秒撤销窗口，窗口内图片文件不删，
     * 点撤销原样恢复；窗口过了才清图。又删下一条时先把上一条
     * 结清（清图），撤销条只留最新一条。
     */
    fun deleteLog(id: Long) {
        viewModelScope.launch {
            _undoDeleted.value?.let { repo.purgeDeletedFoodLogFiles(it) }
            undoJob?.cancel()
            val deleted = repo.deleteFoodLogForUndo(id) ?: run {
                _undoDeleted.value = null
                return@launch
            }
            _undoDeleted.value = deleted
            undoJob = viewModelScope.launch {
                kotlinx.coroutines.delay(8_000L)
                if (_undoDeleted.value == deleted) {
                    _undoDeleted.value = null
                    repo.purgeDeletedFoodLogFiles(deleted)
                }
            }
        }
    }

    fun undoDelete() {
        val deleted = _undoDeleted.value ?: return
        undoJob?.cancel()
        _undoDeleted.value = null
        viewModelScope.launch { repo.restoreDeletedFoodLog(deleted) }
    }

    /** 整餐替换撤销快照（重新识别后底部撤销条读它，留 8 秒）。 */
    private val _undoReplaced =
        MutableStateFlow<QingJiRepository.ReplacedMeal?>(null)
    val undoReplaced: StateFlow<QingJiRepository.ReplacedMeal?> =
        _undoReplaced.asStateFlow()
    private var undoReplacedJob: kotlinx.coroutines.Job? = null

    fun undoReplace() {
        val snapshot = _undoReplaced.value ?: return
        undoReplacedJob?.cancel()
        _undoReplaced.value = null
        viewModelScope.launch { repo.restoreReplacedMeal(snapshot) }
    }

    /** 详情页修改单条：名称/份量，营养素由界面按份量比例联动后一并写入。 */
    fun updateLog(log: FoodLog) {
        viewModelScope.launch { repo.updateFoodLog(log) }
    }

    /**
     * 带识别设置参数重新识别这一餐（与识别任务页同一套弹窗参数）。
     * 本餐已有照片就直接用原图识别，用户后悔不用重新拍照录入；
     * 没有照片才退回用现有条目拼文字描述。参数全部不选就不进提示词，
     * 不再像旧弹窗那样默认塞「正常/家常炒」覆盖模型判断。
     */
    suspend fun refine(
        settings: RecognitionSettings,
        note: String
    ): Result<RefinedMeal> {
        val settingsHint = settings.copy(note = "").toHint()
        val hint = listOf(settingsHint, note.trim())
            .filter { it.isNotBlank() }.joinToString("")
        val photoPaths = selectRefinePhotoPaths(
            state.value.logs.mapNotNull { it.imagePath },
            state.value.taskImagePaths
        ) { java.io.File(it).exists() }
        if (photoPaths.isNotEmpty()) {
            return try {
                val images = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    photoPaths.map { path ->
                        android.util.Base64.encodeToString(
                            java.io.File(path).readBytes(), android.util.Base64.NO_WRAP
                        )
                    }
                }
                repo.recognizeImages(
                    base64Images = images,
                    date = _date.value,
                    requestId = java.util.UUID.randomUUID().toString(),
                    userHint = hint,
                    mealType = _mealType.value,
                    deepRecognition = settings.deep
                ).map { RefinedMeal(it, photoPaths) }
            } catch (e: Exception) {
                com.qingji.app.util.AppErrorLog.record("餐食详情/重新识别", e.message, e)
                Result.failure(e)
            }
        }
        val base = buildDescription()
        val text = listOf(base, note.trim()).filter { it.isNotBlank() }
            .joinToString("。补充：")
        if (text.isBlank()) {
            return Result.failure(Exception("这一餐还没有食物，先记一笔再来识别"))
        }
        return repo.refineMeal(text, settingsHint, _date.value).map { RefinedMeal(it, emptyList()) }
    }

    /** 用现有的条目名和克数拼一句描述，作为重新识别的输入。 */
    private fun buildDescription(): String {
        val logs = state.value.logs
        if (logs.isEmpty()) return ""
        val foods = logs.joinToString("、") { "${it.foodName} ${it.grams.toInt()}克" }
        return "${MealRules.label(state.value.mealType)}吃了：$foods"
    }

    /**
     * 把重新识别的结果整体覆盖到这一餐。
     * 用原图识别时新条目继续绑定同一批照片（按 sourceImageIndex 对应），
     * 替换清理旧图时因仍被引用而保留，详情大图不会识别完就消失。
     */
    suspend fun applyRefined(
        result: AiRecognitionResult,
        mealType: String,
        imagePaths: List<String> = emptyList()
    ): Result<Unit> {
        // 硬拦截：空/needClarify/营养未知/suspect/AiSaveGate 不过，一律不
        // replaceMeal，保留原餐。旧链路识别成功就整体覆盖，空结果能把
        // 整餐删空。判定与候选确认共用 AiSaveGate+NutritionSanity 口径。
        val verdict = com.qingji.app.domain.MealRefineSafety.check(
            items = result.items.map {
                com.qingji.app.domain.MealRefineSafety.Item(
                    name = it.name, grams = it.grams, kcal = it.kcal,
                    proteinG = it.proteinG, carbG = it.carbG, fatG = it.fatG,
                    nutritionUnknown = it.nutritionUnknown,
                    nutritionSource = it.nutritionSource
                )
            },
            needClarify = result.needClarify
        )
        if (!verdict.canReplace) {
            com.qingji.app.util.AppErrorLog.record(
                "餐食详情/重新识别",
                "拦截整体替换 reason=${verdict.reason} items=${result.items.size}",
                null
            )
            return Result.failure(
                Exception(com.qingji.app.ui.i18n.sNow(verdict.messageZh))
            )
        }
        val items = result.items
        val date = _date.value
        val now = System.currentTimeMillis()
        val logs = items.map { item ->
            FoodLog(
                date = date,
                mealType = mealType,
                foodName = item.name,
                foodNameEn = item.nameEn,
                grams = item.grams,
                kcal = item.kcal,
                proteinG = item.proteinG,
                carbG = item.carbG,
                fatG = item.fatG,
                source = if (imagePaths.isNotEmpty()) "image" else "text",
                aiConfidence = item.confidence,
                imagePath = refinedImagePath(imagePaths, item.sourceImageIndex),
                stickerRegion = item.stickerRegion.ifBlank { null },
                createdAt = now
            )
        }
        // 整餐替换留撤销快照：旧记录/旧自动饮水/原图贴纸窗口内不删，
        // 8 秒内可撤销原样恢复，窗口过后才清旧文件。
        _undoReplaced.value?.let { repo.purgeReplacedMealFiles(it) }
        undoReplacedJob?.cancel()
        val snapshot = repo.replaceMealForUndo(date, mealType, logs)
        _undoReplaced.value = snapshot
        undoReplacedJob = viewModelScope.launch {
            kotlinx.coroutines.delay(8_000L)
            if (_undoReplaced.value == snapshot) {
                _undoReplaced.value = null
                repo.purgeReplacedMealFiles(snapshot)
            }
        }
        _mealType.value = mealType
        return Result.success(Unit)
    }

    /** 菜单里的「存进我的食物库」：把这一餐每条按每 100g 折算后存成自定义食物。
     *  返回 Triple(存了几条, 跳过几条(库里已有同名), 没法存几条(没有克数))。 */
    suspend fun saveToFoodLibrary(): Triple<Int, Int, Int> {
        val logs = state.value.logs
        if (logs.isEmpty()) return Triple(0, 0, 0)
        var added = 0
        var skipped = 0
        var invalid = 0
        logs.forEach { log ->
            // v1.5：反向折算走统一工具，热量+三宏量同一倍率
            val per = com.qingji.app.domain.FoodNutritionCalculator.toPerBasis(
                consumedKcal = log.kcal,
                consumedProtein = log.proteinG,
                consumedCarb = log.carbG,
                consumedFat = log.fatG,
                grams = log.grams
            )
            if (per != null) {
                val ok = repo.addUserFood(
                    name = log.foodName,
                    kcalPer100g = per.kcal,
                    protein = per.protein,
                    carb = per.carb,
                    fat = per.fat
                )
                if (ok) added++ else skipped++
            } else {
                invalid++
            }
        }
        return Triple(added, skipped, invalid)
    }

    /** 菜单里的「改时间 / 改餐次」：整餐挪过去。 */
    suspend fun moveTo(date: LocalDate, mealType: String) {
        val ids = state.value.logs.map { it.id }
        if (ids.isEmpty()) return
        repo.moveMeal(ids, date, mealType)
        _date.value = date
        _mealType.value = mealType
    }

    /** 供界面显示用：当前这一餐覆盖了哪些天（改日期时给快捷选项）。 */
    fun today(): LocalDate = AppClock.today()
}

/** 重新识别结果 + 本次实际用的原图路径（无照片走文字时为空）。 */
data class RefinedMeal(
    val result: AiRecognitionResult,
    val imagePaths: List<String>
)

/**
 * 重新识别用图：条目绑定图优先、已确认任务留档图补齐，去重、只留存在的，
 * 最多 3 张与相机识别上限一致。纯函数便于单测锁住「不用重拍」的选图口径。
 */
internal fun selectRefinePhotoPaths(
    logImagePaths: List<String>,
    taskImagePaths: List<String>,
    fileExists: (String) -> Boolean
): List<String> = (logImagePaths + taskImagePaths)
    .filter { it.isNotBlank() && fileExists(it) }
    .distinct()
    .take(3)

/**
 * 新条目绑图：模型给了来源图下标就绑那张；没给/越界时只有单图
 * 才绑唯一那张（无歧义），多图不回退首图——无图号的菜借别人首图
 * 会在日历/详情冒充有图，宁可无图走极简拍立得/emoji 兜底。
 */
internal fun refinedImagePath(imagePaths: List<String>, sourceImageIndex: Int): String? =
    imagePaths.getOrNull(sourceImageIndex)
        ?: imagePaths.singleOrNull()
