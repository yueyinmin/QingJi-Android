package com.qingji.app.ai.proposal

import com.qingji.app.data.local.ai.AiProposalEntity
import com.qingji.app.data.repository.QingJiRepository
import kotlinx.coroutines.flow.first
import org.json.JSONObject

/** V3.1：把 AI 候选自定义食物写入用户库。只由 ProposalManager 在用户确认后调用。 */
class FoodLibraryProposalExecutor(
    private val repo: QingJiRepository
) : ProposalExecutor {
    override val supportedTypes: Set<String> = setOf(TYPE_ADD)

    override suspend fun execute(proposal: AiProposalEntity): Boolean {
        val payload = runCatching { JSONObject(proposal.afterJson) }.getOrNull() ?: return false
        return repo.addUserFood(
            name = payload.optString("name"),
            kcalPer100g = payload.optDouble("kcalPer100g", 0.0),
            protein = payload.optDouble("protein", 0.0),
            carb = payload.optDouble("carb", 0.0),
            fat = payload.optDouble("fat", 0.0),
            defaultGrams = payload.optDouble("defaultGrams", 100.0)
        )
    }

    override suspend fun alreadyExecuted(proposal: AiProposalEntity): Boolean = targetExists(proposal)

    override suspend fun targetExists(proposal: AiProposalEntity): Boolean =
        repo.observeUserFoods().first().any { it.name == proposal.targetRecordId }

    override suspend fun currentVersion(proposal: AiProposalEntity): Long? =
        if (targetExists(proposal)) 1L else null

    companion object {
        const val TYPE_ADD = "CUSTOM_FOOD_ADD"
    }
}
