package com.qingji.app.ui

import com.qingji.app.ui.theme.canOpenMealDetail
import com.qingji.app.ui.theme.foodStickerSharedKey
import com.qingji.app.ui.theme.nextCyclicLogId
import com.qingji.app.ui.theme.reconcileMealDetailSelectedId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 共享元素六用例（代码层）：key 按来源面命名空间 + 当前选中 logId，
 * 返回跟随选中，不固定点进来那道；连点不叠详情。真机 morph 仍待验。
 */
class MealDetailSharedKeyTest {

    private val ids = listOf(11L, 22L, 33L)

    @Test
    fun case1TapFirstReturnsToFirst() {
        val selected = reconcileMealDetailSelectedId(ids, ids, selectedId = 11L, initialLogId = 11L)
        assertEquals(11L, selected)
        assertEquals("food-sticker-home-11", foodStickerSharedKey(selected!!, "home"))
    }

    @Test
    fun case2TapSecondReturnsToSecond() {
        val selected = reconcileMealDetailSelectedId(ids, ids, selectedId = 22L, initialLogId = 22L)
        assertEquals(22L, selected)
        assertEquals("food-sticker-receipt-22", foodStickerSharedKey(selected!!, "receipt"))
        // 来源面命名空间：同 log 不同面 key 不同，不串飞
        assertTrue(foodStickerSharedKey(22L, "home") != foodStickerSharedKey(22L, "calendar"))
    }

    @Test
    fun case3SwitchInDetailReturnsToSwitched() {
        // 点第一道进来，详情内切到第三道：对账保持第三道，返回飞第三道
        val selected = reconcileMealDetailSelectedId(ids, ids, selectedId = 33L, initialLogId = 11L)
        assertEquals(33L, selected)
        assertEquals("food-sticker-home-33", foodStickerSharedKey(selected!!, "home"))
    }

    @Test
    fun case4CycleInGroupReturnsToCycled() {
        // 同贴纸组循环 11→22→33→11，每步 key 跟随
        var current = 11L
        val seen = mutableListOf<Long>()
        repeat(3) {
            current = nextCyclicLogId(ids, current)!!
            seen += current
            assertEquals(
                current,
                reconcileMealDetailSelectedId(ids, ids, selectedId = current, initialLogId = 11L)
            )
        }
        assertEquals(listOf(22L, 33L, 11L), seen)
        assertNull(nextCyclicLogId(emptyList(), 11L))
    }

    @Test
    fun case5DeleteSelectedReturnsToNeighbour() {
        // 切到第二道后删掉它：落原位置下一道（33），不跳回 initial（11）
        val afterDeleteMiddle = reconcileMealDetailSelectedId(
            previousIds = ids, currentIds = listOf(11L, 33L),
            selectedId = 22L, initialLogId = 11L
        )
        assertEquals(33L, afterDeleteMiddle)
        // 删掉末道选中：落上一道
        val afterDeleteLast = reconcileMealDetailSelectedId(
            previousIds = ids, currentIds = listOf(11L, 22L),
            selectedId = 33L, initialLogId = 11L
        )
        assertEquals(22L, afterDeleteLast)
        // 删非选中：选中保持
        val afterDeleteOther = reconcileMealDetailSelectedId(
            previousIds = ids, currentIds = listOf(22L, 33L),
            selectedId = 33L, initialLogId = 11L
        )
        assertEquals(33L, afterDeleteOther)
        assertNull(reconcileMealDetailSelectedId(ids, emptyList(), 11L, 11L))
    }

    @Test
    fun case6RapidDoubleTapDoesNotStackDetail() {
        // 首次打开放行；450ms morph 内连点拒绝；已在详情页拒绝；
        // 转场落位且不在详情页后可再打开
        assertTrue(canOpenMealDetail(false, lastOpenAtMs = 0L, nowMs = 10_000L))
        assertFalse(canOpenMealDetail(false, lastOpenAtMs = 10_000L, nowMs = 10_100L))
        assertFalse(canOpenMealDetail(true, lastOpenAtMs = 0L, nowMs = 99_000L))
        assertTrue(canOpenMealDetail(false, lastOpenAtMs = 10_000L, nowMs = 10_450L))
    }
}
