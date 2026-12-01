package com.qingji.app.domain

import com.qingji.app.data.local.TrainingTemplateData
import org.json.JSONArray
import org.json.JSONObject

/**
 * QJ-TRAINING-PLAN-UX-V1：用户训练日模板的 JSON 快照编解码。
 *
 * 只存 7 天安排本身，不存计划 uuid / isActive / 历史关联。
 * 套用时由 TrainingRepository.activatePlan 生成全新计划，天然做到
 * 「模板更新不影响已应用训练日」。
 */
object TrainingTemplateSnapshot {

    private const val KEY_DAYS = "days"
    private const val KEY_WEEKDAY = "wd"
    private const val KEY_TITLE = "title"
    private const val KEY_NAMES = "names"
    private const val KEY_UUIDS = "uuids"
    private const val KEY_TARGETS = "targets"
    private const val KEY_CARDIO = "cardio"

    fun encode(days: List<TrainingTemplateData.TemplateDay>): String = JSONObject().apply {
        put(KEY_DAYS, JSONArray().apply {
            days.sortedBy { it.weekday }.forEach { day ->
                put(JSONObject().apply {
                    put(KEY_WEEKDAY, day.weekday)
                    put(KEY_TITLE, day.title)
                    put(KEY_NAMES, JSONArray(day.exerciseNames))
                    put(KEY_UUIDS, JSONArray(day.exerciseUuids))
                    if (!day.targets.isNullOrEmpty()) {
                        put(KEY_TARGETS, JSONObject().apply {
                            day.targets.forEach { (name, t) ->
                                put(name, JSONArray().put(t.first).put(t.second).put(t.third))
                            }
                        })
                    }
                    if (!day.cardioTargets.isNullOrEmpty()) {
                        put(KEY_CARDIO, JSONObject().apply {
                            day.cardioTargets.forEach { (name, cfg) ->
                                put(name, TargetConfigJson.encode(cfg))
                            }
                        })
                    }
                })
            }
        })
    }.toString()

    fun decode(json: String): List<TrainingTemplateData.TemplateDay> = runCatching {
        val days = JSONObject(json).optJSONArray(KEY_DAYS) ?: return emptyList()
        (0 until days.length()).mapNotNull { i ->
            val o = days.optJSONObject(i) ?: return@mapNotNull null
            val names = o.optJSONArray(KEY_NAMES)?.let { arr ->
                (0 until arr.length()).map { arr.optString(it) }
            }.orEmpty()
            val uuids = o.optJSONArray(KEY_UUIDS)?.let { arr ->
                (0 until arr.length()).map { arr.optString(it) }
            }.orEmpty()
            val targets = o.optJSONObject(KEY_TARGETS)?.let { obj ->
                obj.keys().asSequence().associate { name ->
                    val a = obj.optJSONArray(name)
                    name to Triple(
                        a?.optInt(0) ?: 3,
                        a?.optInt(1) ?: 10,
                        a?.optDouble(2)?.takeIf { it.isFinite() } ?: 0.0
                    )
                }
            }
            val cardio = o.optJSONObject(KEY_CARDIO)?.let { obj ->
                obj.keys().asSequence().mapNotNull { name ->
                    TargetConfigJson.decode(obj.optString(name))?.let { name to it }
                }.toMap()
            }
            TrainingTemplateData.TemplateDay(
                weekday = o.optInt(KEY_WEEKDAY, 1).coerceIn(1, 7),
                title = o.optString(KEY_TITLE, "训练"),
                exerciseNames = names,
                exerciseUuids = uuids,
                targets = targets,
                cardioTargets = cardio
            )
        }
    }.getOrDefault(emptyList())
}
