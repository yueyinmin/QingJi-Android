package com.qingji.app.ui.screen.home

/**
 * QJ-HOME-UX-V2：首页信息密度模式。
 *
 * 只决定「哪些组件出现在首页」，不参与任何业务计算、Repository 查询或日期逻辑。
 * 存储层用 key 字符串，非法值一律回落 FULL（新用户与老用户升级后默认完整模式）。
 */
enum class HomeDisplayMode(
    val key: String,
    val label: String,
    val description: String
) {
    FULL("FULL", "完整模式", "保留主要健康信息，详细统计集中在今日数据"),
    SIMPLE("SIMPLE", "简洁模式", "首页只留日历、今日剩余与记录入口");

    companion object {
        fun fromKey(key: String?): HomeDisplayMode =
            values().firstOrNull { it.key == key } ?: FULL
    }
}
