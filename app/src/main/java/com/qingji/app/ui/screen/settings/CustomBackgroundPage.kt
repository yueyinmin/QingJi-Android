package com.qingji.app.ui.screen.settings

import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.qingji.app.data.prefs.QingJiSettings
import com.qingji.app.ui.components.BACKGROUND_DIR
import com.qingji.app.ui.components.backgroundFile
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.theme.pressable
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.sin

/**
 * 自定义背景单独页（2026-12-20 mulin 给参考视频要求完全复刻）：
 * 大标题 + 浅色/深色模式 tab（下划线）+ 居中手机预览卡（另一模式
 * 卡片错位叠在后面露出边，切换时两卡交叉飞换位）+ 蒙版透明度滑杆
 * + 卡片透明度滑杆 + 底部「移除图片 / 更换图片」双钮。
 * 滑杆只改当前 tab 那份，拖动预览实时跟，松手落盘。
 * 双卡形态不动（2026-12-21 mulin 定）：点上层（当前）卡直接选图设
 * 该模式壁纸；点下层露边卡先交叉飞换位切到上层，再点才选图，
 * 不会误把图设到另一模式。整页可滚，滑杆/开关/双钮小屏也完整露。
 */
@Composable
internal fun CustomBackgroundPage(
    settings: QingJiSettings,
    onSetBackground: (Boolean, String) -> Unit,
    onSetBackgroundMask: (Boolean, Int) -> Unit,
    onSetBackgroundCard: (Boolean, Int) -> Unit,
    onSetBackgroundGlass: (Boolean) -> Unit = {},
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var darkTab by remember { mutableStateOf(false) }
    // 本次选图要设的模式，点卡/点更换时锁定，选图回来不看当前 tab，
    // 防止动画或切 tab 让图设到另一模式。
    var pickerDark by remember { mutableStateOf(false) }

    val fileName = if (darkTab) settings.backgroundDarkFile else settings.backgroundLightFile
    val maskPct = if (darkTab) settings.backgroundMaskDark else settings.backgroundMaskLight
    val cardPct = if (darkTab) settings.backgroundCardDark else settings.backgroundCardLight
    // 拖动中的本地草稿：预览立刻跟手，松手才写 DataStore。
    var maskDraft by remember(darkTab, maskPct) { mutableStateOf(maskPct.toFloat()) }
    var cardDraft by remember(darkTab, cardPct) { mutableStateOf(cardPct.toFloat()) }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            val dark = pickerDark
            val oldName = if (dark) settings.backgroundDarkFile else settings.backgroundLightFile
            scope.launch {
                val saved = com.qingji.app.data.remote.ImageRecorder.saveCompressed(
                    context, uri, BACKGROUND_DIR,
                    if (dark) "dark_" else "light_",
                    1600, 82
                )
                if (saved != null) {
                    val old = backgroundFile(context, oldName)
                    onSetBackground(dark, java.io.File(saved).name)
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ScreenBackground)
            // 整页可滚：预览区固定高 412dp 加双滑杆、毛玻璃开关、双钮，
            // 小屏/大字档一屏放不下时底部被挤出屏看不见（mulin 截图
            // 点不到选图入口的另一半原因），滚动后全部完整可达。
            .qingJiVerticalScrollWithEdgeFade()
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(14.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = s("返回"),
            tint = TextPrimary,
            modifier = Modifier
                .size(28.dp)
                .pressable { onBack() }
                .padding(2.dp)
        )
        Spacer(Modifier.height(22.dp))
        Text(
            text = s("自定义背景"),
            fontSize = 30.sp,
            fontWeight = FontWeight.Medium,
            color = TextPrimary
        )
        Spacer(Modifier.height(14.dp))
        // 浅/深 tab：文字 + 选中下划线，下划线随 tab 滑动。
        val tabProgress by animateFloatAsState(
            targetValue = if (darkTab) 1f else 0f,
            animationSpec = tween(320, easing = FastOutSlowInEasing),
            label = "backgroundTab"
        )
        Box {
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                listOf(false to s("浅色模式"), true to s("深色模式")).forEach { (dark, label) ->
                    Text(
                        text = label,
                        fontSize = 15.sp,
                        color = if (darkTab == dark) TextPrimary else TextSecondary,
                        modifier = Modifier
                            .pressable { darkTab = dark }
                            .padding(vertical = 8.dp)
                    )
                }
            }
            // 下划线宽约一个 tab 文字，位置在两 tab 间插值。
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .offset(x = (92 * tabProgress).dp)
                    .width(56.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(QingJiGreen)
            )
        }

        // 手机预览（按参考视频动效布局）：两张卡叠放，选中在前居中，
        // 另一张错位露出右边和下边；切 tab 约 520ms 对角交叉飞换位——
        // 出卡向左上飞并缩小，入卡从右下进来，两卡全程不透明
        // （视频里飞行中也不透）：旧版后卡 alpha 压到 0.55、前卡淡入时
        // 半透明，后卡图片和 Preview Text 会从前卡透出来，和日记页
        // 双 Tab 半透明重叠残影是同一类问题；静止露边是设计，不是残影。
        // 预览区固定高、卡居中偏上，滑杆按钮在下方、底部留白，同视频。
        val switchProgress by animateFloatAsState(
            targetValue = if (darkTab) 1f else 0f,
            animationSpec = tween(550, easing = FastOutSlowInEasing),
            label = "backgroundPreviewSwitch"
        )
        // q = 本次切换完成度（与方向无关）；sin(pi q) 是飞行弧线，
        // 起止为 0、中段最大，出卡靠它冲到左上、入卡靠它沉到右下。
        val q = if (darkTab) switchProgress else 1f - switchProgress
        val arc = sin(PI * q).toFloat()
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(412.dp),
            contentAlignment = Alignment.Center
        ) {
            listOf(false, true).forEach { dark ->
                val incoming = darkTab == dark
                // 对标视频逐帧量测（720×1608 帧）：静止后卡右/下各露 20dp，
                // 中段出卡中心左上约 (-76,-90)dp、入卡右下约 (+81,+107)dp，
                // 两卡中段约缩到 94%，全程约 550ms。
                val offsetX = if (incoming) 20f * (1f - q) + 71f * arc
                    else 20f * q - 86f * arc
                val offsetY = if (incoming) 20f * (1f - q) + 97f * arc
                    else 20f * q - 100f * arc
                val cardScale = if (incoming) 0.96f + 0.04f * q - 0.04f * arc
                    else 1f - 0.04f * q - 0.04f * arc
                BackgroundPreviewCard(
                    dark = dark,
                    fileName = if (dark) settings.backgroundDarkFile
                    else settings.backgroundLightFile,
                    maskPct = if (darkTab == dark) maskDraft.toInt()
                    else if (dark) settings.backgroundMaskDark
                    else settings.backgroundMaskLight,
                    cardPct = if (!settings.backgroundGlass) 100
                    else if (darkTab == dark) cardDraft.toInt()
                    else if (dark) settings.backgroundCardDark
                    else settings.backgroundCardLight,
                    modifier = Modifier
                        // 出卡飞行前半程在上层（同视频），过中点入卡盖上来，
                        // 停稳入卡在前、出卡只露右下边。
                        .zIndex(if (incoming) 1f + q else 2f - q)
                        .offset(x = offsetX.dp, y = offsetY.dp)
                        .graphicsLayer {
                            scaleX = cardScale
                            scaleY = cardScale
                        }
                        // 点上层卡选图设壁纸；点下层露边卡只切到上层
                        // （交叉飞换位动画照旧），切完再点才选图。
                        .pressable {
                            if (incoming) {
                                pickerDark = dark
                                picker.launch("image/*")
                            } else {
                                darkTab = dark
                            }
                        }
                )
            }
        }

        Text(
            text = s("点卡片选图，点后面那张切换浅色/深色"),
            fontSize = 12.sp,
            color = TextSecondary,
            modifier = Modifier.align(Alignment.CenterHorizontally)
        )
        Spacer(Modifier.height(10.dp))
        BackgroundOpacitySlider(
            label = s("蒙版透明度"),
            value = maskDraft,
            range = 0f..95f,
            onChange = { maskDraft = it },
            onCommit = { onSetBackgroundMask(darkTab, it) }
        )
        BackgroundOpacitySlider(
            label = s("卡片透明度"),
            value = cardDraft,
            range = 40f..100f,
            onChange = { cardDraft = it },
            onCommit = { onSetBackgroundCard(darkTab, it) }
        )
        // 全局毛玻璃开关：关掉全 App 卡片/玻璃面板变实心（弹窗本来就不透）。
        SettingsCard {
            SwitchRow(
                title = s("全局毛玻璃"),
                subtitle = s("关掉后卡片变实心"),
                checked = settings.backgroundGlass,
                onCheckedChange = onSetBackgroundGlass
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center
        ) {
            val hasImage = fileName.isNotBlank()
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(com.qingji.app.ui.theme.Dimens.CornerMedium))
                    .border(
                        1.dp,
                        if (hasImage) QingJiGreen else TextSecondary.copy(alpha = 0.4f),
                        RoundedCornerShape(com.qingji.app.ui.theme.Dimens.CornerMedium)
                    )
                    .pressable(enabled = hasImage) {
                        val old = backgroundFile(context, fileName)
                        onSetBackground(darkTab, "")
                        scope.launch(Dispatchers.IO) { runCatching { old?.delete() } }
                    }
                    .padding(horizontal = 24.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = s("移除图片"),
                    fontSize = 15.sp,
                    color = if (hasImage) QingJiGreen else TextSecondary.copy(alpha = 0.5f)
                )
            }
            Spacer(Modifier.width(16.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(com.qingji.app.ui.theme.Dimens.CornerMedium))
                    .background(QingJiGreen)
                    .pressable {
                        pickerDark = darkTab
                        picker.launch("image/*")
                    }
                    .padding(horizontal = 24.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(text = s("更换图片"), fontSize = 15.sp, color = Color.White)
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = s("背景图只存本机，不进备份"),
            fontSize = 11.sp,
            color = TextSecondary,
            modifier = Modifier.align(Alignment.CenterHorizontally)
        )
        // 可滚 Column 里不能用 weight 撑高（无限高约束），固定留白。
        Spacer(Modifier.height(28.dp))
    }
}

/** 预览手机卡：背景图 + 蒙版 + 三张示例卡（Preview Text + 两条骨架）。 */
@Composable
private fun BackgroundPreviewCard(
    dark: Boolean,
    fileName: String,
    maskPct: Int,
    cardPct: Int,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val preview = remember(fileName) {
        backgroundFile(context, fileName)?.let { file ->
            runCatching {
                val bounds = android.graphics.BitmapFactory.Options()
                    .apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeFile(file.path, bounds)
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 720) {
                    sample *= 2
                }
                val options = android.graphics.BitmapFactory.Options()
                    .apply { inSampleSize = sample }
                android.graphics.BitmapFactory.decodeFile(file.path, options)
                    ?.asImageBitmap()
            }.getOrNull()
        }
    }
    // 硬编码核查：此处是深/浅预览模拟本身，色值即被预览对象，保留
    val cardColor = (if (dark) Color(0xFF0B0D0C) else Color.White)
        .copy(alpha = cardPct / 100f)
    Box(
        modifier = modifier
            .width(164.dp)
            .aspectRatio(0.43f)
            .clip(RoundedCornerShape(18.dp))
            .background(if (dark) Color.Black else Color(0xFFF3F3F6))
    ) {
        if (preview != null) {
            Image(
                bitmap = preview,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        (if (dark) Color.Black else Color(0xFFF7FAF8))
                            .copy(alpha = maskPct / 100f)
                    )
            )
        } else {
            Text(
                text = if (dark) s("纯黑") else s("默认底色"),
                fontSize = 13.sp,
                color = if (dark) Color(0xFF8B968D) else Color(0xFF9AA8A1),
                modifier = Modifier.align(Alignment.Center)
            )
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(cardColor)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Text(
                    text = "Preview Text",
                    fontSize = 15.sp,
                    color = if (dark) Color(0xFFD3D9D1) else Color(0xFF263B33)
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(30.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(cardColor)
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(cardColor)
            )
        }
    }
}

@Composable
private fun BackgroundOpacitySlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    onCommit: (Int) -> Unit
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, fontSize = 15.sp, color = TextPrimary)
            Spacer(Modifier.weight(1f))
            Text("${value.toInt()}%", fontSize = 13.sp, color = TextSecondary)
        }
        com.qingji.app.ui.components.QingJiSlider(
            value = value,
            onValueChange = onChange,
            onValueChangeFinished = {
                onCommit(value.toInt().coerceIn(range.start.toInt(), range.endInclusive.toInt()))
            },
            valueRange = range,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
