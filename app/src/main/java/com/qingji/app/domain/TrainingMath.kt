package com.qingji.app.domain

import org.json.JSONArray
import org.json.JSONObject

/**
 * 一组训练记录。重量一律 kg（基准单位），lb 只在界面上换算。
 * rpe = 0 表示「这次没填自觉费力程度」；restSec = 0 表示没记组间休息。
 * completed = 用户是否点了「完成此组」（v1.4 健康体系：完成后自动开始组间休息）。
 * 旧数据没有这个字段，读出来默认 false，不影响历史展示与结算。
 */
data class WorkoutSet(
    val weightKg: Double = 0.0,
    val reps: Int = 0,
    val rpe: Int = 0,
    val restSec: Int = 0,
    val completed: Boolean = false,
    /**
     * QJ 训练联动：计划目标次数 / 目标重量（可空）。
     * null = 这组没有计划目标（手动空白训练 / 旧历史数据），不是 0。
     * 目标与实际（reps/weightKg）独立：训练中改实际值不覆盖目标。
     * 存进 setsJson 的 tr / tw 两个 key，旧 JSON 没有这两个 key 时读回 null。
     */
    val targetReps: Int? = null,
    val targetWeightKg: Double? = null,
    /**
     * 统一运动体系 B1：等长训练（平板支撑/悬垂等）按组记录持续时间。
     * 可空：null = 普通组次训练（旧数据/无等长需求），不是 0。
     * 存进 setsJson 的 ds key，旧 JSON 无此 key 时读回 null，不破坏历史。
     */
    val durationSec: Int? = null,
    /**
     * v1.5.3 组时间戳埋点：实时训练里点「完成此组」那一刻的毫秒时间戳。
     * 存进 setsJson 的 at 键；null = 不知道完成时刻（旧数据 / 补记 / 编辑历史 /
     * 快速补记 / AI 提案），绝不拿保存时刻冒充。为后续逐组心率关联预留，
     * 本版不做心率分析。无 Room 迁移：setsJson 本就是 JSON 文本列。
     * 不变量：只有 completed=true 才可能有值；取消勾选即清除（见 toggleCompleted）。
     */
    val completedAtMs: Long? = null
)

/**
 * ============================================================
 * 训练中心的纯计算 + 组数据打包（不碰安卓、不碰数据库，方便在电脑上跑单测）
 * ------------------------------------------------------------
 * 所有「估算」类数字都只在这里算，界面负责加「估算」角标。
 * 这些是经验公式，不是医学结论，也不作为训练处方。
 * ============================================================
 */
object TrainingMath {

    /**
     * 1RM 估算：Epley 与 Brzycki 取平均（见 OneRepMax），次数钳制到 30。
     * 只举得起 1 次时就是重量本身。次数越多误差越大，界面要带「估算」。
     */
    fun estimate1RM(weightKg: Double, reps: Int): Double = OneRepMax.estimate(weightKg, reps)

    /** 一次训练的训练量 = 每组「重量 × 次数」加总。徒手动作重量记 0，只算次数不计重量。 */
    fun sessionVolume(sets: List<WorkoutSet>): Double =
        sets.sumOf { if (it.weightKg > 0.0) it.weightKg * it.reps else 0.0 }

    /**
     * 训练量显示单位（2026-11-18）：1000 千克（1 吨）往上直接用「吨」，
     * 不然一练就是「3 万千克」，数字长到没眼看。不到 1 吨照旧显示 kg。
     */
    fun formatVolume(volumeKg: Double): String =
        if (volumeKg >= 1000.0) "%.1f 吨".format(volumeKg / 1000.0)
        else "%.0f kg".format(volumeKg)

    /** 按全局重量单位显示训练量：公斤保留吨口径，斤/磅直接换算带符号。 */
    fun formatVolume(volumeKg: Double, unit: String): String =
        if (WeightUnit.normalize(unit) == WeightUnit.KG) formatVolume(volumeKg)
        else WeightUnit.formatWithSymbol(volumeKg, unit, 0)

    fun kgToLb(kg: Double): Double = kg * 2.20462
    fun lbToKg(lb: Double): Double = lb / 2.20462

    /** 把一包组数据打包成 JSON 文本，存进 workout_exercise.setsJson。 */
    fun encodeSets(sets: List<WorkoutSet>): String = JSONArray().apply {
        sets.forEach { s ->
            put(JSONObject().apply {
                put("w", s.weightKg)
                put("r", s.reps)
                put("rpe", s.rpe)
                put("rest", s.restSec)
                put("done", s.completed)
                // QJ：计划目标（可空）；null 时不写 key，保持旧 JSON 结构不变
                s.targetReps?.let { put("tr", it) }
                s.targetWeightKg?.let { put("tw", it) }
                // 等长训练组持续时间；null 不写 key，保持旧 JSON 结构不变
                s.durationSec?.let { put("ds", it) }
                // 组完成时间戳；只在已完成且为正数时写 at，旧版解析只读已知键、
                // 忽略未知键，读带 at 的新数据不会崩（只是丢掉这个键）
                if (s.completed) s.completedAtMs?.takeIf { it > 0L }?.let { put("at", it) }
            })
        }
    }.toString()

    /** 读回来。单个字段坏了就当 0，绝不让一条坏数据把整页历史卡住。 */
    fun decodeSets(json: String?): List<WorkoutSet> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                WorkoutSet(
                    weightKg = o.optDouble("w", 0.0).takeIf { it.isFinite() && it >= 0.0 } ?: 0.0,
                    reps = o.optInt("r", 0).coerceAtLeast(0),
                    rpe = o.optInt("rpe", 0).coerceIn(0, 10),
                    restSec = o.optInt("rest", 0).coerceAtLeast(0),
                    completed = o.optBoolean("done", false),
                    // QJ：旧 JSON 无 tr/tw → null（无计划目标），不补造 0
                    targetReps = if (o.has("tr")) o.optInt("tr", 0).coerceAtLeast(0) else null,
                    targetWeightKg = if (o.has("tw")) {
                        o.optDouble("tw", 0.0).takeIf { it.isFinite() && it >= 0.0 }
                    } else null,
                    // 旧 JSON 无 ds → null（普通组次），不补造 0；坏值降级 null
                    durationSec = if (o.has("ds")) o.optInt("ds", 0).takeIf { it >= 0 } else null,
                    // 旧 JSON 无 at → null（完成时刻未知）；未完成组即使带 at 也不认，
                    // 坏值（非数字/非正）降级 null，不让一条坏数据卡住整页历史
                    completedAtMs = if (o.optBoolean("done", false) && o.has("at")) {
                        o.optLong("at", 0L).takeIf { it > 0L }
                    } else null
                )
            }
        }.getOrDefault(emptyList())
    }

    /**
     * 勾选 / 取消「完成此组」的唯一状态变换（纯函数，可单测）。
     * @param completedAtMs 本次勾选的真实完成时刻；只有实时训练传当前时间，
     *   补记 / 编辑历史传 null——那时点勾选的时刻不是实际完成时刻，
     *   写进去会污染后续逐组心率关联，宁可留空表示未知。
     * 取消勾选清除时间戳：at 的语义是「这一组在此时完成」，未完成组留着旧
     * 时间戳会让分析误以为它在那一刻完成过；重新勾选按新时刻写（实时），
     * 编辑历史里取消再勾回则变为未知——如实，不保留已失效的旧值。
     */
    fun toggleCompleted(set: WorkoutSet, completedAtMs: Long?): WorkoutSet =
        if (set.completed) {
            set.copy(completed = false, completedAtMs = null)
        } else {
            set.copy(
                completed = true,
                completedAtMs = completedAtMs?.takeIf { it > 0L }
            )
        }

    /**
     * 把一组已有数据当「新一组」的预填模板：上次成绩带出、复制上一组加组都走这里。
     * 重量/次数/RPE/目标/时长照抄，但完成态与完成时间戳必须清掉——
     * 新组还没做，带着旧 ✓ 不仅显示错误，用户也不会再点勾选，
     * 完成时间戳与组间休息都不会触发。
     */
    fun prefillCopy(set: WorkoutSet): WorkoutSet =
        set.copy(completed = false, completedAtMs = null)

    /** 时长文案：把毫秒换成「01:23:45」或「23:45」，计时条和历史都用它。 */
    fun formatDuration(seconds: Long): String = TimeFormat.stopwatch(seconds)

    /**
     * 动作明细组数文案：连续相同组（重量/次数/时长都一致）合并，
     * 如「3组×10次」；次数不同逐组列，如「10/8/6次」；
     * 自定义重量/时长不丢失，如「60kg×2组×10次 · 65kg×8次」。
     * 标签由界面传入做本地化（组/次/秒）。
     */
    fun formatSetsSummary(
        sets: List<WorkoutSet>,
        setsLabel: String = "组",
        repsLabel: String = "次",
        secLabel: String = "秒"
    ): String {
        if (sets.isEmpty()) return ""
        // 连续相同组压缩（只合连续段，顺序与自定义值不丢）
        val groups = mutableListOf<Pair<WorkoutSet, Int>>()
        sets.forEach { set ->
            val last = groups.lastOrNull()
            if (last != null &&
                last.first.weightKg == set.weightKg &&
                last.first.reps == set.reps &&
                last.first.durationSec == set.durationSec
            ) {
                groups[groups.lastIndex] = last.first to last.second + 1
            } else {
                groups += set to 1
            }
        }
        // 全是单组、徒手、无时长：10/8/6次
        if (groups.size > 1 && groups.all { it.second == 1 && it.first.weightKg <= 0.0 && it.first.durationSec == null }) {
            return groups.joinToString("/") { it.first.reps.toString() } + repsLabel
        }
        return groups.joinToString(" · ") { (set, count) ->
            buildString {
                if (set.weightKg > 0.0) append("${trimWeight(set.weightKg)}kg×")
                if (count > 1) append("$count$setsLabel×")
                append("${set.reps}$repsLabel")
                set.durationSec?.let { append(" ${it}$secLabel") }
            }
        }
    }

    private fun trimWeight(kg: Double): String =
        if (kg == kg.toLong().toDouble()) kg.toLong().toString() else kg.toString()
}
