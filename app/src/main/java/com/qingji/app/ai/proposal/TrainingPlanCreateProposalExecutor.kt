package com.qingji.app.ai.proposal

import com.qingji.app.data.local.ai.AiProposalEntity
import com.qingji.app.data.local.dao.AiProposalDao
import com.qingji.app.data.repository.TrainingRepository
import com.qingji.app.data.local.TrainingTemplateData
import kotlinx.coroutines.flow.first
import org.json.JSONObject

/**
 * 解析 TRAINING_PLAN_CREATE 提案的 afterJson（纯函数，可单测）。
 * exercises 元素兼容两种形态：
 * - 旧：纯动作名字符串（目标沿用模板默认 3组×10次）
 * - 新（2026-12-13 按 1RM 生成）：{name, sets, reps, weightKg, percentOf1RM}
 *   组数/次数/建议重量经 targets 落到 PlanExercise，不丢弃。
 * 解析本身不写任何数据；只有用户确认后 ProposalManager 才调用执行器落库。
 */
object TrainingPlanProposalParser {

    data class Parsed(val name: String, val days: List<TrainingTemplateData.TemplateDay>)

    fun parse(afterJson: String): Parsed? {
        val root = runCatching { JSONObject(afterJson) }.getOrNull() ?: return null
        val name = root.optString("name").trim().ifBlank { return null }
        val array = runCatching { root.getJSONArray("days") }.getOrNull() ?: return null
        val days = (0 until array.length()).mapNotNull { i ->
            val day = array.optJSONObject(i) ?: return@mapNotNull null
            val wd = day.optInt("weekday")
            if (wd !in 1..7) return@mapNotNull null
            val names = mutableListOf<String>()
            val targets = mutableMapOf<String, Triple<Int, Int, Double>>()
            val exArray = day.optJSONArray("exercises")
            if (exArray != null) {
                for (j in 0 until exArray.length()) {
                    val obj = exArray.optJSONObject(j)
                    if (obj == null) {
                        exArray.optString(j).trim().takeIf { it.isNotBlank() }?.let { names += it }
                    } else {
                        val exName = obj.optString("name").trim()
                        if (exName.isBlank()) continue
                        names += exName
                        val sets = obj.optInt("sets", 0).coerceIn(0, 10)
                        val reps = obj.optInt("reps", 0).coerceIn(0, 100)
                        val weight = obj.optDouble("weightKg", 0.0)
                            .takeIf { it.isFinite() }?.coerceIn(0.0, 1000.0) ?: 0.0
                        if (sets > 0 || reps > 0 || weight > 0.0) {
                            targets[exName] = Triple(
                                if (sets > 0) sets else 3,
                                if (reps > 0) reps else 10,
                                weight
                            )
                        }
                    }
                }
            }
            if (names.isEmpty()) return@mapNotNull null
            TrainingTemplateData.TemplateDay(
                weekday = wd,
                title = day.optString("title", "训练"),
                exerciseNames = names,
                targets = targets.ifEmpty { null }
            )
        }
        if (days.isEmpty()) return null
        return Parsed(name, days)
    }
}

/** V3.2：训练计划创建提案执行器。只创建计划，不生成实际训练记录。 */
class TrainingPlanCreateProposalExecutor(
    private val repo: TrainingRepository,
    private val proposalDao: AiProposalDao? = null
) : ProposalExecutor {
    override val supportedTypes: Set<String> = setOf(TYPE_CREATE)

    override suspend fun execute(proposal: AiProposalEntity): Boolean {
        val parsed = TrainingPlanProposalParser.parse(proposal.afterJson) ?: return false
        repo.activatePlan(name = parsed.name, source = "ai:${proposal.id}", days = parsed.days)
        return true
    }

    override suspend fun alreadyExecuted(proposal: AiProposalEntity): Boolean =
        proposalDao?.latestByProposal(proposal.id)?.status == "EXECUTED" ||
            repo.observePlans().first().any { it.source == "ai:${proposal.id}" }

    override suspend fun targetExists(proposal: AiProposalEntity): Boolean = true
    override suspend fun currentVersion(proposal: AiProposalEntity): Long? = 0L

    companion object { const val TYPE_CREATE = "TRAINING_PLAN_CREATE" }
}
