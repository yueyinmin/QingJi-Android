package com.qingji.app.ui.screen.home

import com.qingji.app.ui.viewmodel.HomeUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomePersonaHeroTest {
    @Test fun emptyTodayAsksWhatToEat() {
        assertEquals("还没吃呢，今天想吃点啥？", homePersonaLine(HomeUiState(), isToday = true))
    }

    @Test fun waterOnlyReportsRealWater() {
        assertEquals(
            "今天 还没记吃的，水喝了 300ml",
            homePersonaLine(HomeUiState(waterMl = 300), isToday = true)
        )
    }

    @Test fun historyEmptyDoesNotPretendToday() {
        assertEquals("这天还没有记录", homePersonaLine(HomeUiState(), isToday = false))
    }

    @Test fun pullFractionClamps() {
        assertEquals(0.5f, personaPullFraction(0f, 100f, 200f), 0.001f)
        assertEquals(1f, personaPullFraction(0.9f, 100f, 200f), 0.001f)
        assertEquals(0f, personaPullFraction(0.1f, -100f, 200f), 0.001f)
    }

    @Test fun handleCapsuleFadesOutWithExpansion() {
        assertEquals(1f, personaHandleAlpha(0f), 0.001f)
        assertTrue(personaHandleAlpha(0.5f) in 0.01f..0.99f)
        assertEquals(0f, personaHandleAlpha(1f), 0.001f)
    }

    @Test fun pullSettleByVelocityThenFraction() {
        assertTrue(personaPullSettleExpanded(0.1f, 800f))
        assertFalse(personaPullSettleExpanded(0.9f, -800f))
        assertTrue(personaPullSettleExpanded(0.5f, 0f))
        assertFalse(personaPullSettleExpanded(0.3f, 0f))
    }
}
