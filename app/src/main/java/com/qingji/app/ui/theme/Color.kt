package com.qingji.app.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/**
 * ============================================================
 * 全 App 配色（M7 深色模式改造）
 * ------------------------------------------------------------
 * 以前这里是一堆写死的常量，切深色时所有页面还是白底黑字。
 * 现在的做法：每个颜色都是一个带 get() 的属性，读取时看一眼
 * QingJiThemeState.darkMode（一个 Compose State）。
 *
 * 为什么这样最省事：页面里原来写 `PageBackground` 的地方一个字都不用改，
 * 但因为 getter 里读了 State，界面会自动订阅 → 切换主题时全站跟着重组。
 * 不用把几十个文件里的颜色全部换成 CompositionLocal。
 * ============================================================
 */

/** 全局主题状态。只由 QingJiTheme 写入，其余地方只读。 */
object QingJiThemeState {
    var darkMode: Boolean by mutableStateOf(false)
        private set

    /** 当前主题色 key：green / blue / purple / orange / pink，默认松绿 */
    var accentKey: String by mutableStateOf("green")
        private set

    fun apply(dark: Boolean) {
        darkMode = dark
    }

    fun applyAccent(key: String) {
        accentKey = key
    }
}

/** 浅色/深色两套原始色值，Theme.kt 也要用，所以是 internal 不是 private。 */
object Light {
    val Green = Color(0xFF1F8A70)
    val Page = Color(0xFFF3F3F6)
    val Card = Color(0xFFFFFFFF)
    val Text = Color(0xFF263B33)
    val TextSub = Color(0xFF9AA8A1)
    val Divider = Color(0xFFEEF0F0)
}

object Dark {
    val Green = Color(0xFF4DBB9B)       // 深色背景上要更亮才看得清
    val Page = Color(0xFF111715)        // QJ-DESIGN-SYSTEM-V1：非纯黑
    val Card = Color(0xFF202C26)        // 一级卡片
    val CardSecondary = Color(0xFF19221E)  // 次级容器
    val CardElevated = Color(0xFF293831)   // 弹窗/BottomSheet
    val Input = Color(0xFF303B35)          // 输入框
    val Selected = Color(0xFF172923)       // 选中态
    val Text = Color(0xFFF0F5F2)
    val TextSub = Color(0xFFB4C2BA)
    val TextTertiary = Color(0xFF899990)
    val TextDisabled = Color(0xFF64736B)
    val Divider = Color(0xFF344039)
    val BorderSubtle = Color(0xFF2B3832)
    val Success = Color(0xFF3CBF6E)
    val SuccessContainer = Color(0xFF173327)
    val Warning = Color(0xFFF5A623)
    val WarningContainer = Color(0xFF3A2D18)
    val Danger = Color(0xFFFF827A)
    val DangerContainer = Color(0xFF3A1F1D)
    val Info = Color(0xFF79C9E8)
    val InfoContainer = Color(0xFF16303A)
}

object LightSurface {
    val Secondary = Color(0xFFF7F7F5)
    val Elevated = Color(0xFFFFFFFF)
    val Input = Color(0xFFF7F7F5)
    val Selected = Color(0xFFE8F5EF)
    val TextTertiary = Color(0xFFB4BDB7)
    val TextDisabled = Color(0xFFC6CDC9)
    val BorderSubtle = Color(0xFFE4E9E7)
    val Success = Color(0xFF3CBF6E)
    val SuccessContainer = Color(0xFFE8F5EF)
    val Warning = Color(0xFFF5A623)
    val WarningContainer = Color(0xFFFFF3DF)
    val Danger = Color(0xFFE5544B)
    val DangerContainer = Color(0xFFFCEBE8)
    val Info = Color(0xFF3FA9C9)
    val InfoContainer = Color(0xFFE8F5FA)
}

private val isDark: Boolean get() = QingJiThemeState.darkMode

/**
 * V1 视觉重构：全 App 颜色必须从同一套 Palette 取。
 * 这里读的是 Compose State，旧入口的 getter 会自动订阅，主题切换时全站重组。
 */
private val palette: ThemePalette
    get() = AccentThemes.palette(QingJiThemeState.accentKey, QingJiThemeState.darkMode)

/**
 * 品牌色：按钮、选中态、进度填充。
 * 名字还叫 Green 是为了不动几百处引用，实际取的是「当前主题」的主色。
 */
val QingJiGreen: Color get() = palette.primary

/** 深一档的品牌色：底部导航中央加号、按下状态 */
val QingJiGreenDark: Color get() = palette.primaryDark

/** 浅色底：标签背景、选中项背景（深色下变成深色底） */
val QingJiGreenLight: Color get() = palette.primarySoft

// ---------- 三大营养素：跟主题走，但仍能一眼分开 ----------

/** 蛋白质：偏冷色 */
val MacroProtein: Color
    get() = Color(AccentThemes.byKey(QingJiThemeState.accentKey).macroProtein)

/** 碳水：跟主题主色一致 */
val MacroCarb: Color
    get() = Color(AccentThemes.byKey(QingJiThemeState.accentKey).macroCarb)

/** 脂肪：保持暖色 */
val MacroFat: Color
    get() = Color(AccentThemes.byKey(QingJiThemeState.accentKey).macroFat)

// ---------- 旧入口保留原名，实际全部取自当前主题 Palette ----------

/** 页面底色 */
val PageBackground: Color get() = palette.pageBackground

/** 卡片底色（深色模式为清透蓝灰，不再是脏灰） */
val CardWhite: Color get() = palette.surface

/** 主文字 */
val TextPrimary: Color get() = palette.textPrimary

/** 次要文字 */
val TextSecondary: Color get() = palette.textSecondary

/** 分割线 */
val DividerColor: Color get() = palette.divider

// ---------- V1 新增 Token：公共组件与页面统一从这里取 ----------

/** 页面顶部（状态栏后渐变区）底色 */
val PageBackgroundTop: Color get() = palette.pageBackgroundTop
/** 浮层卡片：弹窗、弹出菜单 */
val SurfaceElevated: Color get() = palette.surfaceElevated
/** 次级容器：卡片内的分区、无效态底 */
val SurfaceVariant: Color get() = palette.surfaceVariant
/** 选中容器 */
val SurfaceSelected: Color get() = palette.surfaceSelected
/** 输入框背景 */
val SurfaceInput: Color get() = palette.surfaceInput
/** 底部导航背景 */
val SurfaceNavigation: Color get() = palette.surfaceNavigation
/** 居中弹窗背景 */
val SurfaceDialog: Color get() = palette.surfaceDialog
/** 底部弹层背景 */
val SurfaceSheet: Color get() = palette.surfaceSheet

/** 辅助文字 */
val TextTertiary: Color get() = palette.textTertiary
/** 主色按钮上的文字 */
val TextOnPrimary: Color get() = palette.textOnPrimary
/** 主题强调处的文字 */
val TextOnAccent: Color get() = palette.textOnAccent

/** 较强分隔线（区块之间、滚轮选中线） */
val DividerStrongColor: Color get() = palette.dividerStrong
/** 控件描边 */
val OutlineColor: Color get() = palette.outline
/** 弱描边 */
val OutlineVariantColor: Color get() = palette.outlineVariant
/** 禁用容器 */
val DisabledContainer: Color get() = palette.disabledContainer

/** 进度轨道 */
val ProgressTrackColor: Color get() = palette.progressTrack
/** 进度填充 */
val ProgressFillColor: Color get() = palette.progressFill
/** 焦点指示 */
val FocusColor: Color get() = palette.focusIndicator

/** 顶部渐变：由当前主题色相生成，天青为蓝青，不再固定松绿 */
val GradientStart: Color get() = palette.gradientStart
val GradientMiddle: Color get() = palette.gradientMiddle
val GradientEnd: Color get() = palette.gradientEnd

// ---------- QJ-DESIGN-SYSTEM-V1：统一语义 Token ----------

/** 一级卡片（同 CardWhite，新命名供新组件使用） */
val SurfacePrimary: Color get() = CardWhite
/** 次级容器：与 SurfaceVariant 同源，跟随当前主题 */
val SurfaceSecondary: Color get() = palette.surfaceVariant
// SurfaceElevated / SurfaceInput / SurfaceSelected / TextTertiary 已由上方 Palette 版本定义，
// 这里不再重复声明，避免出现两套「同名不同源」的颜色。
/** 禁用文字 */
val TextDisabled: Color get() = if (isDark) Dark.TextDisabled else LightSurface.TextDisabled
/** 细边框 */
val BorderSubtle: Color get() = if (isDark) Dark.BorderSubtle else LightSurface.BorderSubtle
/** 成功状态 */
val Success: Color get() = if (isDark) Dark.Success else LightSurface.Success
val SuccessContainer: Color get() = if (isDark) Dark.SuccessContainer else LightSurface.SuccessContainer
/** 警告状态 */
val Warning: Color get() = if (isDark) Dark.Warning else LightSurface.Warning
val WarningContainer: Color get() = if (isDark) Dark.WarningContainer else LightSurface.WarningContainer
/** 危险状态 */
val Danger: Color get() = if (isDark) Dark.Danger else LightSurface.Danger
val DangerContainer: Color get() = if (isDark) Dark.DangerContainer else LightSurface.DangerContainer
/** 信息状态 */
val Info: Color get() = if (isDark) Dark.Info else LightSurface.Info
val InfoContainer: Color get() = if (isDark) Dark.InfoContainer else LightSurface.InfoContainer

/** 首页顶部渐变：浅色沿用主题浅绿；深色用设计系统低明度绿，避免刺眼 */
val HomeGradientTop: Color get() = if (isDark) Color(0xFF194B3D) else QingJiGreenLight
val HomeGradientMid: Color get() = if (isDark) Color(0xFF17382F) else QingJiGreenLight.copy(alpha = 0.45f)

/** 警示橙：BMI 超重段（随主题切换） */
val WarnOrange: Color get() = Warning
/** 危险红：BMI 肥胖段（随主题切换） */
val DangerRed: Color get() = Danger

/** 删除操作背景：浅色纸感暖红 / 深色深酒红 */
val DeleteActionBg: Color get() = if (isDark) Dark.DangerContainer else Color(0xFFFCEBE8)
/** 删除操作图标：浅色砖红 / 深色亮红 */
val DeleteActionIcon: Color get() = if (isDark) Dark.Danger else Color(0xFFC96D65)
/** 删除操作文字 */
val DeleteActionText: Color get() = if (isDark) Dark.Danger else Color(0xFFB95F59)

/** 正常绿：BMI 正常段（随主题切换） */
val NormalGreen: Color get() = Success

/**
 * ============================================================
 * 多彩语义色（v3.2.2，用户要求变回参考图那种多彩）
 * ------------------------------------------------------------
 * 这些是**固定语义色**，故意不跟 accentKey 变：
 * 蓝色永远代表喝水、橙色永远代表断食/早餐、紫色永远代表加餐……
 * 一眼就能靠颜色分辨功能，这正是参考图的做法。
 *
 * 主题色开关仍然管：主按钮、选中态、进度条、顶部渐变、周历方块。
 * 两条线互不打架 —— 主题负责「整体基调」，这里负责「功能识别」。
 *
 * 全部集中在这一个对象里，以后要调色只改这里，不要再散落写死。
 * ============================================================
 */
object MultiColor {
    // 喝水：杯壁 / 水体 / 水面 / 数字
    val WaterOutline = Color(0xFF9FC9DA)
    val WaterFill = Color(0xFF7EC8E3)
    val WaterSurface = Color(0xFFAEDCEC)
    val WaterText = Color(0xFF3FA9C9)

    // 断食 / 连续天数：橙
    val FastingText = Color(0xFFE0803A)
    /** 深色下改低明度容器，避免固定 #FFF3DF 刺眼（QJ-DESIGN-SYSTEM-V1） */
    val FastingBackground: Color get() = FastingContainer
    val StreakText = Color(0xFFE0803A)
    val StreakBackground: Color get() = FastingContainer

    // 四餐：橙 / 绿 / 蓝 / 紫
    val Breakfast = Color(0xFFF5A623)
    val Lunch = Color(0xFF299D76)
    val Dinner = Color(0xFF5B8DEF)
    val Snack = Color(0xFF9B8AFB)

    // 右侧四颗快捷按钮：水滴蓝 / 秤绿 / 书紫 / 相机青
    // （v1.0.2 加第四颗「记体重」时漏了这个绿，直接复用了 QuickWater，
    //   结果水滴和体重秤都是蓝的，和设置页里的说明对不上）
    val QuickWater = Color(0xFF4FA9C9)
    val QuickWeight = Color(0xFF299D76)
    val QuickBook = Color(0xFF9B8AFB)
    val QuickCamera = Color(0xFF26A69A)

    // 加号面板（按参考图第 5 张实取色）：
    // 横幅是柔和的鼠尾草绿渐变，不是主题绿；运动卡是蓝、体重卡是绿
    val ScanStart = Color(0xFFA9CDA4)
    val ScanEnd = Color(0xFF7FB091)
    val ScanArrow = Color(0xFF4F8B63)

    val Voice = Color(0xFFC2569B)          // 语音输入：粉紫
    val FoodLibrary = Color(0xFF8E62C4)    // 食物库：紫
    val Drink = Color(0xFF4FA9C9)         // 记录喝水：水蓝
    val Exercise = Color(0xFF3F7FC4)      // 记录运动：蓝
    val Weight = Color(0xFF6FA070)        // 记录体重：绿

    // 这两个是参考图里没有的补充入口，用低饱和淡彩，不抢主视觉
    val TextAi = Color(0xFF6E8FA8)
    val Barcode = Color(0xFF8A7FC0)

    // ---------- QJ-DESIGN-SYSTEM-V1：功能容器色（深色模式用） ----------
    // 前景色故意不变（亮度已能在深色底识别），容器色单独给低明度映射。
    val BreakfastContainer: Color get() = if (isDark) Color(0xFF3A2D18) else Color(0xFFFFF3DF)
    val LunchContainer: Color get() = if (isDark) Color(0xFF173329) else Color(0xFFE8F5EF)
    val DinnerContainer: Color get() = if (isDark) Color(0xFF1C2C44) else Color(0xFFE8F0FB)
    val SnackContainer: Color get() = if (isDark) Color(0xFF2B2645) else Color(0xFFF0EDFF)
    val WaterContainer: Color get() = if (isDark) Color(0xFF16303A) else Color(0xFFE8F5FA)
    val FastingContainer: Color get() = if (isDark) Color(0xFF3A2A18) else Color(0xFFFFF3DF)

    /** 断食/连续天数背景：深色下改成低明度棕橙，避免 #FFF3DF 刺眼 */
    val FastingBg: Color get() = FastingContainer
    val StreakBg: Color get() = FastingContainer
}
