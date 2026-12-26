package com.qingji.app.ui

import com.qingji.app.ui.components.formatHomeMacroGrams
import com.qingji.app.ui.components.formatMacroGrams
import org.junit.Assert.assertEquals
import org.junit.Test

class FormatMacroGramsTest {
    @Test fun appleMacrosKeepDecimal() {
        assertEquals("0.4", formatMacroGrams(0.4))
        assertEquals("13.5", formatMacroGrams(13.5))
        assertEquals("0.2", formatMacroGrams(0.2))
    }
    @Test fun homeRoundsToInteger() {
        // 首页四舍五入取整，非零小于 1 由调用方显「约 1」（函数回 1）
        assertEquals("14", formatHomeMacroGrams(13.5))
        assertEquals("13", formatHomeMacroGrams(13.4))
        assertEquals("1", formatHomeMacroGrams(0.4))
        assertEquals("1", formatHomeMacroGrams(0.03))
        assertEquals("0", formatHomeMacroGrams(0.0))
        assertEquals("173", formatHomeMacroGrams(173.2))
    }
    @Test fun integersAndTiny() {
        assertEquals("0", formatMacroGrams(0.0))
        assertEquals("21", formatMacroGrams(21.0))
        assertEquals("<0.1", formatMacroGrams(0.03))
    }
}
