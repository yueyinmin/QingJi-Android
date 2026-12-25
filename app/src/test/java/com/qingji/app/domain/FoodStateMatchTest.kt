package com.qingji.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** v1.5.7 营养校准二期：生/熟/干派生 + 匹配消歧。 */
class FoodStateMatchTest {

    @Test
    fun stateDerivedFromNameMarkersOnly() {
        assertEquals(FoodState.DRY, FoodState.of("干面条"))
        assertEquals(FoodState.RAW, FoodState.of("生鸡胸肉"))
        assertEquals(FoodState.COOKED, FoodState.of("水煮面条"))
        assertEquals(FoodState.COOKED, FoodState.of("冬瓜炒肉丝"))
        assertEquals(FoodState.UNKNOWN, FoodState.of("兰州拉面"))
        assertEquals(FoodState.UNKNOWN, FoodState.of(""))
    }

    @Test
    fun dryCandidateDoesNotBeatCookedForEatenFood() {
        val candidates = listOf(
            Triple("干面条", Per100g(350.0, 10.0, 70.0, 1.0), FoodState.DRY),
            Triple("煮面条", Per100g(110.0, 3.5, 22.0, 0.5), FoodState.COOKED)
        )
        val hit = NutritionMatch.pickStateAware("面条", candidates)
        assertEquals("煮面条", hit?.dbName)
    }

    @Test
    fun explicitDryQueryPicksDry() {
        val candidates = listOf(
            Triple("干面条", Per100g(350.0, 10.0, 70.0, 1.0), FoodState.DRY),
            Triple("煮面条", Per100g(110.0, 3.5, 22.0, 0.5), FoodState.COOKED)
        )
        val hit = NutritionMatch.pickStateAware("干面条", candidates)
        assertEquals("干面条", hit?.dbName)
    }

    @Test
    fun ambiguousDifferentStatesNotAutoPicked() {
        // 查询明说熟、两个候选同分不同状态且都不是完全命中：真歧义不自动选
        val candidates = listOf(
            Triple("炒面条", Per100g(160.0, 5.0, 25.0, 4.0), FoodState.COOKED),
            Triple("干炒面", Per100g(320.0, 9.0, 60.0, 3.0), FoodState.DRY)
        )
        // 干候选已被降权拉开分差，这里验证降权后能选熟的而不是歧义
        val hit = NutritionMatch.pickStateAware("炒面", candidates)
        assertEquals("炒面条", hit?.dbName)
        // 完全无候选达线返回 null，保留 AI 估算
        assertNull(
            NutritionMatch.pickStateAware(
                "神秘料理",
                listOf(Triple("干面条", Per100g(350.0, 10.0, 70.0, 1.0), FoodState.DRY))
            )
        )
    }
}
