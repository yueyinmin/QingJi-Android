package com.qingji.app.ai.proposal

import com.qingji.app.data.local.ai.AiProposalEntity
import com.qingji.app.data.local.dao.AiProposalDao
import com.qingji.app.data.repository.TrainingRepository
import org.json.JSONObject

private suspend fun alreadyExecuted(proposal: AiProposalEntity, dao: AiProposalDao?): Boolean =
    dao?.latestByProposal(proposal.id)?.status == "EXECUTED"

/** V2：AI 新增力量动作。只调用 Repository，不直接 DAO。 */
class CustomStrengthExerciseAddProposalExecutor(
    private val repo: TrainingRepository,
    private val proposalDao: AiProposalDao? = null
) : ProposalExecutor {
    override val supportedTypes: Set<String> = setOf(TYPE_ADD)

    override suspend fun execute(proposal: AiProposalEntity): Boolean {
        val o = runCatching { JSONObject(proposal.afterJson) }.getOrNull() ?: return false
        val result = repo.addCustomStrengthExercise(
            name = o.optString("name"),
            category = o.optString("category"),
            primaryMuscles = o.optString("primaryMuscles"),
            equipment = o.optString("equipment"),
            steps = o.optString("steps")
        )
        return result.isSuccess
    }

    override suspend fun alreadyExecuted(proposal: AiProposalEntity): Boolean = alreadyExecuted(proposal, proposalDao)
    override suspend fun targetExists(proposal: AiProposalEntity): Boolean = true
    override suspend fun currentVersion(proposal: AiProposalEntity): Long? = null
    companion object { const val TYPE_ADD = "CUSTOM_STRENGTH_EXERCISE_ADD" }
}

/** V2：AI 新增有氧动作。只调用 Repository，不直接 DAO。 */
class CustomCardioExerciseAddProposalExecutor(
    private val repo: TrainingRepository,
    private val proposalDao: AiProposalDao? = null
) : ProposalExecutor {
    override val supportedTypes: Set<String> = setOf(TYPE_ADD)

    override suspend fun execute(proposal: AiProposalEntity): Boolean {
        val o = runCatching { JSONObject(proposal.afterJson) }.getOrNull() ?: return false
        val mode = o.optString("mode").ifBlank { null }
        val met = com.qingji.app.domain.exercise.AerobicExerciseValidator
            .validateMet(o.optString("met").ifBlank { null }).value
        return repo.addCustomCardioExercise(o.optString("name"), mode, met).isSuccess
    }

    override suspend fun alreadyExecuted(proposal: AiProposalEntity): Boolean = alreadyExecuted(proposal, proposalDao)
    override suspend fun targetExists(proposal: AiProposalEntity): Boolean = true
    override suspend fun currentVersion(proposal: AiProposalEntity): Long? = null
    companion object { const val TYPE_ADD = "CUSTOM_CARDIO_EXERCISE_ADD" }
}
