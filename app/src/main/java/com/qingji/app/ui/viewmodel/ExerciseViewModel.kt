package com.qingji.app.ui.viewmodel

import com.qingji.app.util.logFailure
import com.qingji.app.ui.i18n.sNow

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.qingji.app.data.local.entity.ExerciseLog
import com.qingji.app.data.repository.HealthRepository
import com.qingji.app.data.repository.QingJiRepository
import com.qingji.app.data.repository.TrainingRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ============================================================
 * 运动模块专用 ViewModel（v3.3.0）
 * ------------------------------------------------------------
 * 「记录运动」和「确认记录」两级页面共用它：
 * 运动库、收藏、最近使用、当前体重、新建自定义运动、保存记录。
 * 之前运动逻辑散在 ProgressScreen 的私有弹窗里，现在抽出来给独立页面用。
 * ============================================================
 */
class ExerciseViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = QingJiRepository(app)
    /** 2026-11-18：「记一次 → 选择训练」用，训练场次列表 + 调整账本消耗 */
    private val trainingRepo = TrainingRepository(app)
    private val healthRepo = HealthRepository(app)

    /** 运动库（预置 30 条 + 用户新建的，DAO 已按收藏置顶、名称排序）。 */
    val presets: StateFlow<List<com.qingji.app.data.local.entity.ExercisePreset>> =
        repo.observeExercisePresets()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 最近用过的运动名（按写入时间倒序、去重），给「最近」页签排序用。 */
    val recentNames: StateFlow<List<String>> = repo.observeRecentExercises()
        .map { rows -> rows.map { it.type }.distinct() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 换算消耗用当前体重；没填档案时沿用旧运动弹窗的 70kg 兜底。 */
    val weightKg: StateFlow<Double> = repo.observeProfile()
        .map { profile -> profile?.startWeight?.takeIf { it > 0 } ?: 70.0 }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 70.0)

    /**
     * 阶段 C：统一运动入口选项（预设 + 动作库动作），带解析后的 recordType。
     * 力量动作可直接快速补记，不再只显示「去训练中心」说明卡。
     */
    val unifiedOptions: StateFlow<List<com.qingji.app.domain.UnifiedExerciseOption>> =
        kotlinx.coroutines.flow.combine(
            presets, recentNames, trainingRepo.observeExercises(),
            healthRepo.observeActionMetOverrides()
        ) { presetList, recent, actions, metOverrides ->
            val order = recent.withIndex().associate { it.value to it.index }
            val presetOpts = presetList.map { p ->
                com.qingji.app.domain.UnifiedExerciseOptionFactory.fromPreset(
                    id = p.id, name = p.name, met = p.met, category = p.category,
                    favorite = p.favorite, recentOrder = order[p.name] ?: Int.MAX_VALUE
                )
            }
            val actionOpts = actions.map { a ->
                com.qingji.app.domain.UnifiedExerciseOptionFactory.fromAction(
                    uuid = a.uuid, name = a.name, englishName = a.englishName,
                    exerciseType = a.exerciseType, category = a.category,
                    isStretch = a.isStretch, recordTypeStored = a.recordType,
                    favorite = a.isFavorite, recentOrder = order[a.name] ?: Int.MAX_VALUE,
                    // QJ-TRAINING-PLAN-UX-V1：统一数据源缺这三/四项会让肌群搜索与图示失效。
                    primaryMuscles = a.primaryMuscles, equipment = a.equipment,
                    assetPath = a.assetPath,
                    isCustom = !a.isBuiltIn,
                    // 动作级 MET（中等档）带进列表，用户填了就能看见、用得上
                    met = metOverrides[a.uuid]?.second
                )
            }
            com.qingji.app.domain.UnifiedExerciseOptionFactory.merge(presetOpts, actionOpts)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun toggleFavorite(id: Long, favorite: Boolean) {
        viewModelScope.launch { repo.setExerciseFavorite(id, favorite) }
    }

    /**
     * 保存防重（工单 §8）：同一表单连续点击只提交一次。
     * 用 AtomicBoolean 在 launch 之前就置位——协程调度有窗口，光靠 StateFlow 或
     * 按钮禁用挡不住「两次点击都进了 launch」的竞态。onDone 导航后释放，
     * 失败也释放（runCatching），保证一次失败后仍可重试，不做全局时间窗口拦截。
     */
    private val saveGuard = AtomicBoolean(false)
    private val _isSaving = kotlinx.coroutines.flow.MutableStateFlow(false)
    val isSaving: StateFlow<Boolean> = _isSaving

    /** 保存一条运动记录；repo 里会顺手把「使用情况」的体型计数 +1。 */
    fun save(log: ExerciseLog, onDone: () -> Unit = {}) {
        if (!saveGuard.compareAndSet(false, true)) return
        _isSaving.value = true
        viewModelScope.launch {
            runCatching { repo.addExercise(log) }
                .onSuccess { onDone() }
                .logFailure("运动保存").onFailure { saveGuard.set(false); _isSaving.value = false }
        }
    }

    /**
     * 阶段 C：力量动作快速补记。
     * 直接把一组重量/次数存成正式 WorkoutSession（走 saveUnifiedSession 统一入口，
     * 一场一条账本、幂等）。不再只显示「去训练中心」说明卡。
     */
    fun saveStrengthQuick(
        exerciseUuid: String, exerciseName: String, sets: List<com.qingji.app.domain.WorkoutSet>,
        weightKg: Double, onDone: () -> Unit = {}, onError: (String) -> Unit = {}
    ) {
        if (!saveGuard.compareAndSet(false, true)) return
        _isSaving.value = true
        viewModelScope.launch {
            runCatching {
                val uuid = java.util.UUID.randomUUID().toString()
                val today = com.qingji.app.domain.AppClock.today()
                val session = com.qingji.app.data.local.entity.WorkoutSession(
                    uuid = uuid, date = today, startedAt = 0L, endedAt = 0L,
                    durationMinutes = 0, note = "快速补记", source = "quick_log"
                )
                val item = com.qingji.app.domain.WorkoutItem.Strength(
                    itemId = java.util.UUID.randomUUID().toString(),
                    exerciseUuid = exerciseUuid, name = exerciseName, order = 0,
                    sessionUuid = uuid, sets = sets
                )
                // saveUnifiedSession：力量+有氧整场一条账本（有氧列表为空）
                trainingRepo.saveUnifiedSession(session, listOf(item), emptyList(), weightKg)
            }.onSuccess { onDone() }
                .logFailure("运动保存").onFailure { e -> saveGuard.set(false); _isSaving.value = false; onError(com.qingji.app.util.UserErrorMessage.generic(e, "运动保存失败，原记录没有改动。稍后重试")) }
        }
    }

    // ---------- v1.3.7：有氧记录「改」（工单 4.4 增查改删） ----------
    /** 编辑前先把那条记录读出来，确认页拿它回填当时的输入方式和原始数字。 */
    suspend fun findForEdit(id: Long): ExerciseLog? = repo.findExercise(id)

    /** 修改一条（保留原 id），账本镜像在 repo 里先删后重插。防重策略同 save。 */
    fun update(log: ExerciseLog, onDone: () -> Unit = {}) {
        if (!saveGuard.compareAndSet(false, true)) return
        _isSaving.value = true
        viewModelScope.launch {
            runCatching { repo.updateExercise(log) }
                .onSuccess { onDone() }
                .logFailure("运动保存").onFailure { saveGuard.set(false); _isSaving.value = false }
        }
    }

    // ---------- 2026-11-18：「记一次 → 选择训练」 ----------
    /** 训练场次（近的在前），给选择页列出用户真正做过的训练。 */
    val sessions: StateFlow<List<com.qingji.app.data.local.entity.WorkoutSession>> =
        trainingRepo.observeSessions()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 账本行（查某场训练当前已计入的消耗），UI 按 sourceId 匹配。 */
    val ledger: StateFlow<List<com.qingji.app.data.local.entity.ExerciseSessionCalorieEntity>> =
        healthRepo.observeAllLedger()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 取某场训练当前已计入的消耗（选弹层回填当前值）。 */
    suspend fun trainingCalorie(sessionUuid: String): Double? =
        healthRepo.trainingCalorie(sessionUuid)

    /**
     * 调整某场训练的消耗：upsert 覆盖原账本行，不新建运动记录、不双计。
     * @return 是否成功（false = 那场训练没有账本行，UI 如实提示）
     */
    fun adjustTrainingCalorie(sessionUuid: String, kcal: Double, onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val ok = healthRepo.adjustTrainingCalorie(sessionUuid, kcal)
            onDone(ok)
        }
    }

    // ---------- QJ-UNIFIED-REPAIR-V1：我的自定义动作管理 ----------
    private val _customMessage = kotlinx.coroutines.flow.MutableStateFlow("")
    val customMessage: StateFlow<String> = _customMessage

    fun clearCustomMessage() { _customMessage.value = "" }
    fun showCustomMessage(text: String) { _customMessage.value = text }

    /** 用户创建的力量/有氧动作（isBuiltIn=false），公共动作库不再混入。 */
    val customExercises: StateFlow<List<com.qingji.app.data.local.entity.ExerciseEntity>> =
        trainingRepo.observeExercises()
            .map { list -> list.filter { !it.isBuiltIn } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 用户自建运动预设（category=自定义），和系统预设隔离。 */
    val customPresets: StateFlow<List<com.qingji.app.data.local.entity.ExercisePreset>> =
        presets.map { list -> list.filter { it.category == com.qingji.app.domain.ExerciseCalculator.CUSTOM_CATEGORY } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** V2：按真实 recordType/正式映射拆分自定义力量与有氧动作。 */
    val customStrengthExercises: StateFlow<List<com.qingji.app.data.local.entity.ExerciseEntity>> =
        customExercises.map { list -> list.filterNot { com.qingji.app.domain.AerobicLibrary.isAerobic(it) } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val customCardioExercises: StateFlow<List<com.qingji.app.data.local.entity.ExerciseEntity>> =
        customExercises.map { list -> list.filter { com.qingji.app.domain.AerobicLibrary.isAerobic(it) } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun addCustomStrengthExercise(
        name: String, category: String, primaryMuscles: String, equipment: String, steps: String,
        onDone: (Result<com.qingji.app.data.local.entity.ExerciseEntity>) -> Unit
    ) {
        viewModelScope.launch {
            onDone(trainingRepo.addCustomStrengthExercise(name, category, primaryMuscles, equipment, steps))
        }
    }

    fun addCustomCardioExercise(
        name: String, mode: String?, met: Double? = null,
        description: String = "",
        onDone: (Result<com.qingji.app.data.local.entity.ExerciseEntity>) -> Unit
    ) {
        viewModelScope.launch { onDone(trainingRepo.addCustomCardioExercise(name, mode, met, description)) }
    }

    /** 生命周期 V2：原地编辑力量动作，UUID 不变。 */
    fun updateCustomStrengthExercise(
        uuid: String, name: String, category: String, primaryMuscles: String,
        equipment: String, steps: String,
        onDone: (Result<com.qingji.app.data.local.entity.ExerciseEntity>) -> Unit
    ) {
        viewModelScope.launch {
            onDone(trainingRepo.updateCustomStrengthExercise(uuid, name, category, primaryMuscles, equipment, steps))
        }
    }

    /** 生命周期 V2：原地编辑有氧动作/说明/MET；clearMet=true 时清除动作级配置。 */
    fun updateCustomCardioExercise(
        uuid: String, name: String, mode: String, description: String, met: Double?, clearMet: Boolean,
        onDone: (Result<com.qingji.app.data.local.entity.ExerciseEntity>) -> Unit
    ) {
        viewModelScope.launch {
            onDone(trainingRepo.updateCustomCardioExercise(uuid, name, mode, description, met, clearMet))
        }
    }

    suspend fun customActionMet(uuid: String): Double? = trainingRepo.customActionMet(uuid)

    fun deleteCustomExercise(uuid: String) {
        viewModelScope.launch {
            _customMessage.value = trainingRepo.deleteCustomExerciseChecked(uuid)
                .fold({ sNow("已删除自定义动作") }) { com.qingji.app.util.UserErrorMessage.generic(it, "删除失败，动作还保留着。稍后重试") }
        }
    }

    fun deleteCustomPreset(id: Long) {
        viewModelScope.launch {
            _customMessage.value = repo.deleteCustomExercisePreset(id)
                .fold({ sNow("已删除自定义运动预设") }) { com.qingji.app.util.UserErrorMessage.generic(it, "删除失败，预设还保留着。稍后重试") }
        }
    }
}
