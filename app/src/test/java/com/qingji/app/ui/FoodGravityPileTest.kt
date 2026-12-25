package com.qingji.app.ui

import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.ui.screen.GravityBody
import com.qingji.app.ui.screen.foodCalendarStickerSize
import com.qingji.app.ui.screen.gravityPileLayout
import com.qingji.app.ui.screen.gravityPileLogs
import java.time.LocalDate
import com.qingji.app.ui.screen.stepGravityBodies
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.5.7 重力堆物理：下落贴底、撞墙不出界、碰撞分离、静止休眠。 */
class FoodGravityPileTest {

    @Test
    fun bodyFallsAndSettlesOnFloor() {
        val body = GravityBody(logId = 1, x = 100f, y = 30f, radius = 26f)
        repeat(240) {
            stepGravityBodies(listOf(body), 300f, 200f, 0f, 1500f, 1f / 60f)
        }
        assertEquals(200f - 26f, body.y, 1.5f)
        assertEquals(0f, body.vy, 30f)
    }

    @Test
    fun tiltSlidesBodySidewaysWithinWalls() {
        val body = GravityBody(logId = 1, x = 150f, y = 174f, radius = 26f)
        repeat(240) {
            stepGravityBodies(listOf(body), 300f, 200f, 1200f, 1500f, 1f / 60f)
        }
        assertTrue(body.x > 250f)
        assertTrue(body.x <= 300f - 26f + 0.1f)
    }

    @Test
    fun overlappingBodiesSeparate() {
        val a = GravityBody(logId = 1, x = 100f, y = 174f, radius = 26f)
        val b = GravityBody(logId = 2, x = 110f, y = 174f, radius = 26f)
        repeat(30) {
            stepGravityBodies(listOf(a, b), 400f, 200f, 0f, 1500f, 1f / 60f)
        }
        val dist = kotlin.math.hypot(b.x - a.x, b.y - a.y)
        assertTrue("dist=$dist", dist >= 50f)
    }

    @Test
    fun restingBodySleepsWhenNoTilt() {
        val body = GravityBody(logId = 1, x = 100f, y = 174f, vx = 2f, vy = 1f, radius = 26f)
        stepGravityBodies(listOf(body), 300f, 200f, 0f, 900f, 1f / 60f)
        // 重力仍在但贴底低速：水平速度被休眠清零，不微抖
        assertEquals(0f, body.vx, 0.1f)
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
        // 一图三道菜（同 imagePath、无贴纸）只进一张；同贴纸两条只进一张；
        // 无图同菜名只进一张。2026-12-25 mulin 真机：同图在堆里重复多次。
        val logs = listOf(
            log(1, "清炒包菜", image = "/img/a.jpg"),
            log(2, "魔芋炒鸭肉", image = "/img/a.jpg"),
            log(3, "紫米饭", image = "/img/a.jpg"),
            log(4, "煲仔饭", sticker = "/sticker/b.png", image = "/img/b.jpg"),
            log(5, "煲仔饭", sticker = "/sticker/b.png", image = "/img/b.jpg"),
            log(6, "水煮蛋"),
            log(7, "水煮蛋"),
            log(8, "玉米", image = "/img/c.jpg")
        )
        val picked = gravityPileLogs(logs, fileExists = { true })
        assertEquals(listOf(5L, 8L, 7L, 3L), picked.map { it.id })
    }

    @Test
    fun pileCapsAt18AndStickersWinOverEmoji() {
        val stickers = (1L..10L).map { log(it, "菜$it", sticker = "/sticker/$it.png") }
        val emojiOnly = (11L..40L).map { log(it, "无图菜$it") }
        val picked = gravityPileLogs(stickers + emojiOnly, fileExists = { true })
        assertEquals(18, picked.size)
        assertEquals(10, picked.count { it.stickerPath != null })
    }

    @Test
    fun adaptiveSizesShrinkAsCountGrows() {
        // 少时大图大表情，多时缩小：月历贴纸与贴纸堆同口径
        assertEquals(40, foodCalendarStickerSize(3))
        assertEquals(34, foodCalendarStickerSize(10))
        assertEquals(28, foodCalendarStickerSize(25))
        assertEquals(64 to 140, gravityPileLayout(4))
        assertEquals(52 to 170, gravityPileLayout(9))
        assertEquals(42 to 190, gravityPileLayout(18))
    }
}
