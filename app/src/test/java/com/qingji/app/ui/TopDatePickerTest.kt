package com.qingji.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 日期选择从顶部拉下（2026-12-21 mulin 截图：首页点左上日期，
 * 月历却从底部弹上来，方向对不上）。
 * 共用月历 MonthPickerSheet 改走 AppTopSheet，各页同款选日
 * （首页/日记/心情/进展/周期/睡眠/训练计划）方向一致；
 * 未来日期不可选的选日逻辑不变。真机动画观感仍待验收。
 */
class TopDatePickerTest {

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
    fun `月历选日从顶部拉下不再底部弹`() {
        val picker = sourceOf(
            "app/src/main/java/com/qingji/app/ui/components/MonthPickerSheet.kt"
        )
        assertTrue("找不到 MonthPickerSheet 源码", picker.isNotBlank())
        assertTrue("月历必须走顶部下拉面板", picker.contains("AppTopSheet("))
        assertFalse("月历不得再走底部弹层", picker.contains("AppBottomSheet("))
        // 选日逻辑不变：未来不可选、选中回调后向上收回
        assertTrue(picker.contains("val enabled = !isFuture"))
        assertTrue(picker.contains("requestDismiss()"))
    }

    @Test
    fun `顶部面板有遮罩和上下滑动动画`() {
        val dialogs = sourceOf(
            "app/src/main/java/com/qingji/app/ui/components/AppDialogs.kt"
        )
        assertTrue("找不到 AppDialogs 源码", dialogs.isNotBlank())
        assertTrue(dialogs.contains("fun AppTopSheet("))
        assertTrue("进入从上方落下", dialogs.contains("slideInVertically("))
        assertTrue("退出向上收回", dialogs.contains("slideOutVertically("))
        assertTrue("遮罩淡入淡出", dialogs.contains("background(DialogScrim)"))
        assertTrue("面板贴顶", dialogs.contains("Alignment.TopCenter"))
    }
}
