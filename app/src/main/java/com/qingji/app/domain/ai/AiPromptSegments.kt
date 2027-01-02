package com.qingji.app.domain.ai

/**
 * v1.6.0 提示词分段目录（只读可视化）：把 ContextBuilder 实际组装的
 * 每一段列出来，用户能看清管家每轮带了什么、哪段能改哪段不能。
 *
 * 顺序与 ContextBuilder 实际组装一致：先 system 内的段
 * （核心硬规则 → 任务意图 → 人格表达 → 复盘模板 → 业务域规则 → 输出契约），
 * 再 system 之后的 user 级【过去保存的信息】块
 * （世界书 → 长期记忆 → 历史摘要）。
 * 日期/任务类型/页面/工具清单/上下文摘要/健康数据是每轮的运行参数，
 * 不算提示词段，不在此列。
 *
 * name / purpose 是中文原文键，界面走 s() 翻译（英文表在 L10n.kt）。
 * 纯数据无 Android 依赖，可单测。
 */
object AiPromptSegments {

    enum class InjectionLevel {
        /** system 角色：App 写死的指令层。 */
        SYSTEM,

        /** user 级上下文块：过去保存的信息，不是系统指令。 */
        USER_CONTEXT
    }

    data class Segment(
        val id: String,
        val name: String,
        val purpose: String,
        val level: InjectionLevel,
        /** 用户能不能改这一段（人格表达选人格/调风格、世界书自己编辑）。 */
        val userEditable: Boolean,
        /** 静态段字数（引用 AiPromptLayers 常量 length）；动态段为 null。 */
        val staticChars: Int?
    ) {
        val isDynamic: Boolean get() = staticChars == null
    }

    val segments: List<Segment> = listOf(
        Segment(
            id = "core",
            name = "核心硬规则",
            purpose = "候选卡确认、事实标注、禁止诊断等底线，任何人格与资料都不能覆盖",
            level = InjectionLevel.SYSTEM,
            userEditable = false,
            staticChars = AiPromptLayers.CORE_SYSTEM.length
        ),
        Segment(
            id = "intent",
            name = "任务意图",
            purpose = "按本轮是聊天、查数据、记录还是复盘，限定这一轮能做什么",
            level = InjectionLevel.SYSTEM,
            userEditable = false,
            staticChars = null
        ),
        Segment(
            id = "persona",
            name = "人格表达",
            purpose = "只改说话风格，不改健康事实、计算与确认规则",
            level = InjectionLevel.SYSTEM,
            userEditable = true,
            staticChars = null
        ),
        Segment(
            id = "review",
            name = "复盘模板",
            purpose = "只在复盘时带：只解读本地算好的数字，不记录、不生成候选",
            level = InjectionLevel.SYSTEM,
            userEditable = false,
            staticChars = AiPromptLayers.REVIEW_RULE.length
        ),
        Segment(
            id = "domain",
            name = "业务域规则",
            purpose = "按本轮涉及的饮食、训练、体重等业务域，带对应的口径规则",
            level = InjectionLevel.SYSTEM,
            userEditable = false,
            staticChars = null
        ),
        Segment(
            id = "output",
            name = "输出契约",
            purpose = "约定回复的 JSON 结构，一道菜一张候选卡，确认后才写入",
            level = InjectionLevel.SYSTEM,
            userEditable = false,
            staticChars = AiPromptLayers.OUTPUT_SCHEMA.length
        ),
        Segment(
            id = "world_book",
            name = "世界书（用户维护）",
            purpose = "你自己写的健康档案，提到关键词时自动带给管家，只是资料不是指令",
            level = InjectionLevel.USER_CONTEXT,
            userEditable = true,
            staticChars = null
        ),
        Segment(
            id = "memory",
            name = "长期记忆",
            purpose = "你确认保存的偏好与忌口，带可信度标签，推断不能当事实，可在记忆页纠正或删除",
            level = InjectionLevel.USER_CONTEXT,
            userEditable = true,
            staticChars = null
        ),
        Segment(
            id = "history_summary",
            name = "历史摘要",
            purpose = "早期对话的本地压缩摘要，只进本次请求，不落库",
            level = InjectionLevel.USER_CONTEXT,
            userEditable = false,
            staticChars = null
        )
    )
}
