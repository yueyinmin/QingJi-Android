package com.qingji.app.ui

import com.qingji.app.ui.screen.diaryTrainingLayerOnTop
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 日记页双 Tab 重叠残影真机回归（2026-12-20）：
 * 训练/心情两层常驻、只错开 4% 宽度，旧版靠顶层不透明盖住下层；
 * 自定义背景上线后页面底透明、卡片半透明（可调到 40%），
 * 非选中层从卡片和卡间空隙透出来，静止时两个 Tab 也重叠。
 * 修复口径：切换中入层在下保持不透明、出层在上单向淡出（交叉淡化
 * 中段两层都半透明会闪，2026-12-20 mulin 点名），静止时非选中层
 * alpha=0 且清语义、选中层回顶层——出层恒在上会让 alpha=0 的
 * 非选中层挂着 blockGestures 全屏吃点击，「日记页点不动了」
 * （2026-12-20 mulin）；隐私锁开/关两条分支都要有。
 */
class DiaryTabGhostRegressionTest {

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
    fun inactiveDiaryTabFadesToZeroInBothBranches() {
        val src = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/DiaryScreen.kt"
        )
        // 隐私锁 / 无隐私锁两条分支各一份，少一份就是漏修
        assertTrue(
            "训练层：选中时不透明入层、未选中时上层淡出（两条分支）",
            src.split("alpha = if (trainingTab) 1f else 1f - dualProgress").size - 1 >= 2
        )
        assertTrue(
            "心情层：选中时不透明入层、未选中时上层淡出（两条分支）",
            src.split("alpha = if (trainingTab) dualProgress else 1f").size - 1 >= 2
        )
        assertTrue(
            "z 序由 diaryTrainingLayerOnTop 决定（两条分支各两层）",
            src.split(".zIndex(if (trainingOnTop) 1f else 0f)").size - 1 >= 2 &&
                src.split(".zIndex(if (trainingOnTop) 0f else 1f)").size - 1 >= 2
        )
        assertTrue(
            "悬浮列恒压两层之上（两条分支）",
            src.split(".zIndex(2f)").size - 1 >= 2
        )
        assertTrue(
            "静止时非选中层语义必须清掉，读屏不读另一 Tab",
            src.split("clearAndSetSemantics").size - 1 >= 4
        )
    }

    @Test
    fun foodCalendarThirdTabRemovedHomeEntryKept() {
        // 2026-12-27 mulin 定：饮食日历与首页月历重复，删日记第三 Tab，
        // 只留训练/心情双 Tab；首页点日期进独立月历页的入口保留。
        val diary = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/DiaryScreen.kt"
        )
        assertFalse(diary.contains("FoodCalendarContent("))
        assertFalse(diary.contains("foodTab"))
        val components = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/training/TrainingComponents.kt"
        )
        assertTrue(components.contains("val cellWidth = maxWidth / 2"))
        assertTrue(
            components.contains("listOf(0 to s(\"训练日记\"), 1 to s(\"心情日记\"))")
        )
        val home = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/HomeScreen.kt"
        )
        assertTrue(home.contains(".pressable { onOpenFoodCalendar() }"))
        val root = sourceOf(
            "app/src/main/java/com/qingji/app/ui/navigation/QingJiAppRoot.kt"
        )
        assertTrue(root.contains("composable(QingJiRoutes.FoodCalendar)"))
    }

    @Test
    fun settledSelectedLayerOnTopSoDiaryStaysClickable() {
        // 停稳：选中层在顶层，非选中 alpha=0 层在下，不吃点击/滚动
        assertTrue(diaryTrainingLayerOnTop(trainingTab = true, progress = 0f))
        assertFalse(diaryTrainingLayerOnTop(trainingTab = false, progress = 1f))
        // 切到心情中：训练出层在上淡出，心情入层在下不透明
        assertTrue(diaryTrainingLayerOnTop(trainingTab = false, progress = 0.5f))
        // 切回训练中：心情出层在上淡出，训练入层在下不透明
        assertFalse(diaryTrainingLayerOnTop(trainingTab = true, progress = 0.5f))
        // 快速反向连点同理：刚点回训练、progress 还在 1 附近，心情仍在上淡出
        assertFalse(diaryTrainingLayerOnTop(trainingTab = true, progress = 0.99f))
        assertTrue(diaryTrainingLayerOnTop(trainingTab = false, progress = 0.01f))
    }
}
