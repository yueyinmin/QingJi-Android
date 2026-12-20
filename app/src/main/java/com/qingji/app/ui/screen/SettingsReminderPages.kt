package com.qingji.app.ui.screen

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
    onSetBackground: (Boolean, String) -> Unit = { _, _ -> },
    onSetBackgroundMask: (Boolean, Int) -> Unit = { _, _ -> },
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
                            if (selected) Text(text = "✓", fontSize = 16.sp, color = Color.White)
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
            Spacer(Modifier.height(8.dp))
            Text(
                text = s("换主色后，按钮、进度条、三大营养素的配色会一起变。"),
                fontSize = 11.sp,
                color = TextSecondary,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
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

        // ---------- 自定义背景（浅/深各一张 + 蒙版分别调） ----------
        DetailGroupTitle(s("自定义背景"))
        SectionCard {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(
                    text = s("浅色、深色各一张，蒙版越浓背景越淡"),
                    fontSize = 12.sp,
                    color = TextSecondary
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BackgroundPickCard(
                        label = s("浅色背景"),
                        fileName = settings.backgroundLightFile,
                        dark = false,
                        modifier = Modifier.weight(1f),
                        onPicked = { onSetBackground(false, it) }
                    )
                    BackgroundPickCard(
                        label = s("深色背景"),
                        fileName = settings.backgroundDarkFile,
                        dark = true,
                        modifier = Modifier.weight(1f),
                        onPicked = { onSetBackground(true, it) }
                    )
                }
                Spacer(Modifier.height(6.dp))
                BackgroundMaskSlider(
                    label = s("浅色蒙版"),
                    pct = settings.backgroundMaskLight,
                    onCommit = { onSetBackgroundMask(false, it) }
                )
                BackgroundMaskSlider(
                    label = s("深色蒙版"),
                    pct = settings.backgroundMaskDark,
                    onCommit = { onSetBackgroundMask(true, it) }
                )
                Text(
                    text = s("背景图只存本机，不进备份"),
                    fontSize = 11.sp,
                    color = TextSecondary
                )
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
                Text("›", fontSize = 20.sp, color = TextSecondary.copy(alpha = 0.6f))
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
                            s("支持导入 ttf / otf 字体文件，整个 App 换字")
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
                    subtitle = s("选一个 ttf 或 otf 文件，App 所有文字会换成它"),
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
                subtitle = s("打开后下面的所有提醒都不会再响，适合出差或休假"),
                checked = allDisabled
            ) { onSetAllDisabled(it) }
        }

        if (allDisabled) {
            Spacer(Modifier.height(Dimens.Gap))
            com.qingji.app.ui.components.HintBox(text = s("所有提醒已禁用。关掉上面的开关即可恢复。"))
            Spacer(Modifier.height(Dimens.FabSpace))
            return@SettingsDetailScaffold
        }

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
                subtitle = s("通知栏显示断食计时和剩余时间，无声、不可划掉"),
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
            subtitle = s("到点提醒补一杯；当天已经喝够目标就不打扰"),
            checked = settings.waterReminder,
            onSwitch = onSetWaterSwitch,
            hour = settings.waterReminderHour,
            minute = settings.waterReminderMinute,
            quickPresets = listOf(8 to 0, 12 to 0, 15 to 0, 20 to 0),
            onTime = onSetWaterTime
        )

        Spacer(Modifier.height(Dimens.Gap))
        HintBox(
            text = s("提醒靠系统闹钟实现，误差几分钟属正常。") +
                s("小米 / 华为 / OPPO 建议把轻记加进自启动白名单，否则重启后可能不再提醒。")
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

/** 自定义背景选图卡：预览 + 更换/清除。图片走现有压缩链路存 backgrounds 目录。 */
@Composable
private fun BackgroundPickCard(
    label: String,
    fileName: String,
    dark: Boolean,
    modifier: Modifier = Modifier,
    onPicked: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val saved = com.qingji.app.data.remote.ImageRecorder.saveCompressed(
                    context, uri,
                    com.qingji.app.ui.components.BACKGROUND_DIR,
                    if (dark) "dark_" else "light_",
                    1600, 82
                )
                if (saved != null) {
                    // 换图删旧文件，不留孤儿；只删 backgrounds 目录里的相对名。
                    val old = com.qingji.app.ui.components.backgroundFile(context, fileName)
                    onPicked(java.io.File(saved).name)
                    if (old != null && old.path != saved) {
                        withContext(Dispatchers.IO) { runCatching { old.delete() } }
                    }
                } else {
                    com.qingji.app.util.AppErrorLog.record(
                        context, "自定义背景", "背景图保存失败", null
                    )
                    android.widget.Toast.makeText(
                        context, com.qingji.app.ui.i18n.sNow("这张图没存上，换一张试试"),
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }
    Column(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(84.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (dark) Color.Black else PageBackground)
                .clickable { picker.launch("image/*") },
            contentAlignment = Alignment.Center
        ) {
            val preview = remember(fileName) {
                com.qingji.app.ui.components.backgroundFile(context, fileName)?.let { file ->
                    runCatching {
                        android.graphics.BitmapFactory.decodeFile(file.path)
                            ?.asImageBitmap()
                    }.getOrNull()
                }
            }
            if (preview != null) {
                androidx.compose.foundation.Image(
                    bitmap = preview,
                    contentDescription = label,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(
                    text = if (dark) s("纯黑") else s("默认底色"),
                    fontSize = 12.sp,
                    color = if (dark) Color(0xFF8B968D) else TextSecondary
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, fontSize = 13.sp, color = TextPrimary, modifier = Modifier.weight(1f))
            Text(
                text = s("更换"),
                fontSize = 12.sp,
                color = QingJiGreenDark,
                modifier = Modifier.clickable { picker.launch("image/*") }
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            )
            if (fileName.isNotBlank()) {
                Text(
                    text = s("清除"),
                    fontSize = 12.sp,
                    color = TextSecondary,
                    modifier = Modifier.clickable {
                        val old = com.qingji.app.ui.components.backgroundFile(context, fileName)
                        onPicked("")
                        scope.launch(Dispatchers.IO) { runCatching { old?.delete() } }
                    }.padding(horizontal = 4.dp, vertical = 2.dp)
                )
            }
        }
    }
}

/** 蒙版不透明度滑杆：拖动只改本地值，松手才落盘，避免每帧写 DataStore。 */
@Composable
private fun BackgroundMaskSlider(label: String, pct: Int, onCommit: (Int) -> Unit) {
    var draft by remember(pct) { mutableStateOf(pct.toFloat()) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 13.sp, color = TextPrimary)
        androidx.compose.material3.Slider(
            value = draft,
            onValueChange = { draft = it },
            onValueChangeFinished = { onCommit(draft.toInt().coerceIn(0, 95)) },
            valueRange = 0f..95f,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
        )
        Text("${draft.toInt()}%", fontSize = 12.sp, color = TextSecondary)
    }
}
