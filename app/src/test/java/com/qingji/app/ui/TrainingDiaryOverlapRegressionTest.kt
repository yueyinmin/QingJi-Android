package com.qingji.app.ui

import com.qingji.app.ui.screen.training.formatWorkoutItemDurationSec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 训练日记真机回归（2026-12-13）：当天多场次时卡片重叠——
 * 「1 个动作」有氧卡盖住 3 动作力量场次头部，首个动作名被遮像压扁；
 * 且自家写回 Health Connect 的「轻记训练」被导回成 0 分钟有氧幽灵场次。
 */
class TrainingDiaryOverlapRegressionTest {

    private fun sourceOf(relative: String): String {
        var dir = java.io.File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = java.io.File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: throw AssertionError("找不到 $relative")
        }
        throw AssertionError("向上 6 层仍找不到 $relative")
    }

    @Test
    fun dateFadeBoxStacksCardsVerticallyNotOverlapping() {
        listOf(
            "app/src/main/java/com/qingji/app/ui/screen/training/TrainingDiaryContent.kt",
            "app/src/main/java/com/qingji/app/ui/screen/training/MoodDiaryContent.kt"
        ).forEach { path ->
            val src = sourceOf(path)
            val box = src.substringAfter("private fun DateFadeBox").substringBefore("\n}\n")
            assertTrue("$path 多卡必须 Column 纵向排布", box.contains("Column { content() }"))
            assertTrue("$path 不得用 Box 重叠堆卡", !box.contains("Box { content() }"))
        }
    }

    @Test
    fun importerSkipsOwnWriteBackRecords() {
        val src = sourceOf(
            "app/src/main/java/com/qingji/app/healthconnect/HealthConnectExerciseImporter.kt"
        )
        assertTrue(
            "导入必须跳过自家包写回的记录，避免轻记训练幽灵场次",
            src.contains("record.metadata.dataOrigin.packageName == appContext.packageName")
        )
    }

    @Test
    fun subMinuteDurationShowsSecondsNotZeroMinutes() {
        assertEquals("45 秒", formatWorkoutItemDurationSec(45))
        assertEquals("1 分钟", formatWorkoutItemDurationSec(60))
        assertEquals("2 分钟", formatWorkoutItemDurationSec(125))
    }
}
