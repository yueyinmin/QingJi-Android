package com.qingji.app.ui.components

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.qingji.app.ui.theme.SurfaceElevated

/**
 * 全 App 统一的下拉菜单。
 *
 * 2026-12-17 mulin 真机反馈：右上角点出的菜单几乎是直角，和全 App
 * 18~20dp 圆角的卡片/弹窗不是一套调性，看着奇怪。根因是各处直接用
 * Material3 默认 DropdownMenu，默认形状只有约 4dp 小圆角，且有两处
 * 连底色都没传。这里收成一个共用组件：菜单 18dp 圆角（略小于卡片
 * 20dp，因为菜单本身更小）、统一 SurfaceElevated 底、菜单项左右各留 6dp、12dp 圆角裁剪，按压水波纹不再是贴边的直角块。
 * 新增下拉一律用这里，不要再直接写 DropdownMenu。
 */
@Composable
fun AppDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        containerColor = SurfaceElevated,
        tonalElevation = 0.dp,
        shadowElevation = 8.dp,
        content = content
    )
}

/** 统一菜单项：12dp 圆角裁剪，与 [AppDropdownMenu] 的 18dp 外框同调。 */
@Composable
fun AppDropdownMenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    enabled: Boolean = true
) {
    DropdownMenuItem(
        text = text,
        onClick = onClick,
        modifier = modifier.padding(horizontal = 6.dp).clip(RoundedCornerShape(12.dp)),
        leadingIcon = leadingIcon,
        enabled = enabled
    )
}
