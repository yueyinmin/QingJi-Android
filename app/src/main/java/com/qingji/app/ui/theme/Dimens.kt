package com.qingji.app.ui.theme

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * ============================================================
 * 全 App 统一的尺寸与字号（设计 token）
 * ------------------------------------------------------------
 * 为什么要这个文件：
 * 之前每个页面各写各的——卡片标题有的 15sp、有的 16sp、有的 18sp，
 * 圆角一会儿 12 一会儿 16，内边距有的 12 有的 16。
 * 单个页面看没问题，几个页面来回切就明显「风格不统一」。
 *
 * 规矩：新写界面一律从这里取；老代码逐步换成这里。
 * 要整体调风格，只改这一个文件。
 * ============================================================
 */
object Dimens {
    /** 页面左右留白，所有页面一样 */
    val ScreenPadding = 16.dp

    /** 一级页顶部留白：首页/进展/日记/我的统一 */
    val PageTopPadding = 12.dp

    /** 一级页页眉高度：四页标题行同高，切页不上下跳 */
    val PageHeaderHeight = 44.dp

    /** 页眉图标按钮热区 */
    val HeaderActionSize = 40.dp

    /** 分段切换高度：日记双 Tab 与进展范围切换同高 */
    val SegmentedHeight = 44.dp

    /** 圆角分级（v1.5.9 UI P2）：大卡 20 / 中卡与列表容器 14 / 小件 10，胶囊只留真标签与真模式切换。 */
    val CornerLarge = 20.dp
    val CornerMedium = 14.dp
    val CornerSmall = 10.dp

    /** 卡片圆角（与 SectionCard 实际形态一致，旧 token 16 与实现 20 脱节） */
    val CardCorner = CornerLarge

    /** 一级卡片内边距 */
    val CardPadding = 16.dp

    /** 卡片内边距（紧凑版，用于列表项） */
    val CardPaddingCompact = 12.dp

    /** 小圆角：输入框、标签、按钮 */
    val ItemCorner = CornerSmall

    /** 更小的圆角：图标底、色块 */
    val TinyCorner = 8.dp

    /** 胶囊圆角（999dp 等效，用于筛选项、标签） */
    val PillCorner = 999.dp

    /** 竖向间距：卡片之间 / 区块之间 */
    val Gap = 12.dp

    /** 间距分级（v1.5.9 UI P2）：区块拉开、组间中等、组内收紧，靠留白分组而不是框套框。 */
    val GapSection = 24.dp
    val GapGroup = 16.dp
    val GapRow = 8.dp

    /** 设置/列表行最小高度：大字版可继续长高，触控目标不低于 56dp。 */
    val SettingsRowMinHeight = 56.dp

    /** 底部给悬浮按钮留的空白 */
    val FabSpace = 96.dp

    /**
     * 一级页滚动尾部安全区（2026-12-26 A 安全区修复）：悬浮 Dock
     * （62dp 高 + 22dp 底边距）之上还叠着右侧悬浮快捷列，旧值 116dp
     * 只够让最后一项滚出 Dock、仍被快捷列最下一颗压住（日历贴纸堆/
     * 心情表情/进展图表真机截图）。统一 176dp，各页不再各写各的；
     * 经典底栏款由 Scaffold innerPadding 让位，不用这个值。
     */
    val BottomSafeSpace = 176.dp
}

object TextSizes {
    /** 页面大标题（日期、页面名） */
    val PageTitle = 22.sp

    /** 卡片标题 */
    val CardTitle = 16.sp

    /** 区块小标题 */
    val SectionTitle = 15.sp

    /** 正文、列表主文字、按钮文字 */
    val Body = 14.sp

    /** 次要说明文字 */
    val Caption = 13.sp // P1-2：次要说明回到 13sp，不再用 12sp 小灰字承载信息

    /** 最小号：角标、图例、单位 */
    val Tiny = 12.sp // P1-2：最小号只用于角标/单位，12sp 为下限

    /** 超大数字（今日剩余、最新体重） */
    val HugeNumber = 34.sp
}
