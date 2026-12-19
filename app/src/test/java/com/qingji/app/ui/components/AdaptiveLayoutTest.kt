package com.qingji.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

/** 大字版列数：正常字号不变，大字收列，特大字两列。 */
class AdaptiveLayoutTest {
    @Test fun normalFontKeepsColumns() {
        assertEquals(4, adaptiveColumns(1.0f, 4, 3, 2))
        assertEquals(5, adaptiveColumns(1.1f, 5, 5, 3))
    }
    @Test fun largeFontReducesColumns() {
        assertEquals(3, adaptiveColumns(1.2f, 4, 3, 2))
    }
    @Test fun hugeFontTwoColumns() {
        assertEquals(2, adaptiveColumns(1.6f, 4, 3, 2))
        assertEquals(3, adaptiveColumns(1.6f, 5, 5, 3))
    }
}
