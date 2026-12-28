package com.qingji.app.data.sticker

/**
 * 离线抠图模型规格（2026-12-28 工单 B：双档规格统一管理）。
 *
 * 现只有 [Tier.LITE] 一档真实可用：U2Netp d0 FP16 `.tflite`
 * （2,378,688 字节，SHA-256 见 [U2NetpModel.MODEL_SHA256]，
 * 2026-12-28 下载实测）。工单设想的 QUALITY 档（IS-Net / RMBG-1.4
 * 量化 `.tflite` 15–45MB）经核对不存在合格产物，不编造 URL/哈希：
 * - RMBG-1.4 权重为 BRIA 非商用许可，轻记 GPL-3.0 分发不能用；
 * - litert-community 的 IS-Net / BiRefNet-Lite `.tflite` 分别约
 *   176MB（GPU-only、无 CPU 回退）与 184MB（1024×1024 FP32），
 *   体积与 CPU 耗时都不适合按需下载的离线降级位。
 * 日后有真实量化产物时，在此新增 Tier 并填真实大小/哈希/镜像，
 * 熔断已按 versionCode+modelSha256 隔离，换档自动重置。
 */
data class CutoutModelSpec(
    val tier: Tier,
    val fileName: String,
    val sizeBytes: Long,
    val sha256: String,
    val inputSize: Int,
    val downloadUrls: List<String>
) {
    enum class Tier { LITE }

    /** 设置页/弹窗展示的约体积（MB，一位小数）。 */
    val sizeMbText: String get() = "%.1f".format(sizeBytes / 1_000_000.0)

    companion object {
        val LITE = CutoutModelSpec(
            tier = Tier.LITE,
            fileName = U2NetpModel.MODEL_FILE_NAME,
            sizeBytes = U2NetpModel.MODEL_SIZE_BYTES,
            sha256 = U2NetpModel.MODEL_SHA256,
            inputSize = U2NetpSegmenter.INPUT_SIZE,
            downloadUrls = U2NetpModel.DOWNLOAD_URLS
        )

        /** 当前生效档位（只有 LITE 真实可用，见类注释）。 */
        val current: CutoutModelSpec get() = LITE
    }
}
