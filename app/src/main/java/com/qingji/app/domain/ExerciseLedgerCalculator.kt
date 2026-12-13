package com.qingji.app.domain

import com.qingji.app.data.local.entity.ExerciseLog
import com.qingji.app.data.local.entity.ExerciseSessionCalorieEntity
import com.qingji.app.data.local.entity.WorkoutSession
import java.time.LocalDate

/**
 * ============================================================
 * 统一运动消耗账本聚合 —— 纯函数，不碰安卓、不碰数据库
 * ------------------------------------------------------------
 * 背景（2026-11-18）：「近七天运动消耗」卡原来只读 exercise_log（有氧表），
 * 训练中心的力量训练结算写进的是 exercise_session_calorie（统一账本），
 * 两张表割裂——主人做完力量训练，卡片数字纹丝不动。
 *
 * 统一账本其实已经把两类都收进来了：
 *   - 力量训练场次：sourceType = STRENGTH_TRAINING
 *   - 独立有氧/步行/手动：镜像自 exercise_log（sourceId = exlog:<id>）
 * 所以统计口径改成「只读账本」这一处，力量和有氧都算进来，
 * 以后接设备也自动生效，不用再改卡片。
 *
 * 分工：总数 / 次数 / 分钟 / 分类占比由这里算；明细列表仍用 ExerciseLog，
 * 因为改/删入口要的是那条可编辑的记录（力量场次在训练中心改）。
 * ============================================================
 */
object ExerciseLedgerCalculator {

    /** 账本里sourceType 对应的展示分类。 */
    const val KIND_STRENGTH = "strength"
    const val KIND_CARDIO = "cardio"
    const val KIND_WALK = "walk"
    const val KIND_OTHER = "other"

    data class KindTotal(val kind: String, val kcal: Double)

    data class Summary(
        val count: Int,
        val minutes: Int,
        val kcal: Double,
        val label: String,
        /** 按来源类型拆开的消耗，界面可显示「力量 xx / 有氧 xx」 */
        val byKind: List<KindTotal>
    )

    /** 一条账本行归到哪个展示分类。 */
    fun kindOf(sourceType: String): String = when (sourceType.uppercase()) {
        "STRENGTH_TRAINING" -> KIND_STRENGTH
        "CARDIO" -> KIND_CARDIO
        "WALKING" -> KIND_WALK
        else -> KIND_OTHER
    }

    /**
     * @param rows 候选账本行（调用方给近 30 天全量即可）
     * @param range day / week / month，范围口径复用 ExerciseRangeCalculator，保证两处一致
     * @param today 归属今天，跨天边界统一用它，不调系统时钟（方便单测）
     */
    fun summarize(
        rows: List<ExerciseSessionCalorieEntity>,
        range: String,
        today: LocalDate
    ): Summary {
        val from = ExerciseRangeCalculator.rangeStart(range, today)
        val picked = rows.filter { it.date >= from && it.date <= today }
        // 历史坏数据可能出现同一 sourceId 的 CARDIO/STRENGTH 双行；统计层做最后一道去重，
        // 同一场次只保留 updatedAt 最新的一行，避免来源切换残留导致双计。
        val deduped = picked
            .groupBy { it.sourceId }
            .mapValues { (_, list) -> list.maxByOrNull { it.updatedAt } ?: list.first() }
            .values
        val byKind = deduped
            .groupBy { kindOf(it.sourceType) }
            .map { (kind, list) -> KindTotal(kind, list.sumOf { it.caloriesGross }) }
            .sortedByDescending { it.kcal }
        return Summary(
            count = deduped.size,
            minutes = deduped.sumOf { it.durationSeconds } / 60,
            kcal = deduped.sumOf { it.caloriesGross },
            label = when (range) {
                ExerciseRangeCalculator.RANGE_DAY -> "今日"
                ExerciseRangeCalculator.RANGE_MONTH -> "近 30 天"
                else -> "近 7 天"
            },
            byKind = byKind
        )
    }

    /** 账本范围过滤后的行，按日期从旧到新，供明细展示/调试。 */
    fun filter(
        rows: List<ExerciseSessionCalorieEntity>,
        range: String,
        today: LocalDate
    ): List<ExerciseSessionCalorieEntity> {
        val from = ExerciseRangeCalculator.rangeStart(range, today)
        // 与 summarize 同口径去重：同一 sourceId 若残留力量+有氧双行，
        // 明细只显示 updatedAt 最新一行，避免一场训练在列表里出现两条。
        return rows.filter { it.date >= from && it.date <= today }
            .groupBy { it.sourceId }
            .mapValues { (_, list) -> list.maxByOrNull { it.updatedAt } ?: list.first() }
            .values.sortedBy { it.date }
    }

    /**
     * 首页两张训练卡的统一口径条目。
     *
     * 背景：今日运动消耗只读账本、今日训练只读 workout_session，
     * 独立运动记录（exercise_log）又不进后者。消耗算不出的训练场次
     * 不写账本行（不造 0 千卡假结算），于是同一天两卡次数对不上，
     * 用户只能重复记录。统一口径 = 账本 ∪ 训练场次 ∪ 独立运动记录，
     * 按 sourceId / uuid / exlog:id 去重；无账本场次次数与时长照算，
     * 消耗记 0（未计入），不虚构数值。
     */
    data class UnionEntry(
        val key: String,
        val date: LocalDate,
        val minutes: Int,
        val kcal: Double,
        val kind: String,
        val log: ExerciseLog? = null,
        val session: WorkoutSession? = null,
        val ledger: ExerciseSessionCalorieEntity? = null,
        val sortAt: Long = 0L,
        val durationSeconds: Int = minutes * 60
    )

    fun unionEntries(
        ledger: List<ExerciseSessionCalorieEntity>,
        sessions: List<WorkoutSession>,
        logs: List<ExerciseLog>,
        from: LocalDate,
        to: LocalDate
    ): List<UnionEntry> {
        val ledgerRows = ledger.filter { it.date >= from && it.date <= to }
            .groupBy { it.sourceId }
            .mapValues { (_, list) -> list.maxByOrNull { it.updatedAt } ?: list.first() }
            .values
        val covered = ledgerRows.map { it.sourceId }.toMutableSet()
        val entries = mutableListOf<UnionEntry>()
        ledgerRows.forEach { row ->
            val log = row.sourceId.removePrefix("exlog:")
                .takeIf { row.sourceId.startsWith("exlog:") }
                ?.toLongOrNull()
                ?.let { id -> logs.firstOrNull { it.id == id } }
            val session = sessions.firstOrNull { it.uuid == row.sourceId }
            entries += UnionEntry(
                key = row.sourceId,
                date = row.date,
                minutes = row.durationSeconds / 60,
                kcal = row.caloriesGross,
                kind = kindOf(row.sourceType),
                log = log,
                session = session,
                ledger = row,
                sortAt = row.updatedAt,
                durationSeconds = row.durationSeconds
            )
        }
        // 无账本行的训练场次（消耗不可计算时不写账本）：次数/时长必须与今日训练卡一致
        sessions.filter { it.date >= from && it.date <= to && it.uuid !in covered }
            .forEach { session ->
                covered += session.uuid
                entries += UnionEntry(
                    key = session.uuid,
                    date = session.date,
                    minutes = session.durationMinutes,
                    kcal = 0.0,
                    kind = KIND_OTHER,
                    session = session,
                    sortAt = maxOf(session.startedAt, session.createdAt)
                )
            }
        // 无账本镜像的独立运动记录；带 sourceId 的是场次投影，
        // 场次还在就已由上面覆盖，场次没了才作为孤儿投影保留不丢。
        logs.filter { it.date >= from && it.date <= to }.forEach { log ->
            val key = if (log.sourceId.isBlank()) "exlog:${log.id}" else log.sourceId
            if (key in covered) return@forEach
            covered += key
            entries += UnionEntry(
                key = key,
                date = log.date,
                minutes = log.minutes,
                kcal = log.kcal,
                kind = when (log.type) {
                    "走路" -> KIND_WALK
                    "跑步", "骑行", "游泳", "有氧" -> KIND_CARDIO
                    "力量" -> KIND_STRENGTH
                    else -> KIND_OTHER
                },
                log = log,
                sortAt = log.createdAt
            )
        }
        // 零值场次不进首页/进展统一口径：自家写回 Health Connect 的短场次
        // 曾被导回成多条「有氧训练 · 轻记训练 · 0 分钟 · 0 千卡」幽灵场次
        // （导入侧已跳过自家包，这里再兜住存量）。只隐藏 0 分钟且 0 千卡的，
        // 1 分钟无消耗场次、不足 1 分钟但有消耗的账本行照常显示；
        // 原始记录仍在训练日记里，可查看/删除，不删用户数据。
        return entries
            .filterNot { it.minutes <= 0 && it.kcal <= 0.0 && it.durationSeconds <= 0 }
            .sortedWith(compareBy({ it.date }, { it.sortAt }, { it.key }))
    }

    /** 统一口径汇总：次数/分钟/消耗都从 unionEntries 算，两卡同源。 */
    fun summarizeUnion(entries: List<UnionEntry>, range: String): Summary {
        val byKind = entries.filter { it.kcal > 0.0 }
            .groupBy { it.kind }
            .map { (kind, list) -> KindTotal(kind, list.sumOf { it.kcal }) }
            .sortedByDescending { it.kcal }
        return Summary(
            count = entries.size,
            minutes = entries.sumOf { it.durationSeconds } / 60,
            kcal = entries.sumOf { it.kcal },
            label = when (range) {
                ExerciseRangeCalculator.RANGE_DAY -> "今日"
                ExerciseRangeCalculator.RANGE_MONTH -> "近 30 天"
                else -> "近 7 天"
            },
            byKind = byKind
        )
    }
}
