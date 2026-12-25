package com.qingji.app.ui

import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.ui.screen.home.homeTimelineGroups
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

/** 首页时间轴同图合并：同图多道菜一行、千卡求和，无图各自一行。 */
class HomeTimelineGroupTest {

    private fun log(
        id: Long,
        name: String,
        kcal: Double,
        image: String? = null,
        createdAt: Long = id
    ) = FoodLog(
        id = id, date = LocalDate.of(2026, 12, 25), mealType = "lunch",
        foodName = name, grams = 100.0, kcal = kcal,
        imagePath = image, createdAt = createdAt
    )

    @Test
    fun sameImageDishesMergeIntoOneRow() {
        val groups = homeTimelineGroups(
            listOf(
                log(1, "白灼鸡腿", 300.0, image = "/img/a.jpg"),
                log(2, "西兰花", 80.0, image = "/img/a.jpg"),
                log(3, "米饭", 350.0)
            )
        )
        assertEquals(2, groups.size)
        val merged = groups.first { it.logs.size == 2 }
        assertEquals(380.0, merged.totalKcal, 0.001)
        assertEquals(200.0, merged.totalGrams, 0.001)
    }
}
