package com.qingji.app.ui.debug

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.ui.theme.AccentThemes
import com.qingji.app.ui.theme.pressable

/**
 * Debug-only 主题画廊：20 套主题 × 深浅模式，全部 Token 一屏可查。
 *
 * 正式版无入口：只有 BuildConfig.DEBUG 且 Intent extra `theme_gallery=true` 才显示。
 * 复现方式（Debug 包）：
 *   adb shell am start -n com.qingji.app/.MainActivity --ez theme_gallery true
 */
@Composable
fun ThemeGalleryScreen(onClose: () -> Unit) {
    var key by remember { mutableStateOf(AccentThemes.ALL.first().key) }
    var dark by remember { mutableStateOf(false) }
    val p = AccentThemes.palette(key, dark)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.pageBackground)
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("主题画廊 · DEBUG", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = p.textPrimary)
            Spacer(Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(p.primarySoft)
                    .pressable { onClose() }
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            ) { Text("关闭", fontSize = 12.sp, color = p.primaryDark) }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "${AccentThemes.byKey(key).label} / ${if (dark) "深色" else "浅色"} · 20 主题 × 2 模式",
            fontSize = 12.sp,
            color = p.textSecondary
        )

        Spacer(Modifier.height(12.dp))
        Row(modifier = Modifier.horizontalScroll(rememberScrollState())) {
            AccentThemes.ALL.forEach { spec ->
                val selected = spec.key == key
                Box(
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (selected) p.primary else p.surfaceVariant)
                        .pressable { key = spec.key }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Text(
                        spec.label,
                        fontSize = 12.sp,
                        color = if (selected) p.textOnPrimary else p.textSecondary
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Row {
            listOf(false, true).forEach { mode ->
                val selected = mode == dark
                Box(
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (selected) p.primary else p.surfaceVariant)
                        .pressable { dark = mode }
                        .padding(horizontal = 16.dp, vertical = 7.dp)
                ) {
                    Text(
                        if (mode) "深色" else "浅色",
                        fontSize = 12.sp,
                        color = if (selected) p.textOnPrimary else p.textSecondary
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(56.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Brush.horizontalGradient(listOf(p.gradientStart, p.gradientMiddle, p.gradientEnd)))
                .padding(12.dp),
            contentAlignment = Alignment.CenterStart
        ) { Text("顶部渐变", fontSize = 13.sp, color = p.textPrimary) }

        Spacer(Modifier.height(12.dp))
        Swatch("标准卡片 surface", p.surface, p.textPrimary)
        Swatch("浮层卡片 surfaceElevated", p.surfaceElevated, p.textPrimary)
        Swatch("次级容器 surfaceVariant", p.surfaceVariant, p.textPrimary)
        Swatch("选中容器 surfaceSelected", p.surfaceSelected, p.textPrimary)
        Swatch("弹窗 surfaceDialog", p.surfaceDialog, p.textPrimary)
        Swatch("底部弹层 surfaceSheet", p.surfaceSheet, p.textPrimary)
        Swatch("导航栏 surfaceNavigation", p.surfaceNavigation, p.textPrimary)

        Spacer(Modifier.height(8.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(p.surfaceInput)
                .border(1.dp, p.outline, RoundedCornerShape(10.dp))
                .padding(12.dp)
        ) { Text("输入框 surfaceInput（聚焦主色 ${p.focusIndicator}）", fontSize = 12.sp, color = p.textSecondary) }

        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(p.divider))
        Spacer(Modifier.height(4.dp))
        Box(Modifier.fillMaxWidth().height(2.dp).background(p.dividerStrong))

        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(p.progressTrack)) {
            Box(Modifier.fillMaxWidth(0.6f).height(8.dp).clip(RoundedCornerShape(4.dp)).background(p.progressFill))
        }

        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(p.primary)
                    .pressable {}
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            ) { Text("主按钮", fontSize = 12.sp, color = p.textOnPrimary) }
            Box(
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(p.primarySoft)
                    .pressable {}
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            ) { Text("次按钮", fontSize = 12.sp, color = p.primaryDark) }
            Box(
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(p.disabledContainer)
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            ) { Text("禁用", fontSize = 12.sp, color = p.textTertiary) }
        }

        Spacer(Modifier.height(14.dp))
        Text("主要文字 textPrimary", fontSize = 15.sp, color = p.textPrimary)
        Text("次级文字 textSecondary", fontSize = 13.sp, color = p.textSecondary)
        Text("辅助文字 textTertiary", fontSize = 12.sp, color = p.textTertiary)
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Swatch(label: String, color: Color, content: Color) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(color)
            .padding(12.dp)
    ) { Text(label, fontSize = 12.sp, color = content) }
}
