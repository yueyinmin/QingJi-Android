package com.qingji.app.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material.icons.outlined.AccessibilityNew
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.Pool
import com.qingji.app.healthconnect.HealthExerciseNames
import com.qingji.app.ui.components.ExerciseIcon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** Health Connect 同步运动图标按类型匹配（2026-12-19 步行配举重回归）。 */
class ExerciseIconTest {
    @Test
    fun walkingIsNotWeightlifting() {
        assertEquals(Icons.AutoMirrored.Outlined.DirectionsWalk, ExerciseIcon.of("步行"))
        assertNotEquals(Icons.Outlined.FitnessCenter, ExerciseIcon.of("步行"))
    }

    @Test
    fun commonTypesMapToOwnIcons() {
        assertEquals(Icons.Outlined.Pool, ExerciseIcon.of("游泳"))
        assertEquals(Icons.Outlined.FitnessCenter, ExerciseIcon.of("力量训练"))
        assertEquals(Icons.Outlined.FitnessCenter, ExerciseIcon.of("举重"))
        assertEquals(Icons.Outlined.AccessibilityNew, ExerciseIcon.of("其他运动"))
    }

    @Test
    fun everyHealthConnectTypeHasAnIcon() {
        // 官方类型编号 0..80 扫一遍：每个名字都必须能拿到图标（通用兜底也算），
        // 且只有力量/举重类才允许落到举重图标。
        for (type in 0..80) {
            val name = HealthExerciseNames.nameForType(type)
            val icon = ExerciseIcon.of(name)
            if (icon == Icons.Outlined.FitnessCenter) {
                assertEquals(
                    "类型 $type($name) 不该配举重图标",
                    true,
                    name.contains("力量") || name.contains("举重") || name.contains("自重") ||
                        name.contains("体能") || name.contains("团课") || name.contains("体操") ||
                        name.contains("HIIT")
                )
            }
        }
    }
}
