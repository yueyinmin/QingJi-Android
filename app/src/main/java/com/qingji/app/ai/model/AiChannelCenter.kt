package com.qingji.app.ai.model

import com.qingji.app.data.local.entity.AiConfig

/**
 * v1.6.0 多 provider 渠道中心地基。
 *
 * 现有存储不变：配置行在 Room、Key 按 configId 加密存、激活 id 在 DataStore，
 * 旧配置零迁移。渠道中心只做三件事：
 * 1. 按服务商把多个模型配置分组展示；
 * 2. 同一渠道填一次 Key，同步到同渠道其它模型配置（自定义渠道只认同一 Base URL，
 *    不同公益站不会串 Key）；
 * 3. 把启用、Key、当前使用、冷却状态汇成一处可见状态。
 * 备用切换仍走 ModelGateway，切换结果由调用方明示，不在这里静默改激活服务。
 */
data class AiChannelGroup(
    val channelKey: String,
    val provider: String,
    val configs: List<AiConfig>,
    val keyConfiguredCount: Int,
    val enabledCount: Int,
    val hasActive: Boolean,
    val coolingDownCount: Int
) {
    val modelNames: List<String>
        get() = configs.flatMap { listOf(it.textModel, it.visionModel, it.speechModel) }
            .map { it.trim() }.filter { it.isNotBlank() }.distinct()
    val allKeyConfigured: Boolean get() = configs.isNotEmpty() && keyConfiguredCount == configs.size
}

object AiChannelCenter {
    /** 渠道身份：预设服务商按 provider，自定义按规范化 Base URL 防串 Key。 */
    fun channelKey(config: AiConfig): String {
        val provider = config.provider.trim().lowercase().ifBlank { "custom" }
        return if (provider == "custom") {
            "custom:" + normalizeBaseUrl(config.baseUrl)
        } else {
            provider
        }
    }

    fun sameChannel(a: AiConfig, b: AiConfig): Boolean = channelKey(a) == channelKey(b)

    /** 保存新 Key 时需要同步的其它配置 id（不含自己）。 */
    fun keySyncTargetIds(saved: AiConfig, all: List<AiConfig>): List<Int> =
        all.filter { it.id > 0 && it.id != saved.id && sameChannel(saved, it) }.map { it.id }

    fun groups(
        configs: List<AiConfig>,
        hasKey: (Int) -> Boolean,
        activeId: Int,
        isCoolingDown: (Int) -> Boolean = { false }
    ): List<AiChannelGroup> = configs
        .filter { it.id > 0 }
        .groupBy { channelKey(it) }
        .map { (key, list) ->
            AiChannelGroup(
                channelKey = key,
                provider = list.first().provider,
                configs = list.sortedBy { it.id },
                keyConfiguredCount = list.count { hasKey(it.id) },
                enabledCount = list.count { it.enabled },
                hasActive = list.any { it.id == activeId },
                coolingDownCount = list.count { isCoolingDown(it.id) }
            )
        }
        .sortedWith(compareByDescending<AiChannelGroup> { it.hasActive }.thenBy { it.provider })

    private fun normalizeBaseUrl(url: String): String =
        url.trim().lowercase().trimEnd('/')
}
