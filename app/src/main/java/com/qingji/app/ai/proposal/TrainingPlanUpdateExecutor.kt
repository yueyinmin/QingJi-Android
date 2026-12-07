package com.qingji.app.ai.proposal

import com.qingji.app.data.local.ai.AiProposalEntity
import com.qingji.app.data.local.entity.PlanExercise
import com.qingji.app.data.local.entity.TrainingPlan
import com.qingji.app.data.local.entity.TrainingPlanDay
import com.qingji.app.data.repository.TrainingRepository
import kotlin.math.abs
import kotlin.math.roundToInt

/** 一条计划动作目标变更（提案 afterJson 与执行器共用）。 */
data class PlanTargetChange(
    val exerciseId: Long,
    val targetSets: Int,
    val targetWeightKg: Double
)

/**
 * QJ-HEALTH-AGENT-V6.1 · 训练计划修改提案（TRAINING_PLAN_UPDATE）。
 *
 * 范围刻意收窄：只支持「按星期 + 百分比」调整目标组数/重量，
 * 例如「把周三的训练量降低 20%」。
 * 解析不出来就**不生成提案**——宁可让用户说清楚，也不能瞎改计划。
 *
 * 不直接写 DAO：执行走 ProposalManager → 用户确认 → TrainingRepository 事务 + CAS。
 */
object TrainingPlanUpdateBuilder {

    const val TYPE = "TRAINING_PLAN_UPDATE"
    const val TARGET_TABLE = "training_plan"

    data class Draft(
        val proposalType: String,
        val title: String,
        val reason: String,
        val beforeJson: String,
        val afterJson: String,
        val targetTable: String,
        val targetRecordId: String,
        val baseVersion: Long
    )

    private val WEEKDAY = Regex("(?:周|星期|礼拜)([一二三四五六日天])")
    private val PERCENT = Regex("(降低|减少|降|下调|提高|增加|上调|加)\\s*(\\d{1,2})\\s*%")

    fun build(
        question: String,
        plan: TrainingPlan?,
        days: List<TrainingPlanDay>,
        exercises: List<PlanExercise>
    ): Draft? {
        if (plan == null) return null
        val percentMatch = PERCENT.find(question) ?: return null
        val up = percentMatch.groupValues[1] in listOf("提高", "增加", "上调", "加")
        val percent = percentMatch.groupValues[2].toIntOrNull()?.takeIf { it in 1..80 } ?: return null
        val factor = if (up) 1 + percent / 100.0 else 1 - percent / 100.0

        val weekday = WEEKDAY.find(question)?.groupValues?.get(1)?.let(::weekdayOf)
        val planDays = days.filter { it.planUuid == plan.uuid && !it.isRest }
            .filter { weekday == null || it.weekday == weekday }
        if (planDays.isEmpty()) return null

        val dayIds = planDays.map { it.id }.toSet()
        val targets = exercises.filter { it.dayId in dayIds }
        if (targets.isEmpty()) return null

        val before = org.json.JSONArray()
        val after = org.json.JSONArray()
        val changeList = mutableListOf<PlanTargetChange>()
        val descriptions = mutableListOf<String>()

        targets.forEach { ex ->
            val newSets = (ex.targetSets * factor).roundToInt().coerceIn(1, 20)
            val newWeight = if (ex.targetWeightKg > 0) {
                ((ex.targetWeightKg * factor) * 2).roundToInt() / 2.0
            } else 0.0
            if (newSets == ex.targetSets && abs(newWeight - ex.targetWeightKg) < 0.01) return@forEach
            before.put(org.json.JSONObject().put("exerciseId", ex.id)
                .put("name", ex.exerciseNameSnapshot)
                .put("targetSets", ex.targetSets)
                .put("targetWeightKg", ex.targetWeightKg))
            after.put(org.json.JSONObject().put("exerciseId", ex.id)
                .put("targetSets", newSets)
                .put("targetWeightKg", newWeight))
            changeList += PlanTargetChange(ex.id, newSets, newWeight)
            descriptions += "${ex.exerciseNameSnapshot} ${ex.targetSets}×${ex.targetWeightKg}kg → ${newSets}×${newWeight}kg"
        }
        if (changeList.isEmpty()) return null

        val dayLabel = weekday?.let { "周${weekdayName(it)}" } ?: "全部训练日"
        val beforeJson = org.json.JSONObject()
            .put("planId", plan.uuid)
            .put("version", plan.version)
            .put("changes", before)
        val afterJson = org.json.JSONObject()
            .put("planId", plan.uuid)
            .put("version", plan.version)
            .put("changes", after)

        return Draft(
            proposalType = TYPE,
            title = "调整训练计划：$dayLabel",
            reason = "按 ${if (up) "提高" else "降低"} $percent% 调整目标：" + descriptions.joinToString("；"),
            beforeJson = beforeJson.toString(),
            afterJson = afterJson.toString(),
            targetTable = TARGET_TABLE,
            targetRecordId = plan.uuid,
            baseVersion = plan.version
        )
    }

    fun parseChanges(afterJson: String): List<PlanTargetChange>? = runCatching {
        val obj = org.json.JSONObject(afterJson)
        val array = obj.optJSONArray("changes") ?: return null
        (0 until array.length()).mapNotNull { i ->
            val item = array.optJSONObject(i) ?: return@mapNotNull null
            PlanTargetChange(
                exerciseId = item.optLong("exerciseId", 0),
                targetSets = item.optInt("targetSets", 0).coerceIn(1, 20),
                targetWeightKg = item.optDouble("targetWeightKg", 0.0).coerceAtLeast(0.0)
            )
        }.takeIf { it.isNotEmpty() }
    }.getOrNull()

    private fun weekdayOf(cn: String): Int = when (cn) {
        "一" -> 1
        "二" -> 2
        "三" -> 3
        "四" -> 4
        "五" -> 5
        "六" -> 6
        else -> 7
    }

    private fun weekdayName(v: Int): String = listOf("一", "二", "三", "四", "五", "六", "日")[v - 1]
}

/**
 * 执行器：CAS 父计划版本 → 更新子表 → 重新读取校验。
 * 用户已经手动改过计划时，`casBumpVersion` 返回 0，一个字段都不会写。
 */
class TrainingPlanUpdateExecutor(
    private val trainingRepository: TrainingRepository
) : ProposalExecutor {

    override val supportedTypes = setOf(TrainingPlanUpdateBuilder.TYPE)

    override suspend fun execute(proposal: AiProposalEntity): Boolean {
        val changes = TrainingPlanUpdateBuilder.parseChanges(proposal.afterJson) ?: return false
        val planId = proposal.targetRecordId
        val applied = trainingRepository.applyPlanTargets(
            planId = planId,
            baseVersion = proposal.baseVersion.toLong(),
            changes = changes
        )
        if (!applied) return false

        // 重新读取验证：写进去了才算成功
        return changes.all { change ->
            val saved = trainingRepository.planExerciseById(change.exerciseId) ?: return false
            saved.targetSets == change.targetSets &&
                abs(saved.targetWeightKg - change.targetWeightKg) < 0.01
        }
    }

    override suspend fun alreadyExecuted(proposal: AiProposalEntity): Boolean {
        val current = currentVersion(proposal) ?: return false
        return current > proposal.baseVersion
    }

    override suspend fun targetExists(proposal: AiProposalEntity): Boolean =
        currentVersion(proposal) != null

    override suspend fun currentVersion(proposal: AiProposalEntity): Long? =
        trainingRepository.planVersion(proposal.targetRecordId)
}
