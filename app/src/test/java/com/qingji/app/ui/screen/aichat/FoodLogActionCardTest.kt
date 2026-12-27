package com.qingji.app.ui.screen.aichat

import com.qingji.app.ui.screen.aichat.action.buildFoodLogAfterJson
import com.qingji.app.ui.screen.aichat.action.defaultedFieldLabels
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FoodLogActionCardTest {
    private fun initial() = JSONObject()
        .put("date", "2026-12-11").put("mealType", "lunch")
        .put("foodName", "牛肉面").put("grams", 250.0)
        .put("kcal", 500.0).put("proteinG", 20.0)
        .put("carbG", 50.0).put("fatG", 12.0)
        .put("nutritionSource", "ESTIMATED")

    @Test
    fun `改餐次写回且未编辑字段保留`() {
        val out = JSONObject(buildFoodLogAfterJson(initial(), "牛肉面", 250.0, "dinner")!!)
        assertEquals("dinner", out.getString("mealType"))
        assertEquals("2026-12-11", out.getString("date"))
        assertEquals("ESTIMATED", out.getString("nutritionSource"))
    }

    @Test
    fun `改克数营养按比例重算`() {
        val out = JSONObject(buildFoodLogAfterJson(initial(), "牛肉面", 500.0, "lunch")!!)
        assertEquals(1000.0, out.getDouble("kcal"), 0.001)
        assertEquals(40.0, out.getDouble("proteinG"), 0.001)
    }

    @Test
    fun `默认字段标签映射去重且旧提案为空`() {
        val json = initial().put(
            "defaultedFields", JSONArray(listOf("grams", "kcal", "proteinG", "grams"))
        )
        assertEquals(listOf("份量", "热量", "蛋白"), defaultedFieldLabels(json))
        assertEquals(emptyList<String>(), defaultedFieldLabels(initial()))
    }

    @Test
    fun `手动改名改克数标记userEditedFields未改不标记`() {
        val edited = JSONObject(buildFoodLogAfterJson(initial(), "兰州牛肉面", 300.0, "lunch")!!)
        val fields = edited.getJSONArray("userEditedFields")
        assertEquals(
            listOf("foodName", "grams"),
            (0 until fields.length()).map { fields.getString(it) }
        )
        val untouched = JSONObject(buildFoodLogAfterJson(initial(), "牛肉面", 250.0, "lunch")!!)
        assertEquals(false, untouched.has("userEditedFields"))
    }

    @Test
    fun `非法输入返回null`() {
        assertNull(buildFoodLogAfterJson(initial(), "牛肉面", 250.0, "brunch"))
        assertNull(buildFoodLogAfterJson(initial(), "牛肉面", 0.0, "lunch"))
        assertNull(buildFoodLogAfterJson(initial(), " ", 250.0, "lunch"))
        assertNull(buildFoodLogAfterJson(initial(), "牛肉面", Double.NaN, "lunch"))
    }
}
