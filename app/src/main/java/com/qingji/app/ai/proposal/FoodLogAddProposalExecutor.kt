package com.qingji.app.ai.proposal

import com.qingji.app.data.local.dao.AiProposalDao
import com.qingji.app.data.local.ai.AiProposalEntity
import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.data.repository.QingJiRepository
import com.qingji.app.domain.AppClock
import com.qingji.app.domain.MealRules
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime

/** V3.2：饮食记录提案执行器。新增类提案的幂等由 ProposalManager 台账保证。 */
class FoodLogAddProposalExecutor(
    private val repo: QingJiRepository,
    private val proposalDao: AiProposalDao? = null
) : ProposalExecutor {
    override val supportedTypes: Set<String> = setOf(TYPE_ADD)

    override suspend fun execute(proposal: AiProposalEntity): Boolean {
        val o = runCatching { JSONObject(proposal.afterJson) }.getOrNull() ?: return false
        val meal = o.optString("mealType")
        if (!MealRules.isValid(meal)) return false
        val foodName = o.optString("foodName").trim()
        if (foodName.isBlank()) return false
        val grams = o.optDouble("grams", Double.NaN)
        val kcal = o.optDouble("kcal", Double.NaN)
        if (!listOf(grams, kcal).all { it.isFinite() && it > 0.0 }) return false
        val date = runCatching { LocalDate.parse(o.optString("date")) }.getOrDefault(AppClock.today())
        val timeText = o.optString("time", "")
        val protein = o.optDouble("proteinG", 0.0).coerceAtLeast(0.0)
        val carb = o.optDouble("carbG", 0.0).coerceAtLeast(0.0)
        val fat = o.optDouble("fatG", 0.0).coerceAtLeast(0.0)
        val imagePath = o.optString("imagePath").trim().ifBlank { null }
        if (timeText.isNotBlank()) {
            val time = runCatching { LocalTime.parse(timeText) }.getOrNull() ?: return false
            repo.addFoodLogAt(date, time, meal, foodName, grams, kcal, protein, carb, fat, source = "ai", imagePath = imagePath)
        } else {
            repo.addFoodLog(
                FoodLog(
                    date = date, mealType = meal, foodName = foodName, grams = grams,
                    kcal = kcal, proteinG = protein, carbG = carb, fatG = fat, source = "ai", imagePath = imagePath
                )
            )
        }
        return true
    }

    override suspend fun alreadyExecuted(proposal: AiProposalEntity): Boolean =
        proposalDao?.latestByProposal(proposal.id)?.status == "EXECUTED"

    override suspend fun targetExists(proposal: AiProposalEntity): Boolean = true
    override suspend fun currentVersion(proposal: AiProposalEntity): Long? = 0L

    companion object { const val TYPE_ADD = "FOOD_LOG_ADD" }
}
