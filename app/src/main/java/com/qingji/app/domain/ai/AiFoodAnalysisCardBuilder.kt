package com.qingji.app.domain.ai

import com.qingji.app.data.ai.rich.AiFoodAnalysisPayload
import com.qingji.app.data.ai.rich.AiFoodRecommendationItem
import com.qingji.app.data.ai.rich.AiFoodRecommendationPayload
import com.qingji.app.data.ai.rich.AiFoodGoalSnapshot
import com.qingji.app.data.ai.rich.AiFoodMealSnapshot
import com.qingji.app.data.ai.rich.AiFoodSnapshot
import com.qingji.app.data.ai.rich.AiFoodTotalsSnapshot
import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.data.local.entity.UserProfile
import com.qingji.app.domain.FoodDayGrouping
import com.qingji.app.domain.MealRules
import com.qingji.app.domain.NutritionBalanceAdvisor
import java.time.LocalDate
import com.qingji.app.ui.i18n.sNow

/**
 * AI 管家饮食分析卡的数据装配：数字全部来自 FoodLog / UserProfile 本地事实。
 *
 * 模型只负责解释（aiExplanation），不参与任何 kcal / 宏量计算；
 * 目标为 0 时写 null，UI 显示空状态而不是 0。
 */
object AiFoodAnalysisCardBuilder {

    private const val LOW_CONFIDENCE = 0.6
    private const val FOODS_PER_MEAL = 3

    fun build(
        date: LocalDate,
        logs: List<FoodLog>,
        profile: UserProfile?,
        aiExplanation: String
    ): AiFoodAnalysisPayload {
        val grouped = rememberGrouping(logs)
        val totals = FoodDayGrouping.totals(logs)
        val goals = goalsOf(profile)
        val advice = NutritionBalanceAdvisor.advise(
            actual = totals,
            profile = profile,
            eatenMeals = grouped.values.count { it.isNotEmpty() }
        )

        val snapshot = AiFoodTotalsSnapshot(
            kcal = totals.kcal,
            proteinG = totals.protein,
            carbG = totals.carb,
            fatG = totals.fat,
            itemCount = totals.itemCount
        )

        val meals = MealRules.ALL.map { type ->
            val items = grouped[type].orEmpty()
            AiFoodMealSnapshot(
                mealType = type,
                label = MealRules.label(type),
                kcal = items.sumOf { it.kcal },
                itemCount = items.size,
                foods = items
                    .sortedByDescending { it.kcal }
                    .take(FOODS_PER_MEAL)
                    .map { food ->
                        AiFoodSnapshot(
                            name = food.foodName,
                            grams = food.grams,
                            kcal = food.kcal,
                            lowConfidence = (food.aiConfidence ?: 1.0) < LOW_CONFIDENCE
                        )
                    }
            )
        }

        return AiFoodAnalysisPayload(
            title = if (totals.itemCount == 0) "" + (date) + sNow(" 暂无饮食记录") else "" + (date) + sNow(" 饮食复盘"),
            summary = summaryOf(snapshot, goals),
            dataDate = date.toString(),
            totals = snapshot,
            goals = goals,
            meals = meals,
            localAdviceTitle = if (advice.visible) advice.headline else "",
            localAdviceDetail = if (advice.visible) advice.detail else "",
            recommendedFoods = advice.recommended.map { it.name },
            aiExplanation = aiExplanation.trim()
        )
    }

    /** 结构化推荐卡：营养全部来自本地 RecommendedFood 的每100g值，不调用模型编数字。 */
    fun buildRecommendation(
        date: LocalDate,
        logs: List<FoodLog>,
        profile: UserProfile?
    ): AiFoodRecommendationPayload? {
        val grouped = rememberGrouping(logs)
        val totals = FoodDayGrouping.totals(logs)
        val advice = NutritionBalanceAdvisor.advise(
            actual = totals,
            profile = profile,
            eatenMeals = grouped.values.count { it.isNotEmpty() }
        )
        if (!advice.visible || advice.recommended.isEmpty()) return null
        val ratio = 1.0 / 100.0
        return AiFoodRecommendationPayload(
            title = sNow("按今天缺口推荐"),
            dataDate = date.toString(),
            reason = advice.detail,
            items = advice.recommended.take(4).map { food ->
                val grams = food.servingGrams.coerceAtLeast(1.0)
                AiFoodRecommendationItem(
                    candidateId = java.util.UUID.randomUUID().toString(),
                    name = food.name,
                    grams = grams,
                    kcal = round1(food.kcalPer100g * grams * ratio),
                    proteinG = round1(food.protein * grams * ratio),
                    carbG = round1(food.carb * grams * ratio),
                    fatG = round1(food.fat * grams * ratio),
                    reason = food.reason,
                    suggestedMeal = "snack",
                    estimated = true
                )
            }
        )
    }

    private fun round1(value: Double): Double = kotlin.math.round(value * 10 + 1e-9) / 10.0

    /** 分组是纯函数，但这里只调用一次；单独抽出来是为了让 build 的意图更清楚。 */
    private fun rememberGrouping(logs: List<FoodLog>): Map<String, List<FoodLog>> =
        FoodDayGrouping.group(logs)

    private fun goalsOf(profile: UserProfile?): AiFoodGoalSnapshot? {
        if (profile == null) return null
        val kcal = profile.dailyKcalGoal.takeIf { it > 0 }?.toDouble()
        val protein = profile.proteinGoalG.takeIf { it > 0 }?.toDouble()
        val carb = profile.carbGoalG.takeIf { it > 0 }?.toDouble()
        val fat = profile.fatGoalG.takeIf { it > 0 }?.toDouble()
        if (kcal == null && protein == null && carb == null && fat == null) return null
        return AiFoodGoalSnapshot(kcal, protein, carb, fat)
    }

    private fun summaryOf(totals: AiFoodTotalsSnapshot, goals: AiFoodGoalSnapshot?): String {
        if (totals.itemCount == 0) return sNow("这一天还没有记录饮食，先去记一笔再看分析。")
        val base = sNow("共 ") + (totals.itemCount) + sNow(" 道菜，合计 ") + (fmt(totals.kcal)) + sNow(" 千卡")
        val goal = goals?.kcal ?: return "$base。"
        if (goal <= 0.0) return "$base。"
        val percent = (totals.kcal / goal * 100).toInt()
        return "" + (base) + sNow("，达到热量目标的 ") + (percent) + "%。"
    }

    private fun fmt(value: Double): String = if (value % 1.0 == 0.0) {
        value.toLong().toString()
    } else {
        String.format(java.util.Locale.CHINA, "%.1f", value)
    }
}
