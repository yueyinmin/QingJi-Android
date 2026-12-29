package com.qingji.app.data.sticker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 离线模型下载引导判定与模型规格（工单 B/C 纯逻辑）。 */
class OfflineCutoutPromptTest {

    @Test
    fun `仅ML不可用且未下载且不在暂不冷却内才引导`() {
        val now = 1_000_000L
        assertTrue(
            OfflineCutoutPrompt.shouldPrompt(
                modelDownloaded = false, mlKitMayRun = false,
                dismissedUntilMs = 0L, nowMs = now
            )
        )
        // 已下载不弹
        assertFalse(
            OfflineCutoutPrompt.shouldPrompt(
                modelDownloaded = true, mlKitMayRun = false,
                dismissedUntilMs = 0L, nowMs = now
            )
        )
        // ML Kit 可用（有 GMS 正常用户）不弹
        assertFalse(
            OfflineCutoutPrompt.shouldPrompt(
                modelDownloaded = false, mlKitMayRun = true,
                dismissedUntilMs = 0L, nowMs = now
            )
        )
        // 点过暂不、7 天冷却内不弹；过期后可再弹
        assertFalse(
            OfflineCutoutPrompt.shouldPrompt(
                modelDownloaded = false, mlKitMayRun = false,
                dismissedUntilMs = now + OfflineCutoutPrompt.DISMISS_COOLDOWN_MS,
                nowMs = now
            )
        )
        assertTrue(
            OfflineCutoutPrompt.shouldPrompt(
                modelDownloaded = false, mlKitMayRun = false,
                dismissedUntilMs = now - 1, nowMs = now
            )
        )
    }

    @Test
    fun `当前规格为真实轻量模型`() {
        val spec = CutoutModelSpec.current
        assertEquals(CutoutModelSpec.Tier.LITE, spec.tier)
        assertEquals(U2NetpModel.MODEL_FILE_NAME, spec.fileName)
        assertEquals(U2NetpModel.MODEL_SIZE_BYTES, spec.sizeBytes)
        assertEquals(U2NetpModel.MODEL_SHA256, spec.sha256)
        assertEquals(320, spec.inputSize)
        assertTrue(spec.downloadUrls.isNotEmpty())
    }

    @Test
    fun `算法版本已升到5`() {
        assertEquals(10, StickerKindCodec.CURRENT_ALGO_VER)
    }
}
