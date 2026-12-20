package com.qingji.app.ui

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 日记页双 Tab 重叠残影真机回归（2026-12-20）：
 * 训练/心情两层常驻、只错开 4% 宽度，旧版靠顶层不透明盖住下层；
 * 自定义背景上线后页面底透明、卡片半透明（可调到 40%），
 * 非选中层从卡片和卡间空隙透出来，静止时两个 Tab 也重叠。
 * 修复口径：两层 alpha 随同一个 progress 交叉淡入淡出，
 * 静止时非选中层 alpha=0 且清语义；隐私锁开/关两条分支都要有。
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
            "训练层 alpha 必须随 progress 淡出（两条分支）",
            src.split("alpha = 1f - progress.value").size - 1 >= 2
        )
        assertTrue(
            "心情层 alpha 必须随 progress 淡入（两条分支）",
            src.split("alpha = progress.value").size - 1 >= 2
        )
        assertTrue(
            "静止时非选中层语义必须清掉，读屏不读另一 Tab",
            src.split("clearAndSetSemantics").size - 1 >= 4
        )
    }
}
