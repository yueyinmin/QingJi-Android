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
     * 消息顶部透明淡出区间（坐标原点 = 状态栏下沿，宿主 Scaffold 已垫
     * 状态栏高度）：2026-12-20 mulin 定内容往上挪、不要在头像下面才露出，
     * 最好在状态栏分割线附近。旧区间 104–146dp 把可见截止线压到胶囊
     * 下方，内容看着低一截；现在气泡滚到状态栏下沿（TopFadeStart）才
     * 完全透明，到左右圆钮下沿附近（TopFadeEnd，圆钮 6+46=52dp）完全
     * 露出，头像两侧的字正常看得见（同 Muse），头像/胶囊压在气泡上层。
     * 不画白色遮罩，淡出的是气泡自身透明度，露出根层自定义背景/页面底色。
     */
    val TopFadeStart = 0.dp
    val TopFadeEnd = 56.dp

    /**
     * 消息列表顶部留白：静止时第一条（来源标签）落在胶囊下沿
     * （头像 92 + 胶囊下压 14 + 顶部 2 ≈ 108dp）下方约 10dp，
     * 不被头像胶囊压住关键文字；旧值 158dp 在胶囊下又空了约 50dp。
     * 滚动时内容可越过此留白一路滚到状态栏下沿，在头像后面淡出。
     */
    val ListTopPad = 118.dp

    /**
     * 大字档（115%/130%）顶部适配：头像随字号等比放大
     * （92→约106→约120dp），列表顶距同步补足头像增量，
     * 首条消息不被头像胶囊遮住；淡出下沿只略拉长不发硬，
     * 淡出上沿恒在状态栏下沿，不随字号下移。
     */
    fun topFadeStart(fontScale: Float) = TopFadeStart

    fun topFadeEnd(fontScale: Float) =
        TopFadeEnd + ((fontScale - 1f).coerceIn(0f, 0.3f) * 20f).dp

    fun listTopPad(fontScale: Float) =
        ListTopPad + (personaAvatarSizeDp(fontScale) - 92f).dp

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
