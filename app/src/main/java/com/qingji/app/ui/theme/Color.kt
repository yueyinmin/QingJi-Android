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

    /**
     * 当前深浅模式下有没有自定义背景图（2026-12-20）。
     * 有图时全屏页面底（ScreenBackground）透明、卡片半透明，
     * 根层画的背景图 + 蒙版才透得出来；局部芯片仍用 PageBackground 不透明。
     */
    var customBackgroundActive: Boolean by mutableStateOf(false)
        private set

    fun applyCustomBackground(active: Boolean) {
        customBackgroundActive = active
    }

    /** 卡片不透明度 0.4..1（当前深浅模式那份）；没设背景图也生效，
     *  否则在没设图的那一模式里拖滑杆毫无变化，看起来像设置坏了。
     *  弹窗/抽屉/菜单不吃这个值，始终不透明（不透下面界面）。 */
    var cardAlpha: Float by mutableStateOf(0.92f)
        private set

    fun applyCardAlpha(alpha: Float) {
        cardAlpha = alpha.coerceIn(0.4f, 1f)
    }

    /**
     * 自定义背景顶部文字区采样结果（BackgroundContrast）：
     * null = 没设背景图（用主题文字色）；true = 壁纸偏亮用深字；
     * false = 壁纸偏暗用浅字。scrimAlpha 为花壁纸时的局部蒙版强度。
     * 由 CustomBackgroundLayer 采样后写入，首页日期/周条/一句话读。
     */
    var backgroundTopDarkText: Boolean? by mutableStateOf(null)
        private set
    var backgroundTopScrimAlpha: Float by mutableStateOf(0f)
        private set

    /**
     * 状态栏条带（屏幕最上约 5%）与导航栏条带（最下约 5%）的采样决策，
     * 语义同 [backgroundTopDarkText]，由 MainActivity 驱动系统栏图标深浅
     * （见 BackgroundContrast.darkIconsFor）。单独采条带而不是复用顶部
     * 34% 的结论：图上暗下亮（或反过来）时状态栏背后和日期背后不是一回事。
     */
    var backgroundStatusBarDarkText: Boolean? by mutableStateOf(null)
        private set
    var backgroundNavBarDarkText: Boolean? by mutableStateOf(null)
        private set

    fun applyBackgroundContrast(
        topDarkText: Boolean?,
        topScrimAlpha: Float,
        statusBarDarkText: Boolean?,
        navBarDarkText: Boolean?
    ) {
        backgroundTopDarkText = topDarkText
        backgroundTopScrimAlpha = topScrimAlpha.coerceIn(0f, 0.38f)
        backgroundStatusBarDarkText = statusBarDarkText
        backgroundNavBarDarkText = navBarDarkText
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
    val Green = Color(0xFF4FA67F)       // 纯黑 A 版压暗绿，亮绿在黑底刺眼
    val Page = Color(0xFF000000)        // 纯黑 A 版：OLED 灭点
    val Card = Color(0xFF0B0D0C)        // 一级卡片：只比纯黑亮一丝
    val CardSecondary = Color(0xFF080A09)  // 次级容器
    val CardElevated = Color(0xFF121614)   // 弹窗/BottomSheet
    val Input = Color(0xFF151917)          // 输入框
    val Selected = Color(0xFF14231C)       // 选中态
    val Text = Color(0xFFD3D9D1)        // 灰白，不用近纯白（刺眼根源）
    val TextSub = Color(0xFF8B968D)
    val TextTertiary = Color(0xFF6E7A70)
    val TextDisabled = Color(0xFF4E5850)
    val Divider = Color(0xFF1D2420)
    val BorderSubtle = Color(0xFF171D1A)
    val Success = Color(0xFF3E9B63)
    val SuccessContainer = Color(0xFF0E2117)
    val Warning = Color(0xFFD18A2D)
    val WarningContainer = Color(0xFF241B0E)
    val Danger = Color(0xFFE06A62)
    val DangerContainer = Color(0xFF241211)
    val Info = Color(0xFF5FA8C4)
    val InfoContainer = Color(0xFF0D1E24)
}

object LightSurface {
    val Secondary = Color(0xFFF7F7F5)
    val Elevated = Color(0xFFFFFFFF)
    val Input = Color(0xFFF7F7F5)
    val Selected = Color(0xFFE8F5EF)
    val TextTertiary = Color(0xFFB4BDB7)
    val TextDisabled = Color(0xFFC6CDC9)
    val BorderSubtle = Color(0xFFE4E9E7)
    val Success = Color(0xFF3E9B63)
    val SuccessContainer = Color(0xFFE8F5EF)
    val Warning = Color(0xFFD18A2D)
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

/** 浅色底：标签背景、选中项背景（深色下变成深色底）；半透明跟卡片融合。 */
val QingJiGreenLight: Color
    get() = palette.primarySoft.copy(alpha = containerAlpha(QingJiThemeState.cardAlpha))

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

/** 页面底色（局部芯片/未选中底也用它，永远不透明） */
val PageBackground: Color get() = palette.pageBackground

/**
 * 全屏页面底：设了自定义背景图时透明，让根层的图 + 蒙版透出来；
 * 没设图时就是页面底色。alpha 0 保留原色相，颜色动画插值不发灰。
 */
val ScreenBackground: Color
    get() = if (QingJiThemeState.customBackgroundActive) {
        palette.pageBackground.copy(alpha = 0f)
    } else {
        palette.pageBackground
    }

/**
 * 卡片内轨道/容器半透明口径（2026-12-21 晚 mulin：很多地方没透明）。
 * 轨道、柱状图底、浅色容器以前是不透明灰/白，压在半透明卡片上像贴了
 * 一块实心贴纸，壁纸透不过来。统一按卡片不透明度折算 alpha：
 * - grayBlockAlpha/trackAlpha：灰块与轨道（卡 40%→33%，92%→50%）；
 * - containerAlpha：浅色容器/选中底/状态容器（卡 40%→38%，92%→55%）；
 * - dividerAlpha：分隔线要留得住，只轻透（卡 40%→69%，92%→87%）。
 * 数据色（填充、柱体、曲线）不吃这套，保持实色可读。
 */
// 2026-12-27 mulin：饮食日历的透明度应用全局。日历灰格是 50% 不透明，
// 全局灰块/浅容器/轨道以前在默认卡 92% 时是 76%/82%/67%，明显更实。
// 三者统一对齐日历口径：默认卡 92% 时约 50%，随卡片透明度滑杆同向变化，
// 关毛玻璃（卡 100%）也只到约 53%，灰块仍透得出卡面、不贴实心贴纸。
internal fun grayBlockAlpha(cardAlpha: Float): Float =
    (0.20f + 0.33f * cardAlpha.coerceIn(0.4f, 1f)).coerceIn(0f, 1f)
internal fun trackAlpha(cardAlpha: Float): Float = grayBlockAlpha(cardAlpha)
internal fun containerAlpha(cardAlpha: Float): Float =
    (0.25f + 0.33f * cardAlpha.coerceIn(0.4f, 1f)).coerceIn(0f, 1f)
internal fun dividerAlpha(cardAlpha: Float): Float =
    (0.55f + 0.35f * cardAlpha.coerceIn(0.4f, 1f)).coerceIn(0f, 1f)

/**
 * 日间卡片感知校正（2026-12-21 晚 mulin：设置页夜间透明好、日间没有）。
 * 根因不是日间没吃透明度：浅色卡面近纯白 + 浅色蒙版近白，92% 白卡压在
 * 58% 白蒙版上，壁纸只剩百分之几，白卡白底看不出透。夜间卡面近黑、
 * 蒙版压黑，卡与周围壁纸的明暗差天然显形。日间设了背景图时对卡片
 * alpha 做感知 gamma（92%→约 88%、80%→70%、60%→44%），
 * 100%（含关毛玻璃）仍实心、40% 下限不破，浅色壁纸透得出来；
 * 没设图/夜间不校正，滑杆数值口径不变。
 */
internal fun effectiveCardAlpha(cardAlpha: Float, dark: Boolean, customBackground: Boolean): Float {
    val a = cardAlpha.coerceIn(0.4f, 1f)
    if (dark || !customBackground || a >= 1f) return a
    return Math.pow(a.toDouble(), 1.6).toFloat().coerceIn(0.4f, 1f)
}

/** 卡片底色；按用户调的卡片不透明度透出背景图/页面底，没设图也生效。 */
val CardWhite: Color
    get() = palette.surface.copy(
        alpha = effectiveCardAlpha(
            QingJiThemeState.cardAlpha,
            QingJiThemeState.darkMode,
            QingJiThemeState.customBackgroundActive
        )
    )

/**
 * 首页内容卡底色（2026-12-31 首页收口）：保留自定义壁纸透出，但热量/
 * 营养素/饮水/饮食卡不透明度下限 92%，壁纸花枝不再穿过正文干扰
 * 可读；滑杆调得更实时跟随，关毛玻璃仍实心。只用于首页内容卡，
 * 其余页面卡片仍吃全局透明度口径。
 */
internal fun homeCardAlpha(cardAlpha: Float, dark: Boolean, customBackground: Boolean): Float =
    maxOf(effectiveCardAlpha(cardAlpha, dark, customBackground), 0.92f).coerceAtMost(1f)

val HomeCardWhite: Color
    get() = palette.surface.copy(
        alpha = homeCardAlpha(
            QingJiThemeState.cardAlpha,
            QingJiThemeState.darkMode,
            QingJiThemeState.customBackgroundActive
        )
    )

/** 主文字 */
val TextPrimary: Color get() = palette.textPrimary

/**
 * 直接压在自定义背景图上的文字（首页日期/周条/管家一句话）：
 * 按顶部区采样亮度在深/浅字间切换，没设图时回主题色。
 * 深字近黑绿、浅字白；次级同色降透明，选中强调色随之翻面，
 * 避免深壁纸上绿字糊、浅壁纸上白字飘。
 */
val OnBackgroundTextPrimary: Color
    get() = when (QingJiThemeState.backgroundTopDarkText) {
        true -> Color(0xFF17251F)
        false -> Color(0xFFFFFFFF)
        null -> palette.textPrimary
    }
val OnBackgroundTextSecondary: Color
    get() = when (QingJiThemeState.backgroundTopDarkText) {
        true -> Color(0xFF17251F).copy(alpha = 0.72f)
        false -> Color(0xFFFFFFFF).copy(alpha = 0.78f)
        null -> palette.textSecondary
    }
val OnBackgroundAccent: Color
    get() = when (QingJiThemeState.backgroundTopDarkText) {
        true -> palette.primaryDark
        false -> Color(0xFF9FE8C8)
        null -> palette.primaryDark
    }
/** 背景上文字的轻阴影色：与文字反色，只作兜底不做描边。 */
val OnBackgroundTextShadow: Color
    get() = when (QingJiThemeState.backgroundTopDarkText) {
        true -> Color.White.copy(alpha = 0.45f)
        false -> Color.Black.copy(alpha = 0.45f)
        null -> Color.Transparent
    }

/** 次要文字 */
val TextSecondary: Color get() = palette.textSecondary

/** 分割线；轻透跟卡片融合，不再是压在玻璃卡上的实心灰线。 */
val DividerColor: Color
    get() = palette.divider.copy(alpha = dividerAlpha(QingJiThemeState.cardAlpha))

// ---------- V1 新增 Token：公共组件与页面统一从这里取 ----------

/** 页面顶部（状态栏后）底色 */
val PageBackgroundTop: Color get() = palette.pageBackgroundTop
/** 浮层卡片：弹出菜单等。弹窗类实心不透明（2026-12-21 mulin 定：弹窗不用玻璃材质），不吃卡片透明度/毛玻璃开关。 */
val SurfaceElevated: Color get() = palette.surfaceElevated.copy(alpha = 1f)
/**
 * 次级容器/灰块：卡片内的分区、无效态底。
 * 灰块叠在卡片上再用卡片同透明度会双层叠加近乎实心。2026-12-27 mulin
 * 定以饮食日历灰格为准应用全局：默认卡 92% 时灰块约 50% 不透明（是透明的，
 * 能透出卡面与壁纸），随卡片透明度滑杆同向变化。饮食/训练/心情日历格
 * 直接用本 token，未来日期再乘 0.6 更淡，不再各写死 0.5/0.3。
 */
val SurfaceVariant: Color
    get() = palette.surfaceVariant.copy(alpha = grayBlockAlpha(QingJiThemeState.cardAlpha))
/** 选中容器；半透明跟卡片融合。 */
val SurfaceSelected: Color
    get() = palette.surfaceSelected.copy(alpha = containerAlpha(QingJiThemeState.cardAlpha))
/** 输入框背景；比卡片略实一点。 */
val SurfaceInput: Color
    get() = palette.surfaceInput.copy(
        alpha = (QingJiThemeState.cardAlpha + 0.03f).coerceAtMost(1f)
    )
/**
 * 功能层不透明度下限（2026-12-20 行业口径）：底栏、悬浮按钮、AI 输入栏、
 * 搜索栏是浮在滚动内容上的功能层（Apple regular material / Material
 * surfaceContainer），不能跟内容卡片共用最低 40% 的透明度——没有真
 * backdrop blur 时下层文字会直接透读。浅色至少 88%、深色至少 92%，
 * 卡片透明度调得比下限高时跟随；关毛玻璃时 cardAlpha=1 自然实心。
 */
val functionalAlpha: Float
    get() = maxOf(
        QingJiThemeState.cardAlpha,
        if (QingJiThemeState.darkMode) 0.92f else 0.88f
    )

/**
 * 中性半透明胶囊底：与浅色容器同一透明度口径（默认约 55%），但取
 * 中性 surface 而非主题浅色。注意：右上同类小胶囊（复盘/回到今天等）已改用 CardWhite 与卡片
 * 同底同透明度 + 字色 10% 极浅描边——本 token 约 55% 不透明，
 * 比卡片（约 88–92%）透得多，叠深灰描边会发灰发暗（2026-12-27 工单）。
 * 本 token 保留给确需更透的浅容器场景，胶囊不要再用。
 */
val SurfaceTranslucent: Color
    get() = palette.surface.copy(alpha = containerAlpha(QingJiThemeState.cardAlpha))

/** 底部导航背景：功能层，下限见 functionalAlpha。 */
val SurfaceNavigation: Color
    get() = palette.surfaceNavigation.copy(alpha = functionalAlpha)

/** 悬浮按钮 / AI 输入栏 / 搜索栏背景：功能层，下限见 functionalAlpha。 */
val SurfaceFloating: Color
    get() = palette.surface.copy(alpha = functionalAlpha)
/**
 * 悬浮侧边栏收起竖条配色（2026-12-30 mulin：浅色模式固定中灰块很怪）。
 * 与展开菜单同套功能层口径按深浅选：浅色白系半透+深色细边/凹槽，
 * 深色深色系+浅细边/凹槽；壁纸下靠细边+轻阴影分层，不再固定灰。
 * 形态（齐边竖条/长按贴边/避系统返回）不在此列，不随配色变。
 */
data class FloatingTabColors(val background: Color, val border: Color, val groove: Color)

fun floatingTabColors(dark: Boolean): FloatingTabColors = if (dark) {
    FloatingTabColors(
        background = Dark.CardElevated.copy(alpha = 0.94f),
        border = Color.White.copy(alpha = 0.16f),
        groove = Color.White.copy(alpha = 0.32f)
    )
} else {
    FloatingTabColors(
        background = Color.White.copy(alpha = 0.94f),
        border = Color(0xFF263B33).copy(alpha = 0.14f),
        groove = Color(0xFF263B33).copy(alpha = 0.30f)
    )
}

val SurfaceFloatingTab: FloatingTabColors get() = floatingTabColors(QingJiThemeState.darkMode)

/** 居中弹窗背景：始终不透明，不透下面界面（卡片透明度不影响弹窗）。 */
val SurfaceDialog: Color get() = palette.surfaceDialog.copy(alpha = 1f)
/**
 * 聚光引导说明卡背景（2026-12-30 mulin 真机：不要玻璃质感、直接白色）。
 * 浅色纯白、深色实心深色，alpha 恒 1，不吃卡片透明度/毛玻璃，
 * 否则底下文字透出来可读性差（旧版误用 CardWhite）。
 */
val SurfaceGuideCard: Color
    get() = if (QingJiThemeState.darkMode) palette.surfaceDialog.copy(alpha = 1f) else Color.White
/** 底部弹层背景：始终不透明，不透下面界面（卡片透明度不影响抽屉）。 */
val SurfaceSheet: Color get() = palette.surfaceSheet.copy(alpha = 1f)

/**
 * 弹窗/抽屉蒙版：与背景深浅对齐——浅色背景黑 28%，深色纯黑背景
 * 黑 52%（太淡压不住下面界面、浮层发飘）。全 App 抽屉共用这一份，
 * 不再各写 0.28 导致深色下蒙版深浅不一。
 */
val DialogScrim: Color
    get() = Color.Black.copy(alpha = if (QingJiThemeState.darkMode) 0.52f else 0.28f)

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
/** 禁用容器；半透明跟卡片融合。 */
val DisabledContainer: Color
    get() = palette.disabledContainer.copy(alpha = containerAlpha(QingJiThemeState.cardAlpha))

/** 进度轨道；半透明跟卡片/背景融合，填充数据色保持实色。 */
val ProgressTrackColor: Color
    get() = palette.progressTrack.copy(alpha = trackAlpha(QingJiThemeState.cardAlpha))
/** 进度填充 */
val ProgressFillColor: Color get() = palette.progressFill
/** 焦点指示 */
val FocusColor: Color get() = palette.focusIndicator


// ---------- QJ-DESIGN-SYSTEM-V1：统一语义 Token ----------

/** 一级卡片（同 CardWhite，新命名供新组件使用） */
val SurfacePrimary: Color get() = CardWhite
/** 次级容器：与 SurfaceVariant 同源，跟随当前主题 */
val SurfaceSecondary: Color get() = SurfaceVariant
// SurfaceElevated / SurfaceInput / SurfaceSelected / TextTertiary 已由上方 Palette 版本定义，
// 这里不再重复声明，避免出现两套「同名不同源」的颜色。
/** 禁用文字 */
val TextDisabled: Color get() = if (isDark) Dark.TextDisabled else LightSurface.TextDisabled
/** 细边框 */
val BorderSubtle: Color get() = if (isDark) Dark.BorderSubtle else LightSurface.BorderSubtle
/** 成功状态 */
val Success: Color get() = if (isDark) Dark.Success else LightSurface.Success
val SuccessContainer: Color
    get() = (if (isDark) Dark.SuccessContainer else LightSurface.SuccessContainer)
        .copy(alpha = containerAlpha(QingJiThemeState.cardAlpha))
/** 警告状态 */
val Warning: Color get() = if (isDark) Dark.Warning else LightSurface.Warning
val WarningContainer: Color
    get() = (if (isDark) Dark.WarningContainer else LightSurface.WarningContainer)
        .copy(alpha = containerAlpha(QingJiThemeState.cardAlpha))
/** 危险状态 */
val Danger: Color get() = if (isDark) Dark.Danger else LightSurface.Danger
val DangerContainer: Color
    get() = (if (isDark) Dark.DangerContainer else LightSurface.DangerContainer)
        .copy(alpha = containerAlpha(QingJiThemeState.cardAlpha))
/** 信息状态 */
val Info: Color get() = if (isDark) Dark.Info else LightSurface.Info
val InfoContainer: Color
    get() = (if (isDark) Dark.InfoContainer else LightSurface.InfoContainer)
        .copy(alpha = containerAlpha(QingJiThemeState.cardAlpha))


/** 警示橙：BMI 超重段（随主题切换） */
val WarnOrange: Color get() = Warning
/** 危险红：BMI 肥胖段（随主题切换） */
val DangerRed: Color get() = Danger

/** 删除操作背景：实红按钮底（浅底纸感红太淡，滑动露出时看不出是删除按钮） */
val DeleteActionBg: Color get() = if (isDark) Color(0xFFC93A34) else Color(0xFFD64545)
/** 删除操作图标：红底白图标 */
val DeleteActionIcon: Color get() = Color.White
/** 删除操作文字：红底白字 */
val DeleteActionText: Color get() = Color.White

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
 * 主题色开关仍然管：主按钮、选中态、进度条、日历方块。
 * 两条线互不打架 —— 主题负责「整体基调」，这里负责「功能识别」。
 *
 * 全部集中在这一个对象里，以后要调色只改这里，不要再散落写死。
 * ============================================================
 */
object MultiColor {
    /**
     * 纯黑夜间把多彩前景色压暗降饱和（Material dark tonal 口径：
     * 大面积/高饱和色在黑底上降明度与饱和，小字小图标仍保对比）。
     * 2026-12-21 晚 mulin：夜间有些地方太亮猛亮——22% 不够，提到 30%；
     * 饮水是例外，单独回调（见 dimWater）。
     */
    private fun dim(color: Color): Color =
        if (isDark) androidx.compose.ui.graphics.lerp(color, Color.Black, 0.30f) else color

    // 喝水：杯壁 / 水体 / 水面 / 数字。2026-12-21 曾压暗约一半治闪眼，
    // 当晚 mulin 反馈夜间太暗，回调到原亮与压暗版中间（压暗量减半）：
    // 杯壁 38%→19%、水体 48%→24%、水面 45%→23%，数字只轻压 10%。
    // 设置预览/首页/小组件同源取这里（小组件位图色同步取中间值）。
    private fun dimWater(color: Color, amount: Float): Color =
        if (isDark) androidx.compose.ui.graphics.lerp(color, Color.Black, amount) else color
    val WaterOutline: Color get() = dimWater(Color(0xFFBCDCEA), 0.19f)
    val WaterFill: Color get() = dimWater(Color(0xFF97D3EE), 0.24f)
    val WaterSurface: Color get() = dimWater(Color(0xFFC7EAF6), 0.23f)
    val WaterText: Color get() = dimWater(Color(0xFF3FA9C9), 0.10f)

    // 断食 / 连续天数：橙
    val FastingText: Color get() = dim(Color(0xFFE0803A))
    /** 深色下改低明度容器，避免固定 #FFF3DF 刺眼（QJ-DESIGN-SYSTEM-V1） */
    val FastingBackground: Color get() = FastingContainer
    val StreakText: Color get() = dim(Color(0xFFE0803A))
    val StreakBackground: Color get() = FastingContainer

    // 四餐：橙 / 绿 / 蓝 / 紫
    val Breakfast: Color get() = dim(Color(0xFFF5A623))
    val Lunch: Color get() = dim(Color(0xFF299D76))
    val Dinner: Color get() = dim(Color(0xFF5B8DEF))
    val Snack: Color get() = dim(Color(0xFF9B8AFB))

    // 右侧四颗快捷按钮：水滴蓝 / 秤绿 / 书紫 / 相机青
    // （v1.0.2 加第四颗「记体重」时漏了这个绿，直接复用了 QuickWater，
    //   结果水滴和体重秤都是蓝的，和设置页里的说明对不上）
    val QuickWater: Color get() = dim(Color(0xFF4FA9C9))
    val QuickWeight: Color get() = dim(Color(0xFF299D76))
    val QuickBook: Color get() = dim(Color(0xFF9B8AFB))
    val QuickCamera: Color get() = dim(Color(0xFF26A69A))

    // 加号面板横幅：纯色鼠尾草绿（页面不画渐变），不是主题绿。
    // 夜间大面积浅绿在纯黑上猛亮且白字对比只有约 2.2:1（WCAG 不过），
    // 改深色 tonal 绿（约 #2F4A38，白字对比约 9:1），箭头圆底是深色
    // 表面，箭头改浅绿保对比；日间保持原鼠尾草绿。
    val Scan: Color get() = if (isDark) Color(0xFF2F4A38) else Color(0xFF93BE9B)
    val ScanArrow: Color get() = if (isDark) Color(0xFF9CC8A8) else Color(0xFF4F8B63)

    val Voice: Color get() = dim(Color(0xFFC2569B))          // 语音输入：粉紫
    val FoodLibrary: Color get() = dim(Color(0xFF8E62C4))    // 食物库：紫
    val Drink: Color get() = dim(Color(0xFF4FA9C9))         // 记录喝水：水蓝
    val Exercise: Color get() = dim(Color(0xFF3F7FC4))      // 记录运动：蓝
    val Weight: Color get() = dim(Color(0xFF6FA070))        // 记录体重：绿

    // 这两个是参考图里没有的补充入口，用低饱和淡彩，不抢主视觉
    val TextAi: Color get() = dim(Color(0xFF6E8FA8))
    val Barcode: Color get() = dim(Color(0xFF8A7FC0))

    // ---------- QJ-DESIGN-SYSTEM-V1：功能容器色（深色模式用） ----------
    // 前景色故意不变（亮度已能在深色底识别），容器色单独给低明度映射。
    // 容器色半透明跟卡片融合（containerAlpha），夜间本就是低明度 tonal，
    // 再叠透明透出卡面/壁纸，不再是实心色块。
    val BreakfastContainer: Color
        get() = (if (isDark) Color(0xFF241B0E) else Color(0xFFFFF3DF))
            .copy(alpha = containerAlpha(QingJiThemeState.cardAlpha))
    val LunchContainer: Color
        get() = (if (isDark) Color(0xFF0E2117) else Color(0xFFE8F5EF))
            .copy(alpha = containerAlpha(QingJiThemeState.cardAlpha))
    val DinnerContainer: Color
        get() = (if (isDark) Color(0xFF101A28) else Color(0xFFE8F0FB))
            .copy(alpha = containerAlpha(QingJiThemeState.cardAlpha))
    val SnackContainer: Color
        get() = (if (isDark) Color(0xFF17142A) else Color(0xFFF0EDFF))
            .copy(alpha = containerAlpha(QingJiThemeState.cardAlpha))
    val WaterContainer: Color
        get() = (if (isDark) Color(0xFF0D1E24) else Color(0xFFE8F5FA))
            .copy(alpha = containerAlpha(QingJiThemeState.cardAlpha))
    val FastingContainer: Color
        get() = (if (isDark) Color(0xFF22180D) else Color(0xFFFFF3DF))
            .copy(alpha = containerAlpha(QingJiThemeState.cardAlpha))

    /** 断食/连续天数背景：深色下改成低明度棕橙，避免 #FFF3DF 刺眼 */
    val FastingBg: Color get() = FastingContainer
    val StreakBg: Color get() = FastingContainer
}
