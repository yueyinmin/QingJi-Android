package com.qingji.app.ui

import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.ui.screen.GravityPileWorld
import com.qingji.app.ui.screen.gravityPileLayout
import com.qingji.app.ui.screen.GRAVITY_PILE_COLLISION_RADIUS_FRACTION
import com.qingji.app.ui.screen.gravityPileLogs
import com.qingji.app.ui.screen.GRAVITY_PILE_CAP
import com.qingji.app.ui.screen.GRAVITY_PILE_FRAME_MS
import com.qingji.app.ui.screen.gravityPileRotationCapped
import com.qingji.app.ui.screen.gravityPileShouldWake
import com.qingji.app.ui.screen.gravityPileSpawnXFraction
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
        createdAt: Long = id,
        stickerKind: String? = null
    ) = FoodLog(
        id = id, date = LocalDate.of(2026, 12, 25), mealType = "lunch",
        foodName = name, grams = 100.0, kcal = 200.0,
        imagePath = image, stickerPath = sticker,
        stickerKind = stickerKind, createdAt = createdAt
    )

    @Test
    fun onlyTrueDuplicateMaterialIsMerged() {
        val logs = listOf(
            log(1, "清炒包菜", sticker = "/sticker/1.png", image = "/img/a.jpg", stickerKind = "ML_KIT_PART"),
            log(2, "魔芋炒鸭肉", sticker = "/sticker/2.png", image = "/img/a.jpg", stickerKind = "ML_KIT_PART"),
            log(3, "紫米饭", sticker = "/sticker/3.png", image = "/img/a.jpg", stickerKind = "ML_KIT_PART"),
            log(4, "煲仔饭", sticker = "/sticker/b.png", image = "/img/b.jpg", stickerKind = "ML_KIT"),
            log(5, "水煮蛋"),
            log(6, "水煮蛋"),
            log(7, "玉米", image = "/img/c.jpg"),
            log(8, "玉米", image = "/img/c.jpg"),
            log(9, "旧记录", image = "/img/old.jpg"),
            log(10, "兜底", sticker = "/sticker/sq.png", stickerKind = "FALLBACK_SQUARE")
        )
        val picked = gravityPileLogs(logs, fileExists = { true })
        // 同图不同真贴纸保留；同名不同餐保留；同原图无真贴纸只留一张。
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L, 6L, 7L, 9L, 10L), picked.map { it.id })
    }

    @Test
    fun pileSamplesAcrossTimeInsteadOfOnlyRecent() {
        val logs = (1L..100L).map {
            log(it, "菜$it", image = "/img/$it.jpg", createdAt = it)
        }
        val picked = gravityPileLogs(logs, fileExists = { true })
        assertEquals(24, picked.size)
        assertEquals(GRAVITY_PILE_CAP, picked.size)
        assertEquals(1L, picked.first().id)
        assertEquals(100L, picked.last().id)
        assertTrue(picked.any { it.id in 40L..60L })
    }

    @Test
    fun collisionBodyIsTighterThanVisualSlot() {
        // 碰撞直径 80% 槽位：视觉内容 70–90%，圆贴圆时不再留大空缝
        assertEquals(0.40f, GRAVITY_PILE_COLLISION_RADIUS_FRACTION, 0.001f)
    }

    @Test
    fun adaptiveSizesShrinkAsCountGrows() {
        assertEquals(64 to 104, gravityPileLayout(3))
        assertEquals(56 to 118, gravityPileLayout(4))
        assertEquals(46 to 138, gravityPileLayout(9))
        assertEquals(38 to 156, gravityPileLayout(18))
        assertEquals(34 to 176, gravityPileLayout(36))
    }
    @Test
    fun pilePerfCapsAreBounded() {
        assertTrue(GRAVITY_PILE_CAP in 24..36)
        assertTrue(GRAVITY_PILE_FRAME_MS >= 33L)
        assertEquals(18f, gravityPileRotationCapped(90f), 0f)
        assertEquals(-18f, gravityPileRotationCapped(-90f), 0f)
    }


    @Test
    fun pileFrameDoesNotRecomposeWholeBox() {
        fun sourceOf(relative: String): String {
            var dir = java.io.File(System.getProperty("user.dir"))
            repeat(6) {
                val candidate = java.io.File(dir, relative)
                if (candidate.exists()) return candidate.readText()
                dir = dir.parentFile ?: return ""
            }
            return ""
        }
        val src = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/FoodGravityPile.kt"
        )
        // 传感器写入非状态持有者，不逐帧重组
        assertTrue(src.contains("gravityHolder"))
        assertTrue(!src.contains("gravityBucket"))
        // 持续重力：vsync 帧循环常驻（1.5.8 口径），无活跃窗口停摆
        assertTrue(src.contains("withFrameMillis"))
        assertTrue(!src.contains("GRAVITY_PILE_ACTIVE_WINDOW_MS) {"))
        assertTrue(src.contains("SENSOR_DELAY_GAME"))
        // 入场从堆上方落、贴纸层不裁剪、浮点平移不取整、休眠开
        assertTrue(src.contains("entryDropPx"))
        assertTrue(!src.contains("clipToBounds"))
        assertTrue(src.contains("translationX = cx - renderRadiusPx"))
        assertTrue(src.contains("isAtRestDetectionEnabled = true"))
        // 位置只在 offset/graphicsLayer 阶段现算，无每帧列表分配
        assertTrue(src.contains("pileWorld.centerPx(index, heightPx)"))
        val content = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/FoodCalendarContent.kt"
        )
        // 贴纸缩略图文件检查带 remember，不逐帧打磁盘
        assertTrue(content.contains("remember(log.stickerPath)"))
    }

    @Test
    fun spawnSideFollowsGravityDirection() {
        // 右歪整批从右半边落、左歪从左半边落、正直整宽散开
        for (index in 0 until 24) {
            assertTrue(gravityPileSpawnXFraction(index, 1400f) > 0.5f)
            assertTrue(gravityPileSpawnXFraction(index, -1400f) < 0.5f)
        }
        val neutral = (0 until 24).map { gravityPileSpawnXFraction(it, 0f) }
        assertTrue(neutral.min() < 0.2f)
        assertTrue(neutral.max() > 0.8f)
    }

    @Test
    fun entryStartsAbovePileOnTiltSide() {
        val right = GravityPileWorld(300f, 200f, 26f, 4, entryDropPx = 600f)
        repeat(22) { right.step(1400f, 1500f, 1f / 60f) } // 350ms 错峰后首张释放
        val (rx, ry) = right.centerPx(0, 200f)
        assertTrue("rx=$rx ry=$ry", rx > 150f && ry < 0f)
        val left = GravityPileWorld(300f, 200f, 26f, 4, entryDropPx = 600f)
        repeat(22) { left.step(-1400f, 1500f, 1f / 60f) }
        val (lx, ly) = left.centerPx(0, 200f)
        assertTrue("lx=$lx ly=$ly", lx < 150f && ly < 0f)
    }

    @Test
    fun settledPileSleepsWithoutJitterAndWakesOnTilt() {
        val world = GravityPileWorld(360f, 200f, 20f, 12)
        repeat(900) { world.step(0f, 1800f, 1f / 60f) }
        val settled = (0 until 12).map { world.centerPx(it, 200f) }
        repeat(240) { world.step(0f, 1800f, 1f / 60f) }
        val after = (0 until 12).map { world.centerPx(it, 200f) }
        val maxMove = settled.zip(after).maxOf { (a, b) ->
            kotlin.math.hypot(a.first - b.first, a.second - b.second)
        }
        assertTrue("maxMove=$maxMove", maxMove < 1f)
        // 睡堆遇大倾斜必须醒，不能钉死
        repeat(240) { world.step(-1400f, 1800f, 1f / 60f) }
        val tilted = (0 until 12).map { world.centerPx(it, 200f) }
        val moved = settled.zip(tilted).maxOf { (a, b) ->
            kotlin.math.hypot(a.first - b.first, a.second - b.second)
        }
        assertTrue("moved=$moved", moved > 20f)
    }

    @Test
    fun tiltWakeThresholdAndSleepLoop() {
        // 小抖动不唤醒，大倾斜唤醒（6 秒窗口后不死寂）
        assertTrue(!gravityPileShouldWake(0f, 900f, 40f, 920f))
        assertTrue(gravityPileShouldWake(0f, 900f, 600f, 700f))
        assertTrue(gravityPileShouldWake(0f, 900f, -600f, 700f))
    }

    @Test
    fun entryDropLandsFastNotSlowRain() {
        // 从状态栏上方（落高约 1400px）24 张：含 350ms 错峰 1.4 秒内全部进堆，
        // 旧版 45ms 一张+初速 -2m/s 要两秒多（mulin：下落太慢耽误）。
        val world = GravityPileWorld(1000f, 430f, 42f, 24, entryDropPx = 1400f)
        repeat(84) { world.step(0f, 2058f, 1f / 60f) }
        val landed = (0 until 24).count { world.centerPx(it, 430f).second < 430f }
        assertTrue("landed=$landed", landed == 24)
    }

    @Test
    fun settledPileIgnoresGravityNoise() {
        // 手持噪声级重力小跳不许让睡堆抖：死区内保持施加重力不变。
        val world = GravityPileWorld(360f, 200f, 20f, 12)
        repeat(900) { world.step(0f, 1800f, 1f / 60f) }
        val settled = (0 until 12).map { world.centerPx(it, 200f) }
        repeat(240) { frame ->
            val noise = if (frame % 2 == 0) 25f else -25f
            world.step(noise, 1800f + noise, 1f / 60f)
        }
        val after = (0 until 12).map { world.centerPx(it, 200f) }
        val maxMove = settled.zip(after).maxOf { (a, b) ->
            kotlin.math.hypot(a.first - b.first, a.second - b.second)
        }
        assertTrue("maxMove=$maxMove", maxMove < 1f)
    }
}
