package com.qingji.app.health.data

import java.time.Duration
import java.time.Instant

/**
 * QJ-HEALTH-AGENT-V6.1 · 数据质量评估。
 *
 * 只回答三个问题：新不新、够不够、冲不冲突。
 * 不做任何「补值」——缺就是缺，宁可让模型说「数据不足」，
 * 也不能把 3 天没记录的平均值算成有效均值。
 */
object HealthDataQualityEvaluator {

    /** 日级健康数据超过 24 小时没同步，就不该再叫「最新」。 */
    const val FRESH_HOURS = 24L

    /** 连续多少天有数据算「完整」。低于一半的口径是 PARTIAL。 */
    const val PARTIAL_THRESHOLD = 0.5f

    fun freshness(syncedAt: Instant?, now: Instant): DataFreshness {
        if (syncedAt == null) return DataFreshness.UNKNOWN
        val hours = Duration.between(syncedAt, now).toHours()
        return if (hours <= FRESH_HOURS) DataFreshness.FRESH else DataFreshness.STALE
    }

    /**
     * @param hasData 是否有可用数据
     * @param completeness 0f~1f
     * @param conflicted 多来源对同一天给出明显不同数值
     * @param estimated 是否包含 AI 估算值
     * @param unsupported 数据类型本身未被设备/平台支持
     */
    fun quality(
        hasData: Boolean,
        completeness: Float,
        conflicted: Boolean = false,
        estimated: Boolean = false,
        unsupported: Boolean = false
    ): DataQuality = when {
        unsupported -> DataQuality.UNSUPPORTED
        !hasData -> DataQuality.MISSING
        conflicted -> DataQuality.CONFLICTED
        estimated -> DataQuality.ESTIMATED
        completeness < PARTIAL_THRESHOLD -> DataQuality.PARTIAL
        else -> DataQuality.VERIFIED
    }

    fun completeness(expectedDays: Int, actualDays: Int): Float {
        if (expectedDays <= 0) return 0f
        return (actualDays.toFloat() / expectedDays.toFloat()).coerceIn(0f, 1f)
    }

    /** 过期提醒统一措辞，避免各工具各写一套。 */
    fun staleWarning(syncedAt: Instant?): List<String> {
        if (syncedAt == null) return listOf("没有同步记录，来源未知")
        val hours = Duration.between(syncedAt, Instant.now()).toHours()
        return if (hours <= FRESH_HOURS) emptyList()
        else listOf("数据最近同步于 $hours 小时前，可能不是最新")
    }
}
