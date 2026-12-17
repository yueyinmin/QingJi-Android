package com.qingji.app.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 训练日记当天记录列表具体动作图（2026-12-16 mulin 反馈）：
 * 列表每条动作（力量 + 有氧/HIIT/柔韧）带 TrainingExerciseThumbnail，
 * 与明细弹层同款复用，不再只有文字。沿用项目静态源码断言惯例。
 */
class TrainingDiaryExerciseThumbnailTest {

    private fun sourceOf(relative: String): String {
        var dir = File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: return ""
        }
        return ""
    }

    private val training by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/screen/training/TrainingDiaryContent.kt")
    }

    @Test
    fun `当天记录列表力量与非力量条目都有动作图`() {
        val sessionRow = training.substringAfter("private fun SessionRow(")
        assertTrue("SessionRow 应存在", sessionRow.isNotEmpty())
        // 力量条目：按 exerciseUuid 取图、快照名兜底
        assertTrue("力量条目应带动作图",
            sessionRow.contains("exerciseUuid = item.exerciseUuid") &&
                sessionRow.contains("fallbackName = item.exerciseNameSnapshot"))
        // 非力量条目（有氧/HIIT/柔韧/其他）：同样带图
        assertTrue("非力量条目应带动作图",
            sessionRow.contains("fallbackName = cleanItemName"))
        // 列表内至少两处缩略图（力量 + 非力量），明细弹层那处在 SessionRow 之前不计
        val count = sessionRow.split("TrainingExerciseThumbnail(").size - 1
        assertTrue("当天列表应有两处动作图，实际 $count", count >= 2)
    }
}
