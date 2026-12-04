package com.qingji.app.ai.proposal

import com.qingji.app.data.local.ai.AiProposalEntity
import com.qingji.app.data.local.dao.AiProposalDao
import com.qingji.app.data.repository.TrainingRepository
import com.qingji.app.data.local.TrainingTemplateData
import kotlinx.coroutines.flow.first
import org.json.JSONObject

/** V3.2：训练计划创建提案执行器。只创建计划，不生成实际训练记录。 */
class TrainingPlanCreateProposalExecutor(
    private val repo: TrainingRepository,
    private val proposalDao: AiProposalDao? = null
) : ProposalExecutor {
    override val supportedTypes: Set<String> = setOf(TYPE_CREATE)

    override suspend fun execute(proposal: AiProposalEntity): Boolean {
        val root = runCatching { JSONObject(proposal.afterJson) }.getOrNull() ?: return false
        val name = root.optString("name").trim().ifBlank { return false }
        val array = runCatching { root.getJSONArray("days") }.getOrNull() ?: return false
        val days = (0 until array.length()).mapNotNull { i ->
            val day = array.optJSONObject(i) ?: return@mapNotNull null
            val wd = day.optInt("weekday")
            if (wd !in 1..7) return@mapNotNull null
            val names = day.optJSONArray("exercises")?.let { ex ->
                (0 until ex.length()).map { ex.optString(it) }.filter { it.isNotBlank() }
            } ?: emptyList()
            TrainingTemplateData.TemplateDay(
                weekday = wd,
                title = day.optString("title", "训练"),
                exerciseNames = names
            )
        }
        if (days.isEmpty()) return false
        repo.activatePlan(name = name, source = "ai:${proposal.id}", days = days)
        return true
    }

    override suspend fun alreadyExecuted(proposal: AiProposalEntity): Boolean =
        proposalDao?.latestByProposal(proposal.id)?.status == "EXECUTED" ||
            repo.observePlans().first().any { it.source == "ai:${proposal.id}" }

    override suspend fun targetExists(proposal: AiProposalEntity): Boolean = true
    override suspend fun currentVersion(proposal: AiProposalEntity): Long? = 0L

    companion object { const val TYPE_CREATE = "TRAINING_PLAN_CREATE" }
}
