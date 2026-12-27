package com.qingji.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity

/**
 * 大字版自适应（2026-12-19 mulin 点名：系统字体最大时不只看能点，还要美观）。
 *
 * 原则：不压系统字号、不改正常字号外观；字号变大时让布局自己让位——
 * 等分行减少列数改多行、左右对排改上下堆叠、固定高改最小高、长文案省略。
 * 阈值：>=1.15 大字（开始收列），>=1.3 特大字（堆叠/两列）。
 * 轻记字号档正好是 1.15/1.3（AppFontScale），用 > 会让大/特大两档
 * 永远触发不了自适应（2026-12-27 工单 QJ-UI-RECEIPT-HUGEFONT-V1 核对）。
 */
@Composable
fun rememberFontScale(): Float = LocalDensity.current.fontScale

@Composable
fun isLargeFont(): Boolean = rememberFontScale() >= 1.15f

@Composable
fun isHugeFont(): Boolean = rememberFontScale() >= 1.3f

/** 等分网格列数：正常 [normal] 列，大字 [large] 列，特大字 [huge] 列。 */
fun adaptiveColumns(fontScale: Float, normal: Int, large: Int, huge: Int): Int = when {
    fontScale >= 1.3f -> huge
    fontScale >= 1.15f -> large
    else -> normal
}

@Composable
fun adaptiveColumns(normal: Int, large: Int, huge: Int): Int =
    adaptiveColumns(rememberFontScale(), normal, large, huge)

/**
 * 估算一个胶囊标签单行全显需要的宽度（dp，含左右内边距与余量）。
 *
 * 2026-12-26 mulin 截图：目标与热量页算法胶囊「固定缺…/按目标…/
 * 按每周…」与「0.25kg」被省略号截断——ChoiceRow 原先只按字号档
 * 定列数，正常字号 4 个长标签硬挤一行。列数必须同时看标签长度
 * 与容器宽度：中文每字约 1em、英文小写约 0.52em、大写/数字约
 * 0.6em，估宽宁可略宽（提前换行）也不能估窄（继续截断）。
 * 字号缩放封顶 1.3 估算：特大字再往上靠标签折两行全显，
 * 不把整组胶囊逼成一列长队。
 */
fun estimateChoiceCellWidthDp(
    label: String,
    fontSizeSp: Float = 13f,
    fontScale: Float = 1f,
    horizontalPaddingDp: Float = 8f
): Float {
    val em = label.sumOf { ch ->
        when {
            ch == ' ' -> 0.30
            ch in "/.,·:;|()（）" -> 0.34
            ch.isDigit() -> 0.58
            ch in 'A'..'Z' -> 0.64
            ch in 'a'..'z' -> 0.54
            ch.code < 128 -> 0.55
            else -> 1.0 // 中文/全角一字一 em
        }
    }.toFloat()
    return em * fontSizeSp * fontScale.coerceIn(1f, 1.3f) +
        horizontalPaddingDp + 6f
}

/**
 * 等分胶囊行列数：先按字号档封顶，再按最长标签估宽与容器宽收列。
 * 放不下就换行成多行（4 个长标签变 2x2，不留 3+1 的孤行——
 * 行数相同时取更均衡的少列）；短标签仍一行，形态不变。
 */
fun choiceRowColumns(
    optionCount: Int,
    containerWidthDp: Float,
    longestCellWidthDp: Float,
    spacingDp: Float = 8f,
    fontScale: Float = 1f
): Int {
    if (optionCount <= 1) return 1
    val cap = adaptiveColumns(
        fontScale,
        normal = optionCount,
        large = minOf(optionCount, 3),
        huge = minOf(optionCount, 2)
    ).coerceAtLeast(1)
    fun fits(columns: Int): Boolean {
        if (columns <= 1) return true
        val cell = (containerWidthDp - spacingDp * (columns - 1)) / columns
        return cell >= longestCellWidthDp
    }
    fun rows(columns: Int): Int = (optionCount + columns - 1) / columns
    val fitting = (1..cap).filter { fits(it) }
    if (fitting.isEmpty()) return 1
    val minRows = fitting.minOf { rows(it) }
    // 行数相同取列数最少的均衡排法（2x2 而不是 3+1）；
    // 一行放得下时只有满列是 1 行，不会误收列。
    return fitting.filter { rows(it) == minRows }.min()
}
