package com.qingji.app.ui.navigation

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 英文底栏标签自适应：Progress 比两个汉字宽，选中槽位必须比中文更宽，
 * 否则真机上截成「Progre」。中文槽宽保持原样不回退。
 */
class BottomBarLabelWidthTest {

    private fun selectedSlot(tabAreaDp: Float, isEnglish: Boolean): Float {
        val weight = selectedTabWeightFor(tabAreaDp.dp, 3, dockPillTargetSlot(isEnglish))
        return tabAreaDp * weight / (weight + 3)
    }

    @Test
    fun englishSelectedSlotFitsProgressLabel() {
        // 411dp 屏：Dock 内宽约 379，扣留白/按钮/间距后 tab 区约 235dp
        val slot = selectedSlot(235f, isEnglish = true)
        assertTrue("英文选中槽位应 >= 92dp，实际 $slot", slot >= 92f)
    }

    @Test
    fun chineseSelectedSlotUnchanged() {
        val slot = selectedSlot(235f, isEnglish = false)
        assertEquals(79f, slot, 1f)
    }

    @Test
    fun englishTargetWiderThanChinese() {
        assertTrue(dockPillTargetSlot(true) > dockPillTargetSlot(false))
    }
}
