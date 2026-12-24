package com.qingji.app.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.qingji.app.ui.components.GroupCard
import com.qingji.app.ui.components.GroupDivider
import com.qingji.app.ui.components.IconTones
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.components.SettingsRow
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.ScreenBackground

/**
 * 工具页（2026-11-24）：常用小工具入口，风格沿用「我的」页的功能行。
 * 入口：我的页「工具」行 + 首页「今日记录」右侧图标。
 * 2026-12-13：新增 1RM / 杠铃片 / 海军围度体脂，与卡路里换算并列。
 * 2026-12-20 入口整理批次 2：生理周期是健康记录不是计算器，
 * 已挪到「我的 → 健康」组（设置 → 饮食与健康有路标行），本页只留四个计算器。
 */
@Composable
fun ToolsScreen(
    onBack: () -> Unit,
    onOpenCalorieConverter: () -> Unit,
    onOpenOneRepMax: () -> Unit = {},
    onOpenPlateCalculator: () -> Unit = {},
    onOpenNavyBodyFat: () -> Unit = {},
    onOpenWoodenFish: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxSize().background(ScreenBackground)) {
        PageTopBar(title = s("工具"), onBack = onBack)
        GroupCard {
            SettingsRow(
                title = "卡路里换算",
                icon = Icons.Outlined.Calculate,
                tone = IconTones.Orange,
                subtitle = "按重量与千焦算出总大卡",
                onClick = onOpenCalorieConverter
            )
            GroupDivider()
            SettingsRow(
                title = "1RM 计算器",
                icon = Icons.Outlined.FitnessCenter,
                tone = IconTones.Blue,
                subtitle = "估算最大重量与训练百分比",
                onClick = onOpenOneRepMax
            )
            GroupDivider()
            SettingsRow(
                title = "杠铃片计算器",
                icon = Icons.Outlined.Album,
                tone = IconTones.Teal,
                subtitle = "算每侧要加哪些片",
                onClick = onOpenPlateCalculator
            )
            GroupDivider()
            SettingsRow(
                title = s("电子木鱼"),
                icon = Icons.Outlined.FavoriteBorder,
                tone = IconTones.Gray,
                subtitle = s("敲一下，功德加一"),
                onClick = onOpenWoodenFish
            )
            GroupDivider()
            SettingsRow(
                title = "体脂率估算",
                icon = Icons.Outlined.Straighten,
                tone = IconTones.Pink,
                subtitle = "海军围度法，按颈腰围估算",
                onClick = onOpenNavyBodyFat
            )
        }
    }
}
