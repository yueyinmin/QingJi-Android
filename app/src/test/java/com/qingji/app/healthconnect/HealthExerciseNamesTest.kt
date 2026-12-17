package com.qingji.app.healthconnect

import androidx.health.connect.client.records.ExerciseSessionRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** 健康同步运动命名：官方类型编号映射成人话，老记录展示清洗，不露编号。 */
class HealthExerciseNamesTest {

    @Test
    fun typeMappedToHumanName() {
        assertEquals("其他运动",
            HealthExerciseNames.nameForType(ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT))
        assertEquals("跑步",
            HealthExerciseNames.nameForType(ExerciseSessionRecord.EXERCISE_TYPE_RUNNING))
        assertEquals("步行",
            HealthExerciseNames.nameForType(ExerciseSessionRecord.EXERCISE_TYPE_WALKING))
        assertEquals("力量训练",
            HealthExerciseNames.nameForType(ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING))
        // 未知新编号回落通用名，永不把编号露给用户
        assertEquals("其他运动", HealthExerciseNames.nameForType(9999))
        assertFalse(HealthExerciseNames.nameForType(9999).any { it.isDigit() })
    }

    @Test
    fun legacyStoredNameCleanedForDisplay() {
        assertEquals("其他运动", HealthExerciseNames.displayName("Health Connect 运动 0"))
        assertEquals("跑步", HealthExerciseNames.displayName("Health Connect 运动 56"))
        assertEquals("其他运动", HealthExerciseNames.displayName("Health Connect 运动"))
        // 用户自己起的标题不动
        assertEquals("晨跑 5 公里", HealthExerciseNames.displayName("晨跑 5 公里"))
        assertEquals("Health Connect 同步", HealthExerciseNames.displayName("Health Connect 同步"))
        // 周历短标签：健康同步通用运动标有氧，绝不标力量
        assertEquals("有氧", HealthExerciseNames.shortLabel("Health Connect 运动 0"))
        assertEquals("跑步", HealthExerciseNames.shortLabel("Health Connect 运动 56"))
        assertEquals("步行", HealthExerciseNames.shortLabel("步行"))
    }
}
