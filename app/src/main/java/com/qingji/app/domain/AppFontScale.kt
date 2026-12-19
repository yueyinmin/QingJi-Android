package com.qingji.app.domain

import kotlin.math.abs

/**
 * 轻记自己的字体大小四档（2026-12-19 mulin 定：分四档，不受系统字体影响）。
 *
 * 以前轻记直接吃系统 fontScale：系统调到最大，整页跟着变形；
 * 现在 MainActivity 在根部把 LocalDensity.fontScale 固定成这里选的倍率，
 * 系统再怎么调都不影响轻记，档位在 设置 → 显示与交互 → 主题与外观 里选。
 *
 * 倍率取 Android 常见的四档（90% / 100% / 115% / 130%）：
 * 大、特大两档仍走既有的大字版自适应布局（收列、堆叠），
 * 只是触发源从系统字号换成用户在轻记里选的这一档。
 */
enum class AppFontScale(val storedValue: Int, val label: String, val scale: Float) {
    SMALL(0, "小", 0.9f),
    STANDARD(1, "标准", 1.0f),
    LARGE(2, "大", 1.15f),
    EXTRA_LARGE(3, "特大", 1.3f);

    companion object {
        /** 存过的值 → 档位；没存过或存了非法值返回 null，由调用方决定回落。 */
        fun fromStored(value: Int?): AppFontScale? =
            entries.firstOrNull { it.storedValue == value }

        /**
         * 首次使用（还没存过档位）时，按当前系统字号就近落一档：
         * 老用户系统开大字，升级后不会突然变回标准字；
         * 落档并存下来之后就固定，之后改系统字体不再影响轻记。
         */
        fun nearest(systemFontScale: Float): AppFontScale =
            entries.minByOrNull { abs(it.scale - systemFontScale) } ?: STANDARD
    }
}
