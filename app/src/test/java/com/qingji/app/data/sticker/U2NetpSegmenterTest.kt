package com.qingji.app.data.sticker

import android.app.Service
import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** U2Netp 纯逻辑：预处理归一化、输出拉伸、前景占比门、模型常量。 */
@RunWith(RobolectricTestRunner::class)
class U2NetpSegmenterTest {

    @Test
    fun `预处理按最大值归一并标准化`() {
        val size = U2NetpSegmenter.INPUT_SIZE
        val pixels = IntArray(size * size) { Color.rgb(255, 128, 0) }
        val input = U2NetpSegmenter.normalizeInput(pixels)
        assertEquals(size * size * 3, input.size)
        // R: (255/255 - 0.485) / 0.229
        assertEquals((1f - 0.485f) / 0.229f, input[0], 0.001f)
        // G: (128/255 - 0.456) / 0.224
        assertEquals((128f / 255f - 0.456f) / 0.224f, input[size * size], 0.001f)
        // B: (0 - 0.406) / 0.225
        assertEquals((0f - 0.406f) / 0.225f, input[size * size * 2], 0.001f)
    }

    @Test
    fun `预处理直出NHWC与NCHW逐像素等价`() {
        // 提速：预处理直出 NHWC 省子进程转置，数值必须与旧
        // NCHW 版逐像素一致，只是排布不同
        val size = U2NetpSegmenter.INPUT_SIZE
        val pixels = IntArray(size * size) { i ->
            Color.rgb(i % 256, (i / 256) % 256, (i * 7) % 256)
        }
        val chw = U2NetpSegmenter.normalizeInput(pixels)
        val hwc = U2NetpSegmenter.normalizeInputHwc(pixels)
        assertEquals(chw.size, hwc.size)
        val plane = size * size
        for (i in intArrayOf(0, 1, 12345, plane - 1)) {
            assertEquals(chw[i], hwc[i * 3], 0.0001f)
            assertEquals(chw[plane + i], hwc[i * 3 + 1], 0.0001f)
            assertEquals(chw[plane * 2 + i], hwc[i * 3 + 2], 0.0001f)
        }
    }

    @Test
    fun `输出固定阈值软截断不做min-max拉伸`() {
        val alpha = U2NetpSegmenter.alphaFromOutput(floatArrayOf(0.2f, 0.6f, 1.0f))
        assertEquals(0, alpha[0])
        // (0.6-0.20)/0.52*255 ≈ 196；固定阈值不随全图极值漂移
        assertEquals(196, alpha[1])
        assertEquals(255, alpha[2])
    }

    @Test
    fun `输出全低无主体不被拉伸成前景`() {
        // 旧 min-max 会把 0.1~0.2 的背景雾拉满；固定阈值下全透明
        val alpha = U2NetpSegmenter.alphaFromOutput(FloatArray(16) { 0.1f + it * 0.005f })
        assertTrue(alpha.all { it == 0 })
        val flat = U2NetpSegmenter.alphaFromOutput(FloatArray(16) { 0.5f })
        assertTrue(flat.all { it == 147 })
    }

    @Test
    fun `低对比碗边被救回且全低仍全透明`() {
        // 白碗沿概率约 0.25：旧下限 0.30 压成 0，新下限 0.20 救回
        val rim = U2NetpSegmenter.alphaFromOutput(floatArrayOf(0.25f))
        assertTrue(rim[0] > 0)
        // 全图 0.10..0.18 无主体：仍全 0，不恢复 min-max 拉雾
        val fog = U2NetpSegmenter.alphaFromOutput(
            FloatArray(16) { 0.10f + it * (0.08f / 15f) }
        )
        assertTrue(fog.all { it == 0 })
    }

    @Test
    fun `滞后双阈值保留连通低概率碗沿`() {
        // 24x24：强种子块 0.35，右侧紧邻弱区 0.16（白碗沿概率）
        val w = 24
        val raw = FloatArray(w * w) { 0.05f }
        for (y in 4..17) for (x in 4..17) raw[y * w + x] = 0.35f
        for (y in 4..17) for (x in 18..19) raw[y * w + x] = 0.16f
        val alpha = U2NetpSegmenter.alphaFromOutputHysteresis(raw, w, w)
        assertTrue(alpha[10 * w + 10] > 0)
        // 单段截断下 0.16 会被压成 0，连通弱区被保留
        assertTrue(alpha[10 * w + 18] > 0)
        assertEquals(0, alpha[0])
    }

    @Test
    fun `滞后双阈值丢弃孤立低概率桌布块`() {
        val w = 24
        val raw = FloatArray(w * w) { 0.05f }
        for (y in 4..17) for (x in 4..13) raw[y * w + x] = 0.35f
        // 与种子隔一列背景的孤立弱块（浅色桌布），不连通种子
        for (y in 4..17) for (x in 16..19) raw[y * w + x] = 0.16f
        val alpha = U2NetpSegmenter.alphaFromOutputHysteresis(raw, w, w)
        assertTrue(alpha[10 * w + 8] > 0)
        assertEquals(0, alpha[10 * w + 17])
    }

    @Test
    fun `滞后双阈值无种子全零且大面积连通回退`() {
        // 全图低于种子 0.30：无主体，全 0 不拉雾
        val fog = U2NetpSegmenter.alphaFromOutputHysteresis(
            FloatArray(16 * 16) { 0.29f }, 16, 16
        )
        assertTrue(fog.all { it == 0 })
        // 大面积 0.15 连通种子：扩张超 35% 安全闸，回退单段截断
        val w = 40
        val raw = FloatArray(w * w) { 0.05f }
        for (y in 10..29) for (x in 10..29) raw[y * w + x] = 0.15f
        for (y in 15..24) for (x in 15..24) raw[y * w + x] = 0.9f
        val alpha = U2NetpSegmenter.alphaFromOutputHysteresis(raw, w, w)
        assertTrue(alpha.contentEquals(U2NetpSegmenter.alphaFromOutput(raw)))
        assertEquals(0, alpha[12 * w + 12])
    }

    @Test
    fun `闭运算桥接一像素断裂`() {
        // 9x9：两块 3x3 前景中间隔 1 列，闭运算后断口被桥接
        val alpha = IntArray(81) { i ->
            val x = i % 9; val y = i / 9
            if (y in 3..5 && (x in 1..2 || x in 4..5)) 255 else 0
        }
        val closed = U2NetpSegmenter.morphologicalClose(alpha, 9, 9, radius = 1)
        assertEquals(255, closed[4 * 9 + 3])
        // 全前景铺满时安全闸回退原图，不扩张
        val full = IntArray(25) { 255 }
        assertTrue(
            U2NetpSegmenter.morphologicalClose(full, 5, 5, radius = 1)
                .contentEquals(full)
        )
    }

    @Test
    fun `前景占比门拦全空与全满`() {
        assertFalse(U2NetpSegmenter.foregroundRatioOk(IntArray(100) { 0 }))
        assertFalse(U2NetpSegmenter.foregroundRatioOk(IntArray(100) { 255 }))
        val half = IntArray(100) { if (it < 50) 255 else 0 }
        assertTrue(U2NetpSegmenter.foregroundRatioOk(half))
    }

    @Test
    fun `模型常量与LiteRT文件一致`() {
        // W11：U2Netp d0 FP16 .tflite，2026-12-28 下载实测大小/哈希
        assertEquals("u2netp_d0_320_fp16.tflite", U2NetpModel.MODEL_FILE_NAME)
        assertEquals(2_378_688L, U2NetpModel.MODEL_SIZE_BYTES)
        assertEquals(
            "357bd5214d6725efd88dc1578de5308f8a80c6df63ac3f35c2021e955f4a4bc5",
            U2NetpModel.MODEL_SHA256
        )
        assertTrue(U2NetpModel.DOWNLOAD_URLS.size >= 2)
        assertTrue(U2NetpModel.DOWNLOAD_URLS.all { it.endsWith(".tflite") })
        assertEquals("litert:1.4.1", LiteRtCutoutEngine.RUNTIME_VERSION)
    }

    @Test
    fun `CHW转HWC逐像素对齐`() {
        // plane=2：R=[1,2] G=[3,4] B=[5,6] → 像素0=(1,3,5) 像素1=(2,4,6)
        val hwc = CutoutTensorOps.chwToHwc(floatArrayOf(1f, 2f, 3f, 4f, 5f, 6f), plane = 2)
        assertTrue(hwc.contentEquals(floatArrayOf(1f, 3f, 5f, 2f, 4f, 6f)))
        val back = CutoutTensorOps.hwcToChw(hwc, plane = 2)
        assertTrue(back.contentEquals(floatArrayOf(1f, 2f, 3f, 4f, 5f, 6f)))
    }

    @Test
    fun `logits输出自动sigmoid概率不重复压`() {
        val logits = CutoutTensorOps.sigmoidIfLogits(floatArrayOf(-20f, 0f, 20f))
        assertEquals(0f, logits[0], 0.001f)
        assertEquals(0.5f, logits[1], 0.001f)
        assertEquals(1f, logits[2], 0.001f)
        val probs = floatArrayOf(0.1f, 0.9f)
        assertTrue(CutoutTensorOps.sigmoidIfLogits(probs).contentEquals(probs))
    }

    @Test
    fun `Native崩溃残留标记短窗口判定`() {
        val now = 1_000_000_000_000L
        assertTrue(U2NetpSegmenter.crashBreakerActive(now - 10_000, now))
        assertFalse(U2NetpSegmenter.crashBreakerActive(now - 60_000, now))
        assertFalse(U2NetpSegmenter.crashBreakerActive(0, now))
    }

    @Test
    fun `U2单次超时不冷却连续两次才短退避`() {
        // 超时与 Native 崩溃拆分：单次超时不写持久熔断、不冷却，
        // 同餐其余菜照常试；连续 >=2 次才内存短退避 30 秒
        assertEquals(0L, U2NetpSegmenter.timeoutCooldownMs(0))
        assertEquals(0L, U2NetpSegmenter.timeoutCooldownMs(1))
        assertEquals(30_000L, U2NetpSegmenter.timeoutCooldownMs(2))
        assertEquals(30_000L, U2NetpSegmenter.timeoutCooldownMs(5))
    }

    @Test
    fun `推理服务是独立Service供子进程隔离`() {
        // Manifest 里 U2NetpService 声明 android:process=":u2netp"，
        // Native 崩溃只死子进程；这里锁住服务类存在且确为 Service。
        assertTrue(Service::class.java.isAssignableFrom(U2NetpService::class.java))
        assertEquals(1, U2NetpSegmenter.MSG_INFER)
    }
}
