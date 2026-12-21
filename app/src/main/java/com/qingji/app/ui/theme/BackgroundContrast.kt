package com.qingji.app.ui.theme

import kotlin.math.pow

/**
 * 壁纸上文字可读性（2026-12-21 mulin：深浅壁纸难分辨、日期看不清）。
 *
 * 行业口径：WCAG 2.x AA 普通文字对比度至少 4.5:1、大字 3:1，
 * 且要按文字背后最不利区域算，不能拿整图平均亮度糊弄；
 * Android WallpaperColors 也是按壁纸亮度给「适合深色文字」提示，
 * 启动器据此在深/浅字之间切换。轻记自定义背景是 App 内图片，
 * 这里对顶部文字区（日期/头像一句话/周条）采样：
 * 深字看暗部百分位、浅字看亮部百分位，选对比度更高的一边；
 * 两边都够不到 4.5:1（花壁纸）时给出局部蒙版强度，
 * 由首页在顶部叠纯色局部蒙版 + 轻阴影兜底，而不是给文字加实心底。
 */
object BackgroundContrast {
    /** 深字候选（近黑绿，与浅色主题主文字同调） */
    const val DARK_TEXT_LUMINANCE = 0.016f

    /** 浅字候选（白） */
    const val LIGHT_TEXT_LUMINANCE = 1f

    data class Decision(
        /** true = 用深色字，false = 用浅色字 */
        val darkText: Boolean,
        /** 选定一边的最不利对比度 */
        val contrast: Float,
        /** 局部蒙版不透明度 0..0.38，对比度够时为 0 */
        val scrimAlpha: Float
    )

    /** sRGB 通道（0..1）转相对亮度，WCAG 公式。 */
    fun relativeLuminance(r: Float, g: Float, b: Float): Float {
        fun lin(c: Float): Float =
            if (c <= 0.03928f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
        return 0.2126f * lin(r) + 0.7152f * lin(g) + 0.0722f * lin(b)
    }

    fun contrastRatio(l1: Float, l2: Float): Float {
        val hi = maxOf(l1, l2)
        val lo = minOf(l1, l2)
        return (hi + 0.05f) / (lo + 0.05f)
    }

    /**
     * 按顶部区采样亮度列表决策。
     * 深字最怕暗斑：用 p15；浅字最怕亮斑：用 p85。
     * 蒙版强度按离 4.5:1 的缺口线性给，封顶 0.38 保壁纸可见。
     */
    fun decide(luminances: List<Float>): Decision {
        if (luminances.isEmpty()) return Decision(darkText = true, contrast = 21f, scrimAlpha = 0f)
        val sorted = luminances.sorted()
        fun pct(p: Float): Float = sorted[((sorted.size - 1) * p).toInt().coerceIn(0, sorted.size - 1)]
        val darkContrast = contrastRatio(pct(0.15f), DARK_TEXT_LUMINANCE)
        val lightContrast = contrastRatio(pct(0.85f), LIGHT_TEXT_LUMINANCE)
        val darkText = darkContrast >= lightContrast
        val best = maxOf(darkContrast, lightContrast)
        val scrim = when {
            best >= 4.5f -> 0f
            best >= 3.5f -> 0.14f
            best >= 2.5f -> 0.24f
            else -> 0.38f
        }
        return Decision(darkText = darkText, contrast = best, scrimAlpha = scrim)
    }

    /**
     * 系统栏图标深浅（2026-12-21 mulin：暗壁纸上状态栏图标是深色看不清）。
     * 根因：图标色原只按浅/深主题定，没跟自定义壁纸亮度——浅色主题配
     * 暗壁纸时状态栏背后是暗图、图标却是深色。现与顶部文字同一采样口径：
     * [wallpaperDarkText] 为状态栏/导航栏所在条带采样决策（true=条带偏亮
     * 用深图标，false=偏暗用浅图标）；null=没设壁纸（或图读不出），
     * 回主题口径：浅色主题深图标、深色（夜间纯黑）浅图标。
     * 返回值直接赋 isAppearanceLightStatusBars/isAppearanceLightNavigationBars
     * （true=浅色栏底配深图标）。
     */
    fun darkIconsFor(wallpaperDarkText: Boolean?, themeDark: Boolean): Boolean =
        wallpaperDarkText ?: !themeDark
}
