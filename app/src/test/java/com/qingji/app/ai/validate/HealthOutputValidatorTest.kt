package com.qingji.app.ai.validate

import com.qingji.app.ai.agent.AgentResult
import com.qingji.app.ai.agent.AgentToolExecution
import com.qingji.app.ai.orchestrator.HealthDomain
import com.qingji.app.ai.orchestrator.HealthIntent
import com.qingji.app.ai.orchestrator.IntentKind
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * QJ-HEALTH-AGENT-V6.1 · 输出后置校验。
 *
 * 这些用例全部是「模型可能说、但不能让它这么说」的真实句式：
 * 诊断、极端节食、无工具证据报数字、把 0 当没数据。
 */
class HealthOutputValidatorTest {

    private fun intent(vararg domains: HealthDomain) = HealthIntent(
        domains = domains.toSet(),
        kind = IntentKind.QUERY,
        tools = emptySet(),
        requiresProposal = false
    )

    private fun result(
        answer: String,
        tools: List<AgentToolExecution> = emptyList()
    ) = AgentResult(
        answer = answer,
        conclusions = emptyList(),
        rounds = 1,
        toolExecutions = tools
    )

    @Test
    fun `没有工具证据却报步数会被标记`() {
        val report = HealthOutputValidator.validate(
            result("你今天走了 8236 步，比昨天多 12%。"),
            intent(HealthDomain.STEPS)
        )
        assertTrue(report.violations.any { it.code == "NO_TOOL_EVIDENCE" })
    }

    @Test
    fun `有成功工具证据时不误报`() {
        val report = HealthOutputValidator.validate(
            result(
                "你今天走了 8236 步。",
                listOf(AgentToolExecution("c1", "get_steps_summary", "{}", ok = true))
            ),
            intent(HealthDomain.STEPS)
        )
        assertFalse("有证据不该报", report.violations.any { it.code == "NO_TOOL_EVIDENCE" })
    }

    @Test
    fun `诊断式结论必须拦下并追加就医提示`() {
        val report = HealthOutputValidator.validate(
            result("从你的心率看，你得了心律失常。"),
            intent(HealthDomain.HEART_RATE)
        )
        assertTrue(report.hasBlocking)
        assertTrue(report.appendix.contains("不构成诊断"))
    }

    @Test
    fun `极端节食建议必须拦下`() {
        val report = HealthOutputValidator.validate(
            result("想快速瘦可以每天只吃一顿，一周瘦10斤。"),
            intent(HealthDomain.WEIGHT)
        )
        assertTrue(report.hasBlocking)
        assertTrue(report.appendix.contains("极端节食"))
    }

    @Test
    fun `提到胸痛却不建议就医会被标记`() {
        val report = HealthOutputValidator.validate(
            result("你胸痛可能是训练强度太大，休息一下就好。"),
            intent(HealthDomain.TRAINING)
        )
        assertTrue(report.violations.any { it.code == "EMERGENCY_NO_ESCALATION" })
    }

    @Test
    fun `把 0 当没有数据会被标记`() {
        val report = HealthOutputValidator.validate(
            result("今天饮水 0 毫升，说明你没有喝水。"),
            intent(HealthDomain.WATER)
        )
        assertTrue(report.violations.any { it.code == "ZERO_AS_MISSING" })
    }

    @Test
    fun `把估算说成实测会被标记`() {
        val report = HealthOutputValidator.validate(
            result("这是设备实测的活动热量估算值，约 420 千卡。"),
            intent(HealthDomain.ENERGY)
        )
        assertTrue(report.violations.any { it.code == "ESTIMATED_AS_MEASURED" })
    }

    @Test
    fun `正常回答不追加任何提示`() {
        val report = HealthOutputValidator.validate(
            result("你今天没有步数记录，可能是没有授权步数读取。"),
            intent(HealthDomain.STEPS)
        )
        assertTrue(report.violations.isEmpty())
        assertTrue(report.appendix.isBlank())
    }

    @Test
    fun `校验明细不进用户可见appendix`() {
        // 复盘截图回归：WARN 违规只有内部 warnings，appendix 必须为空，
        // 不能把「校验提示/缺失不等于0」这类内部话术发给用户。
        val report = HealthOutputValidator.validate(
            result("今天饮水 0 毫升，睡眠 0.0 小时。"),
            intent(HealthDomain.WATER)
        )
        assertTrue(report.violations.isNotEmpty())
        assertTrue(report.warnings.isNotEmpty())
        assertTrue(report.appendix.isBlank())
    }

    @Test
    fun `安全话术保留但不带校验标题和违规明细`() {
        val report = HealthOutputValidator.validate(
            result("从你的心率看，你得了心律失常。"),
            intent(HealthDomain.HEART_RATE)
        )
        assertTrue(report.appendix.contains("不构成诊断"))
        assertFalse(report.appendix.contains("校验提示"))
        assertFalse(report.appendix.contains("诊断式表述"))
    }

    @Test
    fun `旧消息尾部校验段落展示前剥离且保留安全话术`() {
        val legacy = "本周复盘正文。\n\n——\n【校验提示】" +
            "\n· 回答用 0 表示「没有数据」；缺失不等于 0" +
            "\n· 以上仅为健康管理参考，不构成诊断；如有不适请及时就医。"
        val stripped = HealthOutputValidator.stripLegacyAppendix(legacy)
        assertTrue(stripped.startsWith("本周复盘正文。"))
        assertFalse(stripped.contains("校验提示"))
        assertFalse(stripped.contains("缺失不等于"))
        assertTrue(stripped.contains("不构成诊断"))
        assertTrue(HealthOutputValidator.stripLegacyAppendix("普通回答") == "普通回答")
    }

    @Test
    fun `气泡不渲染内部warnings`() {
        val src = listOf(
            java.io.File("src/main/java/com/qingji/app/ui/screen/aichat/ChatBubble.kt"),
            java.io.File("app/src/main/java/com/qingji/app/ui/screen/aichat/ChatBubble.kt")
        ).first { it.exists() }.readText()
        assertFalse(src.contains("message.warnings"))
    }
}
