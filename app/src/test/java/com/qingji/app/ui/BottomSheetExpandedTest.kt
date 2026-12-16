package com.qingji.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 底部弹窗默认全展开（2026-12-17 真机反馈：记一组围度刚点出来只显示上半截，
 * 保存按钮要上滑才露出来）。根因是共用骨架 AppBottomSheet 的
 * skipPartiallyExpanded 默认 false，约二十处调用方都没传参、全部停在半屏档；
 * 另有滚轮选择与睡眠记录两处裸 ModalBottomSheet 根本没给 sheetState。
 * 这里锁住默认全展开，防止新弹窗又退回半屏档。真机观感仍待验收。
 */
class BottomSheetExpandedTest {

    private fun sourceOf(relative: String): String {
        var dir = File(System.getProperty("user.dir") ?: ".")
        repeat(6) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: return@repeat
        }
        return ""
    }

    @Test
    fun `所有底部弹窗默认全展开不停半屏档`() {
        val dialogs = sourceOf(
            "app/src/main/java/com/qingji/app/ui/components/AppDialogs.kt"
        )
        assertTrue("找不到 AppDialogs 源码", dialogs.isNotBlank())
        assertTrue(
            "AppBottomSheet 默认必须跳过半屏档",
            dialogs.contains("skipPartiallyExpanded: Boolean = true")
        )

        val wheel = sourceOf(
            "app/src/main/java/com/qingji/app/ui/components/ExerciseWheelPickers.kt"
        )
        assertTrue("找不到 ExerciseWheelPickers 源码", wheel.isNotBlank())
        assertTrue(
            "两个滚轮弹层都必须全展开",
            wheel.split("rememberModalBottomSheetState(skipPartiallyExpanded = true)").size == 3
        )

        val sleep = sourceOf(
            "app/src/main/java/com/qingji/app/ui/screen/SleepScreen.kt"
        )
        assertTrue("找不到 SleepScreen 源码", sleep.isNotBlank())
        assertTrue(
            "睡眠记录弹层必须全展开",
            sleep.contains("rememberModalBottomSheetState(skipPartiallyExpanded = true)")
        )

        // 全仓不许再出现显式半屏档
        val mainRoot = listOf(
            File("app/src/main/java"),
            File("../app/src/main/java")
        ).firstOrNull { it.exists() }
        if (mainRoot != null) {
            val offenders = mainRoot.walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .filter { it.readText().contains("skipPartiallyExpanded = false") }
                .map { it.name }
                .toList()
            assertTrue("不得显式停半屏档: $offenders", offenders.isEmpty())
        }
        assertFalse(dialogs.contains("skipPartiallyExpanded: Boolean = false"))
        // 纠正口径：一屏放得下直接展开，超屏限高滚动而非撑满/藏下半截
        assertTrue(dialogs.contains("scrollableContent: Boolean = false"))
        assertTrue(dialogs.contains("heightIn(max = maxContentHeight)"))
        assertTrue(dialogs.contains(".verticalScroll(rememberScrollState())"))
    }
}
