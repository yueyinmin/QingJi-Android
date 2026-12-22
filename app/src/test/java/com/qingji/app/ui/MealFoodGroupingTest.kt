package com.qingji.app.ui

import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.ui.components.groupConsecutiveSameImage
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/** 同图多菜展示分组：只并相邻同 imagePath，数据分条与顺序不变。 */
class MealFoodGroupingTest {

    private fun log(id: Long, imagePath: String?) = FoodLog(
        id = id,
        date = LocalDate.of(2026, 12, 22),
        mealType = "lunch",
        foodName = "菜$id",
        grams = 100.0,
        kcal = 100.0,
        imagePath = imagePath
    )

    @Test
    fun `同一张图相邻两道菜并成一组`() {
        val groups = groupConsecutiveSameImage(
            listOf(log(1, "/img/a.jpg"), log(2, "/img/a.jpg"))
        )
        assertEquals(1, groups.size)
        assertEquals(listOf(1L, 2L), groups[0].map { it.id })
    }

    @Test
    fun `无图和不同图各自成组`() {
        val groups = groupConsecutiveSameImage(
            listOf(log(1, null), log(2, null), log(3, "/img/a.jpg"), log(4, "/img/b.jpg"))
        )
        assertEquals(4, groups.size)
    }

    @Test
    fun `同图被别的记录隔开不跨条合并`() {
        val groups = groupConsecutiveSameImage(
            listOf(log(1, "/img/a.jpg"), log(2, null), log(3, "/img/a.jpg"))
        )
        assertEquals(3, groups.size)
        assertEquals(listOf(1L, 2L, 3L), groups.flatten().map { it.id })
    }

    @Test
    fun `空列表和空白路径不合并`() {
        assertEquals(0, groupConsecutiveSameImage(emptyList()).size)
        val groups = groupConsecutiveSameImage(listOf(log(1, " "), log(2, " ")))
        assertEquals(2, groups.size)
    }
}
