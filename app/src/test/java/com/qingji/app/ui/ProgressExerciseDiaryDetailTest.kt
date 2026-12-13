package com.qingji.app.ui

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 进展页运动日记动作明细：场次行可展开看具体动作（组数/次数/重量），
 * 与首页近7天消耗共用同一 SessionExerciseDetail 实现，数据同源 trainingVm。
 */
class ProgressExerciseDiaryDetailTest {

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
    fun progressDiaryExpandsSessionDetailWithSharedComponent() {
        val renderer = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/progress/ProgressCardRenderer.kt"
        )
        assertTrue("运动日记应有展开状态", renderer.contains("expandedSession"))
        assertTrue(
            "展开应复用首页同一明细组件",
            renderer.contains("SessionExerciseDetail(") &&
                renderer.contains("workoutExercises = data.workoutExercises") &&
                renderer.contains("workoutCardio = data.workoutCardio")
        )
        // 整行点击展开，不再放「动作明细」按钮字样；展开态主题淡底 + 箭头
        assertTrue("场次行应整行点击展开", renderer.contains("softRowClickable"))
        assertTrue(
            "不应再有动作明细按钮字样",
            !renderer.contains("s(\"动作明细\")")
        )
    }

    @Test
    fun homeWeekCardUsesSameSharedDetail() {
        val weekCards = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/ProgressWeekCards.kt"
        )
        assertTrue("共享明细组件应定义在 ProgressWeekCards", weekCards.contains("fun SessionExerciseDetail("))
        assertTrue("首页近7天应调用共享明细", weekCards.contains("SessionExerciseDetail(") && weekCards.contains("sessionUuid = row.sessionUuid"))
    }

    @Test
    fun detailDataPlumbedFromTrainingViewModel() {
        val root = sourceOf(
            "app/src/main/java/com/qingji/app/ui/navigation/QingJiAppRoot.kt"
        )
        val progressBlock = root
            .substringAfter("composable(QingJiTab.Progress.route)")
            .substringBefore("composable(QingJiTab.Diary.route)")
        assertTrue(
            "进展页应从 trainingVm 取动作明细",
            progressBlock.contains("trainingVm.allWorkoutExercises") &&
                progressBlock.contains("trainingVm.allWorkoutCardio") &&
                progressBlock.contains("trainingWorkoutExercises = trainingWorkoutExercises")
        )
        val screen = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/ProgressScreen.kt"
        )
        assertTrue(
            "ProgressScreen 应把明细传进 ProgressCardData",
            screen.contains("workoutExercises = trainingWorkoutExercises") &&
                screen.contains("workoutCardio = trainingWorkoutCardio")
        )
    }
}
