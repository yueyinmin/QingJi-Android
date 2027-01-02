package com.qingji.app.data.remote.ai

import com.qingji.app.data.local.entity.AiConfig
import kotlinx.coroutines.flow.Flow

/**
 * v1.6.0 多协议原生 Provider：协议判定不加 Room 列、旧配置零迁移，
 * 只按 provider 名与 Base URL 推断（纯函数，可单测）。
 *
 * 判定口径：
 * - 官方域名优先：api.anthropic.com → Anthropic Messages 原生协议；
 *   generativelanguage.googleapis.com → Gemini generateContent 原生协议。
 * - provider 名其次：anthropic / claude → Anthropic；gemini → Gemini。
 *   这样用户选了预设再把地址改成自建代理，仍按原生协议发。
 * - 其余一律 OpenAI 兼容：公益站/聚合站哪怕模型名叫 claude/gemini，
 *   只要 provider 是 custom、地址不是官方域名，就仍走 chat/completions，
 *   不把聚合站误判成原生协议。
 */
enum class AiProtocol { OPENAI_COMPATIBLE, ANTHROPIC, GEMINI }

object AiProtocolResolver {
    fun infer(provider: String, baseUrl: String): AiProtocol {
        val url = baseUrl.trim().lowercase()
        val name = provider.trim().lowercase()
        return when {
            "api.anthropic.com" in url -> AiProtocol.ANTHROPIC
            "generativelanguage.googleapis.com" in url -> AiProtocol.GEMINI
            name == "anthropic" || name == "claude" -> AiProtocol.ANTHROPIC
            name == "gemini" || name == "google-gemini" -> AiProtocol.GEMINI
            else -> AiProtocol.OPENAI_COMPATIBLE
        }
    }

    fun infer(config: AiConfig): AiProtocol = infer(config.provider, config.baseUrl)
}

/**
 * 按配置选协议的工厂。onHttpAttempt 透传给具体实现，
 * 真实 HTTP 计数口径与此前硬构造 OpenAiCompatibleProvider 时一致。
 */
object AiProviderFactory {
    fun create(
        config: AiConfig,
        onHttpAttempt: (suspend () -> Unit)? = null
    ): AiProvider = when (AiProtocolResolver.infer(config)) {
        AiProtocol.ANTHROPIC -> AnthropicProvider(onHttpAttempt = onHttpAttempt)
        AiProtocol.GEMINI -> GeminiProvider(onHttpAttempt = onHttpAttempt)
        AiProtocol.OPENAI_COMPATIBLE -> OpenAiCompatibleProvider(onHttpAttempt = onHttpAttempt)
    }

    /**
     * 路由型 Provider：同一实例服务全部配置（识别网关会在多个候选配置间切换、
     * 聊天热切模型只改激活 id），每次请求按 request.config 的协议分发。
     * 三个协议实现各保留一份实例，能力缓存不因每次新建而丢。
     * 在跑请求用的是它自己那份 config 快照，切换激活配置不影响它。
     */
    fun routing(onHttpAttempt: (suspend () -> Unit)? = null): AiProvider =
        RoutingAiProvider(onHttpAttempt)
}

private class RoutingAiProvider(
    private val onHttpAttempt: (suspend () -> Unit)?
) : AiProvider {
    private val openAi by lazy { OpenAiCompatibleProvider(onHttpAttempt = onHttpAttempt) }
    private val anthropic by lazy { AnthropicProvider(onHttpAttempt = onHttpAttempt) }
    private val gemini by lazy { GeminiProvider(onHttpAttempt = onHttpAttempt) }

    private fun delegate(config: AiConfig): AiProvider =
        when (AiProtocolResolver.infer(config)) {
            AiProtocol.ANTHROPIC -> anthropic
            AiProtocol.GEMINI -> gemini
            AiProtocol.OPENAI_COMPATIBLE -> openAi
        }

    override suspend fun generate(request: AiRequest): AiResponse =
        delegate(request.config).generate(request)

    override fun stream(request: AiRequest): Flow<AiStreamEvent> =
        delegate(request.config).stream(request)

    override suspend fun testConnection(config: AiConfig, key: String): ConnectionResult =
        delegate(config).testConnection(config, key)

    override suspend fun testVisionConnection(
        config: AiConfig,
        key: String,
        imageBase64: String,
        mime: String
    ): ConnectionResult = delegate(config).testVisionConnection(config, key, imageBase64, mime)

    override fun capabilities(config: AiConfig): AiProviderCapabilities =
        delegate(config).capabilities(config)
}
