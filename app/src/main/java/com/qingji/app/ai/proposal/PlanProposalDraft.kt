package com.qingji.app.ai.proposal

import com.qingji.app.ai.training.PlanChangeSuggestion
import com.qingji.app.ai.training.PlanChangeSuggester
import com.qingji.app.data.local.entity.TrainingPlan
import com.qingji.app.domain.TrainingAnalysisEngine
import com.qingji.app.domain.TrainingSessionSnapshot
import org.json.JSONObject
import java.time.LocalDate

/**
 * 把只读工具 suggest_plan_change 的草稿转成可落库的提案草稿。
 *
 * 工具只返回「差异 JSON」，AgentToolExecution 又只保留调用参数，不保留结果；
 * 这里用同一份入参重放确定性的规则计算，拿到与模型看到的完全一致的草稿。
 * 只读、不写库、不注册写工具。
 */
object PlanProposalDraft {

    const val TOOL_NAME = "suggest_plan_change"
    const val TARGET_TABLE = "training_plan"

    /** 从工具调用参数里取 days，规则与 ReadonlyTools 里的 suggest_plan_change 一致。 */
    fun daysOf(argumentsJson: String): Int = runCatching {
        JSONObject(argumentsJson).optInt("days", 28).coerceIn(7, 90)
    }.getOrDefault(28)

    suspend fun resolve(
        argumentsJson: String,
        snapshots: suspend (Int) -> List<TrainingSessionSnapshot>,
        plans: suspend () -> List<TrainingPlan>,
        today: LocalDate
    ): PlanChangeSuggestion? {
        val days = daysOf(argumentsJson)
        val analysis = TrainingAnalysisEngine.analyze(snapshots(days), today, days)
        return PlanChangeSuggester.suggest(analysis, plans())
    }
}
