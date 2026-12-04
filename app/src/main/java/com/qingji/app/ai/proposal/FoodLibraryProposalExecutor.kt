package com.qingji.app.ai.proposal

import com.qingji.app.data.local.ai.AiProposalEntity
import com.qingji.app.data.local.dao.AiProposalDao
import com.qingji.app.data.repository.QingJiRepository
import kotlinx.coroutines.flow.first
import org.json.JSONObject

/** V3.1：把 AI 候选自定义食物写入用户库。只由 ProposalManager 在用户确认后调用。 */
class FoodLibraryProposalExecutor(
    private val repo: QingJiRepository,
    private val proposalDao: AiProposalDao? = null
) : ProposalExecutor {
    override val supportedTypes: Set<String> = setOf(TYPE_ADD)

    override suspend fun execute(proposal: AiProposalEntity): Boolean {
        val payload = runCatching { JSONObject(proposal.afterJson) }.getOrNull() ?: return false
        val name = payload.optString("name").trim()
        if (name.isBlank()) return false
        val kcal = payload.optDouble("kcalPer100g", Double.NaN)
        val protein = payload.optDouble("protein", Double.NaN)
        val carb = payload.optDouble("carb", Double.NaN)
        val fat = payload.optDouble("fat", Double.NaN)
        val grams = payload.optDouble("defaultGrams", Double.NaN)
        if (!listOf(kcal, protein, carb, fat, grams).all { it.isFinite() && it >= 0.0 }) return false
        if (grams <= 0.0) return false
        return repo.addUserFood(
            name = name,
            kcalPer100g = kcal,
            protein = protein,
            carb = carb,
            fat = fat,
            defaultGrams = grams
        )
    }

    override suspend fun alreadyExecuted(proposal: AiProposalEntity): Boolean =
        proposalDao?.latestByProposal(proposal.id)?.status == "EXECUTED" || targetExists(proposal)

    override suspend fun targetExists(proposal: AiProposalEntity): Boolean =
        repo.observeUserFoods().first().any { it.name == proposal.targetRecordId }

    override suspend fun currentVersion(proposal: AiProposalEntity): Long? =
        if (targetExists(proposal)) 1L else null

    companion object {
        const val TYPE_ADD = "CUSTOM_FOOD_ADD"
    }
}
