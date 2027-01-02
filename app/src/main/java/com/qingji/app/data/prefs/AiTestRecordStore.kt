package com.qingji.app.data.prefs

import android.content.Context

/**
 * AI 连通性测试结果持久化（v1.6.0 渠道中心补齐）。
 *
 * 此前 AiConfigViewModel.testResults 只存内存，进页面看不到上次测试
 * 状态、重启即丢。现在按 configId 存分类/时间/成功与否到独立 SP：
 * 不存 API Key、不存服务商原始错误全文（分类标签已够用户判断下一步），
 * 不进备份。超过 [STALE_AFTER_MS] 标示需重测，不把旧结果当当前状态。
 */
data class AiTestRecord(
    val label: String,
    val atMillis: Long,
    val ok: Boolean
) {
    fun isStale(nowMs: Long = System.currentTimeMillis()): Boolean =
        nowMs - atMillis > STALE_AFTER_MS

    companion object {
        const val STALE_AFTER_MS = 7L * 24 * 60 * 60 * 1000
    }
}

/** 纯编解码（可单测）：ok|atMillis|label，label 为固定分类文案不含分隔符。 */
object AiTestRecordCodec {
    fun encode(record: AiTestRecord): String =
        (if (record.ok) "1" else "0") + "|" + record.atMillis + "|" + record.label

    fun decode(raw: String?): AiTestRecord? {
        if (raw.isNullOrBlank()) return null
        val parts = raw.split("|", limit = 3)
        if (parts.size < 3) return null
        val at = parts[1].toLongOrNull() ?: return null
        if (at <= 0L || parts[2].isBlank()) return null
        return AiTestRecord(label = parts[2], atMillis = at, ok = parts[0] == "1")
    }
}

class AiTestRecordStore(context: Context) {

    private val sp = context.applicationContext
        .getSharedPreferences("ai_test_records", Context.MODE_PRIVATE)

    fun loadAll(): Map<Int, AiTestRecord> =
        sp.all.entries.mapNotNull { (key, value) ->
            val id = key.removePrefix(KEY_PREFIX).toIntOrNull() ?: return@mapNotNull null
            val record = AiTestRecordCodec.decode(value as? String) ?: return@mapNotNull null
            id to record
        }.toMap()

    fun save(configId: Int, record: AiTestRecord) {
        if (configId <= 0) return
        sp.edit().putString(KEY_PREFIX + configId, AiTestRecordCodec.encode(record)).apply()
    }

    fun clear(configId: Int) {
        sp.edit().remove(KEY_PREFIX + configId).apply()
    }

    private companion object {
        const val KEY_PREFIX = "rec_"
    }
}
