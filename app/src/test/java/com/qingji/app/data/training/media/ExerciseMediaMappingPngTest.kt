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

    /**
     * 有氧 PNG 与 SVG 共用 ColorFilter.tint(SrcIn) 染色：素材必须是
     * 透明背景线稿（带 alpha 通道）。白底无透明的 PNG 会被整张染成
     * 实心色块（跑步机跑步/踏板操/踏步机/轮滑曾变纯蓝块）。
     * PNG IHDR 颜色类型：6 = RGBA，4 = 灰度+alpha；2 = RGB 无 alpha。
     */
    @Test
    fun cardioPngAssetsHaveAlphaChannel() {
        val relative = "app/src/main/assets/exercises"
        var dir = java.io.File(System.getProperty("user.dir"))
        var assetsDir: java.io.File? = null
        repeat(6) {
            val candidate = java.io.File(dir, relative)
            if (candidate.isDirectory) {
                assetsDir = candidate
                return@repeat
            }
            dir = dir.parentFile ?: return@repeat
        }
        val root = assetsDir ?: throw AssertionError("找不到 $relative")
        val pngs = root.walkTopDown()
            .filter { it.isFile && it.name == "frame-1.png" }
            .toList()
        assertEquals("有氧 PNG 应为 22 张", 22, pngs.size)
        for (png in pngs) {
            val header = png.readBytes().take(26).toByteArray()
            assertTrue("${png.path} 不是 PNG", header.size == 26 &&
                header[1] == 'P'.code.toByte() && header[2] == 'N'.code.toByte())
            val colorType = header[25].toInt()
            assertTrue(
                "${png.path} 无 alpha 通道（colorType=$colorType），" +
                    "tint(SrcIn) 会把它染成实心色块；请先把白底转透明线稿",
                colorType == 6 || colorType == 4
            )
        }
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
