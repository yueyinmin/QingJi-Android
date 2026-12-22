package com.qingji.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import com.qingji.app.ui.theme.pressable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.DirectionsWalk
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Mood
import androidx.compose.material.icons.outlined.QrCode
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.MonitorWeight
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.qingji.app.data.prefs.QuickActionIds
import com.qingji.app.ui.theme.OutlineVariantColor
import com.qingji.app.ui.theme.SurfaceFloating
import com.qingji.app.ui.theme.MultiColor

/**
 * ============================================================
 * 右侧悬浮快捷列：候选 = 「记一笔」全部记录入口，逐颗可选
 * ------------------------------------------------------------
 * 首页、进展、日记三个页面共用同一套，长得一样、行为一样
 * （首页重排第一版起首页紧凑排在主角区右侧，进展/日记仍右下）。
 * 默认三颗：记录喝水 / 食物库 / 拍照识别（AI 管家已是首页主角区入口，
 * 默认不再重复放一颗，设置里可加回）；其余（语音、文字、扫码、
 * 打卡、睡眠、有氧、训练、体重、心情）在设置 → 首页布局 →
 * 快捷按钮显示单独页里逐个开关，选几颗画几颗。
 * 图标统一 Outlined 风格、同一尺寸、同一浅色底（语义色 16%），
 * 不用 emoji，避免一列里风格打架。
 * 选太多超过屏幕高度时整列可上下滚，最下面一颗始终够得着。
 * 页面滚动时整列变淡到 35% 不完全消失、仍可点，停稳恢复。
 * ============================================================
 */

/** 一颗快捷按钮的定义：id 决定显隐，图标/颜色/文案/动作一套绑死。 */
private data class QuickActionItem(
    val id: String,
    val icon: ImageVector,
    val color: Color,
    val label: String,
    val onClick: () -> Unit
)

@Composable
fun QuickActionColumn(
    onWater: () -> Unit,
    onWeight: () -> Unit,
    onOpenFoodLibrary: () -> Unit,
    onPhoto: () -> Unit,
    onOpenAiChat: () -> Unit = {},
    onVoice: () -> Unit = {},
    onTextAi: () -> Unit = {},
    onBarcode: () -> Unit = {},
    onCheckin: () -> Unit = {},
    onSleep: () -> Unit = {},
    onAerobic: () -> Unit = {},
    onStartTraining: () -> Unit = {},
    onMood: () -> Unit = {},
    /** 页面内容滚动中：整列变淡让出内容，停稳后恢复（主人 2026-12-20 指定）。 */
    scrolling: Boolean = false,
    /** 首页主角区右侧紧凑排：按钮收到 44dp（热区下限），不压水杯卡。 */
    compact: Boolean = false,
    /** 整列限高（dp）；首页传主角区高度，选太多在列内滚，不往下压卡片。 */
    maxColumnHeightDp: Int? = null,
    modifier: Modifier = Modifier
) {
    // 图标稍微放大（主人 2026-12-20 指定）：常规 50→56dp、图标 24→28dp；
    // 360dp 小屏 44→50dp、图标 21→24dp，仍给内容留出宽度。
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val narrow = configuration.screenWidthDp < 380
    val buttonSize = when {
        compact -> 44.dp
        narrow -> 50.dp
        else -> 56.dp
    }
    val iconSize = when {
        compact -> 22.dp
        narrow -> 24.dp
        else -> 28.dp
    }
    // 滚动时淡到 35% 不完全消失、仍可点，停稳后平滑恢复不透明。
    val columnAlpha by animateFloatAsState(
        targetValue = if (scrolling) 0.35f else 1f,
        animationSpec = tween(durationMillis = 220),
        label = "quickActionAlpha"
    )
    // TASK-05：统一从 LocalAppSettings 取，不再单独订阅 SettingsStore。
    val settings = com.qingji.app.ui.LocalAppSettings.current
    // 设置 → 首页布局 → 快捷按钮显示：逐颗勾选，只画选中的；
    // 一颗都没选时整列不占位（连底部让位一起去掉）。
    val visible = settings.quickActionVisibleIds
    if (visible.isEmpty()) return
    // 悬浮底栏会盖住列的底部：整列让出 Dock 高度（60 + 底悬 10 + 手势条 24 + 间距 12）
    // 才能让最下面一颗露在 Dock 上方；经典款底栏由页面 innerPadding 让位，不加。
    // v10：主人反馈「有点太高」——与 Dock 的间距从 12dp 收到 4dp
    val bottomGap = if (!compact && settings.floatingBottomBar) 98.dp else 0.dp
    // 全部候选按 QuickActionIds.ALL 顺序排，默认三颗在最前；
    // 图标/颜色与记一笔面板同源（MultiColor 语义色），风格一致。
    val items = listOf(
        QuickActionItem(QuickActionIds.WATER, Icons.Outlined.WaterDrop,
            MultiColor.QuickWater, com.qingji.app.ui.i18n.s("记录喝水"), onWater),
        QuickActionItem(QuickActionIds.FOOD_LIBRARY, Icons.AutoMirrored.Outlined.MenuBook,
            MultiColor.QuickBook, com.qingji.app.ui.i18n.s("食物库"), onOpenFoodLibrary),
        QuickActionItem(QuickActionIds.PHOTO, Icons.Outlined.PhotoCamera,
            MultiColor.QuickCamera, com.qingji.app.ui.i18n.s("拍照识别"), onPhoto),
        QuickActionItem(QuickActionIds.AI_CHAT, Icons.Outlined.SmartToy,
            MultiColor.TextAi, com.qingji.app.ui.i18n.s("AI 管家"), onOpenAiChat),
        QuickActionItem(QuickActionIds.VOICE, Icons.Outlined.Mic,
            MultiColor.Voice, com.qingji.app.ui.i18n.s("语音输入"), onVoice),
        QuickActionItem(QuickActionIds.TEXT, Icons.Outlined.EditNote,
            MultiColor.TextAi, com.qingji.app.ui.i18n.s("文字录入"), onTextAi),
        QuickActionItem(QuickActionIds.BARCODE, Icons.Outlined.QrCode,
            MultiColor.Barcode, com.qingji.app.ui.i18n.s("扫条形码"), onBarcode),
        QuickActionItem(QuickActionIds.CHECKIN, Icons.Outlined.TaskAlt,
            MultiColor.QuickWeight, com.qingji.app.ui.i18n.s("每日打卡"), onCheckin),
        QuickActionItem(QuickActionIds.SLEEP, Icons.Outlined.Bedtime,
            MultiColor.FastingText, com.qingji.app.ui.i18n.s("睡眠记录"), onSleep),
        QuickActionItem(QuickActionIds.AEROBIC, Icons.Outlined.DirectionsWalk,
            MultiColor.QuickWater, com.qingji.app.ui.i18n.s("记录有氧"), onAerobic),
        QuickActionItem(QuickActionIds.TRAINING, Icons.Outlined.FitnessCenter,
            MultiColor.Exercise, com.qingji.app.ui.i18n.s("开始训练"), onStartTraining),
        QuickActionItem(QuickActionIds.WEIGHT, Icons.Outlined.MonitorWeight,
            MultiColor.QuickWeight, com.qingji.app.ui.i18n.s("记录体重"), onWeight),
        QuickActionItem(QuickActionIds.MOOD, Icons.Outlined.Mood,
            MultiColor.Breakfast, com.qingji.app.ui.i18n.s("记录心情"), onMood)
    ).filter { it.id in visible }
    // 选太多时整列限高可滚：上限留出状态栏与底栏，默认三颗远够不着上限、不受影响。
    val maxColumnHeight = (maxColumnHeightDp
        ?: (configuration.screenHeightDp - 220).coerceAtLeast(200)).dp
    Column(
        modifier = modifier
            .padding(bottom = bottomGap)
            .heightIn(max = maxColumnHeight)
            .qingJiVerticalScrollWithEdgeFade()
            .graphicsLayer { alpha = columnAlpha },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items.forEach { item ->
            QuickActionButton(
                icon = item.icon,
                color = item.color,
                buttonSize = buttonSize,
                iconSize = iconSize,
                label = item.label,
                onClick = item.onClick
            )
        }
    }
}

/**
 * 一颗圆形快捷按钮。
 *
 * 三层结构，每层的尺寸来源都只有一处：
 *   ① 外层 52dp 白圆 —— 点击区域就是整颗，和以前完全一样
 *   ② 中层 fillMaxSize 的浅色底（16% 透明度）
 *   ③ 内层 24dp 绘制框 + Alignment.Center，图标填满这个框
 */
@Composable
private fun QuickActionButton(
    icon: ImageVector,
    color: Color,
    buttonSize: androidx.compose.ui.unit.Dp,
    iconSize: androidx.compose.ui.unit.Dp,
    label: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(buttonSize)
            .shadow(elevation = 4.dp, shape = RoundedCornerShape(15.dp))
            .clip(RoundedCornerShape(15.dp))
            .background(SurfaceFloating)
            .border(1.dp, OutlineVariantColor, RoundedCornerShape(15.dp))
            .pressable(cornerRadius = 15.dp) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        // 浅色底跟着外层走，不再重复写 52dp
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(15.dp))
                .background(color.copy(alpha = 0.16f))
        )
        // 固定绘制框：四个图标共用同一个尺寸和同一个对齐方式，
        // 剩下能造成"看起来歪"的只剩图标自己的形状，不会再有布局因素
        Box(
            modifier = Modifier.size(iconSize),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = color,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
