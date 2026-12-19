package com.qingji.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity

/**
 * 大字版自适应（2026-12-19 mulin 点名：系统字体最大时不只看能点，还要美观）。
 *
 * 原则：不压系统字号、不改正常字号外观；字号变大时让布局自己让位——
 * 等分行减少列数改多行、左右对排改上下堆叠、固定高改最小高、长文案省略。
 * 阈值：>1.15 大字（开始收列），>1.3 特大字（堆叠/两列）。
 */
@Composable
fun rememberFontScale(): Float = LocalDensity.current.fontScale

@Composable
fun isLargeFont(): Boolean = rememberFontScale() > 1.15f

@Composable
fun isHugeFont(): Boolean = rememberFontScale() > 1.3f

/** 等分网格列数：正常 [normal] 列，大字 [large] 列，特大字 [huge] 列。 */
fun adaptiveColumns(fontScale: Float, normal: Int, large: Int, huge: Int): Int = when {
    fontScale > 1.3f -> huge
    fontScale > 1.15f -> large
    else -> normal
}

@Composable
fun adaptiveColumns(normal: Int, large: Int, huge: Int): Int =
    adaptiveColumns(rememberFontScale(), normal, large, huge)
