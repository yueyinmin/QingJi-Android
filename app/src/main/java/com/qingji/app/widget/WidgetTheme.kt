package com.qingji.app.widget

import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.glance.LocalContext
import androidx.glance.unit.ColorProvider

/**
 * V2.1 阶段B：深浅色主题。
 *
 * 不依赖 App Activity 主题状态（Widget 在 App 未启动时也要正确显示），
 * 直接从系统 Configuration.uiMode 判断。Glance 在 provideContent 内可用 LocalContext。
 */
data class WidgetPalette(
    val card: Color,
    val text: Color,
    val sub: Color,
    val green: Color,
    val greenLight: Color,
    val overLimit: Color,
    val warnOrange: Color,
    val divider: Color,
    val macroProtein: Color,
    val macroCarb: Color,
    val macroFat: Color
) {
    fun provider(c: Color) = ColorProvider(c)
}

object WidgetTheme {
    /**
     * QJ-DESIGN-SYSTEM-V1：色值与 App 全局色板对齐。
     * Glance 不能读取 Compose State，因此这里是「适配映射」而非第二套品牌定义：
     * 每个值对应 Color.kt / AccentThemes / MultiColor 的同一色值。
     */
    val LIGHT = WidgetPalette(
        card = Color(0xFFFFFFFF),                 // SurfacePrimary light
        text = Color(0xFF263B33),                 // TextPrimary light
        sub = Color(0xFF55665C),                  // TextSecondary light
        green = Color(0xFF1F8A70),                // BrandPrimary light (松绿)
        greenLight = Color(0xFFE8F5EF),           // SurfaceSelected light
        overLimit = Color(0xFFE5544B),            // Danger light
        warnOrange = Color(0xFFF5A623),           // Warning light
        divider = Color(0xFFEEF0F0),              // Divider light
        macroProtein = Color(0xFF5B8DEF),         // MultiColor.MacroProtein
        macroCarb = Color(0xFF1F8A70),            // MultiColor.MacroCarb
        macroFat = Color(0xFFF5A623)              // MultiColor.MacroFat
    )

    /** 深色：纯黑 A 版，与 App 内一致——极暗卡片、灰白字、压暗绿。 */
    val DARK = WidgetPalette(
        card = Color(0xFF0B0D0C),                 // SurfacePrimary dark（极暗卡片）
        text = Color(0xFFD3D9D1),                 // TextPrimary dark（灰白）
        sub = Color(0xFF8B968D),                  // TextSecondary dark
        green = Color(0xFF4FA67F),                // BrandPrimary dark（压暗绿）
        greenLight = Color(0xFF14231C),           // SurfaceSelected dark
        overLimit = Color(0xFFE06A62),            // Danger dark
        warnOrange = Color(0xFFD18A2D),           // Warning dark
        divider = Color(0xFF1D2420),              // Divider dark
        macroProtein = Color(0xFF6E93CC),
        macroCarb = Color(0xFF3E9B7D),
        macroFat = Color(0xFFCC9A45)
    )

    fun isDark(context: Context): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    fun of(context: Context): WidgetPalette = if (isDark(context)) DARK else LIGHT

    /** 供非 Composable 的 Repository/测试使用。 */
    @Composable
    fun current(): WidgetPalette = of(LocalContext.current)
}
