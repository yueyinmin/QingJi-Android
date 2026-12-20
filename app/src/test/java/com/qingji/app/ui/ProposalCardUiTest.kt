package com.qingji.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * QJ-HEALTH-AGENT-V6.1 · 提案卡接线回归（静态）。
 *
 * 这组用例锁的是「改坏会静默失效」的接线点：
 * 1. 健康目标 / 训练计划提案必须有专用卡，不能回落到通用计划卡；
 * 2. 提案 id 必须由助手消息 id 派生，否则提案落库了但卡片挂不到消息上，
 *    用户看不到确认按钮——功能看着「跑通」，闭环其实是断的。
 */
class ProposalCardUiTest {

    private fun sourceOf(relative: String): String {
        var dir = File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: return ""
        }
        return ""
    }

    private val renderer by lazy { sourceOf("app/src/main/java/com/qingji/app/ui/screen/aichat/RichMessageRenderer.kt") }
    private val viewModel by lazy { sourceOf("app/src/main/java/com/qingji/app/ui/viewmodel/AiChatViewModel.kt") }
    private val goalCard by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/screen/aichat/proposal/HealthGoalUpdateCard.kt")
    }
    private val planCard by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/screen/aichat/proposal/TrainingPlanUpdateCard.kt")
    }

    @Test
    fun `渲染器按提案类型分流且保留原计划卡`() {
        assertTrue(renderer.contains("HealthGoalUpdateBuilder.TYPE -> HealthGoalUpdateCard("))
        assertTrue(renderer.contains("TrainingPlanUpdateBuilder.TYPE -> TrainingPlanUpdateCard("))
        assertTrue(renderer.contains("else -> PlanProposalCard("))
    }

    @Test
    fun `提案 id 由消息 id 派生`() {
        assertTrue(viewModel.contains("val proposalId = AiChatUiState.proposalIdOf(assistantMessageId)"))
        // 旧实现用 "goal-" / "planu-" 前缀，卡片永远挂不到消息上。
        assertFalse(viewModel.contains("\"goal-\$assistantMessageId\""))
        assertFalse(viewModel.contains("\"planu-\$assistantMessageId\""))
        // 已存在提案时不重复生成第二张卡
        assertTrue(viewModel.contains("manager.allProposals().any { it.id == proposalId }"))
    }

    @Test
    fun `健康目标卡展示修改前后并给出保持不变字段`() {
        assertTrue(goalCard.contains("操作前") || goalCard.contains("→"))
        assertTrue(goalCard.contains("InfoLine(s(\"保持不变\")"))
        assertTrue(goalCard.contains("InfoLine(s(\"依据\"), proposal.reason)"))
        assertTrue(goalCard.contains("\"确认修改\""))
        assertTrue(goalCard.contains("ProposalUiRules.canDecide(proposal.status)"))
        // 不越权：卡片自己不写库、不看目标表
        assertFalse(goalCard.contains("casUpdateHealthGoals"))
        assertFalse(goalCard.contains("user_profile"))
    }

    @Test
    fun `训练计划卡逐条对比组数与重量`() {
        assertTrue(planCard.contains("optJSONArray(\"changes\")"))
        assertTrue(planCard.contains(" 组 × "))
        assertTrue(planCard.contains("\"确认调整\""))
        assertTrue(planCard.contains("ProposalUiRules.canDecide(proposal.status)"))
        assertFalse(planCard.contains("applyPlanTargets"))
    }

    @Test
    fun `饮食与自定义候选卡终态不再给确认忽略按钮`() {
        // 2026-12-20 真机：饮食卡已忽略后按钮还留着，点确认卡死「正在保存…」、忽略也禁用。
        val cards = listOf(
            "app/src/main/java/com/qingji/app/ui/screen/aichat/action/FoodLogActionCard.kt",
            "app/src/main/java/com/qingji/app/ui/screen/aichat/action/CustomExerciseActionCard.kt",
            "app/src/main/java/com/qingji/app/ui/screen/aichat/action/CustomCardioMetUpdateActionCard.kt"
        ).map { sourceOf(it) }
        cards.forEach { source ->
            assertTrue(source.contains("canDecide(proposal.status)"))
            assertTrue(source.contains("else if (!decidable)"))
        }
        val food = cards.first()
        // 保存中必须由 busy 派生，本地 latch 会在终态被挡回时永不复位。
        assertTrue(food.contains("val saving = confirming && busy"))
        assertFalse(food.contains("enabled = !busy && !confirming"))
        // ViewModel 对终态确认要明说，不能静默返回让界面假卡住。
        assertTrue(viewModel.contains("这张卡已处理，不能再记录"))
    }

    @Test
    fun `终态提案不再给确认入口`() {
        listOf(goalCard, planCard).forEach { source ->
            assertTrue(source.contains("ProposalStatus.STALE"))
            assertTrue(source.contains("提案不再执行"))
        }
    }
}
