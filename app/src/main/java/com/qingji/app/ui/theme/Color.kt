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
    val Page = Color(0xFF121416)
    val Card = Color(0xFF1E2124)
    val Text = Color(0xFFF2F4F5)
    val TextSub = Color(0xFF9AA1AA)
    val Divider = Color(0xFF2C3136)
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

/** 警示橙：BMI 超重段（深浅色都够亮） */
val WarnOrange: Color = Color(0xFFF5A623)

/** 危险红：BMI 肥胖段 */
val DangerRed: Color = Color(0xFFE5544B)

/** 删除操作·纸感浅暖红背景（QJ-FOOD-LOG-SWIPE-DELETE-UX-V2） */
val DeleteActionBg: Color = Color(0xFFFCEBE8)

/** 删除操作·柔和砖红图标 */
val DeleteActionIcon: Color = Color(0xFFC96D65)

/** 删除操作·柔和砖红文字 */
val DeleteActionText: Color = Color(0xFFB95F59)

/** 正常绿：BMI 正常段 */
val NormalGreen: Color = Color(0xFF3CBF6E)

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
    val FastingBackground = Color(0xFFFFF3DF)
    val StreakText = Color(0xFFE0803A)
    val StreakBackground = Color(0xFFFFF3DF)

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
}
