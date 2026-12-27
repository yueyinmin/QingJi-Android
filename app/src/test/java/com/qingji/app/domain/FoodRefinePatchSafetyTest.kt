package com.qingji.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 补丁不采信 AI 营养：解析丢弃、本地重算、直改营养字段跳过。 */
class FoodRefinePatchSafetyTest {

    private fun envelope(patches: String) =
        """{"patchId":"p","version":2,"baseRevision":0,"needClarify":false,"patches":[$patches]}"""

    @Test
    fun `解析层丢弃AI营养字段`() {
        val patch = FoodRefinePatchParser.parse(
            envelope(
                """{"op":"UPDATE","sourceClientId":"c1","items":[{"clientId":"c1","name":"米饭","grams":200,"kcal":9999,"proteinG":99,"carbG":99,"fatG":99}]}"""
            )
        ).getOrThrow()
        val item = patch.operations[0].items[0]
        assertNull(item.kcal)
        assertNull(item.proteinG)
        assertNull(item.carbG)
        assertNull(item.fatG)
    }

    @Test
    fun `UPDATE改克数按来源密度本地重算`() {
        val current = listOf(
            RefineItem("c1", "米饭", 100.0, 116.0, 2.6, 25.8, 0.3)
        )
        val patch = FoodRefinePatchParser.parse(
            envelope(
                """{"op":"UPDATE","sourceClientId":"c1","items":[{"clientId":"c1","name":"米饭","grams":200,"kcal":9999,"proteinG":99,"carbG":99,"fatG":99}]}"""
            )
        ).getOrThrow()
        val result = FoodRefinePatchApplier.apply(current, patch, 0)
        assertEquals(1, result.items.size)
        assertEquals(232.0, result.items[0].kcal, 1.0)
        assertEquals(5.2, result.items[0].proteinG, 0.2)
    }

    @Test
    fun `直改kcal字段跳过`() {
        val current = listOf(
            RefineItem("c1", "米饭", 100.0, 116.0, 2.6, 25.8, 0.3)
        )
        val patch = FoodRefinePatchParser.parse(
            envelope(
                """{"clientId":"c1","op":"UPDATE","targetField":"kcal","value":"10"}"""
            )
        ).getOrThrow()
        val result = FoodRefinePatchApplier.apply(current, patch, 0)
        assertEquals(116.0, result.items[0].kcal, 0.01)
        assertTrue(result.skipped.isNotEmpty())
    }
}
