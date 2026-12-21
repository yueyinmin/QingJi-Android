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
            widgets.indexOf("fun PageTopBar(") + 2000
        )
        // 2026-12-21 mulin：仿 AI 页顶部，无白色遮罩整行、圆钮浮背景。
        // 顶栏本身不铺任何整行底色（背景图连续透上来），按钮走功能层圆钮。
        assertTrue("顶栏按钮必须用功能层圆钮浮在背景上", body.contains("SurfaceFloating"))
        assertTrue("顶栏返回必须是圆钮", body.contains("CircleShape"))
        assertFalse(
            "顶栏不能再用卡片色背景，否则深色下夹一条灰带",
            body.contains(".background(CardWhite)") || body.contains("background(CardWhite")
        )
    }

    @Test
    fun `所有页面不画装饰渐变 首页蒙版只许羽化到透明`() {
        val root = sourceOf("app/src/main/java/com/qingji/app/ui/navigation/QingJiAppRoot.kt")
        val home = sourceOf("app/src/main/java/com/qingji/app/ui/screen/HomeScreen.kt")
        // 2026-12-20 mulin：所有页面装饰渐变去掉。根层只用纯色盖状态栏，
        // 首页不再画 250dp 顶部渐变层；AI 头像上方白色遮挡也已去掉
        // （气泡透明淡出，断言在 ChatComposerDockHeightTest）。
        assertFalse(root.contains("Brush.verticalGradient"))
        assertFalse(root.contains("GradientStart"))
        assertTrue(root.contains(".height(statusBarTopDp)"))
        assertFalse(home.contains("GradientStart"))
        // 唯一例外（2026-12-21 mulin：人格层后面黑色遮罩与壁纸割裂）：
        // 花壁纸对比度蒙版不再是纯黑矩形硬边，改羽化渐隐到透明融进壁纸；
        // 这是功能性淡出不是装饰渐变，且必须走 PERSONA_SCRIM_STOPS
        // （末端 alpha=0，曲线断言在 HomePersonaHeroTest），不许另画彩色渐变。
        assertTrue(home.contains("PERSONA_SCRIM_STOPS"))
        assertTrue(home.contains("personaScrimHeightDp"))
    }

    @Test
    fun `状态栏保持 edge-to-edge 且根布局用页面背景`() {
        val main = sourceOf("app/src/main/java/com/qingji/app/MainActivity.kt")
        val root = sourceOf("app/src/main/java/com/qingji/app/ui/navigation/QingJiAppRoot.kt")
        assertTrue(main.contains("enableEdgeToEdge()"))
        assertTrue(root.contains("background(ScreenBackground)"))
    }
}
