package com.qingji.app.data.training.media

import com.qingji.app.data.local.TrainingSeed

/**
 * Workout Guide 302 条动作的三帧本地素材映射。
 *
 * 与旧版「按名字猜候选图」不同：这里 302 条都来自上游 manifest 的显式 slug，
 * 素材路径由 TrainingSeed 写死，属于本地权威素材，不再标「候选匹配待核图」。
 * 授权逐条保留：76 条 Everkinetic 首帧来源不泛化到全部动作。
 */
object ExerciseMediaMapping {

    const val REVIEW_UPSTREAM = "upstream_source_structurally_verified"

    data class ExerciseMedia(
        val slug: String,
        /** 相对 assets 的路径，例如 exercises/chest/bench-press/frame-1.svg */
        val assetPath: String,
        val attribution: String,
        val reviewStatus: String = REVIEW_UPSTREAM
    ) {
        /** 302 条 Workout Guide 是三帧 SVG；22 条 AI 生成 PNG 是单帧静态图。 */
        val isAnimated: Boolean get() = assetPath.contains("frame-1.svg", ignoreCase = true)

        /** 第 index 帧的本地 asset URI（1..3）；静态 PNG 永远只返回自身。 */
        fun frameUri(index: Int): String {
            val path = if (isAnimated) {
                assetPath.replace("frame-1.svg", "frame-" + index + ".svg", ignoreCase = true)
            } else assetPath
            return "file:///android_asset/" + path
        }
    }

    /** 1 → 2 → 3 → 2 循环，每帧 420ms。 */
    val PLAY_SEQUENCE = intArrayOf(1, 2, 3, 2)
    const val FRAME_DURATION_MS = 420L
    const val LOOP = true

    private val byUuid: Map<String, ExerciseMedia> = TrainingSeed.builtIns(0L).associate { seed ->
        seed.uuid to ExerciseMedia(
            slug = seed.slug,
            assetPath = seed.assetPath,
            attribution = seed.attribution
        )
    }

    val mappings: Map<String, ExerciseMedia> get() = byUuid

    /** 没有可靠素材的自建动作返回 null，界面走统一占位。 */
    fun forUuid(uuid: String): ExerciseMedia? = byUuid[uuid]

    /**
     * 预设项回退：映射表未命中时按实体自带的 assetPath 临时构造（如「记录有氧」预设
     * 复用的 302 条 SVG），不写库、不进 byUuid。
     */
    fun forEntity(uuid: String, assetPath: String): ExerciseMedia? =
        byUuid[uuid] ?: assetPath.takeIf { it.isNotBlank() }?.let {
            ExerciseMedia(slug = "", assetPath = it, attribution = "")
        }

    /** 上游素材不是按名字猜测的候选，所以没有「近似匹配待核对」清单。 */
    val requiresReviewUuids: Set<String> = emptySet()
}
