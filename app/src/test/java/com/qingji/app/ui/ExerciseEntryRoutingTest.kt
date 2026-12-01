package com.qingji.app.ui

import com.qingji.app.ui.navigation.QingJiRoutes
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * QJ-SPORTS-ENTRY-FINAL-01：首页七天运动消耗「+ 记一次」必须和「记一笔」共用
 * 同一个运动二级选择弹层，而不是直接跳旧 ExercisePickerScreen。
 *
 * 这里直接校验导航层的接线；分支行为由真机 UI 验收覆盖。
 */
class ExerciseEntryRoutingTest {

    private val rootSource: String by lazy {
        val relative = "app/src/main/java/com/qingji/app/ui/navigation/QingJiAppRoot.kt"
        var dir = java.io.File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = java.io.File(dir, relative)
            if (candidate.exists()) return@lazy candidate.readText()
            dir = dir.parentFile ?: return@lazy throw AssertionError("找不到 $relative")
        }
        throw AssertionError("向上 6 层仍找不到 $relative，user.dir=${System.getProperty("user.dir")}")
    }

    @Test
    fun weeklyCardUsesSharedExerciseChoiceEntry() {
        val homeBlock = rootSource
            .substringAfter("composable(QingJiTab.Home.route)")
            .substringBefore("composable(QingJiTab.Progress.route)")

        assertTrue(
            "首页七天卡应复用共享的 openExerciseChoiceSheet",
            homeBlock.contains("onOpenExercise = openExerciseChoiceSheet")
        )
        assertFalse(
            "首页七天卡不得再直接跳 ExercisePicker",
            homeBlock.contains("onOpenExercise = { navController.navigate(QingJiRoutes.ExercisePicker) }")
        )
    }

    @Test
    fun addRecordSheetUsesSharedExerciseChoiceEntry() {
        assertTrue(
            "记一笔的运动入口也应走同一个 lambda",
            rootSource.contains("showAddSheet = false") &&
                rootSource.contains("openExerciseChoiceSheet()")
        )
    }

    @Test
    fun aerobicLibraryIsFullScreenWithoutMainBottomBar() {
        assertTrue(
            "有氧库是二级页，必须隐藏主导航底栏",
            QingJiRoutes.AerobicLibrary in QingJiRoutes.fullScreenRoutes
        )
    }

    @Test
    fun ciUnpacksCardioPngAssets() {
        val relative = ".github/workflows/build-apk.yml"
        var dir = java.io.File(System.getProperty("user.dir"))
        var workflow: String? = null
        repeat(6) {
            val candidate = java.io.File(dir, relative)
            if (candidate.exists()) {
                workflow = candidate.readText()
                return@repeat
            }
            dir = dir.parentFile ?: throw AssertionError("找不到 $relative")
        }
        val text = workflow ?: throw AssertionError("向上 6 层仍找不到 $relative")
        assertTrue(
            "CI 必须解压 22 条有氧单帧 PNG，否则正式包里有氧库会显示首字占位",
            text.contains("docs/exercise-cardio-22/exercises_cardio_png.zip") &&
                text.contains("unzip -q docs/exercise-cardio-22/exercises_cardio_png.zip")
        )
    }

    @Test
    fun choiceBranchesDoNotUseLegacyPickerRoute() {
        val choiceBlock = rootSource
            .substringAfter("if (showExerciseChoiceSheet)")
            .substringBefore("// V2 工单：统一的喝水记录弹层")

        assertTrue(choiceBlock.contains("QingJiRoutes.AerobicLibrary"))
        assertTrue(choiceBlock.contains("QingJiRoutes.TrainingActive"))
        assertFalse(choiceBlock.contains("QingJiRoutes.ExercisePicker"))
        assertNotEquals(QingJiRoutes.ExercisePicker, QingJiRoutes.AerobicLibrary)
        assertNotEquals(QingJiRoutes.ExercisePicker, QingJiRoutes.TrainingActive)
    }
}
