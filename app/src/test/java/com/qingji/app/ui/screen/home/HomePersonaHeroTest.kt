package com.qingji.app.ui.screen.home

import com.qingji.app.data.prefs.PersonaPrefs
import com.qingji.app.data.prefs.PersonaPrefsState
import com.qingji.app.ui.viewmodel.HomeUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomePersonaHeroTest {
    @Test fun emptyTodayAsksWhatToEat() {
        assertEquals("晚上好，还没吃呢，今天想吃点啥？", homePersonaLine(HomeUiState(), isToday = true, hour = 20))
    }

    @Test fun waterOnlyReportsRealWater() {
        assertEquals(
            "早上好，今天 还没记吃的，水喝了 300ml",
            homePersonaLine(HomeUiState(waterMl = 300), isToday = true, hour = 9)
        )
    }

    @Test fun historyEmptyDoesNotPretendToday() {
        assertEquals("这天还没有记录", homePersonaLine(HomeUiState(), isToday = false, hour = 20))
    }

    /**
     * 2026-12-25 返回首页头像抽动回归：prefs 流未落定（null）时
     * 首页首帧用缓存种子，哈基米不能闪成默认大肥鱼；流落定后以流为准。
     */
    @Test fun homePersonaFirstFrameUsesCachedPersonaNotDefault() {
        try {
            PersonaPrefs.remember(PersonaPrefsState(defaultPersonaId = "clingy"))
            assertEquals("clingy", homePersonaFrom(null).id)
            assertEquals(
                "gentle",
                homePersonaFrom(PersonaPrefsState(defaultPersonaId = "gentle")).id
            )
        } finally {
            PersonaPrefs.clearLastKnownForTest()
        }
        assertEquals("humorous", homePersonaFrom(null).id)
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

    @Test fun personaLayerHeightGrowsForLargeFontAvatar() {
        // 大字档头像 92→约106→约120dp，层高同步长高，
        // 两行一句话与下方周条不互相遮挡。
        assertEquals(168f, homePersonaLayerHeightDp(1.0f), 0.01f)
        assertEquals(193.5f, homePersonaLayerHeightDp(1.15f), 0.01f)
        assertEquals(219f, homePersonaLayerHeightDp(1.3f), 0.01f)
        assertEquals(219f, homePersonaLayerHeightDp(1.6f), 0.01f)
    }

    @Test fun scrimHeightGrowsWithPersonaLayer() {
        assertEquals(340f, personaScrimHeightDp(0f), 0.001f)
        assertEquals(
            340f + HOME_PERSONA_LAYER_HEIGHT_DP,
            personaScrimHeightDp(1f), 0.001f
        )
        assertEquals(personaScrimHeightDp(1f), personaScrimHeightDp(2f), 0.001f)
        assertEquals(
            340f + homePersonaLayerHeightDp(1.3f),
            personaScrimHeightDp(1f, 1.3f), 0.001f
        )
    }

    @Test fun scrimFeathersToTransparentWithoutHardEdge() {
        // 顶部保强度（文字对比度），底部必须到 0 融进壁纸，中间单调不跳变
        assertEquals(0f, PERSONA_SCRIM_STOPS.first().first, 0.001f)
        assertEquals(1f, PERSONA_SCRIM_STOPS.first().second, 0.001f)
        assertEquals(1f, PERSONA_SCRIM_STOPS.last().first, 0.001f)
        assertEquals(0f, PERSONA_SCRIM_STOPS.last().second, 0.001f)
        PERSONA_SCRIM_STOPS.zipWithNext().forEach { (a, b) ->
            assertTrue(b.first > a.first)
            assertTrue(b.second <= a.second)
        }
    }

    @Test fun healthPullOnlyArmedAfterAvatarGestureEnds() {
        // 2026-12-27 mulin：下拉一次只出头像，再下拉才同步。
        // 同一次长下拉拉满（未武装）不累积同步进度，松手武装后才累积。
        assertFalse(shouldAccumulateHealthPull(armed = false, personaFraction = 1f, enabled = true))
        assertTrue(shouldAccumulateHealthPull(armed = true, personaFraction = 1f, enabled = true))
        assertFalse(shouldAccumulateHealthPull(armed = true, personaFraction = 0.5f, enabled = true))
        assertFalse(shouldAccumulateHealthPull(armed = true, personaFraction = 1f, enabled = false))
        assertTrue(healthPullArmedAfterGesture(1f))
        assertFalse(healthPullArmedAfterGesture(0.5f))
        assertFalse(healthPullArmedAfterGesture(0f))
    }

    @Test fun pullSettleByVelocityThenFraction() {
        assertTrue(personaPullSettleExpanded(0.1f, 800f))
        assertFalse(personaPullSettleExpanded(0.9f, -800f))
        assertTrue(personaPullSettleExpanded(0.5f, 0f))
        assertFalse(personaPullSettleExpanded(0.3f, 0f))
    }
}
