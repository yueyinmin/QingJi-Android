package com.qingji.app.ai.proposal

import com.qingji.app.data.local.ai.AiProposalEntity
import com.qingji.app.data.local.dao.AiProposalDao
import com.qingji.app.data.repository.TrainingRepository
import com.qingji.app.domain.AppClock
import com.qingji.app.domain.WorkoutItem
import com.qingji.app.domain.WorkoutItemJson
import com.qingji.app.data.local.entity.WorkoutSession
import org.json.JSONObject
import java.time.LocalDate

/** V3.2：实际训练记录提案执行器。稳定 session UUID 保证重试不重复建账。 */
class TrainingRecordCreateProposalExecutor(
    private val repo: TrainingRepository,
    private val proposalDao: AiProposalDao? = null
) : ProposalExecutor {
    override val supportedTypes: Set<String> = setOf(TYPE_CREATE)

    override suspend fun execute(proposal: AiProposalEntity): Boolean {
        val o = runCatching { JSONObject(proposal.afterJson) }.getOrNull() ?: return false
        val date = runCatching { LocalDate.parse(o.optString("date")) }.getOrDefault(AppClock.today())
        val array = o.optJSONArray("items") ?: return false
        val items = (0 until array.length()).mapNotNull { WorkoutItemJson.fromJson(array.optString(it)) }
        if (items.isEmpty()) return false
        val session = WorkoutSession(
            uuid = "ai-session-${proposal.id}",
            date = date,
            durationMinutes = o.optInt("durationMinutes", 0),
            note = o.optString("note"),
            source = "ai",
            createdAt = System.currentTimeMillis()
        )
        val strength = items.filter { it !is WorkoutItem.Cardio }
        val cardio = items.filterIsInstance<WorkoutItem.Cardio>()
        repo.saveUnifiedSession(
            session = session,
            items = strength,
            cardio = cardio,
            settleWeightKg = o.optDouble("weightKg", 0.0)
        )
        return true
    }

    override suspend fun alreadyExecuted(proposal: AiProposalEntity): Boolean =
        proposalDao?.latestByProposal(proposal.id)?.status == "EXECUTED"

    override suspend fun targetExists(proposal: AiProposalEntity): Boolean = true
    override suspend fun currentVersion(proposal: AiProposalEntity): Long? = 0L

    companion object { const val TYPE_CREATE = "TRAINING_RECORD_CREATE" }
}
