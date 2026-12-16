package com.qingji.app.data.backup

import com.qingji.app.data.local.entity.CycleDayLogEntity
import com.qingji.app.data.local.entity.CycleFlow
import com.qingji.app.data.local.entity.CyclePeriodEntity
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/**
 * payload v12 `cycle` 段：生理周期区间 + 每日记录。
 * 敏感健康数据：导出/恢复预览明示包含；老备份无此段时不动本机周期数据。
 */
data class CycleBackup(
    val periods: List<CyclePeriodEntity> = emptyList(),
    val dayLogs: List<CycleDayLogEntity> = emptyList()
) {
    fun isEmpty(): Boolean = periods.isEmpty() && dayLogs.isEmpty()

    fun toJson(): JSONObject = JSONObject().apply {
        put("periods", JSONArray().apply {
            periods.forEach { p ->
                put(JSONObject().apply {
                    put("startDate", p.startDate.toString())
                    put("endDate", p.endDate.toString())
                    put("createdAt", p.createdAt)
                    put("updatedAt", p.updatedAt)
                })
            }
        })
        put("dayLogs", JSONArray().apply {
            dayLogs.forEach { d ->
                put(JSONObject().apply {
                    put("date", d.date.toString())
                    put("flow", d.flow)
                    put("feelings", d.feelings)
                    put("note", d.note)
                    put("createdAt", d.createdAt)
                    put("updatedAt", d.updatedAt)
                })
            }
        })
    }

    companion object {
        const val VERSION = 12

        fun fromJson(obj: JSONObject?): CycleBackup {
            if (obj == null) return CycleBackup()
            val periods = mutableListOf<CyclePeriodEntity>()
            val periodArray = obj.optJSONArray("periods")
            if (periodArray != null) {
                for (i in 0 until periodArray.length()) {
                    val o = periodArray.optJSONObject(i) ?: continue
                    val start = runCatching { LocalDate.parse(o.optString("startDate")) }
                        .getOrNull() ?: continue
                    val end = runCatching { LocalDate.parse(o.optString("endDate")) }
                        .getOrNull() ?: start
                    periods += CyclePeriodEntity(
                        startDate = start,
                        endDate = if (end.isBefore(start)) start else end,
                        createdAt = o.optLong("createdAt", 0),
                        updatedAt = o.optLong("updatedAt", 0)
                    )
                }
            }
            val dayLogs = mutableListOf<CycleDayLogEntity>()
            val logArray = obj.optJSONArray("dayLogs")
            if (logArray != null) {
                for (i in 0 until logArray.length()) {
                    val o = logArray.optJSONObject(i) ?: continue
                    val date = runCatching { LocalDate.parse(o.optString("date")) }
                        .getOrNull() ?: continue
                    val flow = o.optString("flow", "").takeIf { it in CycleFlow.ALL } ?: ""
                    dayLogs += CycleDayLogEntity(
                        date = date,
                        flow = flow,
                        feelings = o.optString("feelings", ""),
                        note = o.optString("note", ""),
                        createdAt = o.optLong("createdAt", 0),
                        updatedAt = o.optLong("updatedAt", 0)
                    )
                }
            }
            return CycleBackup(
                periods.distinctBy { it.startDate }.sortedBy { it.startDate },
                dayLogs.distinctBy { it.date }.sortedBy { it.date }
            )
        }
    }
}
