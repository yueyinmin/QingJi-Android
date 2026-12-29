package com.qingji.app.ui.viewmodel

import com.qingji.app.util.logFailure
import com.qingji.app.ui.i18n.sNow

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.qingji.app.data.local.TrainingTemplateData
import com.qingji.app.data.local.entity.ExerciseEntity
import com.qingji.app.data.local.entity.PlanExercise
import com.qingji.app.data.local.entity.TrainingPlan
import com.qingji.app.data.local.entity.TrainingPlanDay
import com.qingji.app.data.local.entity.TrainingTemplateEntity
import com.qingji.app.data.local.entity.WorkoutSession
import com.qingji.app.data.repository.TrainingRepository
import com.qingji.app.domain.AppClock
import com.qingji.app.domain.PersonalBestCalculator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 首页「今日训练」卡要显示的当日安排。 */
data class TodayArrangement(
    val planName: String,
    val title: String,
    val isRest: Boolean,
    val exercises: List<PlanExercise>,
    val notice: String = TrainingTemplateData.NOTICE
)

/**
 * ============================================================
 * P1 专用 ViewModel：计划 / 动作库 / 个人最佳
 * ------------------------------------------------------------
 * 和 P0 的 TrainingViewModel 分开，是因为草稿状态（进行中训练）
 * 和计划配置是两套完全不同的生命周期；但两者共用同一个 Repository 和数据库。
 * ============================================================
 */
class TrainingPlanViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = TrainingRepository(app)

    val exercises: StateFlow<List<ExerciseEntity>> = repo.observeExercises()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val favorites: StateFlow<List<ExerciseEntity>> = repo.observeFavorites()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val plans: StateFlow<List<TrainingPlan>> = repo.observePlans()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val activePlan: StateFlow<TrainingPlan?> = repo.observeActivePlan()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** 当前启用计划的 7 天安排（换计划会自动跟着变）。 */
    val activePlanDays: StateFlow<List<TrainingPlanDay>> =
        combine(repo.observeActivePlan(), repo.observeAllPlanDays()) { plan, all ->
            if (plan == null) emptyList() else all.filter { it.planUuid == plan.uuid }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val planExercises: StateFlow<List<PlanExercise>> = repo.observePlanExercises()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** QJ-TRAINING-PLAN-UX-V1：用户自建训练日模板（独立于计划历史）。 */
    val templates: StateFlow<List<TrainingTemplateEntity>> = repo.observeTemplates()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 按历史明细实时算个人最佳，1RM 是估算值，界面要带角标。 */
    val personalBests: StateFlow<List<PersonalBestCalculator.Best>> =
        combine(repo.observeSessions(), repo.observeAllWorkoutExercises()) { sessions, items ->
            PersonalBestCalculator.compute(sessions, items)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** v1.5.8 训练评估 / 渐进建议要读的全部力量明细（只读）。 */
    val allWorkoutExercises: StateFlow<List<com.qingji.app.data.local.entity.WorkoutExercise>> =
        repo.observeAllWorkoutExercises()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()
    fun consumeMessage() { _message.value = null }
    private fun say(text: String) { _message.value = text }

    /** 今天该练什么。没启用计划就返回 null，由界面显示「创建引导」。 */
    fun todayArrangement(): TodayArrangement? {
        val plan = activePlan.value ?: return null
        val weekday = AppClock.today().dayOfWeek.value   // 周一=1 … 周日=7
        val day = activePlanDays.value.firstOrNull { it.weekday == weekday }
        if (day == null) return TodayArrangement(plan.name, sNow("休息"), true, emptyList())
        return TodayArrangement(
            planName = plan.name,
            title = day.title,
            isRest = day.isRest,
            exercises = planExercises.value
                .filter { it.dayId == day.id }
                .sortedBy { it.orderInDay }
        )
    }

    fun useTemplate(templateId: String) {
        val template = TrainingTemplateData.byId(templateId) ?: return
        viewModelScope.launch {
            repo.useTemplate(template)
            say(sNow("已启用「") + template.name + sNow("」"))
        }
    }

    /** 自定义计划：只给名字和每天的动作名，组数/次数沿用模板的保守默认值。 */
    fun useCustomPlan(name: String, days: List<TrainingTemplateData.TemplateDay>) {
        val trimmed = name.trim().ifBlank { "我的训练计划" }
        viewModelScope.launch {
            repo.activatePlan(trimmed, "custom", days)
            say(sNow("已启用「") + trimmed + sNow("」"))
        }
    }

    // ---------- v1.4 健康体系：从历史训练复制为我的计划（工单 4.5） ----------
    /** 最近训练列表（按时间倒序，UI 取前几条展示「存为我的计划」入口）。 */
    val sessions: StateFlow<List<WorkoutSession>> =
        repo.observeSessions()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * 把一场历史训练存为「我的计划」（只存不激活，用户在计划历史里自行启用）。
     * 动作库找不到的动作会如实提示；计划是独立副本，不影响历史训练。
     */
    fun saveHistoryAsTemplate(session: WorkoutSession) {
        viewModelScope.launch {
            runCatching {
                // QJ 防重复：UUID 来源（history:<sessionUuid>）已存过就不再复制。
                // 原 UI 层只排除「当前激活计划」，停用后同一场能重复存——这里补齐 VM 层校验。
                val source = "history:${session.uuid}"
                if (plans.value.any { it.source == source }) {
                    say(sNow("这场训练已经存成过计划了，去「计划历史」里启用即可"))
                    return@runCatching
                }
                val name = "我的计划 · ${session.date}"
                val (_, missing) = repo.saveSessionAsTemplate(session.uuid, name)
                if (missing.isEmpty()) {
                    say(sNow("已存为「") + name + sNow("」，在计划历史里可随时启用"))
                } else {
                    say(sNow("已存为「") + name + sNow("」；") + missing.size + sNow(" 个动作在动作库找不到（") + missing.take(3).joinToString("、") + sNow("）已按名字保留"))
                }
            }.logFailure("训练计划").onFailure { say(com.qingji.app.util.UserErrorMessage.generic(it, "保存失败，原计划没有改动。稍后重试")) }
        }
    }

    // ---------- QJ-TRAINING-PLAN-UX-V1：改名 / 批量复制 / 用户模板 ----------
    fun rename(uuid: String, name: String) {
        viewModelScope.launch {
            runCatching { repo.renamePlan(uuid, name) }
                .onSuccess { say(sNow("已改名为「") + name.trim() + sNow("」")) }
                .logFailure("训练计划").onFailure { say(com.qingji.app.util.UserErrorMessage.generic(it, "改名失败，原计划没有改动。稍后重试")) }
        }
    }

    fun copySavedDay(
        planUuid: String,
        sourceWeekday: Int,
        targetWeekdays: List<Int>,
        strategy: com.qingji.app.domain.PlanDayBatchCopier.Strategy
    ) {
        viewModelScope.launch {
            runCatching {
                repo.copyDayToWeekdays(planUuid, sourceWeekday, targetWeekdays, strategy)
            }.onSuccess { applied ->
                if (applied <= 0) say(sNow("来源日没有动作，未复制"))
                else say(sNow("已应用到 ") + applied + sNow(" 天，各天可独立修改"))
            }.logFailure("训练计划").onFailure { say(com.qingji.app.util.UserErrorMessage.generic(it, "复制失败，原计划没有改动。稍后重试")) }
        }
    }

    fun renameTemplate(uuid: String, name: String) {
        viewModelScope.launch {
            runCatching { repo.renameTemplate(uuid, name) }
                .onSuccess { say(sNow("模板已改名为「") + name.trim() + sNow("」")) }
                .logFailure("训练计划").onFailure { say(com.qingji.app.util.UserErrorMessage.generic(it, "改名失败，原计划没有改动。稍后重试")) }
        }
    }

    fun saveTemplate(name: String, days: List<com.qingji.app.data.local.TrainingTemplateData.TemplateDay>) {
        viewModelScope.launch {
            runCatching { repo.saveTemplate(name, days) }
                .onSuccess { say(sNow("已存为模板「") + name.trim() + sNow("」")) }
                .logFailure("训练计划").onFailure { say(com.qingji.app.util.UserErrorMessage.generic(it, "存模板失败，原计划没有改动。稍后重试")) }
        }
    }

    fun applyTemplate(uuid: String) {
        viewModelScope.launch {
            runCatching { repo.applyTemplate(uuid) }
                .onSuccess { say(sNow("已套用模板并启用新计划")) }
                .logFailure("训练计划").onFailure { say(com.qingji.app.util.UserErrorMessage.generic(it, "套用失败，原计划没有改动。稍后重试")) }
        }
    }

    fun deleteTemplate(uuid: String) {
        viewModelScope.launch {
            runCatching { repo.deleteTemplate(uuid) }
                .onSuccess { say(sNow("已删除模板")) }
                .logFailure("训练计划").onFailure { say(com.qingji.app.util.UserErrorMessage.generic(it, "删除失败，原计划没有改动。稍后重试")) }
        }
    }

    fun deactivate(uuid: String) {
        viewModelScope.launch {
            repo.deactivatePlan(uuid)
            say(sNow("已停用，计划留在历史里"))
        }
    }

    fun reactivate(uuid: String) {
        viewModelScope.launch {
            repo.reactivatePlan(uuid)
            say(sNow("已重新启用该计划"))
        }
    }

    fun delete(uuid: String) {
        viewModelScope.launch {
            repo.deletePlan(uuid)
            say(sNow("已删除该计划"))
        }
    }

    /**
     * v1.5.8 渐进超负荷：保存策略选择（suggestion=null，只改策略不动目标），
     * 或用户点确认后把建议写进计划目标。失败进可导出日志并如实提示，不静默。
     */
    fun applyProgression(
        planUuid: String,
        exerciseIds: List<Long>,
        strategy: com.qingji.app.domain.ProgressionStrategy,
        suggestion: com.qingji.app.domain.ProgressionSuggestion?
    ) {
        viewModelScope.launch {
            runCatching { repo.applyProgression(planUuid, exerciseIds, strategy, suggestion) }
                .onSuccess {
                    say(
                        if (suggestion != null) sNow("已按建议更新下次目标")
                        else sNow("渐进策略已保存")
                    )
                }
                .logFailure("训练渐进超负荷")
                .onFailure { say(sNow("保存失败，计划可能刚被改过，请刷新后重试")) }
        }
    }

    /** v1.5.8 计划落后提醒已关闭到哪天（ISO 日期，空 = 没关过）。 */
    fun planLagDismissedDate(): String = repo.draftStore.planLagDismissedDate()

    fun dismissPlanLag(isoDate: String) {
        runCatching { repo.draftStore.setPlanLagDismissedDate(isoDate) }
            .logFailure("计划落后提醒")
    }

    fun toggleFavorite(uuid: String, favorite: Boolean) {
        viewModelScope.launch { repo.toggleFavorite(uuid, favorite) }
    }
}
