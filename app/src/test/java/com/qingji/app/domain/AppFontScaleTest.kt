package com.qingji.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 字体四档：存值回落与首次按系统字号就近落档。 */
class AppFontScaleTest {
    @Test fun storedValueRoundTrips() {
        AppFontScale.entries.forEach {
            assertEquals(it, AppFontScale.fromStored(it.storedValue))
        }
    }

    @Test fun missingOrIllegalStoredValueIsNull() {
        assertNull(AppFontScale.fromStored(null))
        assertNull(AppFontScale.fromStored(99))
        assertNull(AppFontScale.fromStored(-1))
    }

    @Test fun nearestClampsSystemScaleToFourLevels() {
        assertEquals(AppFontScale.SMALL, AppFontScale.nearest(0.85f))
        assertEquals(AppFontScale.STANDARD, AppFontScale.nearest(1.0f))
        assertEquals(AppFontScale.LARGE, AppFontScale.nearest(1.15f))
        assertEquals(AppFontScale.EXTRA_LARGE, AppFontScale.nearest(1.3f))
        // 系统开到最大（远超特大档）也只落特大，不再把界面撑变形
        assertEquals(AppFontScale.EXTRA_LARGE, AppFontScale.nearest(2.0f))
    }
}
