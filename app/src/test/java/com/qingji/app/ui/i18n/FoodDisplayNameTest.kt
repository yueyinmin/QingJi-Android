package com.qingji.app.ui.i18n

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 英文名第二项：食物 name_en 展示切换。
 * 英文模式展示英文名、为空兜底中文；中文模式不变；搜索中英文名都命中。
 */
class FoodDisplayNameTest {

    @Test
    fun englishModeShowsEnglishName() {
        assertEquals("Mapo tofu", foodDisplayName("麻婆豆腐", "Mapo tofu", "en"))
        assertEquals("Cooked rice", foodDisplayName("米饭（熟）", "Cooked rice", "en"))
    }

    @Test
    fun englishModeFallsBackToChineseWhenEnglishBlank() {
        // 自定义食物 / 历史食物无英文名：兜底中文，不显示空白
        assertEquals("妈妈做的菜", foodDisplayName("妈妈做的菜", "", "en"))
        assertEquals("妈妈做的菜", foodDisplayName("妈妈做的菜", null, "en"))
        assertEquals("妈妈做的菜", foodDisplayName("妈妈做的菜", "   ", "en"))
    }

    @Test
    fun chineseModeUnchanged() {
        assertEquals("麻婆豆腐", foodDisplayName("麻婆豆腐", "Mapo tofu", "zh"))
        assertEquals("麻婆豆腐", foodDisplayName("麻婆豆腐", "", "zh"))
        // 未知语言按中文处理，与 sStatic 口径一致
        assertEquals("麻婆豆腐", foodDisplayName("麻婆豆腐", "Mapo tofu", ""))
    }

    @Test
    fun secondaryNameComplementsPrimary() {
        assertEquals("Mapo tofu", foodSecondaryName("麻婆豆腐", "Mapo tofu", "zh"))
        assertEquals("麻婆豆腐", foodSecondaryName("麻婆豆腐", "Mapo tofu", "en"))
        assertNull(foodSecondaryName("妈妈做的菜", "", "en"))
        assertNull(foodSecondaryName("妈妈做的菜", null, "zh"))
    }

    @Test
    fun searchMatchesBothNamesCaseInsensitive() {
        assertTrue(foodNameMatches("麻婆豆腐", "Mapo tofu", "mapo"))
        assertTrue(foodNameMatches("麻婆豆腐", "Mapo tofu", "MAPO"))
        assertTrue(foodNameMatches("麻婆豆腐", "Mapo tofu", "豆腐"))
        assertTrue(foodNameMatches("麻婆豆腐", "Mapo tofu", ""))
        assertTrue(foodNameMatches("妈妈做的菜", "", "妈妈"))
        assertFalse(foodNameMatches("麻婆豆腐", "Mapo tofu", "rice"))
        assertFalse(foodNameMatches("妈妈做的菜", null, "mapo"))
    }
}
