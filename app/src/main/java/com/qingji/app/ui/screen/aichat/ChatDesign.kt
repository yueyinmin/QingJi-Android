package com.qingji.app.ui.screen.aichat

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.DividerColor
import com.qingji.app.ui.theme.QingJiGreenLight

/**
 * AI 管家聊天页专属设计 token。
 *
 * 为什么单独放一个文件：聊天页的圆角 / 触控尺寸比全 App 的通用 Dimens 更细
 * （气泡 18、输入容器 22、图标按钮 40 这种），写进 Dimens 会污染其他页面；
 * 但颜色一律复用主题变量，不新造色板——换肤、深色模式都自动跟随。
 */
object ChatDimens {
    /**
     * 消息顶部透明淡出区间（状态栏以下）：气泡滚到 TopFadeStart 以上完全
     * 透明（头像/胶囊区只露背景，不透乱字），到 TopFadeEnd 完全露出。
     * 不再画白色遮罩（2026-12-20 mulin 定），淡出的是气泡自身透明度，
     * 露出的是根层自定义背景/页面底色。首条消息顶距 ListTopPad 不变。
     */
    val TopFadeStart = 104.dp
    val TopFadeEnd = 146.dp

    /** 消息列表顶部留白：让第一条消息从头像胶囊下方开始，滚上去再淡出 */
    val ListTopPad = 158.dp

    /**
     * 大字档（115%/130%）顶部适配：胶囊字变大、头像略缩小，淡出区间和
     * 列表顶距随字号一起拉长，淡出不发硬；标准档数值不变。
     */
    fun topFadeStart(fontScale: Float) =
        TopFadeStart + ((fontScale - 1f).coerceIn(0f, 0.3f) * 45f).dp

    fun topFadeEnd(fontScale: Float) =
        TopFadeEnd + ((fontScale - 1f).coerceIn(0f, 0.3f) * 55f).dp

    fun listTopPad(fontScale: Float) =
        ListTopPad + ((fontScale - 1f).coerceIn(0f, 0.3f) * 60f).dp

    /** 页面左右留白 */
    val HPad = 16.dp

    /** 图标按钮触控区：40dp，保证不挤压、不换行 */
    val ActionSize = 40.dp

    /** 图标绘制尺寸 */
    val ActionIcon = 20.dp

    /** 圆形发送按钮直径 */
    val SendSize = 36.dp

    /** 发送图标尺寸 */
    val SendIcon = 18.dp

    /** 气泡圆角 */
    val BubbleCorner = 18.dp

    /** 输入容器圆角 */
    val ComposerCorner = 22.dp

    /** 输入框最多显示几行，超出后内部滚动（不撑高整个页面） */
    const val ComposerMaxLines = 5

    /** 快捷问题胶囊高度：44 的触控高度靠外层 padding 补，胶囊本身 34 */
    val QuickPromptHeight = 34.dp

    /** 消息列表左右留白 */
    val ListHPad = 16.dp

    /** 消息之间的间距 */
    val ListGap = 10.dp

    /** 用户气泡最大占屏宽比例 */
    const val BubbleMaxWidthUser = 0.82f

    /** AI 气泡最大占屏宽比例 */
    const val BubbleMaxWidthAi = 0.94f
}

/** 用户气泡：主题浅色底（默认松绿=浅绿，切「海蓝」主题即浅蓝），不写死颜色 */
val ChatUserBubble: Color get() = QingJiGreenLight

/** AI 气泡：卡片白 */
val ChatAiBubble: Color get() = CardWhite

/** 输入容器默认描边：几乎看不见，避免粗蓝边框 */
val ChatComposerBorder: Color get() = DividerColor
