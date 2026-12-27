package com.qingji.app.ai

import com.qingji.app.data.remote.ai.AiError

/** Agent 发给本地工具的一次调用请求。 */
data class ToolRequest(
    val callId: String,
    val name: String,
    val argumentsJson: String
)

/** 工具执行结果，始终带 callId，避免并行结果串位。 */
data class ToolResult(
    val callId: String,
    val ok: Boolean,
    val resultJson: String,
    val error: AiError? = null,
    val durationMs: Long = 0
)

/**
 * 工具权限级别（v1.5.8 工具注册表内部化）。
 * - [READ_ONLY]：只读本地数据，可暴露给模型、由 ToolExecutor 执行。
 * - [WRITE_REQUIRES_CONFIRMATION]：会写数据。当前没有任何工具是这一级，
 *   也绝不允许它被暴露给模型或被执行器直接执行——写入永远走候选卡 /
 *   提案 + 用户确认（ProposalManager），注册表只是把这条边界显式化，
 *   新增写工具时必须先接确认链路，不能靠注册就获得写权限。
 */
enum class ToolPermission {
    READ_ONLY,
    WRITE_REQUIRES_CONFIRMATION
}

/** 注册表目录项：单一声明源的只读快照（名称/schema/权限），供审计与测试核对。 */
data class ToolCatalogEntry(
    val name: String,
    val description: String,
    val parametersJson: String,
    val permission: ToolPermission
)

/** 本地业务工具接口。只允许只读工具注册为可执行工具（见 [ToolPermission]）。 */
interface AiTool {
    val name: String
    val description: String
    val parametersJson: String
    val readOnly: Boolean

    /** 权限级别，默认由 [readOnly] 推导；显式声明时注册表会校验两者一致。 */
    val permission: ToolPermission
        get() = if (readOnly) ToolPermission.READ_ONLY
        else ToolPermission.WRITE_REQUIRES_CONFIRMATION

    suspend fun execute(argumentsJson: String): String
}
