package com.qingji.app.domain

/**
 * v1.5.7 营养校准二期：食物生/熟/干状态（借 fitlog 的字段与消歧机制，
 * 不抄代码）。标准库是预置只读库、历史 state 列 96.5% 未知已删，
 * 所以状态不落库加列，由菜名标记派生：名称带「干/生/熟/蒸煮炒…」
 * 才有状态，其余 UNKNOWN 不硬猜。派生结果进界面层 Food.state，
 * 匹配消歧与食物库标记共用这一份口径。
 */
enum class FoodState(val labelKey: String) {
    RAW("生"),
    COOKED("熟"),
    DRY("干"),
    UNKNOWN("");

    companion object {
        fun of(name: String): FoodState {
            val n = name.trim().lowercase()
            if (n.isEmpty()) return UNKNOWN
            // 干货优先：干面条/干香菇的密度是熟重的约 3 倍，最容易算飞
            if (DRY_MARKERS.any { n.contains(it) }) return DRY
            if (RAW_MARKERS.any { n.contains(it) }) return RAW
            if (COOKED_MARKERS.any { n.contains(it) }) return COOKED
            return UNKNOWN
        }

        fun fromKey(key: String): FoodState =
            entries.firstOrNull { it.name == key } ?: UNKNOWN

        private val DRY_MARKERS = listOf(
            "干面", "干粉", "干米", "干香菇", "干木耳", "干货", "干制",
            "（干）", "(干)", " dried", "dry "
        )
        private val RAW_MARKERS = listOf(
            "生鸡", "生牛", "生猪", "生鱼", "生虾", "生肉", "生的",
            "（生）", "(生)", " raw"
        )
        private val COOKED_MARKERS = listOf(
            "熟", "蒸", "煮", "炒", "烤", "煎", "炸", "卤", "红烧",
            "清蒸", "水煮", "凉拌", "炖", "焖", "烧", "烫", "拌",
            "cooked", "steamed", "boiled", "fried", "grilled"
        )
    }
}
