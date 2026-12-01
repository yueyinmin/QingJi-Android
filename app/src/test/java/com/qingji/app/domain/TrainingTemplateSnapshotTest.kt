package com.qingji.app.domain

import com.qingji.app.data.local.TrainingTemplateData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrainingTemplateSnapshotTest {

    @Test
    fun `roundtrip keeps uuid targets and cardio config`() {
        val days = listOf(
            TrainingTemplateData.TemplateDay(
                weekday = 1, title = "胸",
                exerciseNames = listOf("俯卧撑", "慢跑"),
                exerciseUuids = listOf("ex-push", "ex-run"),
                targets = mapOf("俯卧撑" to Triple(4, 15, 0.0)),
                cardioTargets = mapOf("慢跑" to TargetConfig(type = ExerciseRecordType.CARDIO, durationSec = 1800))
            ),
            TrainingTemplateData.TemplateDay(3, "休息", emptyList())
        )

        val json = TrainingTemplateSnapshot.encode(days)
        val back = TrainingTemplateSnapshot.decode(json)

        assertEquals(2, back.size)
        assertEquals(listOf("俯卧撑", "慢跑"), back[0].exerciseNames)
        assertEquals(listOf("ex-push", "ex-run"), back[0].exerciseUuids)
        assertEquals(Triple(4, 15, 0.0), back[0].targets?.get("俯卧撑"))
        assertEquals(1800L, back[0].cardioTargets?.get("慢跑")?.durationSec)
        assertTrue(back[1].exerciseNames.isEmpty())
    }

    @Test
    fun `legacy snapshot without uuids still decodes`() {
        val json = org.json.JSONObject().apply {
            put("days", org.json.JSONArray().put(org.json.JSONObject().apply {
                put("wd", 2)
                put("title", "腿")
                put("names", org.json.JSONArray().put("深蹲"))
            }))
        }.toString()
        val back = TrainingTemplateSnapshot.decode(json)
        assertEquals(1, back.size)
        assertEquals(listOf("深蹲"), back[0].exerciseNames)
        assertTrue(back[0].exerciseUuids.isEmpty())
    }
}
