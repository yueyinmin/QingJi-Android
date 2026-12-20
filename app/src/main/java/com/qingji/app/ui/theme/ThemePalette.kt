package com.qingji.app.ui.theme

import androidx.compose.ui.graphics.Color
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * ============================================================
 * 全局多主题 Palette（QJ-UI-THEME-VISUAL-REWORK-V1）
 * ------------------------------------------------------------
 * 20 套主题各有自己的主色，但背景/卡片/弹窗/分隔线以前是全局固定色，
 * 切主题只换按钮。这里为每套主题 × 深浅模式生成一套完整 Token。
 *
 * 生成规则（不是把主色降透明度铺满页面）：
 * - 深色：纯黑 A 版（2026-12-20 mulin 选定）——画布纯黑 #000000
 *   （OLED 灭点省电），卡片极暗（约 #0B0D0C），主字灰白、主色压暗，
 *   治旧版近纯白字 + 亮绿的刺眼。
 * - 浅色：以主题色相做极轻微染色（饱和度 ≤ 0.09），近白背景 + 柔和卡片。
 * - 卡片永远比页面亮一档；弹层/弹窗再亮一档；分隔线低对比。
 *
 * 每个 Token 都从同一个 Palette 出，Color.kt 的旧入口与 MaterialTheme
 * 的 ColorScheme 都读它，杜绝「两套颜色并存」。
 * ============================================================
 */
data class ThemePalette(
    val key: String,
    val dark: Boolean,

    // 页面与容器
    val pageBackground: Color,
    val pageBackgroundTop: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceVariant: Color,
    val surfaceSelected: Color,
    val surfaceInput: Color,
    val surfaceNavigation: Color,
    val surfaceDialog: Color,
    val surfaceSheet: Color,

    // 文字
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val textOnPrimary: Color,
    val textOnAccent: Color,

    // 边界与分隔
    val divider: Color,
    val dividerStrong: Color,
    val outline: Color,
    val outlineVariant: Color,
    val disabledContainer: Color,

    // 品牌与状态
    val primary: Color,
    val primaryDark: Color,
    val primarySoft: Color,
    val selected: Color,
    val progressTrack: Color,
    val progressFill: Color,
    val focusIndicator: Color,

    // 顶部渐变（由当前主题色相生成，不再固定松绿）
    val gradientStart: Color,
    val gradientMiddle: Color,
    val gradientEnd: Color
)

object ThemePalettes {

    private val cache = ConcurrentHashMap<String, ThemePalette>()

    /** 20 套主题 × 2 模式，按 key+dark 缓存；未知 key 由 AccentThemes.byKey 回落到松绿。 */
    fun of(key: String?, dark: Boolean): ThemePalette {
        val spec = AccentThemes.byKey(key)
        val cacheKey = "${spec.key}|$dark"
        return cache.getOrPut(cacheKey) { build(spec, dark) }
    }

    private fun build(spec: AccentThemes.Spec, dark: Boolean): ThemePalette {
        val accent = Color(if (dark) spec.darkMain else spec.lightMain)
        val hue = hueOf(accent)

        return if (dark) buildDark(spec, hue) else buildLight(spec, hue)
    }

    private fun buildDark(spec: AccentThemes.Spec, themeHue: Float): ThemePalette {
        // 2026-12-20 mulin 选定纯黑 A 版（极暗卡片）：画布纯黑 #000000，
        // OLED 像素不亮、省电；卡片只比纯黑亮一丝（约 #0B0D0C）保分层。
        // 夜间刺眼的根源不是背景不够黑，是近纯白字（旧明度 0.95）+ 亮绿
        // 在暗底上对比拉太满，所以主字压到灰白（约 #D3D9D1）、次字约
        // #8B968D、主色压暗（松绿约 #4FA67F）、分隔线压到极暗。
        // 20 套主题色都按同一明度/饱和度生成，不再用各自的亮色 darkMain。
        val base = 0.72f * 205f + 0.28f * themeHue
        val page = Color.Black
        val primary = hsl(themeHue, 0.38f, 0.46f)
        val soft = hsl(themeHue, 0.30f, 0.10f)
        return ThemePalette(
            key = spec.key,
            dark = true,
            pageBackground = page,
            pageBackgroundTop = page,
            surface = hsl(base, 0.10f, 0.045f),
            surfaceElevated = hsl(base, 0.10f, 0.070f),
            surfaceVariant = hsl(base, 0.10f, 0.035f),
            surfaceSelected = hsl(themeHue, 0.30f, 0.13f),
            surfaceInput = hsl(base, 0.10f, 0.060f),
            surfaceNavigation = hsl(base, 0.10f, 0.040f),
            surfaceDialog = hsl(base, 0.10f, 0.065f),
            surfaceSheet = hsl(base, 0.10f, 0.055f),
            textPrimary = hsl(base, 0.08f, 0.850f),
            textSecondary = hsl(base, 0.07f, 0.580f),
            textTertiary = hsl(base, 0.06f, 0.460f),
            // 主色已压暗，按钮上仍用深色字对比更高、也不刺眼。
            textOnPrimary = hsl(themeHue, 0.20f, 0.070f),
            textOnAccent = hsl(themeHue, 0.20f, 0.070f),
            divider = hsl(base, 0.10f, 0.130f),
            dividerStrong = hsl(base, 0.10f, 0.180f),
            outline = hsl(base, 0.10f, 0.160f),
            outlineVariant = hsl(base, 0.10f, 0.110f),
            disabledContainer = hsl(base, 0.08f, 0.120f),
            primary = primary,
            primaryDark = hsl(themeHue, 0.35f, 0.62f),
            primarySoft = soft,
            selected = primary,
            progressTrack = hsl(base, 0.10f, 0.160f),
            progressFill = primary,
            focusIndicator = primary,
            gradientStart = soft,
            gradientMiddle = androidx.compose.ui.graphics.lerp(soft, page, 0.55f),
            gradientEnd = page
        )
    }

    private fun buildLight(spec: AccentThemes.Spec, themeHue: Float): ThemePalette {
        val page = hsl(themeHue, 0.05f, 0.945f)
        return ThemePalette(
            key = spec.key,
            dark = false,
            pageBackground = page,
            pageBackgroundTop = hsl(themeHue, 0.09f, 0.920f),
            surface = hsl(themeHue, 0.035f, 0.992f),
            surfaceElevated = hsl(themeHue, 0.040f, 0.998f),
            surfaceVariant = hsl(themeHue, 0.050f, 0.925f),
            surfaceSelected = Color(spec.lightSoft),
            surfaceInput = hsl(themeHue, 0.040f, 0.965f),
            surfaceNavigation = hsl(themeHue, 0.040f, 0.970f),
            surfaceDialog = hsl(themeHue, 0.035f, 0.992f),
            surfaceSheet = hsl(themeHue, 0.040f, 0.985f),
            textPrimary = hsl(themeHue, 0.100f, 0.170f),
            textSecondary = hsl(themeHue, 0.070f, 0.350f), // P1-2 对比度：浅色次要字加深（用户反馈看不清）
            textTertiary = hsl(themeHue, 0.060f, 0.470f),
            textOnPrimary = Color.White,
            textOnAccent = Color.White,
            divider = hsl(themeHue, 0.060f, 0.900f),
            dividerStrong = hsl(themeHue, 0.080f, 0.830f),
            outline = hsl(themeHue, 0.080f, 0.850f),
            outlineVariant = hsl(themeHue, 0.050f, 0.910f),
            disabledContainer = hsl(themeHue, 0.040f, 0.930f),
            primary = Color(spec.lightMain),
            primaryDark = Color(spec.lightDark),
            primarySoft = Color(spec.lightSoft),
            selected = Color(spec.lightMain),
            progressTrack = hsl(themeHue, 0.070f, 0.890f),
            progressFill = Color(spec.lightMain),
            focusIndicator = Color(spec.lightMain),
            // 恢复标志性主题渐变：原实现即 QingJiGreenLight→45%→页面底
            gradientStart = Color(spec.lightSoft),
            gradientMiddle = androidx.compose.ui.graphics.lerp(Color(spec.lightSoft), page, 0.55f),
            gradientEnd = page
        )
    }

    /** 由色相/饱和度/明度构造颜色（h 0..360，s/l 0..1）。 */
    private fun hsl(h: Float, s: Float, l: Float): Color {
        val hh = ((h % 360f) + 360f) % 360f
        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs((hh / 60f) % 2f - 1f))
        val m = l - c / 2f
        val (r, g, b) = when {
            hh < 60f -> Triple(c, x, 0f)
            hh < 120f -> Triple(x, c, 0f)
            hh < 180f -> Triple(0f, c, x)
            hh < 240f -> Triple(0f, x, c)
            hh < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return Color(r + m, g + m, b + m)
    }

    /** 提取颜色色相；灰色的色相无意义，回落到冷灰 205。 */
    private fun hueOf(color: Color): Float {
        val r = color.red
        val g = color.green
        val b = color.blue
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        val d = mx - mn
        if (d < 0.001f) return 205f
        val h = when (mx) {
            r -> ((g - b) / d) % 6f
            g -> (b - r) / d + 2f
            else -> (r - g) / d + 4f
        } * 60f
        return if (h < 0f) h + 360f else h
    }
}
