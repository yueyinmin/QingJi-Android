package com.qingji.app.ui

import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.ui.screen.mealDetailThumbGroups
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 餐详情本餐缩略条分组：同贴纸只出一个缩略图（组内点选循环到每道菜），
 * 无贴纸每道菜各自 emoji，不合并、不重排。
 */
class MealDetailThumbTest {

    private fun log(
        id: Long,
        name: String,
        sticker: String? = null,
        image: String? = null,
        createdAt: Long = id
    ) = FoodLog(
        id = id, date = LocalDate.of(2026, 12, 25), mealType = "lunch",
        foodName = name, grams = 100.0, kcal = 200.0,
        imagePath = image, stickerPath = sticker, createdAt = createdAt
    )

    @Test
    fun sameStickerDishesShareOneThumb() {
        // 一图三道菜共用同一 stickerPath（仓库层同图兄弟回写同一文件），
        // 旧版逐条渲染同图重复铺满；现在合成一组，三道菜都在组内可循环点选。
        val logs = listOf(
            log(1, "清炒包菜", sticker = "/sticker/a.png", image = "/img/a.jpg"),
            log(2, "魔芋炒鸭肉", sticker = "/sticker/a.png", image = "/img/a.jpg"),
            log(3, "紫米饭", sticker = "/sticker/a.png", image = "/img/a.jpg"),
            log(4, "煲仔饭", sticker = "/sticker/b.png", image = "/img/b.jpg")
        )
        val groups = mealDetailThumbGroups(logs, fileExists = { true })
        assertEquals(2, groups.size)
        assertEquals(listOf(1L, 2L, 3L), groups[0].logs.map { it.id })
        assertEquals(listOf(4L), groups[1].logs.map { it.id })
    }

    @Test
    fun emojiDishesKeepOwnThumbEvenIfSameEmoji() {
        val logs = listOf(
            log(1, "水煮蛋"),
            log(2, "水煮蛋"),
            log(3, "玉米", sticker = "/sticker/gone.png", image = "/img/c.jpg")
        )
        // 贴纸文件已删的按 emoji 渲染，同样不与别道菜合并
        val groups = mealDetailThumbGroups(logs, fileExists = { false })
        assertEquals(listOf(listOf(1L), listOf(2L), listOf(3L)),
            groups.map { g -> g.logs.map { it.id } })
    }

    @Test
    fun groupOrderFollowsRecordOrder() {
        val logs = listOf(
            log(3, "紫米饭", sticker = "/sticker/a.png", createdAt = 30),
            log(1, "清炒包菜", sticker = "/sticker/a.png", createdAt = 10),
            log(2, "玉米", createdAt = 20)
        )
        val groups = mealDetailThumbGroups(logs, fileExists = { true })
        assertEquals(listOf(listOf(1L, 3L), listOf(2L)),
            groups.map { g -> g.logs.map { it.id } })
    }
}
