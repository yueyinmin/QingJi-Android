package com.qingji.app.ui

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 日记页双 Tab 重叠残影真机回归（2026-12-20）：
 * 训练/心情两层常驻、只错开 4% 宽度，旧版靠顶层不透明盖住下层；
 * 自定义背景上线后页面底透明、卡片半透明（可调到 40%），
 * 非选中层从卡片和卡间空隙透出来，静止时两个 Tab 也重叠。
 * 修复口径：入层在下保持不透明、出层在上单向淡出（交叉淡化
 * 中段两层都半透明会闪，2026-12-20 mulin 点名），静止时非选中层
 * alpha=0 且清语义；隐私锁开/关两条分支都要有。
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
            src.split("alpha = if (trainingTab) 1f else 1f - progress.value").size - 1 >= 2
        )
        assertTrue(
            "心情层：选中时不透明入层、未选中时上层淡出（两条分支）",
            src.split("alpha = if (trainingTab) progress.value else 1f").size - 1 >= 2
        )
        assertTrue(
            "出层恒在上层、z 序不翻转（两条分支各两层）",
            src.split(".zIndex(if (trainingTab) 0f else 1f)").size - 1 >= 2 &&
                src.split(".zIndex(if (trainingTab) 1f else 0f)").size - 1 >= 2
        )
        assertTrue(
            "静止时非选中层语义必须清掉，读屏不读另一 Tab",
            src.split("clearAndSetSemantics").size - 1 >= 4
        )
    }
}
