package com.qingji.app.ai.model

import com.qingji.app.data.local.entity.AiConfig
import com.qingji.app.data.local.entity.effectiveVisionModel
import com.qingji.app.data.remote.ai.AiProviderCapabilities
import com.qingji.app.data.remote.ai.VisionCapabilityStatus

/**
 * QJ-HEALTH-AGENT-V6.0 · 配置 → 路由端点的映射（纯函数）。
 *
 * 为什么单独一个文件：`ModelGateway.kt` 保持零 Android / 零 Room 依赖，
 * 这层负责把现有的 `AiConfig`（多服务多行）翻译成可路由的端点。
 *
 * 重要：**能力只跟着实测结果走**。
 * `AiProviderCapabilities` 里的 `toolCalling` / `streaming` / `jsonSchema` 默认是 false，
 * 只有连接测试真的验证过才会变 true。因此本函数不会「猜」能力，
 * `verifiedAt = 0` 表示这份能力还没被验证过。
 */
object ModelEndpointMapper {

    /**
     * @param config 一行 AI 服务配置
     * @param capabilities 该配置的实测能力（来自 Provider 的连接测试缓存）
     * @param priority 排序权重，越小越优先
     * @param hasKey 是否已经填写 Key
     */
    fun from(
        config: AiConfig,
        capabilities: AiProviderCapabilities,
        priority: Int = 0,
        hasKey: Boolean = false
    ): ModelEndpoint = ModelEndpoint(
        configId = config.id,
        label = config.displayName.ifBlank { config.provider },
        provider = config.provider,
        baseUrl = config.baseUrl,
        textModel = config.textModel,
        visionModel = config.effectiveVisionModel(),
        // V6.1：enabled 只表达用户开关；「有没有 Key」由 hasKey 单独表达。
        // 之前把两者与在一起，导致用户打开开关但还没填 Key 时，
        // 路由报 ALL_DISABLED（「所有服务都关闭」）——原因说错了，用户去改开关也修不好。
        enabled = config.enabled,
        priority = priority,
        capabilities = ModelCapabilities(
            text = capabilities.chat,
            streaming = capabilities.streaming,
            toolCalling = capabilities.toolCalling,
            jsonOutput = capabilities.jsonSchema,
            // 只有明确 SUPPORTED 才算能看图；NOT_TESTED 一律不声明
            imageInput = capabilities.imageInput && capabilities.imageInputStatus == VisionCapabilityStatus.SUPPORTED,
            // V6.1：验证时间来自真实实测，不再恒为 0（恒 0 等于永远「未验证」）
            verifiedAt = capabilities.verifiedAt
        ),
        hasKey = hasKey,
        speechModel = config.speechModel
    )

    /** 视觉能力没测过时，明确告诉调用方「要先去测」，而不是静默降级。 */
    fun visionNeedsProbe(capabilities: AiProviderCapabilities): Boolean =
        capabilities.imageInputStatus == VisionCapabilityStatus.NOT_TESTED ||
            capabilities.imageInputStatus == VisionCapabilityStatus.NOT_CONFIGURED
}
