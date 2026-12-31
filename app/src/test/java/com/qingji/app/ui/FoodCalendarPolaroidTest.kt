package com.qingji.app.ui

import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.data.prefs.FoodCalendarDisplayMode
import com.qingji.app.ui.screen.PolaroidSource
import com.qingji.app.ui.screen.calendarGrowthSpec
import com.qingji.app.ui.screen.calendarPhotoCountBadgeCount
import com.qingji.app.ui.screen.calendarSelectedDotVisible
import com.qingji.app.ui.screen.buildDayPolaroidSummary
import com.qingji.app.ui.screen.polaroidCellRotationDeg
import com.qingji.app.ui.screen.mixedLayerOffsetDp
import com.qingji.app.ui.screen.calendarBadgeOffsetDp
import com.qingji.app.ui.screen.mixedLayerRotationDeg
import com.qingji.app.ui.screen.resolvePolaroidSource
import com.qingji.app.ui.screen.indicatorPageForX
import com.qingji.app.ui.screen.indicatorWindow
import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 拍立得日历：默认模式、叠放上限与角标、素材兜底、倾角确定性。 */
class FoodCalendarPolaroidTest {

    private fun log(
        id: Long,
        imagePath: String? = null,
        createdAt: Long = id,
        stickerPath: String? = null,
        stickerKind: String? = null,
        foodName: String = "菜$id"
    ) = FoodLog(
        id = id, date = LocalDate.of(2026, 12, 28), mealType = "lunch",
        foodName = foodName, grams = 100.0, kcal = 300.0,
        imagePath = imagePath, stickerPath = stickerPath,
        stickerKind = stickerKind, createdAt = createdAt
    )

    @Test
    fun oldModeKeysNormalizeToSingleMixedStack() {
        assertEquals(FoodCalendarDisplayMode.MIXED_STACK, FoodCalendarDisplayMode.fromKey(null))
        assertEquals(FoodCalendarDisplayMode.MIXED_STACK, FoodCalendarDisplayMode.fromKey("junk"))
        assertEquals(FoodCalendarDisplayMode.MIXED_STACK, FoodCalendarDisplayMode.fromKey("sticker"))
        assertEquals(FoodCalendarDisplayMode.MIXED_STACK, FoodCalendarDisplayMode.fromKey("polaroid"))
        assertEquals("mixed_stack", FoodCalendarDisplayMode.MIXED_STACK.key)
    }

    @Test
    fun stackCapsAtThreeAndBadgeShowsActualTotal() {
        // A 版角标：单张不显，多张显实际总数（2/3 张也显，不再等溢出）
        assertEquals(0, buildDayPolaroidSummary(emptyList()).totalCount)
        assertNull(buildDayPolaroidSummary(emptyList()).photoCountBadgeCount)
        val one = buildDayPolaroidSummary(listOf(log(1)))
        assertEquals(1, one.visibleLogs.size)
        assertNull(one.photoCountBadgeCount)
        for (n in listOf(2, 3)) {
            val s = buildDayPolaroidSummary((1..n).map { log(it.toLong()) })
            assertEquals(n, s.visibleLogs.size)
            assertEquals(n, s.photoCountBadgeCount)
        }
        val four = buildDayPolaroidSummary((1..4).map { log(it.toLong()) })
        assertEquals(3, four.visibleLogs.size)
        assertEquals(4, four.photoCountBadgeCount)
        val six = buildDayPolaroidSummary((1..6).map { log(it.toLong()) })
        assertEquals(3, six.visibleLogs.size)
        assertEquals(6, six.photoCountBadgeCount)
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
        val s = buildDayPolaroidSummary(logs) { true }
        assertEquals(listOf(1L, 4L, 5L), s.visibleLogs.map { it.id })
        assertEquals(5, s.totalCount)
        assertEquals(5, s.photoCountBadgeCount)
        assertEquals(PolaroidSource.MinimalIcon, resolvePolaroidSource(logs[3]) { true })
        // 三道同图：只叠一张，角标仍显实际总数 3（A 版多张即显）
        val three = buildDayPolaroidSummary(logs.take(3)) { true }
        assertEquals(listOf(1L), three.visibleLogs.map { it.id })
        assertEquals(3, three.photoCountBadgeCount)
    }

    @Test
    fun polaroidPrefersOriginalThenIconStickerOnlyCompat() {
        val sticker = log(1, "/img/a.jpg", stickerPath = "/sticker/a.png", stickerKind = "ML_KIT")
        val photo = log(2, "/img/b.jpg")
        val fallback = log(3, null, stickerPath = "/sticker/sq.png", stickerKind = "FALLBACK_SQUARE")
        val minimal = log(4, null)
        // 有原图优先原图拍立得，抠图白边不再套白框
        assertEquals(PolaroidSource.Photo("/img/a.jpg"), resolvePolaroidSource(sticker) { true })
        assertEquals(PolaroidSource.Photo("/img/b.jpg"), resolvePolaroidSource(photo) { true })
        assertEquals(PolaroidSource.Photo("/sticker/sq.png"), resolvePolaroidSource(fallback) { true })
        assertEquals(PolaroidSource.MinimalIcon, resolvePolaroidSource(minimal) { true })
        // 只有历史真抠图、无原图：图标拍立得，不退化旧抠图
        val stickerOnly = log(5, null, stickerPath = "/sticker/only.png", stickerKind = "ML_KIT")
        assertEquals(PolaroidSource.MinimalIcon, resolvePolaroidSource(stickerOnly) { true })
        val summary = buildDayPolaroidSummary(listOf(sticker, photo, fallback, minimal)) { true }
        assertEquals(
            listOf("Photo", "Photo", "Photo"),
            summary.layers.map { it.source.javaClass.simpleName }
        )
        assertEquals(false, summary.showDayOval)
        assertEquals(true, buildDayPolaroidSummary(emptyList()).showDayOval)
    }

    @Test
    fun sameImageDedupedSameNameIconMealsAreKept() {
        val logs = listOf(
            log(1, "/img/a.jpg", stickerPath = "/sticker/1.png", stickerKind = "ML_KIT_PART", foodName = "水煮蛋"),
            log(2, "/img/a.jpg", stickerPath = "/sticker/2.png", stickerKind = "ML_KIT_PART", foodName = "水煮蛋"),
            log(3, null, foodName = "水煮蛋"),
            log(4, null, foodName = "水煮蛋")
        )
        val summary = buildDayPolaroidSummary(logs) { true }
        // 同一原图只叠一张拍立得；同名无图餐各自图标拍立得保留
        assertEquals(listOf(1L, 3L, 4L), summary.visibleLogs.map { it.id })
        assertEquals(4, summary.totalCount)
        assertEquals(4, summary.photoCountBadgeCount)
    }

    @Test
    fun calendarGrowthAvoidsTabTransitionAndCapsStagger() {
        val first = calendarGrowthSpec(0, 0, true, 1f, PolaroidSource.Photo("/tmp/a.jpg"))!!
        assertTrue(first.delayMs > 180L)
        assertEquals(190L, first.delayMs)
        assertTrue(first.riseDp <= 8f)
        assertTrue(first.initialScale in 0.9f..0.95f)
        val last = calendarGrowthSpec(5, 6, true, 1f, PolaroidSource.Photo("/tmp/a.jpg"))!!
        assertTrue(last.delayMs + last.durationMs <= 700L)
        assertEquals(316L, last.delayMs)
        assertNotNull(calendarGrowthSpec(2, 3, true, 0.5f, PolaroidSource.Photo("/tmp/a.jpg")))
    }

    @Test
    fun calendarGrowthAllSourcesAndReducedMotion() {
        // 图标/历史抠图拍立得也自生长，不再一部分有一部分没有
        assertNotNull(calendarGrowthSpec(0, 0, true, 1f, PolaroidSource.MinimalIcon))
        assertNull(calendarGrowthSpec(0, 0, false, 1f, PolaroidSource.Photo("/tmp/a.jpg")))
        assertNull(calendarGrowthSpec(0, 0, true, 0f, PolaroidSource.Photo("/tmp/a.jpg")))
        assertNotNull(calendarGrowthSpec(0, 0, true, 1f, PolaroidSource.Sticker("/tmp/a.png")))
    }

    @Test
    fun mixedOffsetsCenteredAndRotationConverged() {
        for (count in 1..3) {
            val offsets = (0 until count).map { mixedLayerOffsetDp(it, count) }
            assertEquals(0f, offsets.sumOf { it.first.toDouble() }.toFloat(), 0.001f)
            assertEquals(0f, offsets.sumOf { it.second.toDouble() }.toFloat(), 0.001f)
        }
        for (id in 1L..50L) {
            assertTrue(mixedLayerRotationDeg(id, 1, PolaroidSource.Sticker("/s.png")) in -2.5f..2.5f)
            assertTrue(mixedLayerRotationDeg(id, 1, PolaroidSource.Photo("/p.jpg")) in -2.5f..2.5f)
        }
    }
    @Test
    fun photoCountBadgeSingleHiddenMultiShownAndSelectedDotOnlyWhenSelected() {
        assertNull(calendarPhotoCountBadgeCount(0))
        assertNull(calendarPhotoCountBadgeCount(1))
        assertEquals(2, calendarPhotoCountBadgeCount(2))
        assertEquals(3, calendarPhotoCountBadgeCount(3))
        assertEquals(10, calendarPhotoCountBadgeCount(10))
        assertEquals(true, calendarSelectedDotVisible(true))
        assertEquals(false, calendarSelectedDotVisible(false))
    }

    @Test
    fun indicatorScrubberMapsXAndWindowsDots() {
        assertEquals(0, indicatorPageForX(-10f, 260f, 26))
        assertEquals(0, indicatorPageForX(0f, 260f, 26))
        assertEquals(13, indicatorPageForX(135f, 260f, 26))
        assertEquals(25, indicatorPageForX(999f, 260f, 26))
        assertEquals(0, indicatorPageForX(10f, 0f, 26))
        assertEquals(0..8, indicatorWindow(26, 0))
        assertEquals(9..17, indicatorWindow(26, 13))
        assertEquals(17..25, indicatorWindow(26, 25))
        assertEquals(0..2, indicatorWindow(3, 1))
    }


    private fun sourceOf(relative: String): String {
        var dir = File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: return ""
        }
        return ""
    }

    @Test
    fun dateOnPolaroidTopStripBadgeTopRightEmptyDayNormalColor() {
        val polaroid = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/FoodCalendarPolaroid.kt"
        )
        val content = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/FoodCalendarContent.kt"
        )
        assertTrue(polaroid.isNotEmpty() && content.isNotEmpty())
        // 日期在相纸顶部白边内左上（CenterStart），字色随纸面 TextPrimary
        assertTrue(polaroid.contains("contentAlignment = Alignment.CenterStart"))
        assertTrue(polaroid.contains("text = dateLabel"))
        // 右上角蓝角标只显数量，单张不显
        assertTrue(polaroid.contains(".align(Alignment.TopEnd)"))
        assertTrue(polaroid.contains("CalendarPhotoCountBadgeBlue"))
        assertTrue(polaroid.contains("photoCountBadgeCount?.takeIf { it > 1 }"))
        // 旧双角标（右上日期章/右下数量章）已删
        assertTrue(!content.contains("calendarOverflowBadgeCount"))
        assertTrue(!content.contains("Alignment.BottomEnd"))
        // 格内只有最后画的最上层印日期，每层预留白边；绘制顺序不反转，
        // 否则下层盖住日期（多餐日日期消失回归）
        assertTrue(content.contains("summary.layers.forEachIndexed { slot, layer ->"))
        assertTrue(!content.contains("summary.layers.asReversed()"))
        assertTrue(content.contains("slot == summary.layers.lastIndex"))
        // 格内不挂数量蓝角标，叠层表多餐
        assertTrue(content.contains("photoCountBadgeCount = null"))
        assertTrue(content.contains("reserveDateStrip = true"))
        // 放大浮层同步日期左上与数量角标口径
        assertTrue(polaroid.contains("dateLabel = state.date.dayOfMonth.toString()"))
        assertTrue(
            polaroid.contains(
                "photoCountBadgeCount = calendarPhotoCountBadgeCount(state.logs.size)"
            )
        )
        // 空日：日期居中、正常字色 TextPrimary，只有未来日弱化
        val emptyBlock = content.substringAfter("if (summary.showDayOval)")
            .substringBefore("if (summary.layers.isNotEmpty())")
        assertTrue(emptyBlock.contains("contentAlignment = Alignment.Center"))
        assertTrue(emptyBlock.contains("else -> TextPrimary"))
        assertTrue(emptyBlock.contains("isFuture -> TextSecondary.copy(alpha = 0.45f)"))
        // 选中：无描边无红圈，单纯下方居中主题色点，未选中不显
        assertTrue(!content.contains("HandDrawnRedCircle"))
        assertTrue(!polaroid.contains("HandDrawnRedCircle"))
        assertTrue(!content.contains("calendarSelectionOutlineWidthDp"))
        assertTrue(content.contains("if (calendarSelectedDotVisible(isSelected))"))
        assertTrue(content.contains(".align(Alignment.BottomCenter)"))
        // 有拍立得选中时左上角日期变主题色
        assertTrue(content.contains("dateLabelSelected = isSelected"))
        assertTrue(polaroid.contains("if (dateLabelSelected) QingJiGreen else TextPrimary"))
        // 单张不显 1/1 点条与计数
        assertTrue(polaroid.contains("if (state.logs.size > 1)"))
    }

    @Test
    fun badgeOffsetStaysInsideCardAndLayersStayInCell() {
        // 角标必须落在相纸内：x 向内、y 向下，旧版推出格外被邻格盖半圆
        listOf(false, true).forEach { expanded ->
            val (x, y) = calendarBadgeOffsetDp(expanded)
            assertTrue(x <= 0f)
            assertTrue(y >= 0f)
        }
        // 三层叠层偏移收在格内（最大 2dp）
        (0 until 3).forEach { slot ->
            val (x, y) = mixedLayerOffsetDp(slot, 3)
            assertTrue(kotlin.math.abs(x) <= 2f)
            assertTrue(kotlin.math.abs(y) <= 1.5f)
        }
    }
}
