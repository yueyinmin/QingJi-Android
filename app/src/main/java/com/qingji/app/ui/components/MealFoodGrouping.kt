package com.qingji.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.Dimens
import com.qingji.app.ui.theme.DividerColor

/**
 * 同一张照片识别出的多道菜：数据仍是一道菜一条 FoodLog（各自改克数、左滑删、
 * 份量校准都不受影响），展示时把相邻且 imagePath 相同的条目并成一组，
 * 外层只画一张餐食卡、组内上下用分隔线隔开（2026-12-22 mulin 反馈：
 * 一张图生成的两道菜不该是两张卡、同一张照片也不用重复贴两遍）。
 *
 * 只并相邻条目：识别落库是连续写入的，相邻即同一次识别；中间隔了别的记录
 * 说明是后加的，不跨条目搬动顺序。无图（手动/文字/语音）永远各自成组。
 */
internal fun groupConsecutiveSameImage(items: List<FoodLog>): List<List<FoodLog>> {
    val groups = mutableListOf<MutableList<FoodLog>>()
    for (log in items) {
        val path = log.imagePath?.takeIf { it.isNotBlank() }
        val last = groups.lastOrNull()
        if (path != null && last != null && last.first().imagePath == path) {
            last.add(log)
        } else {
            groups.add(mutableListOf(log))
        }
    }
    return groups
}

/** 一组食物的外层卡：单条与多条同形态，多条时组内靠分隔线分行、不再各画一张卡。 */
@Composable
internal fun MealFoodGroupCard(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Dimens.ItemCorner))
            .background(CardWhite)
    ) {
        content()
    }
}

/** 组内分隔线：左端缩进到文字起始处，不横穿缩略图列。 */
@Composable
internal fun MealFoodGroupDivider(startInset: Dp) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = startInset, end = 10.dp)
            .height(1.dp)
            .background(DividerColor.copy(alpha = 0.45f))
    )
}
