package com.qingji.app.ui

import com.qingji.app.ui.screen.training.trainingCategoryLabels
import com.qingji.app.ui.screen.progress.exerciseWeekLabelRows
import com.qingji.app.ui.screen.training.weekTrainingLabels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 训练分类标签（2026-12-16 mulin 口径）：训练后按当天动作的分类自动打标签，
 * 如背部动作多标「背部训练」；不拿训练备注和动作名当标签。
 * 进展页运动日记周历与历史/当天记录列表（SessionRow）共用同一生成逻辑，月历只绿点不打标签。
 */
class TrainingWeekLabelsTest {

    @Test
    fun `背部动作生成背部训练而不是动作名`() {
        // 杠铃划船/高位下拉在动作库分类都是 back
        assertEquals(listOf("背部训练"), trainingCategoryLabels(listOf("back", "back")))
        // 动作名/训练备注不是分类 key，传进来也不产生标签
        assertEquals(
            emptyList<String>(),
            trainingCategoryLabels(listOf("杠铃划船", "胸部强化"))
        )
    }

    @Test
    fun `七类分类各生成对应训练标签`() {
        assertEquals(listOf("胸部训练"), trainingCategoryLabels(listOf("chest")))
        assertEquals(listOf("背部训练"), trainingCategoryLabels(listOf("back")))
        assertEquals(listOf("肩部训练"), trainingCategoryLabels(listOf("shoulders")))
        assertEquals(listOf("手臂训练"), trainingCategoryLabels(listOf("arms")))
        assertEquals(listOf("腿部训练"), trainingCategoryLabels(listOf("legs")))
        assertEquals(listOf("核心训练"), trainingCategoryLabels(listOf("core")))
        assertEquals(listOf("拉伸训练"), trainingCategoryLabels(listOf("mobility")))
    }

    @Test
    fun `多分类按动作数降序同数按首次出现超出加N`() {
        // back 3 个、chest 2 个、legs 1 个 → 背部、胸部、+1
        assertEquals(
            listOf("背部训练", "胸部训练", "+1"),
            trainingCategoryLabels(listOf("chest", "back", "legs", "back", "chest", "back"))
        )
        // 同数按首次出现：legs 先于 core
        assertEquals(
            listOf("腿部训练", "核心训练"),
            trainingCategoryLabels(listOf("legs", "core"))
        )
        assertEquals(
            listOf("核心训练", "腿部训练"),
            trainingCategoryLabels(listOf("core", "legs"))
        )
    }

    @Test
    fun `查不到分类的动作不产生标签全查不到时兜底力量训练`() {
        // 老记录/动作已删：空串或未知分类不产生标签，其余动作照常
        assertEquals(
            listOf("背部训练"),
            trainingCategoryLabels(listOf("", "deleted-exercise", "back"), hasTraining = true)
        )
        // 当天有训练但全查不到 → 兜底力量训练
        assertEquals(
            listOf("力量训练"),
            trainingCategoryLabels(listOf("", "unknown"), hasTraining = true)
        )
        // 没训练不打标签
        assertEquals(emptyList<String>(), trainingCategoryLabels(emptyList()))
        assertEquals(emptyList<String>(), trainingCategoryLabels(listOf("")))
    }

    @Test
    fun `标签限长截断最多2个超出加N`() {
        assertEquals(listOf("背部训练", "腹部训练"), weekTrainingLabels(listOf("背部训练", "腹部训练")))
        assertEquals(
            listOf("很长的训练名…", "深蹲", "+2"),
            weekTrainingLabels(listOf("很长的训练名称啊啊", "深蹲", "卧推", "硬拉"))
        )
        assertEquals(emptyList<String>(), weekTrainingLabels(listOf(" ", "")))
    }

    @Test
    fun `周历两行标签收纳`() {
        assertEquals(listOf("", ""), exerciseWeekLabelRows(emptyList()))
        assertEquals(listOf("步行", ""), exerciseWeekLabelRows(listOf("步行")))
        assertEquals(listOf("腿部训练", "步行"), exerciseWeekLabelRows(listOf("腿部训练", "步行")))
        assertEquals(listOf("背部训练", "+2"),
            exerciseWeekLabelRows(listOf("背部训练", "胸部训练", "+1")))
    }

    @Test
    fun `围度照片合并一入口取消删待保存照片`() {
        val renderer = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/progress/ProgressCardRenderer.kt"
        )
        assertTrue(renderer.contains("showAddButton = false"))
        assertTrue(renderer.contains("身体围度 · 进度照片"))
        val screen = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/ProgressScreen.kt"
        )
        assertTrue("只预填今天围度", screen.contains("it.date == AppClock.today()"))
        assertTrue("取消删待保存照片", screen.contains("pendingPhotoPath?.let { photoStore.delete(it) }"))
        assertTrue("全空不写空围度", screen.contains("if (hasMeasure) vm.saveBodyMeasure(measure)"))
    }

    private fun sourceOf(relative: String): String {
        var dir = File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: return ""
        }
        return ""
    }

    @Test
    fun `周历并入运动日记训练页无周视图`() {
        val training = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/training/TrainingDiaryContent.kt"
        )
        assertTrue("TrainingDiaryContent 应存在", training.isNotEmpty())
        assertFalse("训练日记已取消周视图", training.contains("TrainingWeekCard"))
        assertFalse("训练日记不再有月/周切换", training.contains("weekMode"))
        val renderer = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/progress/ProgressCardRenderer.kt"
        )
        val weekHeader = renderer.substringAfter("private fun ExerciseWeekHeader(")
        assertTrue("运动日记周历应按分类生成标签", weekHeader.contains("trainingCategoryLabels("))
        assertTrue(
            "周历应通过 exerciseUuid 查分类",
            weekHeader.contains("categoryByExerciseUuid[it.exerciseUuid]")
        )
        assertTrue("周历不显示时间和千卡、只留标签",
            !weekHeader.contains("dayMinutes") && !weekHeader.contains("dayKcal") &&
                !weekHeader.contains("weekMinutes") && !weekHeader.contains("weekKcal") &&
                weekHeader.contains("Modifier.height(42.dp)"))
        assertTrue("健康同步有氧不兜底力量、按项目名打标签",
            weekHeader.contains("hasTraining = strengthExercises.isNotEmpty()") &&
                weekHeader.contains("HealthExerciseNames.shortLabel"))
        assertTrue("运动日记周历绿块标签应整列宽居中、正对日期中心",
            weekHeader.contains("Modifier.fillMaxWidth().height(42.dp)") &&
                weekHeader.contains("Box(Modifier.fillMaxWidth().height(20.dp), contentAlignment = Alignment.Center)"))
        val sessionRow = training.substringAfter("private fun SessionRow(")
        assertTrue("历史/当天列表应显示同一分类标签", sessionRow.contains("trainingCategoryLabels("))
    }
}
