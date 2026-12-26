package com.qingji.app.ui

import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.ui.screen.GravityPileWorld
import com.qingji.app.ui.screen.foodCalendarStickerSize
import com.qingji.app.ui.screen.gravityPileLayout
import com.qingji.app.ui.screen.GRAVITY_PILE_COLLISION_RADIUS_FRACTION
import com.qingji.app.ui.screen.gravityPileLogs
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.5.7 重力堆（dyn4j）：下落贴底、倾斜滑动、去重、自适应。 */
class FoodGravityPileTest {

    @Test
    fun bodyFallsAndSettlesOnFloor() {
        val world = GravityPileWorld(300f, 200f, 26f, 1)
        repeat(240) { world.step(0f, 1500f, 1f / 60f) }
        val (_, y) = world.centerPx(0, 200f)
        assertEquals(200f - 26f, y, 3f)
    }

    @Test
    fun tiltSlidesBodySidewaysWithinWalls() {
        val world = GravityPileWorld(300f, 200f, 26f, 1)
        repeat(60) { world.step(0f, 1500f, 1f / 60f) }
        val startX = world.centerPx(0, 200f).first
        repeat(240) { world.step(-1200f, 1500f, 1f / 60f) }
        val (x, _) = world.centerPx(0, 200f)
        assertTrue("startX=$startX x=$x", x < startX - 80f)
        assertTrue(x >= 26f - 1f)
    }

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
    fun sameImageAppearsOnlyOnceInPile() {
        // 一图三道菜各有自己的贴纸文件（同 imagePath、不同 stickerPath）
        // 也只进一张——2026-12-25 mulin 真机同图在堆里出现 3 次就是这个。
        val logs = listOf(
            log(1, "清炒包菜", sticker = "/sticker/1.png", image = "/img/a.jpg"),
            log(2, "魔芋炒鸭肉", sticker = "/sticker/2.png", image = "/img/a.jpg"),
            log(3, "紫米饭", sticker = "/sticker/3.png", image = "/img/a.jpg"),
            log(4, "煲仔饭", sticker = "/sticker/b.png", image = "/img/b.jpg"),
            log(5, "水煮蛋"),
            log(6, "水煮蛋"),
            log(7, "玉米", image = "/img/c.jpg")
        )
        val picked = gravityPileLogs(logs, fileExists = { true })
        assertEquals(listOf(4L, 3L, 7L, 6L), picked.map { it.id })
    }

    @Test
    fun pileCapsAt18AndStickersWinOverEmoji() {
        val stickers = (1L..10L).map {
            log(it, "菜$it", sticker = "/sticker/$it.png", image = "/img/$it.jpg")
        }
        val emojiFoods = listOf("水煮蛋","玉米","苹果","香蕉","饺子","面包","咖啡","牛奶","西兰花","鸡腿","米饭","面条","蛋糕","酸奶","黄瓜","番茄","橙子","葡萄","饼干","豆浆","包子","馒头","鱼","虾","牛肉","猪肉","鸭肉","羊肉","排骨","蟹")
        val emojiOnly = (11L..40L).map { log(it, emojiFoods[(it - 11).toInt()]) }
        val picked = gravityPileLogs(stickers + emojiOnly, fileExists = { true })
        assertEquals(18, picked.size)
        assertEquals(10, picked.count { it.stickerPath != null })
    }

    @Test
    fun collisionBodyIsTighterThanVisualSlot() {
        // 碰撞直径 80% 槽位：视觉内容 70–90%，圆贴圆时不再留大空缝
        assertEquals(0.40f, GRAVITY_PILE_COLLISION_RADIUS_FRACTION, 0.001f)
    }

    @Test
    fun adaptiveSizesShrinkAsCountGrows() {
        assertEquals(40, foodCalendarStickerSize(3))
        assertEquals(34, foodCalendarStickerSize(10))
        assertEquals(28, foodCalendarStickerSize(25))
        assertEquals(56 to 124, gravityPileLayout(4))
        assertEquals(44 to 144, gravityPileLayout(9))
        assertEquals(36 to 160, gravityPileLayout(18))
    }
}
