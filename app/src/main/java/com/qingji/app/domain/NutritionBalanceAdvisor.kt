package com.qingji.app.domain

import com.qingji.app.data.local.entity.UserProfile

/**
 * 一天饮食结束后的本地营养均衡建议。
 *
 * 设计约束：
 * - 只读 FoodDayGrouping.totals 的结果和 UserProfile 目标，不重算热量；
 * - 目标为 0 或餐次不足 2 时不出结论，避免「没算过却说缺蛋白」；
 * - 推荐食物只给结构化卡片，不写 food_log；加入自定义食物库由 ViewModel 完成。
 */

data class RecommendedFood(
    val name: String,
    /** 每 100g 营养值，与 UserFood 的 PER_100G 口径一致 */
    val kcalPer100g: Double,
    val protein: Double,
    val carb: Double,
    val fat: Double,
    /** 常见一份克数，仅展示用 */
    val servingGrams: Double,
    val reason: String
)

data class NutrientGap(
    val label: String,
    val current: Double,
    val goal: Double,
    val unit: String = "g"
) {
    val gap: Double get() = (goal - current).coerceAtLeast(0.0)
}

enum class BalanceVerdict {
    HIDDEN, KEEP_IT_UP, LOW_PROTEIN, LOW_CARB, LOW_FAT, LOW_CALORIE, HIGH_CALORIE, BALANCED
}

data class BalanceAdvice(
    val verdict: BalanceVerdict,
    val headline: String,
    val detail: String,
    val gaps: List<NutrientGap> = emptyList(),
    val recommended: List<RecommendedFood> = emptyList()
) {
    val visible: Boolean get() = verdict != BalanceVerdict.HIDDEN
}

object NutritionBalanceAdvisor {

    private const val LOW_RATIO = 0.6
    private const val KEEP_LOW = 0.85
    private const val KEEP_HIGH = 1.15

    private val HIGH_PROTEIN = listOf(
        RecommendedFood("水煮鸡蛋", 144.0, 13.3, 1.1, 8.8, 50.0, "每 100g 约 13g 蛋白质"),
        RecommendedFood("鸡胸肉（熟）", 165.0, 31.0, 0.0, 3.6, 100.0, "低脂高蛋白"),
        RecommendedFood("北豆腐", 116.0, 12.2, 3.0, 6.5, 100.0, "植物蛋白，饱腹感好"),
        RecommendedFood("无糖希腊酸奶", 97.0, 9.0, 4.0, 5.0, 100.0, "方便加餐")
    )
    private val HIGH_CARB = listOf(
        RecommendedFood("燕麦片", 389.0, 16.9, 66.3, 6.9, 40.0, "慢碳，适合早餐或加餐"),
        RecommendedFood("香蕉", 89.0, 1.1, 22.8, 0.3, 100.0, "补碳水速度快"),
        RecommendedFood("米饭（熟）", 116.0, 2.6, 25.9, 0.3, 150.0, "日常主食")
    )
    private val HIGH_FAT = listOf(
        RecommendedFood("核桃仁", 654.0, 15.2, 13.7, 65.2, 20.0, "不饱和脂肪酸"),
        RecommendedFood("牛油果", 160.0, 2.0, 8.5, 14.7, 100.0, "健康脂肪"),
        RecommendedFood("花生（原味）", 567.0, 25.8, 16.2, 49.2, 25.0, "少量即可")
    )
    private val BALANCED_FOODS = listOf(
        RecommendedFood("水煮鸡蛋", 144.0, 13.3, 1.1, 8.8, 50.0, "蛋白质友好"),
        RecommendedFood("牛奶", 64.0, 3.3, 4.8, 3.6, 250.0, "蛋白与钙"),
        RecommendedFood("香蕉", 89.0, 1.1, 22.8, 0.3, 100.0, "补碳水")
    )
    private val LOW_CALORIE_FOODS = listOf(
        RecommendedFood("燕麦牛奶粥", 92.0, 4.2, 12.0, 3.0, 300.0, "温和补能量"),
        RecommendedFood("全麦三明治", 230.0, 11.0, 32.0, 6.0, 150.0, "碳水+蛋白"),
        RecommendedFood("香蕉", 89.0, 1.1, 22.8, 0.3, 100.0, "快补碳水")
    )

    fun advise(
        actual: com.qingji.app.domain.FoodDayNutrition,
        profile: UserProfile?,
        eatenMeals: Int
    ): BalanceAdvice {
        if (profile == null || eatenMeals < 2 || actual.itemCount < 2) return hidden()
        val proteinGoal = profile.proteinGoalG
        val carbGoal = profile.carbGoalG
        val fatGoal = profile.fatGoalG
        val kcalGoal = profile.dailyKcalGoal
        if (proteinGoal <= 0 && carbGoal <= 0 && fatGoal <= 0 && kcalGoal <= 0) return hidden()

        val gaps = buildList {
            if (proteinGoal > 0) add(NutrientGap("蛋白质", actual.protein, proteinGoal.toDouble()))
            if (carbGoal > 0) add(NutrientGap("碳水", actual.carb, carbGoal.toDouble()))
            if (fatGoal > 0) add(NutrientGap("脂肪", actual.fat, fatGoal.toDouble()))
            if (kcalGoal > 0) add(NutrientGap("热量", actual.kcal, kcalGoal.toDouble(), "千卡"))
        }

        val proteinRatio = ratio(actual.protein, proteinGoal.toDouble())
        val carbRatio = ratio(actual.carb, carbGoal.toDouble())
        val fatRatio = ratio(actual.fat, fatGoal.toDouble())
        val kcalRatio = ratio(actual.kcal, kcalGoal.toDouble())

        return when {
            kcalRatio > KEEP_HIGH -> BalanceAdvice(
                verdict = BalanceVerdict.HIGH_CALORIE,
                headline = if (kcalRatio > 1.3) "今天热量明显高于目标" else "今天热量略高于目标",
                // gap 是「还差多少」并钳到 >=0，超标时恒为 0；超出量必须用 actual-goal。
                detail = "超出 ${fmt(actual.kcal - kcalGoal)} 千卡。明天按平时吃就好，不用靠饿一顿补回来。",
                gaps = gaps
            )
            proteinRatio < KEEP_LOW -> BalanceAdvice(
                verdict = BalanceVerdict.LOW_PROTEIN,
                headline = "蛋白质还差 ${fmt(proteinGoal - actual.protein)} g",
                detail = "其他营养基本到位，补一份高蛋白食物会更均衡。",
                gaps = gaps,
                recommended = HIGH_PROTEIN
            )
            carbRatio < KEEP_LOW -> BalanceAdvice(
                verdict = BalanceVerdict.LOW_CARB,
                headline = "碳水偏少",
                detail = "今天主食偏少，补一点慢碳能避免夜里饿。",
                gaps = gaps,
                recommended = HIGH_CARB
            )
            fatRatio < KEEP_LOW -> BalanceAdvice(
                verdict = BalanceVerdict.LOW_FAT,
                headline = "脂肪偏少",
                detail = "少量健康脂肪有助于脂溶性营养吸收，不需要多。",
                gaps = gaps,
                recommended = HIGH_FAT
            )
            kcalRatio < KEEP_LOW -> BalanceAdvice(
                verdict = BalanceVerdict.LOW_CALORIE,
                headline = "今天吃得偏少",
                detail = "热量还差 ${fmt(kcalGoal - actual.kcal)} 千卡，可以补一顿轻食。",
                gaps = gaps,
                recommended = LOW_CALORIE_FOODS
            )
            proteinRatio >= KEEP_LOW && carbRatio >= KEEP_LOW && fatRatio >= KEEP_LOW &&
                kcalRatio <= KEEP_HIGH -> BalanceAdvice(
                verdict = BalanceVerdict.KEEP_IT_UP,
                headline = "今天营养很均衡，继续保持",
                detail = "蛋白质、碳水、脂肪都在目标附近，不需要额外补。",
                gaps = gaps,
                recommended = BALANCED_FOODS.take(2)
            )
            else -> BalanceAdvice(
                verdict = BalanceVerdict.BALANCED,
                headline = "今天记录完整，整体还可以",
                detail = "继续按自己的节奏吃，明天也记得记一笔。",
                gaps = gaps
            )
        }
    }

    private fun hidden() = BalanceAdvice(
        verdict = BalanceVerdict.HIDDEN,
        headline = "",
        detail = ""
    )

    private fun ratio(actual: Double, goal: Double): Double =
        if (goal <= 0.0) 1.0 else actual / goal

    private fun fmt(value: Double): String = when {
        value >= 100.0 -> value.toInt().toString()
        value >= 10.0 -> String.format(java.util.Locale.US, "%.0f", value)
        else -> String.format(java.util.Locale.US, "%.1f", value)
    }
}
