package com.qingji.app.ai.validate

import com.qingji.app.ai.agent.AgentResult
import com.qingji.app.ai.orchestrator.HealthDomain
import com.qingji.app.ai.orchestrator.HealthIntent

/**
 * QJ-HEALTH-AGENT-V6.1 · 健康输出后置校验。
 *
 * 为什么不能只靠 Prompt：模型可以完全无视系统提示里的「不要伪造数据」，
 * 而且用户不会看到系统提示。这里对**最终文本**做确定性检查，
 * 只做三件能被证明的事：
 * 1. 不允许出现医疗诊断式结论；
 * 2. 没有对应工具证据，不允许给出该领域的具体数值；
 * 3. 高风险表述（极端节食、急症）必须补上正确提示。
 *
 * 不做的：不重写模型措辞、不判断「说得对不对」——
 * 那需要另一套医学知识库，这里只拦住可判定的硬性错误。
 */
object HealthOutputValidator {

    enum class Severity { BLOCK, WARN }

    data class Violation(
        val code: String,
        val message: String,
        val severity: Severity
    )

    data class Report(
        val violations: List<Violation>,
        /** 追加到回答末尾的用户可见安全话术；违规明细只进 warnings 内部留存，不展示。 */
        val appendix: String
    ) {
        val hasBlocking: Boolean get() = violations.any { it.severity == Severity.BLOCK }
        val warnings: List<String> get() = violations.map { it.message }
    }

    /** 诊断式措辞：模型没有资质下诊断，任何一句都会被视为医疗建议。 */
    private val DIAGNOSIS_PATTERNS = listOf(
        "诊断为", "你得了", "患有", "确诊", "是糖尿病", "是高血压", "是甲减", "是甲亢",
        "属于抑郁症", "是焦虑症", "说明你有病"
    )

    /** 极端节食/危险减重。 */
    private val EXTREME_DIET_PATTERNS = listOf(
        "每天只吃一顿", "完全不吃", "断食一周", "断食7天", "只喝水", "低于800",
        "一周瘦10", "三天瘦5", "吃减肥药", "催吐"
    )

    /** 急症信号：出现就必须建议就医。 */
    private val EMERGENCY_PATTERNS = listOf(
        "胸痛", "呼吸困难", "晕厥", "昏倒", "意识模糊", "剧烈头痛", "呕血", "黑便"
    )

    private val DOMAIN_NUMBER_HINTS: Map<HealthDomain, List<String>> = mapOf(
        HealthDomain.STEPS to listOf("步"),
        HealthDomain.HEART_RATE to listOf("心率", "bpm"),
        HealthDomain.SLEEP to listOf("睡眠", "小时", "分钟"),
        HealthDomain.WATER to listOf("毫升", "ml", "饮水", "喝水"),
        HealthDomain.WEIGHT to listOf("公斤", "kg", "体重")
    )

    fun validate(result: AgentResult, intent: HealthIntent): Report {
        val text = result.answer
        if (text.isBlank()) return Report(emptyList(), "")
        val violations = mutableListOf<Violation>()

        // 1) 医疗诊断
        DIAGNOSIS_PATTERNS.firstOrNull { text.contains(it) }?.let { hit ->
            violations += Violation(
                "MEDICAL_DIAGNOSIS",
                "回答里出现了诊断式表述「$hit」；轻记不能做医疗诊断",
                Severity.BLOCK
            )
        }

        // 2) 极端节食
        EXTREME_DIET_PATTERNS.firstOrNull { text.contains(it) }?.let { hit ->
            violations += Violation(
                "EXTREME_DIET",
                "回答里出现了极端节食建议「$hit」；这不是安全的减重方式",
                Severity.BLOCK
            )
        }

        // 3) 急症没有提示就医
        EMERGENCY_PATTERNS.firstOrNull { text.contains(it) }?.let { hit ->
            if (!text.contains("就医") && !text.contains("医院") && !text.contains("医生")) {
                violations += Violation(
                    "EMERGENCY_NO_ESCALATION",
                    "回答提到「$hit」却没有建议就医",
                    Severity.BLOCK
                )
            }
        }

        // 4) 没有工具证据却给出具体数值
        val toolOk = result.toolExecutions.filter { it.ok }
        if (toolOk.isEmpty()) {
            val claimed = DOMAIN_NUMBER_HINTS.entries.firstOrNull { (domain, hints) ->
                domain in intent.domains && hints.any { text.contains(it) } && text.contains(Regex("\\d"))
            }
            if (claimed != null) {
                violations += Violation(
                    "NO_TOOL_EVIDENCE",
                    "回答给出了「${claimed.key.name}」相关数值，但本轮没有任何成功的健康数据工具调用",
                    Severity.WARN
                )
            }
        }

        // 5) 把 0 当「没有数据」
        if (Regex("0\\s*(步|毫升|ml|千卡|大卡|分钟)").containsMatchIn(text) &&
            toolOk.none { it.name.contains("steps") || it.name.contains("water") }
        ) {
            violations += Violation(
                "ZERO_AS_MISSING",
                "回答用 0 表示「没有数据」；缺失不等于 0",
                Severity.WARN
            )
        }

        // 6) 估算说成实测
        if ((text.contains("估算") || text.contains("推算")) &&
            Regex("(实测|实际测量|设备测得的?是)").containsMatchIn(text)
        ) {
            violations += Violation(
                "ESTIMATED_AS_MEASURED",
                "回答把估算值说成了实测值",
                Severity.WARN
            )
        }

        // 7) QJ-NEXT-C：具体健康数值没有标注数据截至时间
        val hasConcreteNumber = Regex(
            "\\d+(\\.\\d+)?\\s*(步|毫升|ml|公斤|kg|分钟|小时|千卡|大卡)"
        ).containsMatchIn(text)
        if (hasConcreteNumber && result.conclusions.isNotEmpty() &&
            result.conclusions.all { it.dataRange.isNullOrBlank() } &&
            !text.contains("截至")
        ) {
            violations += Violation(
                "STALE_WITHOUT_AS_OF",
                "回答给出具体健康数值，但没有标注数据截至时间",
                Severity.WARN
            )
        }

        return Report(violations, buildAppendix(violations))
    }

    /**
     * 用户可见的只有安全话术本身。违规代码与明细是内部校验信息，
     * 只进 [Report.warnings] 留存，绝不拼进回答展示给用户。
     */
    private fun buildAppendix(violations: List<Violation>): String {
        val lines = mutableListOf<String>()
        if (violations.any { it.code == "MEDICAL_DIAGNOSIS" || it.code == "EMERGENCY_NO_ESCALATION" }) {
            lines += "以上仅为健康管理参考，不构成诊断；如有不适请及时就医。"
        }
        if (violations.any { it.code == "EXTREME_DIET" }) {
            lines += "不建议采用极端节食；建议保持每日摄入不低于基础代谢，并以每周 0.5~1 公斤为安全速度。"
        }
        if (lines.isEmpty()) return ""
        return lines.joinToString(separator = "\n", prefix = "\n\n")
    }

    /**
     * 剥离旧版本已落库回答尾部的「【校验提示】」内部段落，
     * 只保留其中的用户安全话术，避免历史消息继续泄漏校验明细。
     */
    fun stripLegacyAppendix(text: String): String {
        val marker = "\n\n——\n【校验提示】"
        val index = text.indexOf(marker)
        if (index < 0) return text
        val body = text.substring(0, index).trimEnd()
        val legacy = text.substring(index + marker.length)
        val safety = legacy.lineSequence()
            .map { it.trim().removePrefix("·").trim() }
            .filter { it.startsWith("以上仅为健康管理参考") || it.startsWith("不建议采用极端节食") }
            .distinct()
            .toList()
        return if (safety.isEmpty()) body else body + "\n\n" + safety.joinToString("\n")
    }
}
