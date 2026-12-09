package com.qingji.app.domain

import com.qingji.app.data.local.entity.CatalogFood
import com.qingji.app.data.local.entity.Food
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** QJ-NEXT-D：食物可信度、种子保护、多菜品、匹配解释、三源去重与训练统计。 */
class NutritionTrainingV1Test {

    private fun catalogFood(id: Long, name: String) = CatalogFood(
        foodId = id,
        name = name,
        category = "主食",
        energyKcal = 116.0,
        protein = 2.6,
        fat = 0.3,
        carbs = 25.9,
        sourceId = "TEST"
    )

    @Test
    fun `食物可信度保留缺失语义且用户条目优先`() {
        val user = FoodTrustEvaluator.evaluate(
            FoodTrustInput(source = "user", fiber = null, sugar = 0.0)
        )
        assertEquals(FoodTrustLevel.USER_CONFIRMED, user.level)
        assertEquals(0.25f, user.completeness)

        val estimated = FoodTrustEvaluator.evaluate(
            FoodTrustInput(source = "api", isEstimated = true)
        )
        assertEquals(FoodTrustLevel.ESTIMATED, estimated.level)
        assertTrue(estimated.reasons.any { it.contains("估算") })

        val external = FoodTrustEvaluator.evaluate(
            FoodTrustInput(source = "openfoodfacts", externalId = "x1")
        )
        assertEquals(FoodTrustLevel.VERIFIED, external.level)
    }

    @Test
    fun `公共库种子合并保护用户自定义条目且重复导入幂等`() {
        val userFood = Food(name = "米饭", kcalPer100g = 100.0, source = "user")
        val preset = Food(name = "米饭", kcalPer100g = 200.0, source = "preset")
        val first = FoodSeedMerger.merge(listOf(userFood), listOf(preset, Food(name = "面条", kcalPer100g = 110.0)))
        assertEquals(1, first.keptUser)
        assertEquals(1, first.added)
        assertEquals(100.0, first.merged.first { it.name == "米饭" }.kcalPer100g, 0.0)

        val second = FoodSeedMerger.merge(first.merged, listOf(preset))
        assertEquals(0, second.added)
        assertEquals(100.0, second.merged.first { it.name == "米饭" }.kcalPer100g, 0.0)
    }

    @Test
    fun `八道菜不截断且日期餐次原样保留`() {
        val arr = JSONArray()
        (1..8).forEach { i ->
            arr.put(JSONObject().apply {
                put("name", "菜$i")
                put("grams", 100.0 + i)
            })
        }
        val parsed = FoodRecognitionParser.parseDishes(JSONObject().apply { put("dishes", arr) }.toString())
            .getOrThrow()
        assertEquals(8, parsed.size)

        val date = LocalDate.of(2026, 3, 15)
        val draft = FoodRecognitionParser.buildDraft(
            dishes = parsed, date = date, mealType = "DINNER",
            imagePath = "/tmp/pic.jpg", originalText = "晚饭"
        )
        assertEquals(8, draft.dishCount)
        assertFalse(draft.truncated)
        assertEquals(date, draft.date)
        assertEquals("DINNER", draft.mealType)
        assertEquals("/tmp/pic.jpg", draft.originalImagePath)
        assertEquals("晚饭", draft.originalText)
    }

    @Test
    fun `匹配依据可解释且纠错权重有上限`() {
        val a = FoodMatchCandidate(catalogFood(1, "米饭"), "米饭", 80, "LIKE", true)
        val b = FoodMatchCandidate(catalogFood(2, "米饭团"), "米饭团", 72, "LIKE", false)
        assertTrue(FoodMatchingEngine.explain(a).any { it.contains("模糊匹配") })
        assertTrue(FoodMatchingEngine.explain(a).any { it.contains("不是概率") })

        val now = 1_800_000_000_000L
        val reranked = FoodMatchingEngine.rerankWithCorrections(
            listOf(a, b),
            listOf(FoodCorrection("米饭", 2, now)),
            now
        )
        assertEquals(2L, reranked.first().food.foodId)
        assertEquals("纠错最多提升 10 分", 82, reranked.first().score)
    }

    @Test
    fun `AI识别兼容结构化dishes且八道菜不截断`() {
        val arr = JSONArray()
        (1..8).forEach { i ->
            arr.put(JSONObject().apply {
                put("name", "菜$i")
                put("grams", 100)
                put("kcal", 120)
                put("protein_g", 5)
                put("carb_g", 15)
                put("fat_g", 3)
            })
        }
        val json = JSONObject().apply {
            put("meal_type", "dinner")
            put("dishes", arr)
        }.toString()
        val result = com.qingji.app.data.remote.ai.AiRecognitionParser.parse(json)
        assertEquals(8, result.items.size)
        assertEquals("dinner", result.mealType)
        assertTrue(result.advice.contains("未截断"))
    }

    @Test
    fun `三源重叠只留主导记录且消耗不相加`() {
        val date = LocalDate.of(2026, 4, 1)
        val base = 1_700_000_000_000L
        val manual = ExerciseRecord("m1", ExerciseSource.MANUAL_LOG, date, base, base + 1_800_000, 30, 200.0)
        val session = ExerciseRecord("s1", ExerciseSource.WORKOUT_SESSION, date, base + 300_000, base + 2_100_000, 30, 250.0)
        val hc = ExerciseRecord("h1", ExerciseSource.HEALTH_CONNECT, date, base + 600_000, base + 2_400_000, 30, 300.0)

        val result = ExerciseThreeSourceDeduplicator.dedupe(listOf(hc, session, manual))
        assertEquals(1, result.size)
        assertEquals(ExerciseSource.MANUAL_LOG, result.first().kept.source)
        assertEquals(2, result.first().dropped.size)
        val (minutes, kcal) = ExerciseThreeSourceDeduplicator.totals(result)
        assertEquals(30, minutes)
        assertEquals(200.0, kcal ?: 0.0, 0.0)
    }

    @Test
    fun `训练统计样本不足返回状态而完整样本给频率与完成率`() {
        val today = LocalDate.of(2026, 4, 20)
        val insufficient = TrainingQualityStats.compute(
            TrainingQualityInput(emptyList(), plannedSessions = 3, today = today)
        )
        assertEquals("INSUFFICIENT_DATA", insufficient.status)
        assertNull(insufficient.weeklyFrequency)
        assertEquals("有计划但零次完成，完成率是 0 而不是缺失", 0.0, insufficient.planCompletion!!, 0.0)

        val sessions = (1..3).map { i ->
            TrainingSessionSnapshot(
                date = today.minusDays((i * 3L)),
                durationMinutes = 30,
                items = listOf(
                    WorkoutItem.Cardio(
                        itemId = "c$i", exerciseUuid = "", name = "跑步", order = 0,
                        durationSec = 1800L
                    )
                )
            )
        }
        val ok = TrainingQualityStats.compute(
            TrainingQualityInput(sessions, plannedSessions = 4, today = today)
        )
        assertEquals("OK", ok.status)
        assertTrue(ok.weeklyFrequency!! > 0.0)
        assertEquals(0.75, ok.planCompletion!!, 0.001)
        assertEquals(5400L, ok.cardioMinutes)
    }
}
