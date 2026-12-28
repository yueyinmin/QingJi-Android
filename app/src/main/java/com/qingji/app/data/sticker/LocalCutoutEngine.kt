package com.qingji.app.data.sticker

import android.graphics.RectF
import java.io.Closeable
import kotlin.math.exp

/**
 * 纯本地离线抠图推理引擎接口（W11，2026-12-28 mulin 定：
 * 先不动 GMS，ML Kit 主路原样保留；离线引擎换 LiteRT 做完）。
 *
 * 首版接 LiteRT 单阶段显著性分割模型（U2Netp d0，输入 320×320 RGB，
 * 输出 0..1 前景概率），预留可选 [bbox] 供日后接 EdgeSAM 框选精抠，
 * 调用方与降级链不用再改。实现必须不依赖 GMS、不联网。
 */
interface LocalCutoutEngine : Closeable {
    /** 运行时标识，写进子进程诊断标记（如 "litert:1.4.1"）。 */
    val runtimeVersion: String

    /** 模型输入边长（正方形）。 */
    val inputSize: Int

    /**
     * @param rgbNormalized 长度 inputSize*inputSize*3，已按 ImageNet
     *   均值/方差归一的 RGB 数据（与 U2NetpSegmenter.normalizeInput 对齐）
     * @param isNchw 数据是否为 CHW 排布；实现按模型张量排布自动转置
     * @param bbox 归一化可选目标框（0..1），单阶段模型忽略
     * @return 长度 inputSize*inputSize 的前景概率（0f..1f）
     */
    fun inferMask(
        rgbNormalized: FloatArray,
        isNchw: Boolean = true,
        bbox: RectF? = null
    ): FloatArray
}

/**
 * 张量排布与输出归一纯逻辑（无 Android 依赖，可直接单测）：
 * 模型期望 NHWC 而预处理产出 NCHW 时转置，排布对不上出全黑图；
 * 输出若是未过 sigmoid 的 logits 自动补做，已是概率不重复压。
 */
object CutoutTensorOps {

    /** CHW → HWC：[c][i] 摊成逐像素 RGB。 */
    fun chwToHwc(chw: FloatArray, plane: Int): FloatArray {
        require(plane > 0 && chw.size >= plane * 3) { "CHW 数据不完整 ${chw.size}" }
        val out = FloatArray(plane * 3)
        for (i in 0 until plane) {
            out[i * 3] = chw[i]
            out[i * 3 + 1] = chw[plane + i]
            out[i * 3 + 2] = chw[plane * 2 + i]
        }
        return out
    }

    /** HWC → CHW：逐像素 RGB 拆回三平面。 */
    fun hwcToChw(hwc: FloatArray, plane: Int): FloatArray {
        require(plane > 0 && hwc.size >= plane * 3) { "HWC 数据不完整 ${hwc.size}" }
        val out = FloatArray(plane * 3)
        for (c in 0 until 3) {
            for (i in 0 until plane) {
                out[c * plane + i] = hwc[i * 3 + c]
            }
        }
        return out
    }

    /**
     * 输出概率归一：任一值明显超出 [0,1]（< -0.05 或 > 1.05）判 logits，
     * 整幅补 sigmoid；已是概率原样返回（不重复压，避免掩码变灰）。
     * 返回新数组，不改入参。
     */
    fun sigmoidIfLogits(raw: FloatArray): FloatArray {
        var needSigmoid = false
        for (v in raw) {
            if (v < -0.05f || v > 1.05f) {
                needSigmoid = true
                break
            }
        }
        if (!needSigmoid) return raw.copyOf()
        return FloatArray(raw.size) { i ->
            1f / (1f + exp(-raw[i].coerceIn(-20f, 20f)))
        }
    }
}
