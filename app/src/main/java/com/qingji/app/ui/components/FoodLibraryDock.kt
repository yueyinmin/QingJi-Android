package com.qingji.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.navigation.FloatingDockItem
import com.qingji.app.ui.navigation.QingJiFloatingDockShell
import com.qingji.app.ui.navigation.QingJiFloatingDockSlots
import com.qingji.app.ui.theme.AccentThemes
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiThemeState
import com.qingji.app.ui.theme.pressable

/**
 * 食物库悬浮 Dock：标准 / 自定义 / 吃过的 + 右侧独立心形收藏按钮。
 *
 * 不再自己实现一套：外壳、胶囊滑动、长按拖动预选、松手吸附、按压反馈
 * 全部复用主界面悬浮底栏的共享核心 [QingJiFloatingDockSlots]，
 * 特效、长按阈值、滑动手感与主界面完全一致。这里只剩食物库自己的
 * tab 定义与收藏按钮。
 */
data class FoodDockItem(val label: String, val icon: ImageVector)

@Composable
fun FoodLibraryDock(
    items: List<FoodDockItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    favoriteActive: Boolean,
    onFavoriteClick: () -> Unit
) {
    val softBg = AccentThemes.dockSoftOf(QingJiThemeState.accentKey, QingJiThemeState.darkMode)
    val softFg = AccentThemes.dockContentOf(QingJiThemeState.accentKey, QingJiThemeState.darkMode)
    QingJiFloatingDockShell {
        QingJiFloatingDockSlots(
            items = items.map { FloatingDockItem(it.label, it.icon) },
            selectedIndex = selectedIndex,
            onSelect = onSelect,
            trailingWidth = { 44.dp },
            trailing = { _, clickGuard ->
                // 右侧独立收藏按钮：不参与拖动，单独切换收藏页
                Box(
                    modifier = Modifier
                        .padding(end = 0.dp)
                        .size(44.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(if (favoriteActive) QingJiGreen else softBg)
                        .pressable { if (clickGuard()) onFavoriteClick() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Favorite,
                        contentDescription = s("只看收藏"),
                        tint = if (favoriteActive) CardWhite else softFg,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        )
    }
}
