package com.qingji.app.ui.theme

import java.io.File
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2026-12-21 晚 mulin 截图批：轨道/容器半透明、日间设置透明、
 * 夜间大面积亮色压暗（Material dark tonal + WCAG）、饮水夜间回调、
 * 生理周期粉压暗加透明、木鱼功德可见/声音预加载/黑底状态栏。
 */
class NightTransparencyTest {

    private fun source(path: String): String =
        listOf(File("app/src/main/java/$path"), File("src/main/java/$path"))
            .first { it.exists() }.readText()

    private fun luminance(r: Int, g: Int, b: Int): Double {
        fun lin(c: Int): Double {
            val s = c / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b)
    }

    private fun contrastWithWhite(r: Int, g: Int, b: Int): Double =
        1.05 / (luminance(r, g, b) + 0.05)

    @Test
    fun `轨道容器分隔线 alpha 随卡片透明度且不实心`() {
        // 2026-12-27 饮食日历透明度全局化：默认卡 92% 时灰块/轨道约 50%。
        assertEquals(0.332f, grayBlockAlpha(0.4f), 0.001f)
        assertEquals(0.504f, grayBlockAlpha(0.92f), 0.001f)
        assertEquals(0.332f, trackAlpha(0.4f), 0.001f)
        assertEquals(0.504f, trackAlpha(0.92f), 0.001f)
        assertEquals(0.382f, containerAlpha(0.4f), 0.001f)
        assertEquals(0.554f, containerAlpha(0.92f), 0.001f)
        assertEquals(0.69f, dividerAlpha(0.4f), 0.001f)
        assertTrue(trackAlpha(1f) < 1f && containerAlpha(1f) < 1f)
    }

    @Test
    fun `日间卡片感知校正只在浅色有背景时`() {
        assertEquals(0.92f, effectiveCardAlpha(0.92f, dark = true, customBackground = true), 0.001f)
        assertEquals(0.92f, effectiveCardAlpha(0.92f, dark = false, customBackground = false), 0.001f)
        assertEquals(1f, effectiveCardAlpha(1f, dark = false, customBackground = true), 0.001f)
        assertTrue(effectiveCardAlpha(0.92f, dark = false, customBackground = true) < 0.90f)
        assertEquals(0.4f, effectiveCardAlpha(0.4f, dark = false, customBackground = true), 0.001f)
    }

    @Test
    fun `首页内容卡不透明下限92且数字走系统字体`() {
        // 2026-12-31 首页收口：壁纸保留，首页卡下限 92% 保可读；
        // 滑杆更实时跟随，关毛玻璃实心。
        assertEquals(0.92f, homeCardAlpha(0.4f, dark = false, customBackground = true), 0.001f)
        assertEquals(0.92f, homeCardAlpha(0.92f, dark = false, customBackground = true), 0.001f)
        assertEquals(0.96f, homeCardAlpha(0.96f, dark = false, customBackground = false), 0.001f)
        assertEquals(1f, homeCardAlpha(1f, dark = false, customBackground = true), 0.001f)
        val cards = source("com/qingji/app/ui/screen/HomeCards.kt")
        assertTrue(cards.contains("containerColor = HomeCardWhite"))
        assertTrue(cards.contains("FontFamily.SansSerif"))
        val home = source("com/qingji/app/ui/screen/HomeScreen.kt")
        assertTrue(home.contains("BottomSafeSpace + 24.dp"))
    }

    @Test
    fun `夜间扫描大绿卡 tonal 且白字对比过 WCAG`() {
        // 旧 #93BE9B 白字对比约 2.2 不过；夜间 #2F4A38 应远超 4.5。
        assertTrue(contrastWithWhite(0x93, 0xBE, 0x9B) < 4.5)
        assertTrue(contrastWithWhite(0x2F, 0x4A, 0x38) > 4.5)
        val color = source("com/qingji/app/ui/theme/Color.kt")
        assertTrue(color.contains("if (isDark) Color(0xFF2F4A38) else Color(0xFF93BE9B)"))
        // 生理周期夜间粉压暗，选中块白字对比过 4.5。
        assertTrue(contrastWithWhite(0xB4, 0x4F, 0x72) > 4.5)
        val cycle = source("com/qingji/app/ui/screen/cycle/CycleScreen.kt")
        assertTrue(cycle.contains("Color(0xFFB44F72)"))
        assertTrue("周期浅粉底须半透明", cycle.contains("containerAlpha"))
        assertTrue("周期警示底不许近白实心", !cycle.contains("private val WarnBg = Color(0xFFFFF6E0)"))
    }

    @Test
    fun `饮水夜间回调到压暗与原亮中间且小组件同步`() {
        val color = source("com/qingji/app/ui/theme/Color.kt")
        assertTrue(color.contains("dimWater(Color(0xFF97D3EE), 0.24f)"))
        assertTrue(color.contains("dimWater(Color(0xFFBCDCEA), 0.19f)"))
        assertTrue(color.contains("dimWater(Color(0xFFC7EAF6), 0.23f)"))
        val widget = source("com/qingji/app/widget/QingJiWidgets.kt")
        assertTrue(widget.contains("#73A1B5") && widget.contains("#98B6C4"))
        assertTrue("小组件旧压暗色不许回来", !widget.contains("#4F6E7D"))
    }

    @Test
    fun `柱状图轨道与进度条轨道走半透明 token`() {
        val week = source("com/qingji/app/ui/screen/ProgressWeekCards.kt")
        assertTrue(week.contains("background(ProgressTrackColor)"))
        assertTrue("柱状图轨道不许实心 PageBackground", !week.contains("background(PageBackground)"))
        val styled = source("com/qingji/app/ui/components/StyledProgressBar.kt")
        assertTrue(styled.contains("trackColor: Color = com.qingji.app.ui.theme.ProgressTrackColor"))
    }

    @Test
    fun `木鱼功德可见声音预加载黑底状态栏`() {
        val fish = source("com/qingji/app/ui/screen/WoodenFishScreen.kt")
        // 功德浮字在鱼身上方黑胶囊，不再白字压白鱼身。
        assertTrue(fish.contains("Alignment.TopCenter"))
        assertTrue(fish.contains("功德 +1"))
        // 声音预加载低延迟，敲击路径不现合成。
        assertTrue(fish.contains("KnockPlayer"))
        assertTrue(fish.contains("PERFORMANCE_MODE_LOW_LATENCY"))
        assertTrue(fish.contains("knockPlayer.prepare()"))
        assertTrue("旧现合成播放不许回来", !fish.contains("playKnock"))
        // 黑底同步状态栏浅色图标，离页恢复。
        assertTrue(fish.contains("isAppearanceLightStatusBars = false"))
        assertTrue(fish.contains("prevStatus"))
    }
}
