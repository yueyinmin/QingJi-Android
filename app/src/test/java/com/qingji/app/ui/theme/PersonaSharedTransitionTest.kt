package com.qingji.app.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonaSharedTransitionTest {
    @Test fun enabledWhenPageTransitionOnAndSystemAnimates() {
        assertTrue(personaSharedTransitionEnabled(pageTransition = true, animatorDurationScale = 1f))
        assertTrue(personaSharedTransitionEnabled(pageTransition = true, animatorDurationScale = 0.5f))
    }

    @Test fun degradedToFadeWhenPageTransitionOff() {
        assertFalse(personaSharedTransitionEnabled(pageTransition = false, animatorDurationScale = 1f))
    }

    @Test fun degradedToFadeWhenSystemAnimationsOff() {
        assertFalse(personaSharedTransitionEnabled(pageTransition = true, animatorDurationScale = 0f))
    }

    @Test fun morphDurationInStandardRange() {
        // 400–500ms 减速档：太短像硬切，太长拖沓
        assertTrue(PERSONA_SHARED_DURATION_MS in 400..500)
        assertEquals("persona-header", PERSONA_HEADER_SHARED_KEY)
    }
}
