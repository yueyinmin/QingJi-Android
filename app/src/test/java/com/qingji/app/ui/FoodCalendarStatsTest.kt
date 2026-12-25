package com.qingji.app.ui

import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.ui.screen.foodMealCount
import com.qingji.app.ui.screen.foodMonthStats
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Test

/** v1.5.7 饮食日历：餐数按餐次去重，日均分母是本月已过天数。 */
class FoodCalendarStatsTest {

    private fun log(date: LocalDate, meal: String, kcal: Double) = FoodLog(
        date = date, mealType = meal, foodName = "菜", grams = 100.0, kcal = kcal
    )

    @Test
    fun mealCountDedupesSameMealDishes() {
        val day = LocalDate.of(2026, 12, 24)
        val logs = listOf(
            log(day, "breakfast", 300.0),
            log(day, "breakfast", 200.0),
            log(day, "lunch", 600.0),
            log(day.plusDays(1), "lunch", 500.0)
        )
        assertEquals(3, foodMealCount(logs))
        assertEquals(0, foodMealCount(emptyList()))
    }

    @Test
    fun monthStatsUseElapsedDaysAsDenominator() {
        val month = YearMonth.of(2026, 12)
        val logs = listOf(
            log(LocalDate.of(2026, 12, 1), "lunch", 600.0),
            log(LocalDate.of(2026, 12, 2), "lunch", 400.0)
        )
        // 当月 25 日：分母 25 天，2 餐日均 0.08、日均 40 千卡
        val current = foodMonthStats(logs, month, LocalDate.of(2026, 12, 25))
        assertEquals(2, current.meals)
        assertEquals(0.08, current.mealsPerDay, 0.001)
        assertEquals(40, current.kcalPerDay)
        // 已过月份：分母整月 31 天
        val past = foodMonthStats(logs, month, LocalDate.of(2027, 1, 10))
        assertEquals(2.0 / 31, past.mealsPerDay, 0.001)
        assertEquals(32, past.kcalPerDay)
    }
}
