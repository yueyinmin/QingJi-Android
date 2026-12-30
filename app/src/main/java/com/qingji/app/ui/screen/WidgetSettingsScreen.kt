package com.qingji.app.ui.screen

import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade

import com.qingji.app.ui.i18n.s

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.R
import com.qingji.app.ui.components.HintBox
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.screen.settings.SwitchRow
import com.qingji.app.ui.viewmodel.SettingsViewModel
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.Dimens
import com.qingji.app.ui.theme.MacroFat
import com.qingji.app.ui.theme.MacroProtein
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.TextSizes
import com.qingji.app.ui.theme.WarnOrange
import com.qingji.app.widget.BodyWidgetReceiver
import com.qingji.app.widget.CalendarWidgetReceiver
import com.qingji.app.widget.OverviewWidgetReceiver
import com.qingji.app.widget.QuickRecordWidgetReceiver
import com.qingji.app.widget.WeightWidgetReceiver
import com.qingji.app.widget.WidgetSpec
import com.qingji.app.widget.WidgetTarget
import com.qingji.app.widget.WidgetPerf

/**
 * ============================================================
 * 桌面小组件设置（v2.0）
 * ------------------------------------------------------------
 * 从「设置里点一下弹个小框」改成独立页面：
 * 选项一多，弹窗就挤；而且用户最想看的是「长什么样」，
 * 所以这里每个组件都画一个接近真机的预览。
 *
 * 预览是界面里画的示意图，不是真的渲染小组件 ——
 * 真渲染要跑 Glance，成本高且容易和实际不一致。
 * ============================================================
 */
@Composable
fun WidgetSettingsScreen(onBack: () -> Unit, vm: SettingsViewModel = viewModel()) {
    val context = LocalContext.current
    val settings by vm.settings.collectAsState()
    // 拖动时只改本地值，松手才写设置并刷新桌面，避免滑杆每动一格就重绘一次小组件
    var alphaDraft by remember(settings.widgetAlpha) { mutableStateOf(settings.widgetAlpha.toFloat()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ScreenBackground)
    ) {
        PageTopBar(title = s("桌面小组件"), onBack = onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .qingJiVerticalScrollWithEdgeFade()
                .padding(horizontal = Dimens.ScreenPadding)
        ) {
            Spacer(Modifier.height(Dimens.Gap))

            HintBox(
                text = s("没反应就长按桌面空白处添加")
            )

            Spacer(Modifier.height(Dimens.Gap))

            // ---------- v3.4.0 外观自定义 ----------
            SectionCard {
                Text(
                    text = s("外观与展示内容"),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = s("改完会立刻刷新桌面上的小组件；下面的预览也会跟着变。"),
                    fontSize = 12.sp,
                    color = TextSecondary
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = s("背景不透明度"),
                        fontSize = 14.sp,
                        color = TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "${alphaDraft.toInt()}%",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = QingJiGreenDark,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(QingJiGreenLight)
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
                OpacitySlider(
                    value = alphaDraft,
                    onValueChange = { alphaDraft = it },
                    onValueChangeFinished = { vm.setWidgetAlpha(alphaDraft.toInt()) }
                )
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(text = s("更透"), fontSize = 12.sp, color = TextSecondary, modifier = Modifier.weight(1f))
                    Text(text = s("不透明"), fontSize = 12.sp, color = TextSecondary)
                }
                Text(
                    text = s("0% 全透明，浅色壁纸可能看不清"),
                    fontSize = 11.sp,
                    color = TextSecondary
                )
                Spacer(Modifier.height(8.dp))
                SwitchRow(
                    title = s("显示饮水进度"),
                    subtitle = s("今日概览卡左下角的饮水数字"),
                    checked = settings.widgetShowWater
                ) { vm.setWidgetShowWater(it) }
                SwitchRow(
                    title = s("显示营养素进度条"),
                    subtitle = s("今日概览卡里的蛋白 / 碳水 / 脂肪三条"),
                    checked = settings.widgetShowMacro
                ) { vm.setWidgetShowMacro(it) }
                SwitchRow(
                    title = s("显示体重数字"),
                    subtitle = s("关掉后桌面显示「已隐藏」"),
                    checked = settings.widgetShowWeight
                ) { vm.setWidgetShowWeight(it) }
            }

            Spacer(Modifier.height(Dimens.Gap))

            // 1. 快捷记录 2×2
            WidgetCard(
                title = s("快捷记录（2×2）"),
                desc = s("早餐 / 体重 / 喝水 / 拍照，点一下直达"),
                onAdd = { requestPin(context, QuickRecordWidgetReceiver::class.java, WidgetTarget.QUICK) },
                previewAlpha = settings.widgetAlpha / 100f
            ) {
                // V2 阶段5：预览与真实 Glance 同款「图标+短标签」轻量入口
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    QuickCell(s(WidgetSpec.LABEL_DIET), R.drawable.ic_widget_diet, WidgetSpec.QUICK_DIET_BG, settings.widgetAlpha / 100f)
                    QuickCell(s(WidgetSpec.LABEL_WEIGHT), R.drawable.ic_widget_weight, WidgetSpec.QUICK_WEIGHT_BG, settings.widgetAlpha / 100f)
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    QuickCell(s(WidgetSpec.LABEL_WATER), R.drawable.ic_widget_water, WidgetSpec.QUICK_WATER_BG, settings.widgetAlpha / 100f)
                    QuickCell(s(WidgetSpec.LABEL_PHOTO), R.drawable.ic_widget_camera, WidgetSpec.QUICK_PHOTO_BG, settings.widgetAlpha / 100f)
                }
            }

            Spacer(Modifier.height(Dimens.Gap))

            // 2. 今日概览 4×2
            WidgetCard(
                title = s("今日剩余（4×4）"),
                desc = s("剩余热量 + 三条营养条 + 饮水"),
                onAdd = { requestPin(context, OverviewWidgetReceiver::class.java, WidgetTarget.OVERVIEW) },
                previewAlpha = settings.widgetAlpha / 100f
            ) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = s(WidgetSpec.LABEL_REMAINING), fontSize = 12.sp, color = TextSecondary)
                        Text(
                            text = "${WidgetSpec.SAMPLE_REMAINING} ${s(WidgetSpec.LABEL_KCAL_UNIT)}",
                            fontSize = WidgetSpec.REMAINING_NUMBER_SP.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        if (settings.widgetShowMacro) {
                            Spacer(Modifier.height(6.dp))
                            Text(text = s("营养素 (g)"), fontSize = 10.sp, color = TextSecondary)
                            Spacer(Modifier.height(4.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                MiniBar(s(WidgetSpec.LABEL_PROTEIN), WidgetSpec.SAMPLE_PROTEIN, WidgetSpec.SAMPLE_PROTEIN_GOAL,
                                    WidgetSpec.MACRO_PROTEIN, Modifier.weight(1f))
                                MiniBar(s(WidgetSpec.LABEL_CARB), WidgetSpec.SAMPLE_CARB, WidgetSpec.SAMPLE_CARB_GOAL,
                                    WidgetSpec.MACRO_CARB, Modifier.weight(1f))
                                MiniBar(s(WidgetSpec.LABEL_FAT), WidgetSpec.SAMPLE_FAT, WidgetSpec.SAMPLE_FAT_GOAL,
                                    WidgetSpec.MACRO_FAT, Modifier.weight(1f))
                            }
                        }
                    }
                    if (settings.widgetShowWater) {
                        Spacer(Modifier.width(6.dp))
                        Column(
                            modifier = Modifier.width(68.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier.size(width = 40.dp, height = 84.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0xFF97D3EE).copy(alpha = 0.55f))
                                    .border(1.dp, Color(0xFFBCDCEA), RoundedCornerShape(6.dp))
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(text = "${WidgetSpec.SAMPLE_WATER}/${WidgetSpec.DEFAULT_WATER_GOAL}ml",
                                fontSize = 8.sp, color = TextSecondary, maxLines = 1)
                        }
                    }
                }
            }

            Spacer(Modifier.height(Dimens.Gap))

            // 3. 体重闪记 4×1
            WidgetCard(
                title = s("体重闪记（4×1）"),
                desc = s("当前体重 + 记录按钮"),
                onAdd = { requestPin(context, WeightWidgetReceiver::class.java, WidgetTarget.WEIGHT) },
                previewAlpha = settings.widgetAlpha / 100f
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = s(WidgetSpec.LABEL_CURRENT_WEIGHT), fontSize = 11.sp, color = TextSecondary)
                        Text(
                            // 阶段 3：示例值与「已隐藏」文案与真实 Glance 共用 WidgetSpec
                            text = if (settings.widgetShowWeight)
                                com.qingji.app.domain.WeightUnit.formatWithSymbol(
                                    WidgetSpec.SAMPLE_WEIGHT.toDouble(), "kg"
                                ) else s(WidgetSpec.LABEL_WEIGHT_HIDDEN),
                            fontSize = WidgetSpec.WEIGHT_NUMBER_SP.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                    }
                    Spacer(Modifier.width(WidgetSpec.WEIGHT_BUTTON_GAP_DP.dp))
                    Text(
                        text = s(WidgetSpec.LABEL_RECORD),
                        fontSize = 12.sp,
                        color = WidgetSpec.GREEN,
                        modifier = Modifier
                            .clip(RoundedCornerShape(WidgetSpec.TILE_CORNER_DP.dp))
                            .background(WidgetSpec.GREEN_LIGHT)
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            Spacer(Modifier.height(Dimens.Gap))

            // 阶段D：身体数据（复用 BodyWidget，不新增第二套 Provider）
            WidgetCard(
                title = s("身体数据（4×4）"),
                desc = s("当前体重 · 目标进度 · BMI · 体脂率（实测/估算）"),
                onAdd = { requestPin(context, BodyWidgetReceiver::class.java, WidgetTarget.BODY_DATA) },
                previewAlpha = settings.widgetAlpha / 100f
            ) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = s("当前体重"), fontSize = 11.sp, color = TextSecondary)
                        Text(text = "82.4 kg", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                        Text(text = s("目标 75.0 kg · 还差 7.4 kg"), fontSize = 10.sp, color = TextSecondary)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = s("BMI 24.4 · 正常"), fontSize = 12.sp, color = WidgetSpec.GREEN)
                        Text(text = s("体脂率 21.5% · 估算"), fontSize = 12.sp, color = TextSecondary)
                    }
                }
            }

            Spacer(Modifier.height(Dimens.Gap))

            // 5. 训练日历 4×4（A 版整月，无节假日）
            WidgetCard(
                title = s("训练日历（4×4）"),
                desc = s("整月日历 + 训练胶囊，左右切月，点日期进日记"),
                onAdd = { requestPin(context, CalendarWidgetReceiver::class.java, WidgetTarget.CALENDAR) },
                previewAlpha = settings.widgetAlpha / 100f
            ) {
                CalendarPreview(weekStartDay = settings.weekStartDay, alpha = settings.widgetAlpha / 100f)
            }

            Spacer(Modifier.height(Dimens.Gap))

            SectionCard {
                Text(
                    text = s("小提示"),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = s("小米 / 华为 / OPPO 请在系统设置里给轻记「允许自启动 + 允许后台运行」，") +
                        s("否则小组件可能停止刷新。系统规定小组件最快 30 分钟才会自动刷一次，") +
                        s("所以 App 里记完东西会主动推一把。"),
                    fontSize = 12.sp,
                    color = TextSecondary
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = s("删掉重新添加不会重置外观设置。若外观和预期不一致，可恢复默认："),
                    fontSize = 12.sp, color = TextSecondary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = s("恢复默认外观"),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    // 同类胶囊统一轻断食配色：极浅半透底+深灰字+细描边
                    color = TextSecondary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(com.qingji.app.ui.theme.CardWhite)
                        .border(1.dp, TextSecondary.copy(alpha = 0.10f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .clickable {
                            vm.setWidgetAlpha(100)
                            vm.setWidgetShowWater(true)
                            vm.setWidgetShowMacro(true)
                            vm.setWidgetShowWeight(true)
                            alphaDraft = 100f
                        }
                )
            }

            Spacer(Modifier.height(Dimens.FabSpace))
        }
    }
}


/** 小组件透明度滑杆：复用全 App 共用圆钮滑杆。 */
@Composable
private fun OpacitySlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit
) {
    com.qingji.app.ui.components.QingJiSlider(
        value = value,
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        valueRange = WidgetSpec.ALPHA_MIN.toFloat()..WidgetSpec.ALPHA_MAX.toFloat(),
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun WidgetCard(
    title: String,
    desc: String,
    onAdd: () -> Unit,
    previewAlpha: Float = 1f,
    preview: @Composable () -> Unit
) {
    SectionCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = TextSizes.CardTitle,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Spacer(Modifier.height(2.dp))
                Text(text = desc, fontSize = 12.sp, color = TextSecondary)
            }
            Spacer(Modifier.width(10.dp))
            Text(
                // 大字版按钮文案缩短且强制单行，避免被标题列挤成竖排
                text = s(
                    if (com.qingji.app.ui.components.isHugeFont()) "添加"
                    else "添加到桌面"
                ),
                fontSize = 12.sp,
                color = QingJiGreenDark,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .clip(RoundedCornerShape(Dimens.TinyCorner))
                    .background(QingJiGreenLight)
                    .clickable { onAdd() }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }
        Spacer(Modifier.height(12.dp))

        // 预览：模拟桌面上的样子
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(WidgetSpec.CORNER_CARD_DP.dp))
                // 底下一层浅色当「壁纸」，上面盖半透明白卡片，拖动滑杆时能直观看到透明效果
                .background(QingJiGreenLight.copy(alpha = 0.55f))
                .background(CardWhite.copy(alpha = previewAlpha.coerceIn(
                    WidgetSpec.ALPHA_MIN / WidgetSpec.ALPHA_MAX.toFloat(), 1f
                )))
                .padding(12.dp)
        ) {
            Text(
                // v1.1.0：示例数字必须明确标注，不冒充用户真实记录
                text = s("预览（示例数据，非真实记录）"),
                fontSize = 10.sp,
                color = TextSecondary,
                modifier = Modifier.padding(bottom = 6.dp)
            )
            preview()
        }
    }
}

/** V2 阶段5：预览入口与真实 Glance 同款「图标+短标签」，图标资源也共用。 */
@Composable
private fun QuickCell(
    label: String,
    iconRes: Int,
    tileBg: androidx.compose.ui.graphics.Color,
    alphaFactor: Float
) {
    Column(
        modifier = Modifier
            .size(width = 74.dp, height = 52.dp)
            .clip(RoundedCornerShape(WidgetSpec.QUICK_TILE_CORNER_DP.dp))
            // 与真实 Glance 一致：粉彩底半透明，透明度跟随背景不透明度滑杆
            .background(tileBg.copy(alpha = WidgetSpec.QUICK_TILE_ALPHA * alphaFactor.coerceIn(0f, 1f))),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        androidx.compose.foundation.Image(
            painter = androidx.compose.ui.res.painterResource(iconRes),
            contentDescription = label,
            modifier = Modifier.size(WidgetSpec.QUICK_ICON_DP.dp)
        )
        Spacer(Modifier.height(WidgetSpec.QUICK_ICON_LABEL_GAP_DP.dp))
        Text(text = label, fontSize = WidgetSpec.QUICK_LABEL_SP.sp, color = WidgetSpec.QUICK_LABEL_COLOR)
    }
}

/** V2 阶段5：进度按示例 current/goal 计算，与真实 MacroBar 同一算法，不再写死 45%。 */
@Composable
private fun MiniBar(
    label: String,
    current: Int,
    goal: Int,
    color: Color,
    modifier: Modifier = Modifier
) {
    // V3：与真实 MacroBar 共用同一安全进度算法（目标<=0/超目标/异常输入）。
    val progress = com.qingji.app.widget.WidgetProgress.fraction(current, goal)
    Column(modifier = modifier) {
        Text(text = label, fontSize = 10.sp, color = TextSecondary)
        Text(text = "$current", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
        Spacer(Modifier.height(1.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(WidgetSpec.MACRO_BAR_HEIGHT_DP.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(color.copy(alpha = WidgetSpec.MACRO_TRACK_ALPHA)),
            contentAlignment = Alignment.CenterStart
        ) {
            if (progress > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .height(WidgetSpec.MACRO_BAR_HEIGHT_DP.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(color)
                )
            }
        }
    }
}

/** 请求把小组件固定到桌面。 */
private fun requestPin(context: Context, receiver: Class<*>, target: WidgetTarget? = null) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
        Toast.makeText(context, com.qingji.app.ui.i18n.sNow("系统版本太低，请长按桌面手动添加"), Toast.LENGTH_SHORT).show()
        WidgetPerf.mark("pin_request", target?.name ?: "-", "unsupported_sdk")
        return
    }
    val pinTrace = WidgetPerf.begin("pin_request", target?.name ?: "-")
    val manager = AppWidgetManager.getInstance(context)
    val component = ComponentName(context, receiver)
    if (!manager.isRequestPinAppWidgetSupported) {
        Toast.makeText(context, com.qingji.app.ui.i18n.sNow("这台手机不支持自动添加，请长按桌面手动添加"), Toast.LENGTH_SHORT).show()
        WidgetPerf.mark("pin_request", target?.name ?: "-", "unsupported_launcher")
        WidgetPerf.end(pinTrace, extra = "supported=false") // V3：早退也要闭合埋点生命周期
        return
    }
    // 用户确认固定成功后回调 → 立即用当前代码/数据重绘全部小组件，
    // 不再等 30 分钟系统周期（解决「删掉重加看起来没变化」）。
    manager.requestPinAppWidget(
        component,
        null,
        com.qingji.app.widget.WidgetPinReceiver.pendingIntent(context, target)
    )
    WidgetPerf.end(pinTrace, extra = "supported=true")
}

/** 日历小组件预览：与真实 Glance 同款单层浅蓝圆角底/细分隔线/两字胶囊，示例胶囊固定挂在 8/18 日。 */
@Composable
private fun CalendarPreview(weekStartDay: Int, alpha: Float = 1f) {
    val today = com.qingji.app.domain.AppClock.today()
    val month = java.time.YearMonth.from(today)
    val dates = com.qingji.app.widget.CalendarWidgetLogic.gridDates(month, weekStartDay)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(WidgetSpec.CALENDAR_CORNER_DP.dp))
            .background(WidgetSpec.CALENDAR_BG.copy(alpha = alpha.coerceIn(0f, 1f)))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = s(com.qingji.app.widget.CalendarWidgetLogic.monthNameKey(month)),
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = WidgetSpec.CALENDAR_TEXT,
                modifier = Modifier.weight(1f)
            )
            Text(text = "‹  ›", fontSize = 14.sp, color = WidgetSpec.CALENDAR_TEXT)
            Spacer(Modifier.width(8.dp))
            Text(
                text = "+",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(WidgetSpec.CALENDAR_ACCENT)
                    .padding(horizontal = 12.dp, vertical = 2.dp)
            )
        }
        Spacer(Modifier.height(4.dp))
        // 与真实小组件同结构：表头 7 项权重均分，每项含 1dp 左侧占位与格子对齐；
        // 分隔线画在格内/行顶，不夹在格子之间（Glance 容器超 10 个子元素会截断周末列）。
        Row(modifier = Modifier.fillMaxWidth()) {
            com.qingji.app.domain.WeekStart.weekdayLabels(weekStartDay).forEach { label ->
                Row(modifier = Modifier.weight(1f)) {
                    Spacer(Modifier.width(1.dp))
                    Text(
                        text = s(label),
                        fontSize = 10.sp,
                        color = WidgetSpec.CALENDAR_TEXT,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
        Spacer(Modifier.height(2.dp))
        // 与真机一致：格子透明只画分隔线，不叠内层直角矩形；6 行 7 列权重均分
        Column(modifier = Modifier.fillMaxWidth()) {
            dates.chunked(com.qingji.app.widget.CalendarWidgetLogic.COLUMNS)
                .forEachIndexed { rowIndex, week ->
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Spacer(
                            Modifier.fillMaxWidth().height(1.dp)
                                .background(
                                    if (rowIndex > 0) WidgetSpec.CALENDAR_GRID
                                    else Color.Transparent
                                )
                        )
                        Row(modifier = Modifier.fillMaxWidth().height(30.dp)) {
                            week.forEachIndexed { colIndex, date ->
                                Row(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                    Spacer(
                                        Modifier.width(1.dp).fillMaxHeight()
                                            .background(
                                                if (colIndex > 0) WidgetSpec.CALENDAR_GRID
                                                else Color.Transparent
                                            )
                                    )
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .padding(horizontal = 1.dp, vertical = 1.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        if (date == today) {
                                            Box(
                                                modifier = Modifier
                                                    .size(16.dp)
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .background(WidgetSpec.CALENDAR_ACCENT),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = date.dayOfMonth.toString(),
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color.White,
                                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                                )
                                            }
                                        } else {
                                            Text(
                                                text = date.dayOfMonth.toString(),
                                                fontSize = 10.sp,
                                                color = if (java.time.YearMonth.from(date) == month) {
                                                    WidgetSpec.CALENDAR_TEXT
                                                } else {
                                                    WidgetSpec.CALENDAR_SUB
                                                },
                                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                                modifier = Modifier.height(16.dp)
                                            )
                                        }
                                        val sample = when {
                                            java.time.YearMonth.from(date) != month -> null
                                            date.dayOfMonth == 8 -> "腿部"
                                            date.dayOfMonth == 18 -> "有氧"
                                            else -> null
                                        }
                                        if (sample != null) {
                                            Spacer(Modifier.height(1.dp))
                                            Text(
                                                text = s(sample),
                                                fontSize = 8.sp,
                                                color = Color.White,
                                                maxLines = 1,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .background(WidgetSpec.CALENDAR_CHIP_BG)
                                                    .padding(horizontal = 1.dp, vertical = 0.dp),
                                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
        }
    }
}
