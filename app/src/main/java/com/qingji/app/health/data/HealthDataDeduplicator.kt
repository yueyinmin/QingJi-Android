package com.qingji.app.health.data

import com.qingji.app.data.local.entity.ExternalHealthRecordEntity

/**
 * QJ-HEALTH-AGENT-V6.1 · 去重。
 *
 * 三层去重，各管一件事，不互相替代：
 * 1. **入库去重**：V3 的 fingerprint（SHA-256）唯一索引，重复同步不产生第二行；
 * 2. **读出去重**：同一来源同一类型同一时间窗的多行（源端重复写入 / 重装 App 后补数据）
 *    只保留最新导入的一条；
 * 3. **跨来源合并**：同一次活动被手机和手环各记一份，**不相加**，按日选主导来源
 *    （规则在 ExternalHealthAggregator，本类只负责把「同一份观测」折叠成一条）。
 *
 * 注意：跨来源「相同记录」不能简单按时间窗删掉一条，
 * 因为两个来源的数据质量不同（手环心率更准），删谁都是信息损失。
 * 所以跨来源只做主导来源选择，原始行全部保留。
 */
object HealthDataDeduplicator {

    data class Stats(
        val rawCount: Int,
        val keptCount: Int,
        val duplicateCount: Int,
        val crossSourceGroups: Int
    )

    /**
     * 同一来源 + 同一类型 + 同一时间窗 = 同一条观测。
     * 保留 importedAt 最大的一条（同等情况下保留 id 大的）。
     */
    fun dedupeSameSource(records: List<ExternalHealthRecordEntity>): List<ExternalHealthRecordEntity> {
        if (records.size < 2) return records
        return records.groupBy { keyOf(it) }
            .map { (_, group) ->
                group.maxWithOrNull(
                    compareBy({ it.importedAt }, { it.lastModifiedTime }, { it.id })
                ) ?: group.first()
            }
    }

    /** 去重结果的可观测统计：告诉报告「到底折叠掉了多少」，不静默处理。 */
    fun stats(raw: List<ExternalHealthRecordEntity>): Stats {
        val live = raw.filter { it.deletedAt == null }
        val kept = dedupeSameSource(live)
        val crossGroups = live.groupBy { it.recordType to it.startTime }
            .count { (_, group) -> group.map { it.sourcePackage }.distinct().size > 1 }
        return Stats(
            rawCount = live.size,
            keptCount = kept.size,
            duplicateCount = live.size - kept.size,
            crossSourceGroups = crossGroups
        )
    }

    /**
     * QJ-NEXT-B：跨来源明显冲突时保留原始值与选择依据。
     * 阈值 20% 是启发式（相对最大值），只用于提示，不是医学结论。
     * 绝不 max() 取大值：选择依据是「当天该来源记录数更多；并列时按来源包名排序」。
     */
    fun findConflicts(records: List<ExternalHealthRecordEntity>): List<MetricConflict> {
        val live = records.filter { it.deletedAt == null }
        return live.groupBy { it.recordType to it.recordDate }.mapNotNull { (key, group) ->
            val bySource = group.groupBy { it.sourcePackage }
            if (bySource.size < 2) return@mapNotNull null
            val values = group.map { it.primaryValue }
            val max = values.maxOrNull() ?: return@mapNotNull null
            val min = values.minOrNull() ?: return@mapNotNull null
            if (max <= 0.0 || (max - min) / max <= CONFLICT_RATIO) return@mapNotNull null
            val chosenSource = bySource.maxWithOrNull(
                compareBy<Map.Entry<String, List<ExternalHealthRecordEntity>>> { it.value.size }
                    .thenByDescending { it.key }
            ) ?: return@mapNotNull null
            MetricConflict(
                type = key.first,
                date = key.second,
                sources = bySource.keys.toList().sorted(),
                values = values,
                chosen = chosenSource.value.first().primaryValue,
                rationale = "来源优先级：当天记录数更多者优先（${chosenSource.key}，${chosenSource.value.size} 条）；原始值全部保留"
            )
        }
    }

    private const val CONFLICT_RATIO = 0.20

    private fun keyOf(record: ExternalHealthRecordEntity): String = listOf(
        record.recordType,
        record.sourcePackage,
        record.startTime.toString(),
        record.endTime.toString(),
        // 同类型同时间窗但数值差很多的，是两条合法记录（例如两段心率采样），不能折叠
        record.primaryValue.toString()
    ).joinToString("|")
}
