package com.qingji.app.domain

import kotlin.math.abs
import kotlin.math.pow

/**
 * 份量校准（本地确定性统计，不是 AI 长期记忆）：
 * 用户确认候选卡时若把份量改得和卡上建议不同，记一条样本
 * （菜名、AI 原始克数、用户确认克数、日期）；下次识别到同类菜且
 * 样本 ≥2 条时，按历史修正比例的中位数给出校准后建议份量。
 * 只提示不硬拦截：候选卡明示校准并可一键恢复 AI 原始值，
 * 仍由用户确认才写入。样本只存本机 DataStore，不上传、
 * 不进备份包（与 AI 名字纠错同一口径），设置里可查看/清空。
 *
 * 存储格式：每行 `归一化菜名\tAI克数\t用户克数\tepochDay\t显示名`，
 * 纯函数解析/编码，方便单测；坏行忽略，不让坏数据崩 App。
 */
object PortionCalibration {

    data class Sample(
        val key: String,
        val displayName: String,
        val aiGrams: Double,
        val userGrams: Double,
        val epochDay: Long
    ) {
        val ratio: Double get() = if (aiGrams > 0) userGrams / aiGrams else 1.0
    }

    data class Calibration(
        val ratio: Double,
        val sampleCount: Int
    )

    /** 聚合展示用：某道菜的样本数与典型修正比例。 */
    data class DishSummary(
        val displayName: String,
        val sampleCount: Int,
        val typicalRatio: Double
    )

    const val MIN_SAMPLES = 2
    /** 修正比例超出此范围视为极端/误操作，不入样本，防污染。 */
    const val MIN_RATIO = 0.35
    const val MAX_RATIO = 2.8
    /** 校准应用时比例钳制范围，避免历史样本把份量推到离谱。 */
    const val APPLY_MIN_RATIO = 0.5
    const val APPLY_MAX_RATIO = 2.0
    /** 校准比例离 1 太近视为噪声，不校准。 */
    const val NOISE_BAND = 0.08
    const val MAX_SAMPLES_PER_DISH = 20
    const val MAX_SAMPLES_TOTAL = 300
    const val MAX_AGE_DAYS = 365L
    /** 权重半衰期：越旧的样本影响越小。 */
    const val HALF_LIFE_DAYS = 90.0

    /** 菜名归一化：去空白/标点、转小写，让「红烧肉 」和「红烧肉」同键。 */
    fun normalize(name: String): String =
        name.trim().lowercase().filter { it.isLetterOrDigit() }

    fun parse(raw: String): List<Sample> =
        raw.lines().mapNotNull { line ->
            val parts = line.split("\t")
            if (parts.size < 4) return@mapNotNull null
            val key = parts[0].trim()
            val ai = parts[1].toDoubleOrNull() ?: return@mapNotNull null
            val user = parts[2].toDoubleOrNull() ?: return@mapNotNull null
            val day = parts[3].toLongOrNull() ?: return@mapNotNull null
            if (key.isEmpty() || ai <= 0 || user <= 0) return@mapNotNull null
            Sample(key, parts.getOrNull(4)?.trim().orEmpty().ifBlank { key }, ai, user, day)
        }

    fun encode(samples: List<Sample>): String =
        samples.joinToString("\n") {
            "${it.key}\t${it.aiGrams}\t${it.userGrams}\t${it.epochDay}\t${sanitize(it.displayName)}"
        }

    private fun sanitize(name: String): String =
        name.replace("\t", " ").replace("\n", " ").trim()

    /**
     * 是否值得记样本：用户最终份量与卡上建议（AI 原始或已校准值）不同才记，
     * 接受建议原样确认不记——避免校准值被反复喂回形成自我强化。
     * 极端比例、小克数噪声、微小改动都不记。
     */
    fun shouldRecord(aiGrams: Double, suggestedGrams: Double, finalGrams: Double): Boolean {
        if (aiGrams < 15.0 || finalGrams < 10.0) return false
        val suggested = if (suggestedGrams > 0) suggestedGrams else aiGrams
        if (abs(finalGrams - suggested) < maxOf(5.0, suggested * 0.05)) return false
        val ratio = finalGrams / aiGrams
        return ratio in MIN_RATIO..MAX_RATIO
    }

    /** 追加一条样本并做过期/容量修剪；不满足记录条件时原样返回。 */
    fun record(
        raw: String,
        dishName: String,
        aiGrams: Double,
        suggestedGrams: Double,
        finalGrams: Double,
        todayEpochDay: Long
    ): String {
        val key = normalize(dishName)
        if (key.isEmpty() || !shouldRecord(aiGrams, suggestedGrams, finalGrams)) return raw
        val kept = prune(parse(raw), todayEpochDay).toMutableList()
        kept += Sample(key, sanitize(dishName), aiGrams, finalGrams, todayEpochDay)
        return encode(prune(kept, todayEpochDay))
    }

    fun prune(samples: List<Sample>, todayEpochDay: Long): List<Sample> {
        val fresh = samples.filter { todayEpochDay - it.epochDay in 0..MAX_AGE_DAYS }
        val perDish = fresh.groupBy { it.key }.values.flatMap { group ->
            group.sortedByDescending { it.epochDay }.take(MAX_SAMPLES_PER_DISH)
        }
        return perDish.sortedByDescending { it.epochDay }.take(MAX_SAMPLES_TOTAL)
    }

    /** 同类匹配：归一化相等，或一方包含另一方且短边够长，或二元组相似度够高。 */
    fun matches(sampleKey: String, dishKey: String): Boolean {
        if (sampleKey.isEmpty() || dishKey.isEmpty()) return false
        if (sampleKey == dishKey) return true
        val shorter = minOf(sampleKey.length, dishKey.length)
        if (shorter >= 3 && (sampleKey.contains(dishKey) || dishKey.contains(sampleKey))) return true
        return bigramJaccard(sampleKey, dishKey) >= 0.6
    }

    private fun bigramJaccard(a: String, b: String): Double {
        fun bigrams(s: String): Set<String> =
            if (s.length < 2) setOf(s) else (0 until s.length - 1).map { s.substring(it, it + 2) }.toSet()
        val ba = bigrams(a)
        val bb = bigrams(b)
        val union = (ba union bb).size
        return if (union == 0) 0.0 else (ba intersect bb).size.toDouble() / union
    }

    /**
     * 给一道新识别菜算校准比例：匹配样本 ≥2 条才校准，
     * 用按时间衰减加权的中位数（抗单条离群），钳制后落在噪声带内则不校准。
     */
    fun calibrationFor(raw: String, dishName: String, todayEpochDay: Long): Calibration? {
        val key = normalize(dishName)
        if (key.isEmpty()) return null
        val matched = prune(parse(raw), todayEpochDay).filter { matches(it.key, key) }
        if (matched.size < MIN_SAMPLES) return null
        val ratio = weightedMedianRatio(matched, todayEpochDay)
            .coerceIn(APPLY_MIN_RATIO, APPLY_MAX_RATIO)
        if (abs(ratio - 1.0) <= NOISE_BAND) return null
        return Calibration(ratio = ratio, sampleCount = matched.size)
    }

    private fun weightedMedianRatio(samples: List<Sample>, todayEpochDay: Long): Double {
        val weighted = samples.map { sample ->
            val age = (todayEpochDay - sample.epochDay).coerceAtLeast(0).toDouble()
            sample.ratio to 0.5.pow(age / HALF_LIFE_DAYS)
        }.sortedBy { it.first }
        val half = weighted.sumOf { it.second } / 2.0
        var acc = 0.0
        for ((ratio, weight) in weighted) {
            acc += weight
            if (acc >= half) return ratio
        }
        return weighted.last().first
    }

    /** 设置页聚合展示：按菜分组，样本多者靠前。 */
    fun summaries(raw: String, todayEpochDay: Long): List<DishSummary> =
        prune(parse(raw), todayEpochDay)
            .groupBy { it.key }
            .values
            .map { group ->
                DishSummary(
                    displayName = group.maxByOrNull { it.epochDay }?.displayName.orEmpty(),
                    sampleCount = group.size,
                    typicalRatio = weightedMedianRatio(group, todayEpochDay)
                )
            }
            .sortedWith(compareByDescending<DishSummary> { it.sampleCount }.thenBy { it.displayName })
}
