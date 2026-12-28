package com.qingji.app.ui.screen

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon

import com.qingji.app.ui.i18n.s

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.data.prefs.QingJiSettings
import com.qingji.app.ui.components.HintBox
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.screen.settings.DetailGroupTitle
import com.qingji.app.ui.screen.settings.RowDivider
import com.qingji.app.ui.screen.settings.SettingsDetailScaffold
import com.qingji.app.ui.screen.settings.SwitchRow
import com.qingji.app.ui.theme.Dimens
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.pressable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext



// ============================================================
// ============================================================
// 「主题与外观」二级分类（v1.4.2 设置整合）
// ------------------------------------------------------------
// 只保留外观本身：主题色 / 深浅模式 / 应用图标 / 自定义字体 / 水杯气泡量。
// 原这里的「进度条动效 / 本周小结 / 每餐营养素比例 / 实时刷新率 / 首页模块」
// 已按工单搬到「动效与性能」和「首页布局」，本页不再重复出现（P0-03）。
// 应用图标点「进去」打开独立弹层，继续用原有 AppIconSettingsPage 实现。
// ============================================================
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ThemeSettingsPage(
    settings: QingJiSettings,
    onSetTheme: (String) -> Unit,
    onSetThemeColor: (String) -> Unit,
    onSetBubbles: (Int) -> Unit,
    onSetFont: (String) -> Unit,
    onSetFontScaleLevel: (Int) -> Unit = {},
    onSetStickerOutlineStyle: (com.qingji.app.ui.components.StickerOutlineStyle) -> Unit = {},
    onOpenBackground: () -> Unit = {},
    onOpenIcon: () -> Unit,
    onBack: () -> Unit,
    useSheet: Boolean = false
) {
    SettingsDetailScaffold(title = s("主题与外观"), onBack = onBack, useSheet = useSheet) {
        // ---------- 主题色 ----------
        DetailGroupTitle(s("主题色"))
        SectionCard {
            // 8 套主题色在 360dp 窄屏上塞进一行会把最后一个挤成竖条（用户反馈"挤变形"）。
            // 改 FlowRow：每格固定 44dp、可换行，圆点和标签都不再被压缩。
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                com.qingji.app.ui.theme.AccentThemes.ALL.forEach { spec ->
                    val selected = spec.key == settings.themeColor
                    Column(
                        modifier = Modifier.width(44.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(Color(spec.lightMain))
                                .clickable { onSetThemeColor(spec.key) },
                            contentAlignment = Alignment.Center
                        ) {
                            if (selected) Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = s(spec.label),
                            fontSize = 11.sp,
                            color = if (selected) QingJiGreenDark else TextSecondary
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(Dimens.Gap))

        // ---------- 深浅模式 ----------
        DetailGroupTitle(s("深浅模式"))
        SectionCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("system" to s("跟随系统"), "light" to s("浅色"), "dark" to s("深色")).forEach { (key, label) ->
                    val selected = settings.themeMode == key
                    Text(
                        text = label,
                        fontSize = 13.sp,
                        color = if (selected) Color.White else TextSecondary,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) QingJiGreen else PageBackground)
                            .clickable { onSetTheme(key) }
                            .padding(vertical = 9.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            }
        }


        Spacer(Modifier.height(Dimens.Gap))

        // ---------- 贴纸描边：5 档，预览走真实渲染管线，切换旧贴纸同生效 ----------
        DetailGroupTitle(s("贴纸描边"))
        SectionCard {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
                val currentOutline = com.qingji.app.ui.components.StickerOutlineStyle
                    .fromKey(settings.stickerOutlineStyle)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    com.qingji.app.ui.components.StickerOutlineStyle.entries.forEach { style ->
                        val selected = currentOutline == style
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (selected) {
                                        QingJiGreenDark.copy(alpha = 0.10f)
                                    } else {
                                        Color.Transparent
                                    }
                                )
                                .clickable { onSetStickerOutlineStyle(style) }
                                .padding(vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    // 灰底衬出白描边，深浅模式都看得见
                                    .background(TextSecondary.copy(alpha = 0.18f)),
                                contentAlignment = Alignment.Center
                            ) {
                                com.qingji.app.ui.components.StickerOutlinePreview(
                                    style = style,
                                    modifier = Modifier.size(42.dp)
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = (if (selected) "✓ " else "") + s(style.label),
                                fontSize = 12.sp,
                                maxLines = 1,
                                color = if (selected) QingJiGreenDark else TextPrimary,
                                fontWeight = if (selected) {
                                    FontWeight.SemiBold
                                } else {
                                    FontWeight.Normal
                                }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = s("首页、日历、小票里的贴纸一起变，旧贴纸也生效"),
                    fontSize = 11.sp,
                    color = TextSecondary
                )
            }
        }

        Spacer(Modifier.height(Dimens.Gap))

        // ---------- 离线抠图模型 U2Netp：按需下载，不进安装包 ----------
        DetailGroupTitle(s("离线抠图模型"))
        SectionCard {
            U2NetpModelRow()
        }

        Spacer(Modifier.height(Dimens.Gap))

        // ---------- 自定义背景：单独页（浅/深 tab + 预览 + 双滑杆） ----------
        DetailGroupTitle(s("自定义背景"))
        SectionCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenBackground() }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(s("自定义背景"), fontSize = 14.sp, color = TextPrimary)
                    Text(
                        text = s("浅色、深色各一张，蒙版越浓背景越淡"),
                        fontSize = 12.sp, color = TextSecondary
                    )
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = TextSecondary.copy(alpha = 0.6f), modifier = Modifier.size(24.dp))
            }
        }

        Spacer(Modifier.height(Dimens.Gap))

        // ---------- 字体大小（四档，固定不受系统字体影响） ----------
        DetailGroupTitle(s("字体大小"))
        SectionCard {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    com.qingji.app.domain.AppFontScale.entries.forEach { level ->
                        val selected = settings.fontScaleLevel == level.storedValue
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) QingJiGreen else PageBackground)
                                .clickable { onSetFontScaleLevel(level.storedValue) }
                                .padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = level.label,
                                fontSize = 13.sp,
                                color = if (selected) Color.White else TextSecondary
                            )
                            Text(
                                text = "${(level.scale * 100).toInt()}%",
                                fontSize = 10.sp,
                                color = if (selected) Color.White else TextSecondary
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = s("只在轻记里生效，改系统字体大小不会影响这里"),
                    fontSize = 11.sp,
                    color = TextSecondary
                )
            }
        }

        Spacer(Modifier.height(Dimens.Gap))

        // ---------- 应用图标（保留原有 AppIconSettingsPage 实现） ----------
        DetailGroupTitle(s("应用图标"))
        SectionCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenIcon() }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(s("桌面图标样式"), fontSize = 15.sp, color = TextPrimary)
                    Spacer(Modifier.height(2.dp))
                    Text(s("薄荷绿 / 森林绿 / 暖阳奶油，切换不影响数据"), fontSize = 12.sp, color = TextSecondary)
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = TextSecondary.copy(alpha = 0.6f), modifier = Modifier.size(24.dp))
            }
        }

        Spacer(Modifier.height(Dimens.Gap))

        // ---------- 水杯气泡量 ----------
        DetailGroupTitle(s("水杯气泡量"))
        SectionCard {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(text = s("气泡越少越省电，关掉只剩水位"), fontSize = 12.sp, color = TextSecondary)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0 to s("关"), 1 to s("少"), 2 to s("标准"), 3 to s("多")).forEach { (level, label) ->
                        val selected = settings.waterBubbles == level
                        Text(
                            text = label,
                            fontSize = 12.sp,
                            color = if (selected) Color.White else TextSecondary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) QingJiGreen else PageBackground)
                                .clickable { onSetBubbles(level) }
                                .padding(horizontal = 14.dp, vertical = 7.dp)
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(Dimens.Gap))

        // ---------- 自定义字体 ----------
        DetailGroupTitle(s("自定义字体"))
        SectionCard {
            val fontCtx = androidx.compose.ui.platform.LocalContext.current
            val fontScope = rememberCoroutineScope()
            var showFontSheet by remember { mutableStateOf(false) }
            val fontPicker = androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.GetContent()
            ) { uri ->
                if (uri != null) {
                    fontScope.launch {
                        val saved = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            runCatching {
                                val dir = java.io.File(fontCtx.filesDir, "fonts").apply { mkdirs() }
                                val dest = java.io.File(dir, "custom_${System.currentTimeMillis()}.ttf")
                                fontCtx.contentResolver.openInputStream(uri)?.use { input ->
                                    java.io.FileOutputStream(dest).use { out -> input.copyTo(out) }
                                }
                                if (dest.length() > 0) dest.absolutePath else null
                            }.getOrNull()
                        }
                        if (saved != null) onSetFont(saved)
                        showFontSheet = false
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showFontSheet = true }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = s("自定义字体"), fontSize = 15.sp, color = TextPrimary)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = if (settings.customFontPath.isBlank()) {
                            s("选 ttf / otf 文件换全 App 字体")
                        } else s("已启用自定义字体"),
                        fontSize = 12.sp, color = TextSecondary
                    )
                }
                Text(
                    text = if (settings.customFontPath.isBlank()) s("去设置") else s("已启用"),
                    fontSize = 13.sp, color = QingJiGreenDark
                )
            }

            if (showFontSheet) {
                com.qingji.app.ui.components.AppBottomSheet(
                    title = s("自定义字体"),
                    subtitle = s("选 ttf / otf 文件换全 App 字体"),
                    onDismiss = { showFontSheet = false }
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(Dimens.ItemCorner))
                            .background(QingJiGreen)
                            .pressable { fontPicker.launch("font/*") }
                            .padding(vertical = 13.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(text = s("选择字体文件"), fontSize = 15.sp, color = Color.White)
                    }
                    Spacer(Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(Dimens.ItemCorner))
                            .background(PageBackground)
                            .pressable { onSetFont(""); showFontSheet = false }
                            .padding(vertical = 13.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(text = s("恢复系统默认字体"), fontSize = 14.sp, color = TextSecondary)
                    }
                }
            }
        }
    }
}


// ============================================================
// 「通知与提醒」详情页：称重 / 断食 / 热量 / 喝水四类提醒集中在一页。
// 每类都是「开关 + 时间」在一起，不用再跳来跳去。
// ============================================================
@Composable
internal fun ReminderPage(
    settings: QingJiSettings,
    allDisabled: Boolean,
    onSetAllDisabled: (Boolean) -> Unit,
    onSetWeighReminder: (Int, Int, Int) -> Unit,   // 星期、小时、分钟
    onSetFastingSwitch: (Boolean) -> Unit,
    onSetFastingTime: (Int, Int) -> Unit,         // 小时、分钟
    onSetFastingOngoing: (Boolean) -> Unit = {},
    onSetKcalSwitch: (Boolean) -> Unit,
    onSetKcalTime: (Int, Int) -> Unit,            // 小时、分钟
    onSetWaterSwitch: (Boolean) -> Unit,
    onSetWaterTime: (Int, Int) -> Unit,           // 小时、分钟
    onBack: () -> Unit,
    useSheet: Boolean = false
) {
    // 称重提醒的星期 / 小时 / 分钟在页面里先选好，点底部保存一次性写入
    var weekday by remember { mutableStateOf(settings.weighWeekday) }
    var weighHour by remember { mutableStateOf(settings.reminderHour) }
    var weighMinute by remember { mutableStateOf(settings.reminderMinute) }
    val weekdayLabels = listOf(s("周一"), s("周二"), s("周三"), s("周四"), s("周五"), s("周六"), s("周日"))

    SettingsDetailScaffold(title = s("通知与提醒"), onBack = onBack, useSheet = useSheet) {
        // ---------- 总开关 ----------
        SectionCard(contentPadding = 0.dp) {
            SwitchRow(
                title = s("禁用所有通知"),
                subtitle = s("打开后所有提醒都不响"),
                checked = allDisabled
            ) { onSetAllDisabled(it) }
        }

        // 禁用时只留总开关，开关说明已写清打开后所有提醒都不响，不再重复 HintBox
        if (allDisabled) return@SettingsDetailScaffold

        // ---------- 称重提醒 ----------
        DetailGroupTitle(s("称重提醒"))
        SectionCard {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(text = s("每周几提醒上秤"), fontSize = 13.sp, color = TextSecondary)
                Spacer(Modifier.height(8.dp))
                // v12：七个圆改成「Row + weight(1f) 七等分」，每格内圆居中。
                // 之前是 7 个固定 36dp 圆直接求和（288dp），父链三层 padding 吃掉
                // 100dp 后，360dp 屏只剩 260dp，最右「日」必然被裁。
                // 现在格宽随可用宽度算，圆直径再按格宽自适应（上限 38dp），
                // 任何屏宽下七格都完整可见、圆也不会互相重叠。
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val gap = 6.dp
                    val cellWidth = (maxWidth - gap * 6) / 7
                    val dotSize = minOf(38.dp, cellWidth)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(gap)
                    ) {
                        weekdayLabels.forEachIndexed { index, label ->
                            val value = index + 1
                            val selected = weekday == value
                            Box(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(dotSize)
                                        .clip(CircleShape)
                                        .background(if (selected) QingJiGreen else PageBackground)
                                        .clickable { weekday = value },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        fontSize = 13.sp,
                                        color = if (selected) Color.White else TextSecondary
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(text = s("几点提醒（左边选小时、右边选分钟）"), fontSize = 13.sp, color = TextSecondary)
                Spacer(Modifier.height(8.dp))
                com.qingji.app.ui.components.WheelTimePicker(
                    initialHour = weighHour,
                    initialMinute = weighMinute,
                    quickPresets = listOf(7 to 0, 8 to 0, 20 to 0, 22 to 0)
                ) { h, m ->
                    weighHour = h
                    weighMinute = m
                }
                Spacer(Modifier.height(12.dp))
                // 保存按钮放在称重卡内：此前它夹在称重与断食两卡之间，
                // 看起来像断食的保存按钮（截图反馈），文案与归属对不上。
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Dimens.ItemCorner))
                        .background(QingJiGreen)
                        .pressable {
                            onSetWeighReminder(weekday, weighHour, weighMinute)
                            onBack()
                        }
                        .padding(vertical = 13.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(text = s("保存称重提醒"), fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Color.White)
                }
            }
        }

        Spacer(Modifier.height(Dimens.Gap))

        // ---------- 断食 / 热量 / 喝水提醒 ----------
        // 三类共用同一组件（开关 + 快捷胶囊 + 时间轮盘，松开即保存），
        // 断食只出现一次，不再各写一份结构（截图里断食重复出现）。
        ReminderTimeSection(
            title = s("断食提醒"),
            switchTitle = s("轻断食提醒"),
            subtitle = s("每天到点提醒开始 / 结束断食"),
            checked = settings.fastingReminder,
            onSwitch = onSetFastingSwitch,
            hour = settings.fastStartHour,
            minute = settings.fastStartMinute,
            quickPresets = listOf(8 to 0, 12 to 0, 18 to 0, 20 to 0),
            onTime = onSetFastingTime
        )

        Spacer(Modifier.height(Dimens.Gap))

        // 断食常驻通知（2026-12-19 从断食页移来）：通知类开关统一放这里，
        // 断食页只留状态与方案，不再被开关卡打断顺序。
        DetailGroupTitle(s("断食常驻通知"))
        SectionCard(contentPadding = 0.dp) {
            SwitchRow(
                title = s("常驻通知"),
                subtitle = s("通知栏显示断食计时（无声）"),
                checked = settings.fastingOngoingNotification
            ) { onSetFastingOngoing(it) }
        }

        Spacer(Modifier.height(Dimens.Gap))

        ReminderTimeSection(
            title = s("热量提醒"),
            switchTitle = s("热量提醒"),
            subtitle = s("当天还没记饮食才提醒，记了就不烦你"),
            checked = settings.kcalReminder,
            onSwitch = onSetKcalSwitch,
            hour = settings.kcalReminderHour,
            minute = settings.kcalReminderMinute,
            quickPresets = listOf(12 to 0, 18 to 0, 20 to 0, 21 to 0),
            onTime = onSetKcalTime
        )

        Spacer(Modifier.height(Dimens.Gap))

        ReminderTimeSection(
            title = s("喝水提醒"),
            switchTitle = s("喝水提醒"),
            subtitle = s("喝够目标当天不再提醒"),
            checked = settings.waterReminder,
            onSwitch = onSetWaterSwitch,
            hour = settings.waterReminderHour,
            minute = settings.waterReminderMinute,
            quickPresets = listOf(8 to 0, 12 to 0, 15 to 0, 20 to 0),
            onTime = onSetWaterTime
        )

        Spacer(Modifier.height(Dimens.Gap))
        HintBox(
            text = s("小米/华为/OPPO 需开自启动，否则可能不提醒")
        )
    }
}



/**
 * 一类提醒的统一区块：分组标题 + 开关 + 快捷胶囊/时间轮盘。
 * 断食、热量、喝水三类共用，结构只有一份，避免重复区块与文案漂移。
 * 时间松开即保存（无保存按钮），与称重提醒的显式保存区分开。
 */
@Composable
private fun ReminderTimeSection(
    title: String,
    switchTitle: String,
    subtitle: String,
    checked: Boolean,
    onSwitch: (Boolean) -> Unit,
    hour: Int,
    minute: Int,
    quickPresets: List<Pair<Int, Int>>,
    onTime: (Int, Int) -> Unit
) {
    DetailGroupTitle(title)
    SectionCard(contentPadding = 0.dp) {
        SwitchRow(
            title = switchTitle,
            subtitle = subtitle,
            checked = checked
        ) { onSwitch(it) }
        RowDivider()
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(text = s("提醒时间（左边小时、右边分钟，松开即保存）"), fontSize = 13.sp, color = TextSecondary)
            Spacer(Modifier.height(8.dp))
            com.qingji.app.ui.components.WheelTimePicker(
                initialHour = hour,
                initialMinute = minute,
                quickPresets = quickPresets
            ) { h, m -> onTime(h, m) }
        }
    }
}


    /**
     * U2Netp 离线抠图模型行：未下载时说明体积与用途、点下载先确认；
     * 已下载显示占用并可删除。下载/删除都走 U2NetpModel，
     * 哈希校验不过不启用，失败明说（不静默）。
     */
    @Composable
    private fun U2NetpModelRow() {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        var downloaded by remember {
            mutableStateOf(com.qingji.app.data.sticker.U2NetpModel.isDownloaded(context))
        }
        var u2Status by remember {
            mutableStateOf(com.qingji.app.data.sticker.U2NetpSegmenter.status(context))
        }
        var downloading by remember { mutableStateOf(false) }
        var progress by remember { mutableStateOf(0) }
        var message by remember { mutableStateOf<String?>(null) }
        var confirmDownload by remember { mutableStateOf(false) }
        var confirmDelete by remember { mutableStateOf(false) }

        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(
                text = when {
                    u2Status == com.qingji.app.data.sticker.U2NetpSegmenter.Status
                        .INCOMPATIBLE_DISABLED ->
                        s("本机不兼容，已停用离线抠图（升级后自动重试）")
                    u2Status == com.qingji.app.data.sticker.U2NetpSegmenter.Status
                        .TIMEOUT_COOLDOWN ->
                        s("离线抠图暂时停用，稍后自动恢复")
                    u2Status == com.qingji.app.data.sticker.U2NetpSegmenter.Status
                        .AVAILABLE && downloaded ->
                        s("已下载可用。ML Kit 就绪时优先用它，否则用离线神经引擎抠图（不依赖谷歌服务）")
                    else -> s("下载后贴纸可本地 LiteRT 离线抠图，无需谷歌服务")
                },
                fontSize = 14.sp, color = TextPrimary
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = s("模型约 4.6MB，下载后存在本机，可随时删除"),
                fontSize = 12.sp, color = TextSecondary
            )
            if (downloading) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = s("正在下载") + " $progress%",
                    fontSize = 12.sp, color = QingJiGreenDark
                )
            }
            message?.let {
                Spacer(Modifier.height(8.dp))
                Text(text = it, fontSize = 12.sp, color = TextSecondary)
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!downloaded) {
                    Text(
                        text = s("下载模型"),
                        fontSize = 13.sp,
                        color = if (downloading) TextSecondary else Color.White,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (downloading) PageBackground else QingJiGreen)
                            .clickable(enabled = !downloading) { confirmDownload = true }
                            .padding(horizontal = 16.dp, vertical = 9.dp)
                    )
                } else {
                    Text(
                        text = s("删除模型"),
                        fontSize = 13.sp, color = TextPrimary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(PageBackground)
                            .clickable { confirmDelete = true }
                            .padding(horizontal = 16.dp, vertical = 9.dp)
                    )
                }
            }
        }

        if (confirmDownload) {
            com.qingji.app.ui.components.AppDialog(
                title = "下载离线抠图模型？",
                confirmText = "下载",
                dismissText = "取消",
                onConfirm = {
                    confirmDownload = false
                    downloading = true
                    progress = 0
                    message = null
                    scope.launch {
                        val result =
                            com.qingji.app.data.sticker.U2NetpModel.download(context) {
                                progress = it
                            }
                        downloading = false
                        downloaded =
                            com.qingji.app.data.sticker.U2NetpModel.isDownloaded(context)
                        u2Status =
                            com.qingji.app.data.sticker.U2NetpSegmenter.status(context)
                        message = if (result.isSuccess) {
                            com.qingji.app.ui.i18n.sNow("下载完成。ML Kit 就绪时优先用它，否则用离线神经引擎抠图")
                        } else {
                            com.qingji.app.ui.i18n.sNow("下载失败，已记入日志，可换网络后重试")
                        }
                    }
                },
                onDismiss = { confirmDownload = false }
            ) {
                Text(
                    text = s("将下载约 2.4MB 的 U2Netp 模型到本机，之后贴纸抠图走本地 LiteRT、无需谷歌服务、不联网。"),
                    fontSize = 13.sp, color = TextSecondary
                )
            }
        }
        if (confirmDelete) {
            com.qingji.app.ui.components.AppDialog(
                title = "删除离线抠图模型？",
                confirmText = "删除",
                dismissText = "取消",
                onConfirm = {
                    confirmDelete = false
                    scope.launch(Dispatchers.IO) {
                        val ok = com.qingji.app.data.sticker.U2NetpModel.delete(context)
                        withContext(Dispatchers.Main) {
                            downloaded =
                                com.qingji.app.data.sticker.U2NetpModel.isDownloaded(context)
                            u2Status =
                                com.qingji.app.data.sticker.U2NetpSegmenter.status(context)
                            message = if (ok) com.qingji.app.ui.i18n.sNow("模型已删除") else com.qingji.app.ui.i18n.sNow("删除失败，已记入日志")
                        }
                    }
                },
                onDismiss = { confirmDelete = false }
            ) {
                Text(
                    text = s("删除后贴纸回到原有抠图方式，模型可重新下载。"),
                    fontSize = 13.sp, color = TextSecondary
                )
            }
        }
    }
