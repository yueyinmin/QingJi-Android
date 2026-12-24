package com.qingji.app.ui.i18n

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 英文名第一项：动作 englishName 展示切换。
 * 英文模式展示英文名、为空兜底中文；中文模式不变；搜索中英文名都命中。
 */
class ExerciseDisplayNameTest {

    @Test
    fun englishModeShowsEnglishName() {
        assertEquals("Barbell Squat", exerciseDisplayName("杠铃深蹲", "Barbell Squat", "en"))
    }

    @Test
    fun englishModeFallsBackToChineseWhenEnglishBlank() {
        // 有氧预设无英文名时查 L10n 译名；自定义动作无译名兜底中文，不显示空白
        assertEquals("Brisk walk (5 km/h)", exerciseDisplayName("快走 (5 km/h)", "", "en"))
        assertEquals("Baduanjin", exerciseDisplayName("八部金刚功", null, "en"))
        assertEquals("自定义动作", exerciseDisplayName("自定义动作", "   ", "en"))
    }

    @Test
    fun chineseModeUnchanged() {
        assertEquals("杠铃深蹲", exerciseDisplayName("杠铃深蹲", "Barbell Squat", "zh"))
        assertEquals("杠铃深蹲", exerciseDisplayName("杠铃深蹲", "", "zh"))
        // 未知语言按中文处理，与 sStatic 口径一致
        assertEquals("杠铃深蹲", exerciseDisplayName("杠铃深蹲", "Barbell Squat", ""))
    }

    @Test
    fun secondaryNameComplementsPrimary() {
        assertEquals("Barbell Squat", exerciseSecondaryName("杠铃深蹲", "Barbell Squat", "zh"))
        assertEquals("杠铃深蹲", exerciseSecondaryName("杠铃深蹲", "Barbell Squat", "en"))
        assertNull(exerciseSecondaryName("八部金刚功", "", "en"))
        assertNull(exerciseSecondaryName("八部金刚功", null, "zh"))
    }

    @Test
    fun searchMatchesBothNamesCaseInsensitive() {
        assertTrue(exerciseNameMatches("杠铃深蹲", "Barbell Squat", "squat"))
        assertTrue(exerciseNameMatches("杠铃深蹲", "Barbell Squat", "SQUAT"))
        assertTrue(exerciseNameMatches("杠铃深蹲", "Barbell Squat", "深蹲"))
        assertTrue(exerciseNameMatches("杠铃深蹲", "Barbell Squat", ""))
        assertTrue(exerciseNameMatches("八部金刚功", "", "金刚"))
        assertFalse(exerciseNameMatches("杠铃深蹲", "Barbell Squat", "bench"))
        assertFalse(exerciseNameMatches("八部金刚功", null, "squat"))
    }

    @Test
    fun snapshotNameTranslatesInEnglishMode() {
        // 历史快照只有中文名：按内置动作表翻译，预设名查 L10n，自定义名原样保留
        assertEquals("Lat Pulldown", exerciseSnapshotDisplayName("高位下拉", "en"))
        assertEquals("Baduanjin", exerciseSnapshotDisplayName("八部金刚功", "en"))
        assertEquals("QingJi Workout", exerciseSnapshotDisplayName("轻记训练", "en"))
        assertEquals("我的动作", exerciseSnapshotDisplayName("我的动作", "en"))
        assertEquals("高位下拉", exerciseSnapshotDisplayName("高位下拉", "zh"))
    }

    @Test
    fun brandAndMealNamesTranslate() {
        assertEquals("KFC", sStatic("肯德基", "en"))
        assertEquals("Lao Xiang Ji", sStatic("老乡鸡", "en"))
        assertEquals("Breakfast", sStatic("早餐", "en"))
        assertEquals("Abstinence", sStatic("戒色", "en"))
    }
}
