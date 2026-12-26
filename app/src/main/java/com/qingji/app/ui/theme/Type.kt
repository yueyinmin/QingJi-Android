package com.qingji.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import com.qingji.app.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * 全 App 统一字体（基线第三步，2026-12-19）。
 *
 * 选型按 Android 行业标准：系统无衬线字体栈。
 * - 拉丁/数字：Roboto（Android 系统字体，Apache-2.0，免费商用）
 * - 中文：Noto Sans SC / 思源黑体（OFL-1.1，免费商用），各厂商 ROM 以系统字体形式预装
 * 不把 CJK 字体文件打进 APK：完整思源黑体单字重约 8–16MB，子集化又覆盖不了
 * 用户自建食物/日记里的生僻字；系统字体栈零包体积、字形完整、跟随系统字重，
 * 是 Material Design 官方推荐做法。用户在「主题与显示」导入的自定义字体仍可覆盖
 * （见 Theme.kt customFamily），覆盖逻辑不变。
 *
 * 排版规范：
 * - 15 个 Material3 样式全部显式定义，不再一半走 M3 默认值一半走自定义；
 * - 行高为字号 1.4–1.5 倍（中文阅读行距），标题略收紧字距；
 * - 数字样式开启等宽数字（tnum），热量/体重等数字跳动时不抖动；
 * - 字号层级沿用原口径：主标题 20、卡片标题 16、正文 14、辅助 12。
 */
val QingJiFontFamily: FontFamily = FontFamily.SansSerif

/**
 * 手写感标题字体（v1.5.7 161，2026-12-26 选定）：站酷快乐体 ZCOOL KuaiLe
 * （OFL 1.1，版权与许可全文随包在 assets/licenses/OFL-zcool-kuaile.txt）。
 * 只子集化界面常用字（约 2343 字，415KiB）进包，只用于 display/headline
 * 大标题与大数字；正文与卡片标题保留系统字体保证可读与生僻字覆盖，
 * 子集缺字由系统字体 fallback，不出豆腐块。用户自定义字体仍整体覆盖。
 */
val QingJiHandwritingFontFamily: FontFamily =
    FontFamily(Font(R.font.zcool_kuaile_ui))

/** 等宽数字：大数字与统计数字用，防数字变化时宽度跳动。 */
const val QingJiTabularNumbers = "tnum"

private fun style(
    size: Int,
    lineHeight: Int,
    weight: FontWeight,
    letterSpacing: Double = 0.0,
    tabular: Boolean = false,
    handwriting: Boolean = false
) = TextStyle(
    fontFamily = if (handwriting) QingJiHandwritingFontFamily else QingJiFontFamily,
    fontSize = size.sp,
    lineHeight = lineHeight.sp,
    fontWeight = weight,
    letterSpacing = letterSpacing.sp,
    fontFeatureSettings = if (tabular) QingJiTabularNumbers else null
)

val QingJiTypography = Typography(
    displayLarge = style(32, 40, FontWeight.Bold, tabular = true, handwriting = true),
    displayMedium = style(28, 36, FontWeight.Bold, tabular = true, handwriting = true),
    displaySmall = style(24, 32, FontWeight.Bold, tabular = true, handwriting = true),
    headlineLarge = style(22, 30, FontWeight.Bold, handwriting = true),
    headlineMedium = style(20, 28, FontWeight.Bold, handwriting = true),
    headlineSmall = style(18, 26, FontWeight.SemiBold, handwriting = true),
    titleLarge = style(17, 24, FontWeight.SemiBold),
    titleMedium = style(16, 23, FontWeight.SemiBold),
    titleSmall = style(14, 20, FontWeight.SemiBold),
    bodyLarge = style(16, 24, FontWeight.Normal),
    bodyMedium = style(14, 21, FontWeight.Normal),
    bodySmall = style(12, 18, FontWeight.Normal),
    labelLarge = style(14, 20, FontWeight.Medium),
    labelMedium = style(12, 17, FontWeight.Medium),
    labelSmall = style(11, 16, FontWeight.Normal)
)
