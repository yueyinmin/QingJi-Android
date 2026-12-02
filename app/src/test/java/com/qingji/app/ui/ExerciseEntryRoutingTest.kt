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

    private fun sourceOf(relative: String): String {
        var dir = java.io.File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = java.io.File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: throw AssertionError("找不到 $relative")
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
    fun addRecordSheetHasDirectAerobicAndTrainingCards() {
        val source = sourceOf("app/src/main/java/com/qingji/app/ui/screen/record/AddRecordSheet.kt")
        assertTrue("记一笔应保留记录有氧直达卡", source.contains("SheetWideCard(\"记录有氧\""))
        assertTrue("记一笔应保留开始训练直达卡", source.contains("SheetWideCard(\"开始训练\""))
        assertFalse("记一笔不应再把运动合成一个二级入口", source.contains("SheetWideCard(\"运动\""))
    }

    @Test
    fun emptyMealHidesDishCountHint() {
        val source = sourceOf("app/src/main/java/com/qingji/app/ui/screen/HomeCards.kt")
        val marker = "text = \"\${items.size} 道菜 · 查看明细\""
        val idx = source.indexOf(marker)
        assertTrue("找不到餐次明细文案", idx >= 0)
        val before = source.substring(maxOf(0, idx - 400), idx)
        assertTrue("空餐次必须隐藏「0 道菜」文案", before.contains("if (items.isNotEmpty())"))
    }

    @Test
    fun dailyReviewChipUsesStableLabelAndSelectedDate() {
        val source = sourceOf("app/src/main/java/com/qingji/app/ui/screen/HomeScreen.kt")
        assertTrue("复盘胶囊文案必须固定为复盘今日", source.contains("text = s(\"复盘今日\")"))
        assertFalse("复盘胶囊不得再把日期拼进文案", source.contains("复盘\${state.date}"))
        assertTrue("复盘目标仍应传当前选中日期", source.contains("onOpenDailyReview(state.date)"))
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
