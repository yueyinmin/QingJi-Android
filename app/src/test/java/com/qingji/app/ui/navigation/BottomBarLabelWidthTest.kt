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

/** 大字版底栏几何：正常字号原尺寸，字号越大 Dock/胶囊/记一笔越大且封顶。 */
class BottomBarLargeFontTest {
    @Test fun normalFontUnchanged() {
        assertEquals(62f, dockHeightFor(1.0f).value, 0.01f)
        assertEquals(46f, pillHeightFor(1.0f).value, 0.01f)
        assertEquals(116f, addButtonWidthFor(1.0f, narrow = false).value, 0.01f)
    }
    @Test fun hugeFontGrowsAndCaps() {
        assertTrue(dockHeightFor(1.6f) > dockHeightFor(1.0f))
        assertTrue(addButtonWidthFor(1.6f, narrow = false) > addButtonWidthFor(1.0f, narrow = false))
        assertEquals(dockHeightFor(1.6f).value, dockHeightFor(2.5f).value, 0.01f)
    }
}
