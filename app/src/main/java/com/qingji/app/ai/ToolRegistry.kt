package com.qingji.app.ai

import com.qingji.app.data.remote.ai.AiToolDefinition
import org.json.JSONObject

/**
 * AI 工具注册表（v1.5.8 内部化）：工具名称、参数 schema、权限级别与
 * 执行器的单一声明源。新增工具只需实现 [AiTool] 并在这里 register，
 * 模型可见定义（[definitions]）与执行白名单都从这里出，不再有第二处
 * 手写工具清单。
 *
 * 纪律（行为与内部化前一致，不扩大 AI 写权限）：
 * - 只有 [ToolPermission.READ_ONLY] 工具会出现在 [definitions] 里
 *   暴露给模型；写工具即使被注册也不会被暴露、不会被 ToolExecutor
 *   执行，写入永远走候选卡/提案 + 用户确认。
 * - 注册即校验：名称格式、描述非空、schema 是合法 JSON 对象、
 *   权限与 readOnly 一致、重名直接报错（以前静默覆盖，装配写错
 *   会悄悄换掉一个工具，现在当场失败）。
 */
class ToolRegistry {
    private val tools = LinkedHashMap<String, AiTool>()

    fun register(tool: AiTool) {
        require(NAME_PATTERN.matches(tool.name)) {
            "工具名必须是小写字母开头的 snake_case：${tool.name}"
        }
        require(tool.description.isNotBlank()) { "工具描述不能为空：${tool.name}" }
        require(isJsonObject(tool.parametersJson)) {
            "工具参数 schema 必须是合法 JSON 对象：${tool.name}"
        }
        require(
            (tool.permission == ToolPermission.READ_ONLY) == tool.readOnly
        ) { "工具权限级别与 readOnly 不一致：${tool.name}" }
        require(tool.name !in tools) { "工具重名注册：${tool.name}" }
        tools[tool.name] = tool
    }

    fun find(name: String): AiTool? = tools[name]

    fun all(): List<AiTool> = tools.values.toList()

    /** 目录快照：全部已注册工具的名称/schema/权限，供审计与单测核对装配。 */
    fun catalog(): List<ToolCatalogEntry> = tools.values.map {
        ToolCatalogEntry(
            name = it.name,
            description = it.description,
            parametersJson = it.parametersJson,
            permission = it.permission
        )
    }

    /**
     * 暴露给模型的工具定义：只读工具（可再按本轮白名单过滤）。
     * @param allowedToolNames null = 不额外过滤；非 null 时只留名单内的。
     */
    fun definitions(allowedToolNames: Set<String>? = null): List<AiToolDefinition> =
        tools.values
            .filter { it.permission == ToolPermission.READ_ONLY }
            .filter { allowedToolNames == null || it.name in allowedToolNames }
            .map {
                AiToolDefinition(
                    name = it.name,
                    description = it.description,
                    parametersJson = it.parametersJson
                )
            }

    private fun isJsonObject(raw: String): Boolean = try {
        JSONObject(raw)
        true
    } catch (e: Exception) {
        false
    }

    private companion object {
        val NAME_PATTERN = Regex("[a-z][a-z0-9_]*")
    }
}
