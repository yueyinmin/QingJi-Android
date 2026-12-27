package com.qingji.app.domain

import java.time.LocalDate

/**
 * v1.5.8 训练评估（纯逻辑，只读历史记录，不写数据）。
 *
 * 口径（界面上同步写明，不假精确、不是医学结论）：
 * - 肌群周组数：最近 7 天（含今天）每个肌群的有效组数（填了次数的组；
 *   有勾选完成时只认勾选组，见 TrainingProgression.effectiveSets）。
 *   肌群按动作库 category 归类（胸/背/肩/手臂/腿/核心），动作库里找不到
 *   的记「未分类」，不猜。拉伸（mobility）不计入力量肌群。
 * - 三态：周组数 <6 不足、6..20 适中、>20 过量。这是保守的经验区间，
 *   只作排练参考；无记录只代表没记，不代表没练。
 * - 推拉平衡：推 = 胸+肩组数，拉 = 背组数（手臂推拉都有，不计入比值）。
 *   推/拉比在 0.67..1.5 为大致平衡，>1.5 推偏多，<0.67 拉偏多；
 *   任一侧为 0 时不下平衡结论，只报组数。
 * - 近期 PR：最近 7 天内某动作的最大重量超过此前全部历史最大重量，
 *   记一次新 PR（徒手动作不算重量 PR）。第一次记该动作不算 PR。
 */
object TrainingEvaluation {

    /** 肌群 key 与动作库 category 一致；unknown = 动作库找不到分类。 */
    val MUSCLE_KEYS = listOf("chest", "back", "shoulders", "arms", "legs", "core", "unknown")

    enum class VolumeState { LOW, OK, HIGH }

    data class MuscleVolume(
        val muscleKey: String,
        val weeklySets: Int,
        val state: VolumeState
    )

    enum class PushPullState { BALANCED, PUSH_HEAVY, PULL_HEAVY, INSUFFICIENT }

    data class RecentPr(
        val exerciseName: String,
        val weightKg: Double,
        val previousBestKg: Double,
        val date: LocalDate
    )

    data class Evaluation(
        val muscles: List<MuscleVolume>,
        val pushSets: Int,
        val pullSets: Int,
        val pushPullState: PushPullState,
        val recentPrs: List<RecentPr>,
        /** 最近 7 天有没有任何力量记录（空态文案用） */
        val hasRecentStrength: Boolean
    )

    /** 一条力量明细的只读快照：日期 + 动作身份 + 组。 */
    data class StrengthRow(
        val date: LocalDate,
        val exerciseUuid: String,
        val exerciseName: String,
        val sets: List<WorkoutSet>
    )

    fun stateOf(weeklySets: Int): VolumeState = when {
        weeklySets < 6 -> VolumeState.LOW
        weeklySets > 20 -> VolumeState.HIGH
        else -> VolumeState.OK
    }

    /**
     * @param categoryByUuid 动作库 uuid → category；找不到走 [categoryByName]，再找不到记 unknown。
     */
    fun evaluate(
        rows: List<StrengthRow>,
        categoryByUuid: Map<String, String>,
        categoryByName: Map<String, String>,
        today: LocalDate
    ): Evaluation {
        val from = today.minusDays(6)
        val recent = rows.filter { it.date in from..today }

        fun muscleOf(row: StrengthRow): String {
            val cat = categoryByUuid[row.exerciseUuid]
                ?: categoryByName[row.exerciseName.trim()]
                ?: return "unknown"
            return when (cat.lowercase()) {
                "chest", "back", "shoulders", "arms", "legs", "core" -> cat.lowercase()
                // 旧分类别名兜底
                "shoulder" -> "shoulders"
                "arm" -> "arms"
                "leg" -> "legs"
                else -> "unknown" // mobility/拉伸等不计入力量肌群，归未分类也不合适——见下
            }
        }

        val counts = mutableMapOf<String, Int>()
        var hasRecent = false
        recent.forEach { row ->
            val eff = TrainingProgression.effectiveSets(row.sets)
            if (eff.isEmpty()) return@forEach
            hasRecent = true
            val cat = (categoryByUuid[row.exerciseUuid]
                ?: categoryByName[row.exerciseName.trim()]).orEmpty().lowercase()
            if (cat == "mobility" || cat == "stretch") return@forEach
            val key = muscleOf(row)
            counts[key] = (counts[key] ?: 0) + eff.size
        }

        val muscles = MUSCLE_KEYS
            .filter { it != "unknown" || (counts[it] ?: 0) > 0 }
            .map { key ->
                val n = counts[key] ?: 0
                MuscleVolume(key, n, stateOf(n))
            }

        val push = (counts["chest"] ?: 0) + (counts["shoulders"] ?: 0)
        val pull = counts["back"] ?: 0
        val pushPull = when {
            push == 0 || pull == 0 -> PushPullState.INSUFFICIENT
            push.toDouble() / pull > 1.5 -> PushPullState.PUSH_HEAVY
            push.toDouble() / pull < 0.67 -> PushPullState.PULL_HEAVY
            else -> PushPullState.BALANCED
        }

        return Evaluation(
            muscles = muscles,
            pushSets = push,
            pullSets = pull,
            pushPullState = pushPull,
            recentPrs = recentPrs(rows, from, today),
            hasRecentStrength = hasRecent
        )
    }

    private fun recentPrs(
        rows: List<StrengthRow>,
        from: LocalDate,
        today: LocalDate
    ): List<RecentPr> {
        // 按动作名快照归组（与个人最佳同一口径，改名不拆历史）
        val byName = rows.filter { it.exerciseName.isNotBlank() }
            .groupBy { it.exerciseName.trim() }
        val prs = mutableListOf<RecentPr>()
        byName.forEach { (name, list) ->
            fun maxWeight(rs: List<StrengthRow>): Double =
                rs.flatMap { TrainingProgression.effectiveSets(it.sets) }
                    .maxOfOrNull { it.weightKg } ?: 0.0
            val before = maxWeight(list.filter { it.date < from })
            if (before <= 0.0) return@forEach // 第一次记不算 PR
            val recentRows = list.filter { it.date in from..today }
            val recentBest = maxWeight(recentRows)
            if (recentBest > before) {
                val date = recentRows
                    .filter { row ->
                        TrainingProgression.effectiveSets(row.sets)
                            .any { it.weightKg == recentBest }
                    }
                    .maxOfOrNull { it.date } ?: today
                prs += RecentPr(name, recentBest, before, date)
            }
        }
        return prs.sortedByDescending { it.date }
    }
}
