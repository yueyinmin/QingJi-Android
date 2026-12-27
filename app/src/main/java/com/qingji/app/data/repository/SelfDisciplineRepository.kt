package com.qingji.app.data.repository

import androidx.room.withTransaction
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.local.entity.SelfDisciplineCheckinEntity
import com.qingji.app.data.local.entity.SelfDisciplineGoalEntity
import com.qingji.app.data.local.entity.SelfDisciplinePeriodEntity
import com.qingji.app.data.local.entity.SelfDisciplineSettingEntity
import com.qingji.app.data.local.entity.SelfDisciplineUrgeEntity
import com.qingji.app.domain.SelfDisciplineContracts
import com.qingji.app.domain.GoalState
import com.qingji.app.domain.GoalStateMachine
import com.qingji.app.domain.SelfDisciplineEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate

/**
 * ============================================================
 * 自律管理仓库（SD-013 / SD-003 / SD-004）
 * ------------------------------------------------------------
 * 和训练中心一样：构造拿 Context，直接 AppDatabase.get(context) 取 DAO，不引 Hilt。
 * 复杂状态变更（删目标级联、偏离结束周期、重新开始）一律包在事务里，
 * 不让「有周期没目标」「结束了周期却没写偏离打卡」这类半成品出现。
 * ============================================================
 */

/** 仪表盘统计快照（首页 / 历史页共用）。 */
data class SelfDisciplineStats(
    val hasGoal: Boolean,
    val currentDays: Int,
    val bestDays: Int,
    val onTargetDays: Int,
    val deviationCount: Int,
    val streak: Int,
    val regretCount: Int,
    val totalCheckins: Int
)

class SelfDisciplineRepository(
    context: android.content.Context,
    /**
     * 默认取全局单例；单测可以传内存库进来，避免测试之间互相污染。
     * 不改调用方写法：所有页面仍然 new SelfDisciplineRepository(context)。
     */
    private val db: AppDatabase = AppDatabase.get(context)
) {

    private val goalDao = db.selfDisciplineGoalDao()
    private val periodDao = db.selfDisciplinePeriodDao()
    private val checkinDao = db.selfDisciplineCheckinDao()
    private val urgeDao = db.selfDisciplineUrgeDao()
    private val settingDao = db.selfDisciplineSettingDao()
    private val milestoneDao = db.selfDisciplineMilestoneDao()
    private val interventionDao = db.selfDisciplineInterventionDao()

    // ---------------- 目标管理（SD-003） ----------------

    /** 新建目标：插入目标后立刻开一个进行中周期（startAt = 目标开始日）。 */
    suspend fun createGoal(goal: SelfDisciplineGoalEntity): Long = db.withTransaction {
        val id = goalDao.insert(goal.copy(id = 0, isEnabled = true))
        periodDao.insert(
            SelfDisciplinePeriodEntity(goalId = id, startAt = goal.startDate, status = SelfDisciplineContracts.PERIOD_ACTIVE)
        )
        settingDao.set(
            SelfDisciplineSettingEntity(GoalStateMachine.settingKey(id), GoalState.ACTIVE.token)
        )
        id
    }

    /** 编辑目标（P0 不改开始日，避免误伤历史周期）。isEnabled 以状态机镜像为准，不被编辑表单带偏。 */
    suspend fun updateGoal(goal: SelfDisciplineGoalEntity) {
        val state = goalState(goal.id)
        goalDao.update(
            if (state == null) goal else goal.copy(isEnabled = state.isEnabledMirror)
        )
    }

    /**
     * 旧的暂停/恢复开关，内部走状态机：启用 = 恢复进行中（完成/放弃
     * 也能由此恢复），停用 = 进行中转暂停；已完成/已放弃停用不改状态，
     * 不把「完成」悄悄改成「暂停」。
     */
    suspend fun setGoalEnabled(id: Long, enabled: Boolean) {
        val current = goalState(id) ?: return
        val target = if (enabled) {
            GoalState.ACTIVE
        } else if (current == GoalState.ACTIVE) {
            GoalState.PAUSED
        } else {
            current
        }
        transitionGoalState(id, target)
    }

    // ---------------- Goal 状态机（v1.5.8） ----------------

    /** 目标当前状态；目标不存在返回 null。老数据无 token 按 isEnabled 推导。 */
    suspend fun goalState(id: Long): GoalState? {
        val goal = goalDao.getById(id) ?: return null
        val token = settingDao.get(GoalStateMachine.settingKey(id))?.value
        return GoalStateMachine.resolve(token, goal.isEnabled)
    }

    /** 全部目标的已存状态（无 token 的老目标不在表里，界面按 isEnabled 推导）。 */
    fun observeGoalStates(): Flow<Map<Long, GoalState>> =
        settingDao.observeAll().map { settings ->
            settings.mapNotNull { setting ->
                val goalId = GoalStateMachine.goalIdFromSettingKey(setting.key)
                val state = GoalState.fromToken(setting.value)
                if (goalId != null && state != null) goalId to state else null
            }.toMap()
        }

    /**
     * 状态流转（事务）：校验不过返回 false 且不写库；同状态幂等返回 true。
     * 完成/放弃结束进行中周期（原因 completed/abandoned，历史保留）；
     * 从完成/放弃恢复时开新周期（从今天起）；暂停/恢复暂停不动周期，
     * 与旧暂停行为一致。isEnabled 同步镜像（只有进行中为 true）。
     */
    suspend fun transitionGoalState(id: Long, target: GoalState): Boolean = db.withTransaction {
        val goal = goalDao.getById(id) ?: return@withTransaction false
        val current = GoalStateMachine.resolve(
            settingDao.get(GoalStateMachine.settingKey(id))?.value, goal.isEnabled
        )
        val next = GoalStateMachine.transition(current, target)
            ?: return@withTransaction false
        if (next == current) {
            // 幂等：顺手把老数据缺失的 token 与镜像补齐，不动周期。
            settingDao.set(
                SelfDisciplineSettingEntity(GoalStateMachine.settingKey(id), next.token)
            )
            goalDao.setEnabled(id, next.isEnabledMirror)
            return@withTransaction true
        }
        when (next) {
            GoalState.COMPLETED, GoalState.ABANDONED -> {
                periodDao.getActive(id)?.let { active ->
                    val today = LocalDate.now()
                    val endDate = if (today.isBefore(active.startAt)) active.startAt else today
                    periodDao.endPeriod(
                        active.id, endDate,
                        if (next == GoalState.COMPLETED) {
                            SelfDisciplineContracts.REASON_COMPLETED
                        } else {
                            SelfDisciplineContracts.REASON_ABANDONED
                        }
                    )
                }
            }
            GoalState.ACTIVE -> {
                if ((current == GoalState.COMPLETED || current == GoalState.ABANDONED) &&
                    periodDao.getActive(id) == null
                ) {
                    periodDao.insert(
                        SelfDisciplinePeriodEntity(
                            goalId = id, startAt = LocalDate.now(),
                            status = SelfDisciplineContracts.PERIOD_ACTIVE
                        )
                    )
                }
            }
            GoalState.PAUSED -> Unit
        }
        settingDao.set(
            SelfDisciplineSettingEntity(GoalStateMachine.settingKey(id), next.token)
        )
        goalDao.setEnabled(id, next.isEnabledMirror)
        // 完成/放弃/暂停后不再是首页主要目标指向（getPrimaryGoal 本来
        // 也只认启用中的，清掉指向避免恢复别的目标时串位）。
        if (!next.isEnabledMirror) {
            val cur = settingDao.get(SelfDisciplineContracts.SETTING_DEFAULT_GOAL)?.value
            if (cur == id.toString()) {
                settingDao.set(
                    SelfDisciplineSettingEntity(SelfDisciplineContracts.SETTING_DEFAULT_GOAL, "")
                )
            }
        }
        true
    }

    /** 删除目标：级联清掉它名下的周期 / 打卡 / 冲动 / 里程碑 / 应对记录，再删目标本身。 */
    suspend fun deleteGoal(id: Long) = db.withTransaction {
        checkinDao.deleteByGoal(id)
        urgeDao.deleteByGoal(id)
        milestoneDao.deleteByGoal(id)
        interventionDao.deleteByGoal(id)
        periodDao.deleteByGoal(id)
        goalDao.deleteById(id)
        settingDao.deleteByKey(GoalStateMachine.settingKey(id))
        // 顺手清掉「主要目标」指向，避免悬空
        val cur = settingDao.get(SelfDisciplineContracts.SETTING_DEFAULT_GOAL)?.value
        if (cur == id.toString()) settingDao.set(
            SelfDisciplineSettingEntity(SelfDisciplineContracts.SETTING_DEFAULT_GOAL, "")
        )
    }

    fun observeGoals() = goalDao.observeAll()
    suspend fun getGoal(id: Long) = goalDao.getById(id)

    /** 主要目标：优先取设置里指定的；没有或已失效则退回第一个启用中的。 */
    suspend fun getPrimaryGoal(): SelfDisciplineGoalEntity? {
        val preferred = settingDao.get(SelfDisciplineContracts.SETTING_DEFAULT_GOAL)?.value
        if (!preferred.isNullOrEmpty()) {
            val g = goalDao.getById(preferred.toLongOrNull() ?: -1)
            if (g != null && g.isEnabled) return g
        }
        return goalDao.getDefaultEnabled()
    }

    // ---------------- 周期 / 计时（SD-004） ----------------

    fun observePeriods(goalId: Long) = periodDao.observeByGoal(goalId)
    suspend fun getActivePeriod(goalId: Long) = periodDao.getActive(goalId)

    /** 当前进行中周期已坚持天数。 */
    suspend fun currentDays(goalId: Long): Int {
        val active = periodDao.getActive(goalId) ?: return 0
        return SelfDisciplineEngine.currentPeriodDays(active.startAt)
    }

    /** 历史最佳天数。 */
    suspend fun bestDays(goalId: Long): Int {
        val periods = periodDao.findAllByGoal(goalId)
        return SelfDisciplineEngine.bestPeriodDays(
            periods.map { SelfDisciplineEngine.PeriodInput(it.startAt, it.endAt) }
        )
    }

    /** 结束进行中周期（偏离 / 达成 / 手动）。 */
    suspend fun endActivePeriod(goalId: Long, endDate: LocalDate, reason: String) {
        val active = periodDao.getActive(goalId) ?: return
        periodDao.endPeriod(active.id, endDate, reason)
    }

    /** 重新开始：先结束进行中周期（手动），再开一个新的进行中周期（从 startDate 起）。 */
    suspend fun restartPeriod(goalId: Long, startDate: LocalDate) = db.withTransaction {
        periodDao.getActive(goalId)?.let { periodDao.endPeriod(it.id, startDate.minusDays(1), SelfDisciplineContracts.REASON_MANUAL) }
        periodDao.insert(
            SelfDisciplinePeriodEntity(goalId = goalId, startAt = startDate, status = SelfDisciplineContracts.PERIOD_ACTIVE)
        )
    }

    // ---------------- 每日打卡（SD-005） ----------------

    suspend fun saveCheckin(checkin: SelfDisciplineCheckinEntity) = checkinDao.upsert(checkin)

    suspend fun getCheckin(goalId: Long, date: LocalDate) = checkinDao.getByDate(goalId, date)

    fun observeCheckins(goalId: Long) = checkinDao.observeByGoal(goalId)

    fun observeCheckinRange(goalId: Long, from: LocalDate, to: LocalDate) =
        checkinDao.observeRange(goalId, from, to)

    suspend fun deleteCheckin(id: Long) = checkinDao.deleteById(id)

    // ---------------- 后悔药：冲动 / 破戒 / 补救 ----------------

    suspend fun addUrge(urge: SelfDisciplineUrgeEntity) = urgeDao.insert(urge)
    fun observeUrges(goalId: Long) = urgeDao.observeByGoal(goalId)
    suspend fun deleteUrge(id: Long) = urgeDao.deleteById(id)

    suspend fun addRemedy(remedy: com.qingji.app.data.local.entity.SelfDisciplineInterventionEntity) =
        interventionDao.insert(remedy)
    fun observeRemedies(goalId: Long) = interventionDao.observeByGoal(goalId)
    suspend fun deleteRemedy(id: Long) = interventionDao.deleteById(id)

    /**
     * 后悔药·破戒（温柔容错，不归零）：只记一条破戒 + 当天偏离打卡，
     * 不结束当前周期，累计天数与里程碑不清零。老版本 recordDeviation
     * 结束周期的历史数据仍按周期原因统计，不受影响。
     */
    suspend fun recordLapse(
        goalId: Long,
        date: LocalDate,
        triggers: String,
        mood: String,
        note: String
    ): Long = db.withTransaction {
        val safeDate = if (date.isAfter(LocalDate.now())) LocalDate.now() else date
        val detail = buildString {
            if (triggers.isNotBlank()) append("诱因：" + triggers.replace(",", "、"))
            if (mood.isNotBlank()) {
                if (isNotEmpty()) append(" · ")
                append("情绪：" + mood)
            }
            if (note.isNotBlank()) {
                if (isNotEmpty()) append(" · ")
                append(note)
            }
        }
        val id = interventionDao.insert(
            com.qingji.app.data.local.entity.SelfDisciplineInterventionEntity(
                goalId = goalId,
                type = SelfDisciplineContracts.INTERVENTION_LAPSE,
                occurredAt = safeDate.atTime(12, 0)
                    .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(),
                note = detail
            )
        )
        if (checkinDao.getByDate(goalId, safeDate) == null) {
            checkinDao.upsert(
                SelfDisciplineCheckinEntity(
                    goalId = goalId,
                    localDate = safeDate,
                    status = SelfDisciplineContracts.STATUS_OFF_TARGET,
                    mood = mood,
                    triggers = triggers,
                    note = note
                )
            )
        }
        id
    }

    // ---------------- 目标偏离（SD-007） ----------------

    /**
     * 记录目标偏离：结束进行中周期（endAt = 偏离日），并写一条 off_target 打卡标记那天。
     * 不自动重开周期，用户之后可手动「重新开始」。
     * @return 被结束的周期 id（用于撤销）。
     */
    suspend fun recordDeviation(
        goalId: Long,
        date: LocalDate,
        triggers: String,
        mood: String,
        note: String
    ): Long = db.withTransaction {
        val active = periodDao.getActive(goalId)
        val periodId = active?.id ?: -1L
        // 偏离日不能早于周期开始，也不能晚于今天
        val safeDate = when {
            active != null && date.isBefore(active.startAt) -> active.startAt
            date.isAfter(LocalDate.now()) -> LocalDate.now()
            else -> date
        }
        if (active != null) {
            periodDao.endPeriod(active.id, safeDate, SelfDisciplineContracts.REASON_DEVIATION)
        }
        // 写一条偏离打卡，让日历能显示那天是「目标偏离」。
        // 但这天如果已经有用户自己的打卡（比如上午记了「符合目标」），绝不覆盖 ——
        // 工单明确要求「不得删除此前的正常记录」，撤销时也就不会把原记录一起删掉。
        // 日历的偏离色另从「周期结束原因」里取（见 HistoryScreen），不依赖这条打卡。
        if (checkinDao.getByDate(goalId, safeDate) == null) {
            checkinDao.upsert(
                SelfDisciplineCheckinEntity(
                    goalId = goalId,
                    localDate = safeDate,
                    status = SelfDisciplineContracts.STATUS_OFF_TARGET,
                    mood = mood,
                    triggers = triggers,
                    note = note
                )
            )
        }
        periodId
    }

    /** 撤销偏离：重开被结束的周期（清 endAt / status=active），并删掉那条偏离打卡。 */
    suspend fun undoDeviation(periodId: Long, deviationDate: LocalDate, goalId: Long) = db.withTransaction {
        periodDao.reopen(periodId)
        checkinDao.getByDate(goalId, deviationDate)?.let {
            if (it.status == SelfDisciplineContracts.STATUS_OFF_TARGET) checkinDao.deleteById(it.id)
        }
    }

    // ---------------- 统计（SD-009 基础，P0 先给核心几项） ----------------

    suspend fun computeStats(goalId: Long): SelfDisciplineStats {
        val goal = goalDao.getById(goalId) ?: return SelfDisciplineStats(
            hasGoal = false, 0, 0, 0, 0, 0, 0, 0
        )
        val periods = periodDao.findAllByGoal(goalId)
        val checkins = checkinDao.findAll().filter { it.goalId == goalId }
        val urges = urgeDao.findAllByGoal(goalId)
        val remedies = interventionDao.findAllByGoal(goalId)
        val active = periods.firstOrNull { it.status == SelfDisciplineContracts.PERIOD_ACTIVE }
        val recordedDates = checkins
            .filter { it.status != SelfDisciplineContracts.STATUS_SKIP }
            .map { it.localDate }.toSet()
        return SelfDisciplineStats(
            hasGoal = true,
            currentDays = SelfDisciplineEngine.currentPeriodDays(active?.startAt),
            bestDays = SelfDisciplineEngine.bestPeriodDays(
                periods.map { SelfDisciplineEngine.PeriodInput(it.startAt, it.endAt) }
            ),
            onTargetDays = SelfDisciplineEngine.onTargetDays(checkins.map { it.status }),
            // 偏离次数按「周期结束原因」算，而不是数 off_target 打卡：
            // 当天已有正常打卡时我们不会覆盖它，数打卡会漏掉这次偏离。
            deviationCount = periods.count { it.endReason == SelfDisciplineContracts.REASON_DEVIATION } +
                remedies.count { it.type == SelfDisciplineContracts.INTERVENTION_LAPSE },
            streak = SelfDisciplineEngine.currentStreak(recordedDates),
            // 后悔药次数 = 冲动 + 补救 + 破戒（偏离周期），三类统一口径
            regretCount = urges.size + remedies.size +
                periods.count { it.endReason == SelfDisciplineContracts.REASON_DEVIATION },
            totalCheckins = checkins.size
        )
    }

    // ---------------- 设置 ----------------

    suspend fun getSetting(key: String): String? = settingDao.get(key)?.value
    suspend fun setSetting(key: String, value: String) = settingDao.set(SelfDisciplineSettingEntity(key, value))

    /** 清空整个自律模块（含设置表与没有目标指向的孤立行），供「清空数据」与备份整包覆盖用。 */
    suspend fun clearAll() = db.withTransaction {
        goalDao.clearAll()
        periodDao.clearAll()
        checkinDao.clearAll()
        urgeDao.clearAll()
        settingDao.clearAll()
        milestoneDao.clearAll()
        interventionDao.clearAll()
    }
}
