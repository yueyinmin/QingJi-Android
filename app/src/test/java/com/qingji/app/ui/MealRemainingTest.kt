package com.qingji.app.ui

import com.qingji.app.ui.screen.mealRemainingBeforeAfter
import org.junit.Assert.assertEquals
import org.junit.Test

/** v1.5.7 餐详情剩余前后对比口径。 */
class MealRemainingTest {

    @Test
    fun beforeAfterUsesDayTotalAndMealKcal() {
        // 目标 1800，当天共 974，本餐 520：食用前剩 1346，食用后剩 826
        assertEquals(1346 to 826, mealRemainingBeforeAfter(1800, 974.0, 520.0))
    }

    @Test
    fun overGoalGoesNegativeNotClamped() {
        assertEquals(200 to -300, mealRemainingBeforeAfter(1800, 2100.0, 500.0))
    }

    @Test
    fun onlyMealThatDay() {
        assertEquals(1800 to 1280, mealRemainingBeforeAfter(1800, 520.0, 520.0))
    }
}
