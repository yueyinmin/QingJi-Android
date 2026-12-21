package com.qingji.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.DividerColor
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.TextSecondary

/**
 * ============================================================
 * 食物库通用双栏骨架（v1.6 · TASK-01/02/03，2026-12-20 玻璃双栏）
 * ------------------------------------------------------------
 * 家庭厨房 / 外卖快餐统一用它：左分类、右内容，左右独立滚动，
 * 切分类只换右侧数据、不重建整页。
 *
 * 玻璃双栏（mulin 定）：左右各一块半透明玻璃面板（吃卡片透明度，
 * 设了自定义背景时背景图透出来）+ 细描边，面板之间留缝；
 * 右侧面板比行卡更透一档，行卡在玻璃上仍分得清；
 * 左侧选中分类实心绿胶囊白字。Compose 没有现成 backdrop blur，
 * 玻璃感靠半透明 + 描边，不做假模糊。
 * ============================================================
 */
@Composable
fun FoodTwoPane(
    modifier: Modifier = Modifier,
    /** 左侧分类标题列表（已按展示顺序）。 */
    categories: List<String>,
    /** 当前选中的分类值（"" 或哨兵值表示「全部」也行，由调用方约定）。 */
    selected: String,
    /** 每个分类的显示文案（可带 emoji），返回 null 用原值。 */
    labelOf: (String) -> String? = { null },
    onSelect: (String) -> Unit,
    /** 右侧内容（顶部筛选 + 列表），占满剩余宽度与高度。 */
    rightContent: @Composable () -> Unit
) {
    // 玻璃面板比行卡更透：行卡 CardWhite 全档，面板取其约四成半。
    val glass = CardWhite.copy(alpha = CardWhite.alpha * 0.45f)
    val glassBorder = DividerColor.copy(alpha = 0.55f)
    Row(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // ---------- 左侧：竖排分类导航（玻璃面板） ----------
        QingJiLazyColumn(
            modifier = Modifier
                .width(88.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(20.dp))
                .background(glass)
                .border(1.dp, glassBorder, RoundedCornerShape(20.dp))
                .padding(vertical = 6.dp)
        ) {
            items(categories, key = { it }) { cat ->
                val active = cat == selected
                val label = labelOf(cat) ?: cat
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (active) QingJiGreen else Color.Transparent)
                        .clickable { onSelect(cat) }
                        .padding(horizontal = 4.dp, vertical = 11.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        fontSize = 12.sp,
                        color = if (active) Color.White else TextSecondary,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        textAlign = TextAlign.Center,
                        maxLines = 2
                    )
                }
            }
        }

        // ---------- 右侧：内容区（玻璃面板，独立滚动/组合） ----------
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(20.dp))
                .background(glass)
                .border(1.dp, glassBorder, RoundedCornerShape(20.dp))
        ) {
            rightContent()
        }
    }
}
