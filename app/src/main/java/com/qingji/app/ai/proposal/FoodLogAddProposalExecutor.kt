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
        // 确认时按最终值复用识别护栏（Sanitizer/NutritionMatch 熔断/
        // NutritionSanity/AiSaveGate）：编辑过的提案数值不再直通落库。
        // 不过闸抛错走 FAILED 并把原因给用户，不伪装成版本冲突 STALE。
        val userEditedFields = o.optJSONArray("userEditedFields")?.let { arr ->
            (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }.toSet()
        } ?: emptySet()
        val checked = repo.sanitizeAiFoodForSave(
            item = com.qingji.app.data.remote.AiFoodItem(
                name = foodName,
                nameEn = o.optString("nameEn").trim(),
                amountText = "",
                grams = grams,
                kcal = kcal,
                proteinG = protein,
                carbG = carb,
                fatG = fat,
                confidence = o.optDouble("confidence", 0.6),
                nutritionSource = o.optString("nutritionSource", "estimate")
                    .ifBlank { "estimate" },
                nutritionUnknown = o.optBoolean("nutritionUnknown", false)
            ),
            userEditedFields = userEditedFields
        ) ?: throw IllegalStateException(com.qingji.app.ui.i18n.sNow("这条食物的营养数值需要核对，已保留未记录"))
        if (timeText.isNotBlank()) {
            val time = runCatching { LocalTime.parse(timeText) }.getOrNull() ?: return false
            repo.addFoodLogAt(
                date, time, meal, checked.name, checked.grams, checked.kcal,
                checked.proteinG, checked.carbG, checked.fatG,
                source = "ai", imagePath = imagePath
            )
        } else {
            repo.addFoodLog(
                FoodLog(
                    date = date, mealType = meal, foodName = checked.name,
                    foodNameEn = checked.nameEn, grams = checked.grams,
                    kcal = checked.kcal, proteinG = checked.proteinG,
                    carbG = checked.carbG, fatG = checked.fatG,
                    source = "ai", imagePath = imagePath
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
