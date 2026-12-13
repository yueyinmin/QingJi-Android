package com.qingji.app.ai.agent

import com.qingji.app.ai.ToolExecutor
import com.qingji.app.ai.ToolRegistry
import com.qingji.app.ai.ToolRequest
import com.qingji.app.ai.ToolResult
import com.qingji.app.ai.event.AgentEvent
import com.qingji.app.data.local.entity.effectiveVisionModel
import com.qingji.app.data.remote.ai.AiContentPart
import com.qingji.app.data.remote.ai.AiError
import com.qingji.app.data.remote.ai.AiTokenBudget
import com.qingji.app.data.remote.ai.AiMessage
import com.qingji.app.data.remote.ai.AiProvider
import com.qingji.app.data.remote.ai.AiRequest
import com.qingji.app.data.remote.ai.AiResponse
import com.qingji.app.data.remote.ai.AiStreamEvent
import com.qingji.app.data.remote.ai.AiToolCall
import com.qingji.app.data.remote.ai.TokenUsage
import kotlinx.coroutines.flow.collect
import org.json.JSONObject

/**
 * C02 只读 Agent。
 *
 * 能力：
 * - ContextBuilder 最小化上下文
 * - 单轮/多轮 tool_call 循环
 * - 多工具按 callId 执行与回传
 * - 轮次/单轮工具数/总工具数上限
 * - callId 与参数指纹去重
 * - 只读白名单校验
 * - 取消透传
 *
 * 不实现写工具；模型要求写库时只能输出 SUGGESTION。
 */
class QingJiAgent(
    private val provider: AiProvider,
    private val registry: ToolRegistry,
    private val executor: ToolExecutor,
    private val contextBuilder: ContextBuilder = ContextBuilder(),
    private val responseParser: AgentResponseParser = AgentResponseParser(),
    /**
     * V6：真实执行事件回调。默认 no-op，保证既有调用方与测试不受影响。
     * 事件只由宿主（本类）发出，模型无法伪造。
     */
    private val onEvent: suspend (AgentEvent) -> Unit = {}
) {
    /**
     * 一次性生成。保留原有调用方与测试契约。
     *
     * V6.1：`onEvent` 改为**每次调用**传入，默认沿用构造时那份。
     * 这样事件回调是一个独立闭包，天然属于本次请求——不同请求的事件不可能互相串台。
     */
    suspend fun run(
        request: AgentRequest,
        onEvent: suspend (AgentEvent) -> Unit = this.onEvent
    ): AgentResult = runWith(request, onEvent) { aiRequest, _ -> provider.generate(aiRequest) }

    /**
     * 流式生成。工具调用轮次仍走 generate 语义（由 stream 事件拼装），
     * 最终 answer 片段通过 [onText] 回调给 UI，立即显示。
     */
    suspend fun runStreaming(
        request: AgentRequest,
        onEvent: suspend (AgentEvent) -> Unit = this.onEvent,
        onText: suspend (String) -> Unit
    ): AgentResult {
        // P1-2 截断重试：首轮已把半截答案流给 UI 时，重试轮不再往外流，
        // 否则界面上半截 + 全文拼接；最终结果会整段替换 pending 消息。
        // 首轮没流出可见文本（如工具参数被截断）时重试照常流式。
        var visibleEmitted = false
        val trackingOnText: suspend (String) -> Unit = { delta ->
            if (delta.isNotEmpty()) visibleEmitted = true
            onText(delta)
        }
        return runWith(request, onEvent) { aiRequest, isTruncationRetry ->
            if (isTruncationRetry && visibleEmitted) {
                streamOnce(aiRequest, {}, onEvent)
            } else {
                streamOnce(aiRequest, trackingOnText, onEvent)
            }
        }
    }

    private suspend fun streamOnce(
        request: AiRequest,
        onText: suspend (String) -> Unit,
        emit: suspend (AgentEvent) -> Unit = {}
    ): AiResponse {
        val filter = AnswerStreamFilter()
        val rawBuffer = StringBuilder()
        val calls = LinkedHashMap<String, AiToolCall>()
        var usage: TokenUsage? = null
        var finishReason: String? = null
        var streamError: AiError? = null
        var streamingNotified = false

        provider.stream(request).collect { event ->
            when (event) {
                is AiStreamEvent.TextDelta -> {
                    rawBuffer.append(event.text)
                    val visible = filter.accept(event.text)
                    if (visible.isNotEmpty()) {
                        // V6：只在第一段可见文本时通知一次，避免 UI 每帧刷新状态行
                        if (!streamingNotified) {
                            streamingNotified = true
                            emit(AgentEvent.Streaming)
                        }
                        onText(visible)
                    }
                }
                is AiStreamEvent.ToolCallStarted -> calls.putIfAbsent(
                    event.callId,
                    AiToolCall(event.callId, event.name, "")
                )
                is AiStreamEvent.ToolArgumentsDelta -> {
                    val previous = calls[event.callId]
                    val name = previous?.name.orEmpty()
                    calls[event.callId] = AiToolCall(
                        event.callId,
                        name,
                        (previous?.arguments.orEmpty()) + event.fragment
                    )
                }
                is AiStreamEvent.ToolCallCompleted -> Unit
                is AiStreamEvent.Completed -> {
                    usage = event.usage
                    finishReason = event.finishReason
                }
                is AiStreamEvent.Failed -> streamError = event.error
            }
        }

        streamError?.let { throw it }
        var raw = rawBuffer.toString()
        if (raw.isBlank()) raw = filter.finish()
        return AiResponse(
            content = raw,
            usage = usage,
            toolCalls = calls.values.toList(),
            // P1-2：透传上游 finish_reason（length = 截断，上层翻倍重试）；
            // 上游没给才按有无工具调用兜底，不再无条件伪造 stop/tool_calls。
            finishReason = finishReason ?: if (calls.isEmpty()) "stop" else "tool_calls"
        )
    }

    private suspend fun runWith(
        request: AgentRequest,
        emit: suspend (AgentEvent) -> Unit,
        generate: suspend (AiRequest, Boolean) -> AiResponse
    ): AgentResult {
        if (request.question.isBlank()) throw AiError.InvalidResponse("用户问题不能为空")

        val maxRounds = request.maxRounds.coerceAtLeast(1)
        val maxToolsPerRound = request.maxToolsPerRound.coerceAtLeast(1)
        val maxTotalTools = request.maxTotalTools.coerceAtLeast(1)

        val readonlyDefinitions = registry.all()
            .filter { it.readOnly }
            .filter { request.allowedToolNames == null || it.name in request.allowedToolNames }
            .map { com.qingji.app.data.remote.ai.AiToolDefinition(it.name, it.description, it.parametersJson) }
        // P1-1：本轮真正暴露给模型的工具集就是执行白名单。
        // 只过滤定义不够——模型仍可能幻觉/复述出未暴露的已注册只读工具名，
        // prepareCalls 与 ToolExecutor 两层都必须按这份名单校验后才执行。
        val allowedToolNames = readonlyDefinitions.map { it.name }.toSet()
        val initial = contextBuilder.build(request, readonlyDefinitions)
        val messages = initial.messages.toMutableList()
        val executions = mutableListOf<AgentToolExecution>()
        val warnings = mutableListOf<String>()
        val seenCallIds = HashSet<String>()
        val seenFingerprints = HashSet<String>()
        var totalTools = 0
        // 阶段 L：多轮工具调用会把用量分散在每次响应里，这里逐轮累加
        var totalUsage: TokenUsage? = null

        // V6：规划完成事件——用真实白名单与意图域，不是文案
        emit(
            AgentEvent.Planned(
                domains = request.intent?.domains?.map { it.name } ?: emptyList(),
                tools = readonlyDefinitions.map { it.name }
            )
        )

        for (round in 1..maxRounds) {
            val response = generateWithTruncationRetry(
                initial.copy(messages = messages.toList()),
                generate
            )
            val calls = response.toolCalls
            totalUsage = addUsage(totalUsage, response.usage)

            if (calls.isEmpty()) {
                val parsed = responseParser.parse(
                    response.content,
                    hasToolEvidence = executions.any { it.ok }
                )
                emit(AgentEvent.Completed(rounds = round, toolCount = executions.size))
                return AgentResult(
                    answer = parsed.answer,
                    conclusions = parsed.conclusions,
                    rounds = round,
                    toolExecutions = executions,
                    warnings = warnings + parsed.warnings,
                    usage = totalUsage,
                    providerId = request.config.id,
                    modelId = request.config.textModel,
                    taskType = request.taskType,
                    proposals = parsed.proposals
                )
            }

            if (calls.size > maxToolsPerRound) {
                throw AiError.InvalidResponse("单轮工具调用数 ${calls.size} 超过上限 $maxToolsPerRound")
            }
            totalTools += calls.size
            if (totalTools > maxTotalTools) {
                throw AiError.InvalidResponse("单任务工具调用总数超过上限 $maxTotalTools")
            }

            val prepared = prepareCalls(calls, round, seenCallIds, seenFingerprints, warnings, allowedToolNames)
            val accepted = prepared.filter { it.includeInProtocol }

            if (accepted.isNotEmpty()) {
                messages.add(AiMessage.assistantToolCalls(accepted.map { it.call }))

                accepted.filter { it.toolRequest != null }.forEach {
                    emit(AgentEvent.ToolStarted(it.call.name, it.call.id))
                }

                val executed = executor.execute(
                    accepted.mapNotNull { it.toolRequest },
                    allowedToolNames = allowedToolNames
                ).associateBy { it.callId }

                accepted.forEach { item ->
                    val result = item.errorResult ?: executed[item.call.id]
                        ?: ToolResult(
                            callId = item.call.id,
                            ok = false,
                            resultJson = "",
                            error = AiError.ToolArgument(item.call.name, "工具未返回结果")
                        )
                    if (item.toolRequest != null) {
                        emit(
                            AgentEvent.ToolCompleted(
                                name = item.call.name,
                                callId = item.call.id,
                                ok = result.ok,
                                durationMs = result.durationMs,
                                errorCode = result.error?.code
                            )
                        )
                    }
                    messages.add(AiMessage.toolResult(item.call.id, toolResultContent(item.call.name, result)))
                    executions.add(
                        AgentToolExecution(
                            callId = item.call.id,
                            name = item.call.name,
                            argumentsJson = item.call.arguments,
                            ok = result.ok,
                            errorCode = result.error?.code,
                            durationMs = result.durationMs,
                            warning = item.warning
                        )
                    )
                }
            } else {
                warnings.add("本轮工具调用全部无效，已要求模型改用可用工具或回答 UNKNOWN")
                messages.add(
                    AiMessage.user("上一轮工具调用全部无效。只能使用本轮白名单内的只读工具；业务写入由用户确认候选卡后执行，不要要求宿主直接写库，也不要输出无法写入的话术。")
                )
            }
        }

        throw AiError.InvalidResponse("Agent 达到最大交互轮数 $maxRounds，未生成最终答案")
    }

    /**
     * P1-2：finish_reason=length（思考耗尽预算、正文/工具参数被截断）时
     * 以翻倍上限重试一次（封顶 8192，glm-4v 钳 1024），与识别侧同口径；
     * 重试仍截断抛可行动错误（含「截断 / Token 上限」，能触发连续截断提醒），
     * 不再把截断 JSON 当正常答案降级成纯文本、让候选卡静默消失。
     * 非流式与流式共用：流式 finishReason 由 Provider 透传、streamOnce 不再伪造。
     */
    private suspend fun generateWithTruncationRetry(
        request: AiRequest,
        generate: suspend (AiRequest, Boolean) -> AiResponse
    ): AiResponse {
        val first = generate(request, false)
        if (first.finishReason != "length") return first
        val model = if (request.messages.any { message ->
                message.parts.any { it is AiContentPart.ImageBase64 }
            }
        ) {
            request.config.effectiveVisionModel()
        } else {
            request.config.textModel
        }
        val retry = generate(
            request.copy(
                maxTokens = AiTokenBudget.truncationRetryMaxTokens(request.maxTokens, model)
            ),
            true
        )
        if (retry.finishReason == "length") throw AiTokenBudget.truncationError()
        // 两次尝试的用量都真实花了额度，合并后交给上层逐轮累加。
        return retry.copy(usage = addUsage(first.usage, retry.usage))
    }

    /**
     * 阶段 L：两轮 Token 用量相加。
     * 任一字段缺失就保持 null —— 不把「上游没给」当 0 累加，
     * 否则会得出「明明没返回数据，总量却是 0」的假数字。
     */
    private fun addUsage(acc: TokenUsage?, next: TokenUsage?): TokenUsage? {
        if (next == null) return acc
        if (acc == null) return next
        fun sum(a: Int?, b: Int?): Int? = if (a == null || b == null) null else a + b
        return TokenUsage(
            promptTokens = sum(acc.promptTokens, next.promptTokens),
            completionTokens = sum(acc.completionTokens, next.completionTokens),
            totalTokens = sum(acc.totalTokens, next.totalTokens)
        )
    }

    private fun prepareCalls(
        calls: List<AiToolCall>,
        round: Int,
        seenCallIds: MutableSet<String>,
        seenFingerprints: MutableSet<String>,
        warnings: MutableList<String>,
        allowedToolNames: Set<String>
    ): List<PreparedCall> {
        val prepared = mutableListOf<PreparedCall>()

        calls.forEachIndexed { index, original ->
            val callId = original.id.takeIf { it.isNotBlank() } ?: "agent_r${round}_${index}"
            if (callId != original.id) {
                warnings.add("工具调用缺少 callId，已生成 $callId")
            }

            if (!seenCallIds.add(callId)) {
                warnings.add("重复 callId：$callId，已跳过")
                prepared.add(
                    PreparedCall(
                        call = original.copy(id = callId),
                        includeInProtocol = false,
                        warning = "重复 callId"
                    )
                )
                return@forEachIndexed
            }

            val fingerprint = "${original.name}|${canonicalArguments(original.arguments)}"
            if (!seenFingerprints.add(fingerprint)) {
                prepared.add(
                    PreparedCall(
                        call = original.copy(id = callId),
                        includeInProtocol = true,
                        errorResult = errorResult(
                            callId,
                            original.name,
                            AiError.ToolArgument(original.name, "重复参数指纹，未执行")
                        ),
                        warning = "重复参数指纹"
                    )
                )
                return@forEachIndexed
            }

            val tool = registry.find(original.name)
            if (tool == null) {
                prepared.add(
                    PreparedCall(
                        call = original.copy(id = callId),
                        includeInProtocol = true,
                        errorResult = errorResult(
                            callId,
                            original.name,
                            AiError.ToolArgument(original.name, "工具未注册")
                        ),
                        warning = "工具未注册"
                    )
                )
                return@forEachIndexed
            }

            if (!tool.readOnly) {
                prepared.add(
                    PreparedCall(
                        call = original.copy(id = callId),
                        includeInProtocol = true,
                        errorResult = errorResult(
                            callId,
                            original.name,
                            AiError.PermissionDenied(original.name)
                        ),
                        warning = "写入工具被拒绝"
                    )
                )
                return@forEachIndexed
            }

            // P1-1：已注册只读 ≠ 本轮可用。按意图过滤掉的工具即使被模型
            // 点名调用也必须拒绝，不能因为注册表里存在就执行。
            if (original.name !in allowedToolNames) {
                prepared.add(
                    PreparedCall(
                        call = original.copy(id = callId),
                        includeInProtocol = true,
                        errorResult = errorResult(
                            callId,
                            original.name,
                            AiError.PermissionDenied(original.name)
                        ),
                        warning = "工具不在本轮白名单：${original.name}"
                    )
                )
                return@forEachIndexed
            }

            prepared.add(
                PreparedCall(
                    call = original.copy(id = callId),
                    toolRequest = ToolRequest(callId, original.name, original.arguments)
                )
            )
        }

        return prepared
    }

    private fun canonicalArguments(arguments: String): String = try {
        JSONObject(arguments).toString()
    } catch (_: Exception) {
        arguments.trim()
    }

    private fun errorResult(callId: String, name: String, error: AiError) = ToolResult(
        callId = callId,
        ok = false,
        resultJson = "",
        error = error
    )

    private fun toolResultContent(toolName: String, result: ToolResult): String {
        if (!result.ok) {
            val error = result.error ?: AiError.Unknown("工具执行失败")
            return JSONObject()
                .put("tool", toolName)
                .put("callId", result.callId)
                .put("ok", false)
                .put("source", "UNKNOWN")
                .put(
                    "error",
                    JSONObject()
                        .put("code", error.code)
                        .put("message", error.message ?: error.code)
                        .put("toolName", toolName)
                        .put("callId", result.callId)
                        .put("retryable", error.retryable)
                )
                .toString()
        }

        return try {
            JSONObject(result.resultJson).put("callId", result.callId).toString()
        } catch (_: Exception) {
            JSONObject()
                .put("callId", result.callId)
                .put("ok", true)
                .put("source", "FACT")
                .put("raw", result.resultJson)
                .toString()
        }
    }

    private data class PreparedCall(
        val call: AiToolCall,
        val toolRequest: ToolRequest? = null,
        val errorResult: ToolResult? = null,
        val includeInProtocol: Boolean = true,
        val warning: String? = null
    )
}
