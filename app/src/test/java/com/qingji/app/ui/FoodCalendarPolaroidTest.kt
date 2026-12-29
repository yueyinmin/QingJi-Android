package com.qingji.app.ui

import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.data.prefs.FoodCalendarDisplayMode
import com.qingji.app.ui.screen.PolaroidSource
import com.qingji.app.ui.screen.buildDayPolaroidSummary
import com.qingji.app.ui.screen.polaroidCellRotationDeg
import com.qingji.app.ui.screen.resolvePolaroidSource
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 拍立得日历：默认模式、叠放上限与角标、素材兜底、倾角确定性。 */
class FoodCalendarPolaroidTest {

    private fun log(id: Long, imagePath: String? = null, createdAt: Long = id) = FoodLog(
        id = id, date = LocalDate.of(2026, 12, 28), mealType = "lunch",
        foodName = "菜$id", grams = 100.0, kcal = 300.0,
        imagePath = imagePath, createdAt = createdAt
    )

    @Test
    fun defaultModeIsPolaroidAndBadKeyFallsBack() {
        assertEquals(FoodCalendarDisplayMode.POLAROID, FoodCalendarDisplayMode.fromKey(null))
        assertEquals(FoodCalendarDisplayMode.POLAROID, FoodCalendarDisplayMode.fromKey("junk"))
        assertEquals(FoodCalendarDisplayMode.STICKER, FoodCalendarDisplayMode.fromKey("sticker"))
        assertEquals("polaroid", FoodCalendarDisplayMode.POLAROID.key)
    }

    @Test
    fun stackCapsAtThreeAndBadgeShowsActualTotal() {
        assertEquals(0, buildDayPolaroidSummary(emptyList()).totalCount)
        assertNull(buildDayPolaroidSummary(emptyList()).overflowBadgeCount)
        for (n in listOf(1, 2, 3)) {
            val s = buildDayPolaroidSummary((1..n).map { log(it.toLong()) })
            assertEquals(n, s.visibleLogs.size)
            assertNull(s.overflowBadgeCount)
        }
        val four = buildDayPolaroidSummary((1..4).map { log(it.toLong()) })
        assertEquals(3, four.visibleLogs.size)
        assertEquals(4, four.overflowBadgeCount)
        val six = buildDayPolaroidSummary((1..6).map { log(it.toLong()) })
        assertEquals(3, six.visibleLogs.size)
        assertEquals(6, six.overflowBadgeCount)
    }

    @Test
    fun visibleLogsSortedByCreatedAtThenId() {
        val s = buildDayPolaroidSummary(
            listOf(log(3, createdAt = 30), log(1, createdAt = 10), log(2, createdAt = 10))
        )
        assertEquals(listOf(1L, 2L, 3L), s.visibleLogs.map { it.id })
    }

    @Test
    fun photoPreferredAndMissingOrBadPathFallsBackToMinimal() {
        assertEquals(
            PolaroidSource.Photo("/tmp/a.jpg"),
            resolvePolaroidSource(log(1, "/tmp/a.jpg")) { true }
        )
        assertEquals(
            PolaroidSource.MinimalIcon,
            resolvePolaroidSource(log(1, "/tmp/gone.jpg")) { false }
        )
        assertEquals(PolaroidSource.MinimalIcon, resolvePolaroidSource(log(1, null)) { true })
        assertEquals(PolaroidSource.MinimalIcon, resolvePolaroidSource(log(1, "  ")) { true })
    }

    @Test
    fun rotationIsDeterministicAndBounded() {
        for (id in 1L..50L) for (slot in 0..2) {
            val deg = polaroidCellRotationDeg(id, slot)
            assertEquals(deg, polaroidCellRotationDeg(id, slot), 0f)
            assertTrue(deg in -3f..3f)
        }
    }

    @Test
    fun sameImageDedupedInStackBadgeKeepsMealTotal() {
        // 一图三道菜 + 一道无图 + 一道另一图：格内同图只叠一次，
        // 无图餐自己的极简拍立得，不借首图；角标显实际 5 餐
        val logs = listOf(
            log(1, "/img/a.jpg"), log(2, "/img/a.jpg"), log(3, "/img/a.jpg"),
            log(4, null), log(5, "/img/b.jpg")
        )
        val s = buildDayPolaroidSummary(logs)
        assertEquals(listOf(1L, 4L, 5L), s.visibleLogs.map { it.id })
        assertEquals(5, s.totalCount)
        assertEquals(5, s.overflowBadgeCount)
        assertEquals(PolaroidSource.MinimalIcon, resolvePolaroidSource(logs[3]) { true })
        // 三道同图：只叠一张，不出溢出角标（总数 3）
        val three = buildDayPolaroidSummary(logs.take(3))
        assertEquals(listOf(1L), three.visibleLogs.map { it.id })
        assertNull(three.overflowBadgeCount)
    }
}
