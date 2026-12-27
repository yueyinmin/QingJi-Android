package com.qingji.app.ui

import com.qingji.app.ui.screen.food.synthesizeReceiptPcm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 打印机音效 PCM：时长与吐纸动画 1200ms 对齐、幅度不爆音。 */
class ReceiptPrinterSoundTest {
    @Test
    fun pcmLengthMatchesPrintAnimation() {
        val pcm = synthesizeReceiptPcm(1200, 22050)
        assertEquals(22050 * 1200 / 1000, pcm.size)
        assertTrue(pcm.all { it.toInt() in -32767..32767 })
        assertTrue(pcm.any { it.toInt() != 0 })
    }
}
