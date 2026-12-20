package com.qingji.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * QJ-UI-TOPBAR-SEAMLESS：二级页顶栏与页面背景同色，消除状态栏/顶栏/内容三段割裂。
 * 沿用项目惯例做静态源码断言；实际观感由真机人工验收覆盖。
 */
class TopBarSeamlessTest {

    private fun sourceOf(relative: String): String {
        var dir = File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: return ""
        }
        return ""
    }

    private val widgets by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/components/FormWidgets.kt")
    }

    @Test
    fun `PageTopBar 背景与页面同色而非卡片色`() {
        val body = widgets.substring(
            widgets.indexOf("fun PageTopBar("),
            widgets.indexOf("fun PageTopBar(") + 1200
        )
        // 语义断言：只要顶栏引用页面背景 token 即可，不锁死某个 Compose API 写法。
        val usesPageBackground = body.contains("ScreenBackground") || body.contains("PageBackground")
        assertTrue("顶栏必须使用页面背景 token 与状态栏/内容区连续", usesPageBackground)
        assertFalse(
            "顶栏不能再用卡片色背景，否则深色下夹一条灰带",
            body.contains(".background(CardWhite)") || body.contains("background(CardWhite")
        )
    }

    @Test
    fun `首页顶部遮罩用渐变色延伸到状态栏`() {
        val root = sourceOf("app/src/main/java/com/qingji/app/ui/navigation/QingJiAppRoot.kt")
        // 首页遮罩必须是渐变色本身，否则不透明页面底色会把状态栏段渐变盖没。
        assertTrue(root.contains("if (onHome) GradientStart else ScreenBackground"))
        assertTrue(root.contains("if (onHome) homeMaskBottom else ScreenBackground"))
        // 尾部同色降透明度，不用 Transparent 黑插值出灰边、标题不发虚。
        assertTrue(root.contains("maskBottom.copy(alpha = 0f)"))
    }

    @Test
    fun `状态栏保持 edge-to-edge 且根布局用页面背景`() {
        val main = sourceOf("app/src/main/java/com/qingji/app/MainActivity.kt")
        val root = sourceOf("app/src/main/java/com/qingji/app/ui/navigation/QingJiAppRoot.kt")
        assertTrue(main.contains("enableEdgeToEdge()"))
        assertTrue(root.contains("background(ScreenBackground)"))
    }
}
