package com.qingji.app.ui.theme

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ripple
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.qingji.app.data.prefs.SettingsStore
import com.qingji.app.data.prefs.QingJiSettings
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color

/**
 * 全 App 主题（M7）。
 * themeMode 由设置页存进 DataStore，MainActivity 收集后传进来：
 *   "light" 浅色 / "dark" 深色 / "system" 跟随系统。
 */
/**
 * V1：MaterialTheme 的 ColorScheme 与 Color.kt 的自定义 Token 共用同一套 Palette。
 * 不再出现「MaterialTheme.surface 是固定色、CardWhite 又是另一套」的问题。
 */
private fun schemeFor(key: String, dark: Boolean) = if (dark) {
    val p = AccentThemes.palette(key, true)
    darkColorScheme(
        primary = p.primary,
        onPrimary = p.textOnPrimary,
        primaryContainer = p.primarySoft,
        onPrimaryContainer = p.primaryDark,
        secondary = p.primaryDark,
        onSecondary = p.textOnPrimary,
        tertiary = MultiColor.Lunch,
        onTertiary = p.textOnPrimary,
        background = p.pageBackground,
        onBackground = p.textPrimary,
        surface = p.surface,
        onSurface = p.textPrimary,
        surfaceVariant = p.surfaceVariant,
        onSurfaceVariant = p.textSecondary,
        surfaceContainerLow = p.pageBackground,
        surfaceContainer = p.surfaceVariant,
        surfaceContainerHigh = p.surface,
        surfaceContainerHighest = p.surfaceElevated,
        outline = p.divider,
        outlineVariant = p.outlineVariant,
        error = DangerRed,
        onError = Color.White
    )
} else {
    val p = AccentThemes.palette(key, false)
    lightColorScheme(
        primary = p.primary,
        onPrimary = p.textOnPrimary,
        primaryContainer = p.primarySoft,
        onPrimaryContainer = p.primaryDark,
        secondary = p.primaryDark,
        onSecondary = p.textOnPrimary,
        tertiary = MultiColor.Lunch,
        onTertiary = p.textOnPrimary,
        background = p.pageBackground,
        onBackground = p.textPrimary,
        surface = p.surface,
        onSurface = p.textPrimary,
        surfaceVariant = p.surfaceVariant,
        onSurfaceVariant = p.textSecondary,
        surfaceContainerLow = p.pageBackground,
        surfaceContainer = p.surfaceVariant,
        surfaceContainerHigh = p.surface,
        surfaceContainerHighest = p.surfaceElevated,
        outline = p.divider,
        outlineVariant = p.outlineVariant,
        error = DangerRed,
        onError = Color.White
    )
}

@Composable
fun QingJiTheme(
    themeMode: String = "system",
    /** 主题色 key：green / blue / purple / orange / pink */
    accentKey: String = "green",
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val dark = when (themeMode.lowercase()) {
        "dark" -> true
        "light" -> false
        else -> systemDark
    }

    // V1：主题状态必须在组合期同步。
    // 旧的 SideEffect 在组合提交后才执行，首帧读到的是上一套主题，
    // 于是「选天青却先画松绿」、切换时闪一下旧色。这里只在值真正变化时写，
    // 相同值不通知，不会造成重复重组。
    remember(dark, accentKey) {
        QingJiThemeState.apply(dark)
        QingJiThemeState.applyAccent(accentKey)
    }

    // 状态栏图标随明暗切换：深色页面用浅色图标，浅色页面用深色图标。
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? android.app.Activity)?.window ?: return@SideEffect
            androidx.core.view.WindowCompat.getInsetsController(window, view)
                .isAppearanceLightStatusBars = !dark
        }
    }

    // ---------- 自定义字体（v3.1）----------
    // 用户在「主题与显示」里导入的 ttf/otf 会存成私有文件路径，
    // 这里读出来包成 FontFamily，塞进 Typography 的默认字族——全 App 即刻换字。
    val context = LocalContext.current
    val settings by remember { SettingsStore.observe(context) }
        .collectAsState(initial = QingJiSettings())
    // 自定义背景：当前模式设了图，全屏页面底才透明、卡片才半透明。
    remember(
        dark, settings.backgroundLightFile, settings.backgroundDarkFile,
        settings.backgroundCardLight, settings.backgroundCardDark, settings.backgroundGlass
    ) {
        QingJiThemeState.applyCustomBackground(
            if (dark) settings.backgroundDarkFile.isNotBlank()
            else settings.backgroundLightFile.isNotBlank()
        )
        // 全局毛玻璃关掉时卡片实心（透明度数值保留，重新打开恢复）。
        QingJiThemeState.applyCardAlpha(
            if (settings.backgroundGlass) {
                (if (dark) settings.backgroundCardDark else settings.backgroundCardLight) / 100f
            } else {
                1f
            }
        )
    }
    val customFamily = remember(settings.customFontPath) {
        runCatching {
            val f = java.io.File(settings.customFontPath)
            if (settings.customFontPath.isNotBlank() && f.exists() && f.length() > 0) {
                androidx.compose.ui.text.font.FontFamily(
                    android.graphics.Typeface.createFromFile(f)
                )
            } else {
                null
            }
        }.getOrNull()
    }

    // Material3 的 Typography 没有「默认字族」参数，要逐个样式覆盖
    val typography = if (customFamily != null) {
        with(QingJiTypography) {
            copy(
                displayLarge = displayLarge.copy(fontFamily = customFamily),
                displayMedium = displayMedium.copy(fontFamily = customFamily),
                displaySmall = displaySmall.copy(fontFamily = customFamily),
                headlineLarge = headlineLarge.copy(fontFamily = customFamily),
                headlineMedium = headlineMedium.copy(fontFamily = customFamily),
                headlineSmall = headlineSmall.copy(fontFamily = customFamily),
                titleLarge = titleLarge.copy(fontFamily = customFamily),
                titleMedium = titleMedium.copy(fontFamily = customFamily),
                titleSmall = titleSmall.copy(fontFamily = customFamily),
                bodyLarge = bodyLarge.copy(fontFamily = customFamily),
                bodyMedium = bodyMedium.copy(fontFamily = customFamily),
                bodySmall = bodySmall.copy(fontFamily = customFamily),
                labelLarge = labelLarge.copy(fontFamily = customFamily),
                labelMedium = labelMedium.copy(fontFamily = customFamily),
                labelSmall = labelSmall.copy(fontFamily = customFamily)
            )
        }
    } else {
        QingJiTypography
    }

    // 全 App 统一点击反馈（用户反馈：Material 默认灰色 ripple 像「灰色选中卡片」很丑）。
    // 改为极淡主题绿涟漪：保留"点到了"的反馈，但不再是一块突兀的灰印；
    // 选中态本身仍由各控件的颜色/图标变化明确表达（日历蓝底、餐卡箭头旋转等）。
    // 浓度对齐 Material 3 按压状态层（pressed state layer 10%），再浓就像灰块。
    val softIndication = ripple(color = QingJiGreen.copy(alpha = 0.10f))
    CompositionLocalProvider(LocalIndication provides softIndication) {
        MaterialTheme(
            colorScheme = schemeFor(accentKey, dark),
            typography = typography,
            content = content
        )
    }
}
