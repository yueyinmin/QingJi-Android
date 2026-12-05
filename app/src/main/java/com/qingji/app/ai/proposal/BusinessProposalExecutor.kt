package com.qingji.app.ai.proposal

import com.qingji.app.data.local.ai.AiProposalEntity
import com.qingji.app.data.local.dao.AiProposalDao
import com.qingji.app.data.local.entity.BodyMeasure
import com.qingji.app.data.local.entity.Diary
import com.qingji.app.data.local.entity.FastingLog
import com.qingji.app.data.local.entity.SleepRecordEntity
import com.qingji.app.data.local.entity.WeightLog
import com.qingji.app.data.repository.QingJiRepository
import com.qingji.app.data.repository.SelfDisciplineRepository
import com.qingji.app.domain.AppClock
import org.json.JSONObject
import java.time.LocalDate

/**
 * V4.1 阶段 D：已审计业务模块的通用本地执行器。
 * AI 只生成候选数据；正式写入全部走现有 Repository。
 */
class BusinessProposalExecutor(
    private val repo: QingJiRepository,
    private val disciplineRepo: SelfDisciplineRepository,
    private val proposalDao: AiProposalDao? = null
) : ProposalExecutor {

    override val supportedTypes: Set<String> = setOf(
        TYPE_WATER_ADD, TYPE_SLEEP_ADD, TYPE_WEIGHT_ADD, TYPE_DIARY_ADD,
        TYPE_BODY_ADD, TYPE_FASTING_SET, TYPE_DISCIPLINE_CHECKIN
    )

    override suspend fun execute(proposal: AiProposalEntity): Boolean {
        val o = runCatching { JSONObject(proposal.afterJson) }.getOrNull() ?: return false
        val date = runCatching { LocalDate.parse(o.optString("date")) }.getOrDefault(AppClock.today())
        return when (proposal.proposalType) {
            TYPE_WATER_ADD -> {
                val ml = o.optInt("ml", 0)
                if (ml <= 0) false else { repo.addWater(ml, date); true }
            }
            TYPE_SLEEP_ADD -> {
                val minutes = o.optInt("durationMinutes", 0)
                if (minutes <= 0) false else {
                    val end = o.optLong("endTimeMillis", System.currentTimeMillis())
                    repo.saveSleepRecord(
                        SleepRecordEntity(
                            date = date,
                            startTime = end - minutes * 60_000L,
                            endTime = end,
                            durationMinutes = minutes,
                            note = o.optString("note"),
                            sourceType = SleepRecordEntity.SOURCE_MANUAL
                        )
                    )
                    true
                }
            }
            TYPE_WEIGHT_ADD -> {
                val kg = o.optDouble("weightKg", Double.NaN)
                if (!kg.isFinite() || kg <= 0) false else {
                    repo.saveWeight(WeightLog(date = date, weightKg = kg, note = o.optString("note").ifBlank { null }))
                    true
                }
            }
            TYPE_DIARY_ADD -> {
                val content = o.optString("content").trim()
                if (content.isBlank()) false else {
                    repo.saveDiary(Diary(date = date, content = content, rating = o.optInt("rating", 0)))
                    true
                }
            }
            TYPE_BODY_ADD -> {
                val waist = o.optDouble("waistCm", Double.NaN).takeIf { it.isFinite() && it > 0 }
                if (waist == null) false else {
                    repo.saveBodyMeasure(
                        BodyMeasure(
                            date = date,
                            waistCm = waist,
                            chestCm = o.optDouble("chestCm", Double.NaN).takeIf { it.isFinite() && it > 0 },
                            hipCm = o.optDouble("hipCm", Double.NaN).takeIf { it.isFinite() && it > 0 },
                            note = o.optString("note")
                        )
                    )
                    true
                }
            }
            TYPE_FASTING_SET -> {
                val completed = o.optBoolean("completed", true)
                repo.saveFasting(
                    FastingLog(
                        date = date,
                        planHours = o.optInt("planHours", 16),
                        completed = completed,
                        freeMode = o.optBoolean("freeMode", false),
                        actualMinutes = o.optInt("actualMinutes", 0)
                    )
                )
                true
            }
            TYPE_DISCIPLINE_CHECKIN -> {
                val goalId = o.optLong("goalId", 0L).takeIf { it > 0 }
                    ?: disciplineRepo.getPrimaryGoal()?.id ?: return false
                disciplineRepo.saveCheckin(
                    com.qingji.app.data.local.entity.SelfDisciplineCheckinEntity(
                        goalId = goalId,
                        localDate = date,
                        status = o.optString("status", "on_target"),
                        note = o.optString("note")
                    )
                )
                true
            }
            else -> false
        }
    }

    override suspend fun alreadyExecuted(proposal: AiProposalEntity): Boolean =
        proposalDao?.latestByProposal(proposal.id)?.status == "EXECUTED"

    override suspend fun targetExists(proposal: AiProposalEntity): Boolean = true
    override suspend fun currentVersion(proposal: AiProposalEntity): Long? = null

    companion object {
        const val TYPE_WATER_ADD = "WATER_ADD"
        const val TYPE_SLEEP_ADD = "SLEEP_RECORD_CREATE"
        const val TYPE_WEIGHT_ADD = "WEIGHT_LOG_ADD"
        const val TYPE_DIARY_ADD = "DIARY_ADD"
        const val TYPE_BODY_ADD = "BODY_MEASURE_ADD"
        const val TYPE_FASTING_SET = "FASTING_SET"
        const val TYPE_DISCIPLINE_CHECKIN = "SELF_DISCIPLINE_CHECKIN"
    }
}
