package com.qingji.app.ui

import com.qingji.app.ui.screen.GravityBody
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
}
