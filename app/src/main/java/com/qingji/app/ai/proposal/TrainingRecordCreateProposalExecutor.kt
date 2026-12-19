package com.qingji.app.ai.proposal

import com.qingji.app.data.local.ai.AiProposalEntity
import com.qingji.app.data.local.dao.AiProposalDao
import com.qingji.app.data.repository.TrainingRepository
import com.qingji.app.domain.AppClock
import com.qingji.app.domain.WorkoutItem
import com.qingji.app.data.local.entity.WorkoutSession
import kotlinx.coroutines.flow.first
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
        val items = (0 until array.length()).mapNotNull { WorkoutItem.fromJson(array.optString(it)) }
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
        // 候选卡不带体重（weightKg=0）时用档案结算体重；以前直接传 0，
        // saveUnifiedSession 跳过全部热量结算、不写账本，今日运动消耗纹丝不动。
        val weightKg = o.optDouble("weightKg", 0.0).takeIf { it > 0.0 }
            ?: repo.observeSettleWeight().first()
        // 有氧热量要在保存前按 MET×体重×时长算好，账本汇总只认已确认的 calculatedKcal。
        val mets = repo.health().typeMetDefaults()
        val cardio = items.filterIsInstance<WorkoutItem.Cardio>().map { item ->
            if (item.calculatedKcal > 0.0) item else com.qingji.app.domain.TrainingItemMapper.withCardioKcal(
                item = item,
                entity = null,
                metDefaults = mets,
                weightKg = weightKg,
                sessionDurationSec = session.durationMinutes * 60L
            )
        }
        repo.saveUnifiedSession(
            session = session,
            items = strength,
            cardio = cardio,
            settleWeightKg = weightKg
        )
        return true
    }

    override suspend fun alreadyExecuted(proposal: AiProposalEntity): Boolean =
        proposalDao?.latestByProposal(proposal.id)?.status == "EXECUTED"

    override suspend fun targetExists(proposal: AiProposalEntity): Boolean = true
    override suspend fun currentVersion(proposal: AiProposalEntity): Long? = 0L

    companion object { const val TYPE_CREATE = "TRAINING_RECORD_CREATE" }
}
