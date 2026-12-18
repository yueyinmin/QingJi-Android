package com.qingji.app.ui.components

/**
 * 十一种进度条特效样式（QJ-PROGRESS-V2 九种 + v1.5.3 圆点胶囊/达标粒子）。
 *
 * key 直接作为 DataStore 字符串持久化；未知/老数据一律回落 SIMPLE，
 * 保证未来新增样式或数据损坏时不会出现空指针。
 */
enum class ProgressBarStyle(
    val key: String,
    val label: String,
    val description: String
) {
    SIMPLE("simple", "简洁细条", "静态填充，不消耗动画资源"),
    COMET("comet", "彗星拖尾", "整条填充，末端细拖尾与小光核"),
    SHIMMER("shimmer", "流光能量", "柔和扫描高光掠过填充"),
    LIQUID("liquid", "液体波浪", "低波幅双层水面与小气泡"),
    STRIPE("stripe", "动感斑纹", "斜向条纹持续流动"),
    AURORA("aurora", "极光流彩", "青蓝与主题绿交融的渐变"),
    PULSE("pulse", "脉冲心跳", "双光环缓慢呼吸"),
    SPARKLE("sparkle", "星尘闪烁", "细小光点沿填充明暗闪烁"),
    SEGMENT("segment", "分段刻度", "连续填充上的等分细刻度"),
    // v1.5.3 E：静态圆点依次点亮，不启动循环；连续淡填充保真实比例。
    DOT_CAPSULE("dot_capsule", "圆点胶囊", "胶囊内圆点依次点亮，长度仍按真实比例"),
    // v1.5.3 G：平时简洁填充，只在达标时粒子绽放一次，不常驻循环。
    GOAL_PARTICLE("goal_particle", "达标粒子", "平时简洁填充，达标时粒子绽放一次");

    companion object {
        const val DEFAULT_KEY = "simple"

        /** 未知 key 回落 SIMPLE，保护已持久化的老数据。 */
        fun fromKey(key: String?): ProgressBarStyle =
            entries.firstOrNull { it.key == key } ?: SIMPLE
    }
}
