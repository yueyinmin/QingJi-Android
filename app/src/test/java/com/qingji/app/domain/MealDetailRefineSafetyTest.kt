package com.qingji.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 餐详情重新识别整体替换硬闸门：空/追问/营养未知/异常一律保留原餐。 */
class MealDetailRefineSafetyTest {

    private fun item(
        name: String = "米饭", grams: Double = 150.0, kcal: Double = 174.0,
        protein: Double = 3.9, carb: Double = 38.7, fat: Double = 0.5,
        unknown: Boolean = false, source: String = "estimate"
    ) = MealRefineSafety.Item(name, grams, kcal, protein, carb, fat, unknown, source)

    @Test
    fun `空结果拦截`() {
        val v = MealRefineSafety.check(emptyList(), needClarify = false)
        assertFalse(v.canReplace)
        assertEquals(MealRefineSafety.BlockReason.EMPTY, v.reason)
    }

    @Test
    fun `needClarify拦截`() {
        val v = MealRefineSafety.check(listOf(item()), needClarify = true)
        assertFalse(v.canReplace)
        assertEquals(MealRefineSafety.BlockReason.NEED_CLARIFY, v.reason)
    }

    @Test
    fun `营养未知拦截`() {
        val v = MealRefineSafety.check(listOf(item(unknown = true)), needClarify = false)
        assertFalse(v.canReplace)
        assertEquals(MealRefineSafety.BlockReason.NUTRITION_UNKNOWN, v.reason)
    }

    @Test
    fun `suspect物理异常拦截`() {
        // 卤鸭腿每100克脂肪50g：4-9-4 自洽但物理不可能
        val v = MealRefineSafety.check(
            listOf(item("卤鸭腿", 100.0, 617.0, 34.5, 7.2, 50.0)),
            needClarify = false
        )
        assertFalse(v.canReplace)
        assertEquals(MealRefineSafety.BlockReason.SUSPECT, v.reason)
    }

    @Test
    fun `AiSaveGate不过拦截`() {
        // 热量与三大营养素 4-9-4 反推严重对不上（非 suspect 物理异常）
        val v = MealRefineSafety.check(
            listOf(item("米饭", 100.0, 500.0, 10.0, 10.0, 5.0)),
            needClarify = false
        )
        assertFalse(v.canReplace)
        assertEquals(MealRefineSafety.BlockReason.SAVE_GATE, v.reason)
    }

    @Test
    fun `正常结果放行`() {
        val v = MealRefineSafety.check(listOf(item()), needClarify = false)
        assertTrue(v.canReplace)
        assertEquals(null, v.reason)
    }
}
