package com.qingji.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.4.8：发布版必须自动弹更新说明，防止 1.4.6/1.4.7 的
 * `BuildConfig.DEBUG` 门控被无意加回来（当年为规避闪退把发布版整个禁掉）。
 * 沿用项目惯例做静态源码断言；实际弹窗观感与关闭不闪退由真机验收覆盖。
 */
class UpdateNoticeReleaseTest {

    private fun sourceOf(relative: String): String {
        var dir = File(System.getProperty("user.dir") ?: ".")
        repeat(6) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: return@repeat
        }
        return ""
    }

    private val mainActivity by lazy {
        sourceOf("app/src/main/java/com/qingji/app/MainActivity.kt")
    }

    private val dialog by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/components/UpdateNoticeDialog.kt")
    }

    @Test
    fun `发布版更新弹窗没有 DEBUG 门控`() {
        val body = mainActivity.substring(
            mainActivity.indexOf("版本更新提示"),
            mainActivity.indexOf("版本更新提示") + 1600
        )
        assertFalse(
            "发布版必须自动弹更新说明，不能再给弹窗加 BuildConfig.DEBUG 条件",
            body.contains("if (BuildConfig.DEBUG")
        )
        assertTrue("必须仍然判断引导流程已完成", body.contains("settings.onboardingDone"))
        assertTrue("弹窗必须用 BuildConfig.VERSION_CODE 判断待更新", body.contains("pendingReleases"))
    }

    @Test
    fun `弹窗确认按钮用原生 TextButton 而非自定义 pressable`() {
        // 1.4.6 的闪退根因：自定义 Box + pressable 在 Dialog 里点击会退回桌面。
        assertTrue("确认按钮必须保留 TextButton 修复", dialog.contains("TextButton(onClick = onDismiss)"))
        assertFalse(
            "确认按钮不能再退回自定义 pressable 写法",
            dialog.contains("pressable { onDismiss() }")
        )
    }
}
