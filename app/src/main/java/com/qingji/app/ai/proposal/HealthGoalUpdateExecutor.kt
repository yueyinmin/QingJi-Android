package com.qingji.app.ai.proposal

import com.qingji.app.data.local.ai.AiProposalEntity
import com.qingji.app.data.local.entity.UserProfile
import com.qingji.app.data.repository.QingJiRepository

/**
 * QJ-HEALTH-AGENT-V6.1 · 健康目标修改提案（HEALTH_GOAL_UPDATE）。
 *
 * 只覆盖产品里真实存在的目标字段：目标体重、每日热量、蛋白/碳水/脂肪、饮水。
 * 不为了凑列表去造「睡眠目标」「步数目标」这类当前没有落库字段的东西。
 *
 * 生成时记录 `goalVersion`；用户确认时若版本变了（期间手动改过），
 * CAS 会失败并把提案标 STALE，旧提案不可能覆盖新数据。
 */
object HealthGoalUpdateBuilder {

    const val TYPE = "HEALTH_GOAL_UPDATE"
    const val TARGET_TABLE = "user_profile"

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

    private val WEIGHT = Regex(
        "(?:目标体重|减脂目标|增肌目标|体重)[^0-9]{0,8}?(\\d{2,3}(?:\\.\\d+)?)\\s*(公斤|kg|斤)?",
        RegexOption.IGNORE_CASE
    )
    private val KCAL = Regex(
        "(?:热量|卡路里|摄入)[^0-9]{0,10}?(\\d{3,5})\\s*(?:千卡|大卡|kcal)?",
        RegexOption.IGNORE_CASE
    )
    private val WATER = Regex(
        "(?:喝水|饮水|水量)[^0-9]{0,8}?(\\d{3,4})\\s*(?:ml|毫升)?",
        RegexOption.IGNORE_CASE
    )
    private val PROTEIN = Regex(
        "蛋白(?:质)?[^0-9]{0,8}?(\\d{2,4})\\s*(?:g|克)?",
        RegexOption.IGNORE_CASE
    )

    fun build(question: String, current: UserProfile?): Draft? {
        if (current == null) return null
        val q = question

        val targetWeight = WEIGHT.find(q)?.let { m ->
            val raw = m.groupValues[1].toDoubleOrNull() ?: return@let null
            if (m.groupValues[2] == "斤") raw / 2.0 else raw
        }?.takeIf { it in 30.0..300.0 }

        val kcal = KCAL.find(q)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 800..6000 }
        val water = WATER.find(q)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 500..8000 }
        val protein = PROTEIN.find(q)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 20..400 }

        if (targetWeight == null && kcal == null && water == null && protein == null) return null

        val before = org.json.JSONObject()
            .put("targetWeightKg", current.targetWeight)
            .put("dailyKcalGoal", current.dailyKcalGoal)
            .put("proteinGoalG", current.proteinGoalG)
            .put("carbGoalG", current.carbGoalG)
            .put("fatGoalG", current.fatGoalG)
            .put("waterGoalMl", current.waterGoalMl)
            .put("version", current.goalVersion)

        val after = org.json.JSONObject().put("version", current.goalVersion)
        val changes = mutableListOf<String>()

        targetWeight?.let {
            after.put("targetWeightKg", it)
            changes += "目标体重 ${current.targetWeight} → $it 公斤"
        }
        kcal?.let {
            after.put("dailyKcalGoal", it)
            changes += "每日热量 ${current.dailyKcalGoal} → $it 千卡"
        }
        protein?.let {
            after.put("proteinGoalG", it)
            changes += "蛋白质目标 ${current.proteinGoalG} → $it g"
        }
        water?.let {
            after.put("waterGoalMl", it)
            changes += "饮水目标 ${current.waterGoalMl} → $it ml"
        }
        // 三大营养素必须同时满足「热量 = 4P + 4C + 9F」附近，不能只改蛋白把总量算崩
        if (protein != null) {
            val newProtein = protein
            val fat = if (current.fatGoalG > 0) current.fatGoalG else 60
            val kcalForMacros = kcal ?: current.dailyKcalGoal.takeIf { it > 0 } ?: 0
            val carb = if (kcalForMacros > 0) {
                ((kcalForMacros - newProtein * 4 - fat * 9) / 4.0).toInt().coerceAtLeast(0)
            } else current.carbGoalG
            after.put("carbGoalG", carb)
            after.put("fatGoalG", fat)
            changes += "碳水按新热量配平为 $carb g，脂肪保持 $fat g"
        }

        return Draft(
            proposalType = TYPE,
            title = "调整健康目标",
            reason = changes.joinToString("；"),
            beforeJson = before.toString(),
            afterJson = after.toString(),
            targetTable = TARGET_TABLE,
            targetRecordId = "1",
            baseVersion = current.goalVersion
        )
    }
}

/**
 * 执行器。所有写入走 CAS + 事务（由 ProposalManager 包外层事务），
 * 写完后**重新读取校验**，不把「UPDATE 返回 1 行」当成结果正确。
 */
class HealthGoalUpdateExecutor(
    private val repo: QingJiRepository
) : ProposalExecutor {

    override val supportedTypes = setOf(HealthGoalUpdateBuilder.TYPE)

    override suspend fun execute(proposal: AiProposalEntity): Boolean {
        val after = runCatching { org.json.JSONObject(proposal.afterJson) }.getOrNull() ?: return false
        val targetWeight = after.optDoubleOrNull("targetWeightKg")
        val kcal = after.optIntOrNull("dailyKcalGoal")
        val protein = after.optIntOrNull("proteinGoalG")
        val carb = after.optIntOrNull("carbGoalG")
        val fat = after.optIntOrNull("fatGoalG")
        val water = after.optIntOrNull("waterGoalMl")

        val ok = repo.casUpdateHealthGoals(
            targetWeightKg = targetWeight,
            waterGoalMl = water,
            dailyKcalGoal = kcal,
            proteinGoalG = protein,
            carbGoalG = carb,
            fatGoalG = fat,
            baseVersion = proposal.baseVersion.toLong()
        )
        if (!ok) return false
        // 用户确认 AI 改每日热量 = 自己定的值，同步自定义标记，
        // 否则下次保存资料/目标会按自动预算把它冲掉。
        if (kcal != null) repo.syncCustomKcalGoal(kcal)

        // 重新读取验证：CAS 成功但值没写对（例如字段名拼错）也要报失败
        val saved = repo.currentProfile() ?: return false
        fun near(a: Double?, b: Double?) = a == null || b == null || kotlin.math.abs(a - b) < 0.01
        return near(targetWeight, saved.targetWeight) &&
            (kcal == null || kcal == saved.dailyKcalGoal) &&
            (protein == null || protein == saved.proteinGoalG) &&
            (carb == null || carb == saved.carbGoalG) &&
            (fat == null || fat == saved.fatGoalG) &&
            (water == null || water == saved.waterGoalMl)
    }

    override suspend fun alreadyExecuted(proposal: AiProposalEntity): Boolean {
        val current = currentVersion(proposal) ?: return false
        return current > proposal.baseVersion
    }

    override suspend fun targetExists(proposal: AiProposalEntity): Boolean =
        runCatching { repo.currentProfile() }.getOrNull() != null

    override suspend fun currentVersion(proposal: AiProposalEntity): Long? =
        runCatching { repo.currentProfile()?.goalVersion }.getOrNull()

    private fun org.json.JSONObject.optDoubleOrNull(key: String): Double? =
        if (has(key) && !isNull(key)) optDouble(key) else null

    private fun org.json.JSONObject.optIntOrNull(key: String): Int? =
        if (has(key) && !isNull(key)) optInt(key) else null
}
