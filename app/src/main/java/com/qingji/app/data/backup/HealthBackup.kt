package com.qingji.app.data.backup

import com.qingji.app.data.local.entity.ExternalHealthRecordEntity
import com.qingji.app.data.local.entity.SleepRecordEntity
import org.json.JSONObject
import java.time.LocalDate

/**
 * QJ-NEXT-A 遗留风险修复：睡眠与外部健康记录进备份 v10。
 *
 * 这里只做纯 JSON 字段映射，不碰数据库，所以能在 JVM 单测里直接跑。
 * 缺失字段一律用默认值兜底；null 保持 null，不填 0。
 */
internal object HealthBackup {

    fun sleepToJson(s: SleepRecordEntity): JSONObject = JSONObject().apply {
        put("date", s.date.toString())
        put("startTime", s.startTime)
        put("endTime", s.endTime)
        put("durationMinutes", s.durationMinutes)
        put("quality", s.quality)
        put("morningFeeling", s.morningFeeling)
        put("wakeCount", s.wakeCount)
        put("napMinutes", s.napMinutes)
        put("note", s.note)
        put("sourceType", s.sourceType)
        put("externalId", s.externalId)
        put("createdAt", s.createdAt)
        put("updatedAt", s.updatedAt)
    }

    fun sleepFromJson(o: JSONObject): SleepRecordEntity? {
        val date = runCatching { LocalDate.parse(o.optString("date")) }.getOrNull() ?: return null
        return SleepRecordEntity(
            date = date,
            startTime = o.optLong("startTime"),
            endTime = o.optLong("endTime"),
            durationMinutes = o.optInt("durationMinutes"),
            quality = o.optInt("quality"),
            morningFeeling = o.optInt("morningFeeling"),
            wakeCount = o.optInt("wakeCount"),
            napMinutes = o.optInt("napMinutes"),
            note = o.optString("note"),
            sourceType = o.optString("sourceType", "MANUAL").ifBlank { "MANUAL" },
            externalId = o.optString("externalId"),
            createdAt = o.optLong("createdAt"),
            updatedAt = o.optLong("updatedAt")
        )
    }

    fun externalToJson(e: ExternalHealthRecordEntity): JSONObject = JSONObject().apply {
        put("recordType", e.recordType)
        put("recordDate", e.recordDate.toString())
        put("sourcePackage", e.sourcePackage)
        put("externalRecordId", e.externalRecordId)
        put("fingerprint", e.fingerprint)
        put("startTime", e.startTime)
        put("endTime", e.endTime)
        put("primaryValue", e.primaryValue)
        put("secondaryValue", e.secondaryValue ?: JSONObject.NULL)
        put("tertiaryValue", e.tertiaryValue ?: JSONObject.NULL)
        put("unit", e.unit)
        put("extraJson", e.extraJson)
        put("lastModifiedTime", e.lastModifiedTime)
        put("deletedAt", e.deletedAt ?: JSONObject.NULL)
        put("importedAt", e.importedAt)
    }

    fun externalFromJson(o: JSONObject): ExternalHealthRecordEntity? {
        val date = runCatching { LocalDate.parse(o.optString("recordDate")) }.getOrNull() ?: return null
        val type = o.optString("recordType").ifBlank { return null }
        val externalId = o.optString("externalRecordId").ifBlank { return null }
        val fingerprint = o.optString("fingerprint").ifBlank { return null }
        return ExternalHealthRecordEntity(
            recordType = type,
            recordDate = date,
            sourcePackage = o.optString("sourcePackage"),
            externalRecordId = externalId,
            fingerprint = fingerprint,
            startTime = o.optLong("startTime"),
            endTime = o.optLong("endTime"),
            primaryValue = o.optDouble("primaryValue"),
            secondaryValue = nullableDouble(o, "secondaryValue"),
            tertiaryValue = nullableDouble(o, "tertiaryValue"),
            unit = o.optString("unit"),
            extraJson = o.optString("extraJson"),
            lastModifiedTime = o.optLong("lastModifiedTime"),
            deletedAt = nullableLong(o, "deletedAt"),
            importedAt = o.optLong("importedAt")
        )
    }

    private fun nullableDouble(o: JSONObject, key: String): Double? =
        if (o.has(key) && !o.isNull(key)) o.optDouble(key).takeIf { !it.isNaN() } else null

    private fun nullableLong(o: JSONObject, key: String): Long? =
        if (o.has(key) && !o.isNull(key)) o.optLong(key) else null
}
