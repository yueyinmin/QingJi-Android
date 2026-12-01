package com.qingji.app.data.training.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 22 条 AI 生成 PNG 是单帧素材，不能套 SVG 三帧解码。 */
class ExerciseMediaMappingPngTest {

    @Test
    fun aiGeneratedPngIsSingleFrame() {
        val media = ExerciseMediaMapping.forUuid("wg:arm-bike")!!
        assertFalse(media.isAnimated)
        assertTrue(media.assetPath.endsWith("frame-1.png"))
        assertEquals(
            "file:///android_asset/exercises/arms/arm-bike/frame-1.png",
            media.frameUri(2)
        )
    }

    @Test
    fun workoutGuideSvgStillAnimates() {
        val media = ExerciseMediaMapping.forUuid("wg:lateral-shuffle")!!
        assertTrue(media.isAnimated)
        assertEquals(
            "file:///android_asset/exercises/legs/lateral-shuffle/frame-2.svg",
            media.frameUri(2)
        )
    }
}
