package com.qingji.app.ui.screen

import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight

import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade

import com.qingji.app.ui.theme.QingJiChevronDown

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cake
import androidx.compose.material.icons.outlined.NightsStay
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.qingji.app.domain.ExerciseCompensation
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.data.local.entity.displayName
import com.qingji.app.data.local.entity.RecognitionReviewStatus
import com.qingji.app.data.local.entity.RecognitionTaskEntity
import com.qingji.app.data.local.entity.RecognitionTaskStatus
import com.qingji.app.data.recognition.RecognitionImagePaths
import com.qingji.app.domain.MealRules
import com.qingji.app.domain.NutritionCalculator
import com.qingji.app.domain.TimeFormat
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.components.ThinProgressBar
import com.qingji.app.ui.components.WaterCup
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.DangerRed
import com.qingji.app.ui.theme.DividerColor
import com.qingji.app.ui.theme.MacroCarb
import com.qingji.app.ui.theme.MacroFat
import com.qingji.app.ui.theme.MacroProtein
import com.qingji.app.ui.theme.MultiColor
import com.qingji.app.ui.theme.OutlineVariantColor
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.SurfaceVariant
import com.qingji.app.ui.theme.SurfaceElevated
import com.qingji.app.ui.theme.pressable
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.TextSizes
import com.qingji.app.ui.theme.WarnOrange
import com.qingji.app.ui.viewmodel.HomeUiState
import java.time.LocalDate


/**
 * 今日数据卡（2026-12-21 首页重排第一版）：饮水卡开启时热量、营养素、水杯分三卡；
 * 关闭饮水卡时按之前版本原样，热量与营养素回到同一张卡（灰线分隔、断食条在卡底）。
 * 全部数字来自数据库：profile 给目标，food_log 汇总给已吃，water_log 给饮水。
 * 档案还没算过目标（=0）时兜底 2000 千卡，避免除零和显示 0/0。
 * 计算口径与拆卡前一致，只换排布。
 */
@Composable
internal fun TodaySummaryCard(
    state: HomeUiState,
    waterGoal: Int = 3200,
    showWater: Boolean = true,
    animateProgress: Boolean = true,
    /** QJ-PROGRESS-V2：进度条特效样式，默认 simple 保持旧版静态视觉 */
    progressBarStyle: com.qingji.app.ui.components.ProgressBarStyle =
        com.qingji.app.ui.components.ProgressBarStyle.SIMPLE,
    /** QJ-WATERCUP-V2：水杯动效开关（独立于进度条动效） */
    waterCupAnimation: Boolean = true,
    /** 水杯气泡量（设置里可调）：0 关 / 1 少 / 2 标准 / 3 多 */
    waterBubbles: Int = 2,
    waterCupStyle: com.qingji.app.ui.components.WaterCupStyle =
        com.qingji.app.ui.components.WaterCupStyle.TRAPEZOID,
    /** v3.4.0 R5：关掉后运动消耗不计入预计热量缺口 */
    exerciseCompensation: Boolean = false,
    /** v1.0.7：补偿比例 0-100（默认 50），设备普遍高估消耗，全额加回会放大误差 */
    exerciseCompensationPct: Int = 50,
    /** 点水杯时通知外面弹「首页设置 / 查看详情」的选择 */
    onCupClick: () -> Unit = {},
    /** 轻断食：开了才在卡片底部显示断食按钮 */
    fastingEnabled: Boolean = false,
    fastingPlanHours: Int = 16,
    fastingEatStart: Int = 460,
    fastingEatEnd: Int = 940,
    /** v1.0.3：生效周期（周几），今天不在周期内按钮显示「今日休息」 */
    fastingDays: String = "1,2,3,4,5,6,7",
    /** 自由断食开始时刻（0 = 没有）；首页状态条三态要用 */
    fastingFreeStart: Long = 0L,
    /** 本段方案断食已被进食提前结束的截止时刻（0 = 没有） */
    fastingPlanEndedUntil: Long = 0L,
    onOpenFasting: () -> Unit = {},
    /**
     * QJ-HOME-UX-V2：点击卡片非交互区打开「今日数据」。
     * 只挂在外层，卡片内部文字、计算、样式与原有交互全部不动；
     * 水杯 / 断食等子控件各自消费点击，不会冒泡触发这里。
     */
    onOpenTodayData: () -> Unit = {}
) {
    val profile = state.profile
    val goalKcal = profile?.dailyKcalGoal?.takeIf { it > 0 } ?: 2000
    // 饮水目标以设置页为准（设置里改完首页立刻变），没设置才回落到档案
    val goalWater = waterGoal.takeIf { it > 0 }
        ?: profile?.waterGoalMl?.takeIf { it > 0 }
        ?: 2000
    val eatenKcal = state.totalKcal.toInt()
    // 2026-11-18：运动补偿接入主数字。补偿开启后，「今日剩余」直接变成
    // 「预算 + 运动加成 − 已吃」，主人做完训练抬头就能看到额度变多。
    val exerciseBonus = ExerciseCompensation.bonusKcal(
        state.exerciseKcal, exerciseCompensation, exerciseCompensationPct
    )
    val remainingKcal = ExerciseCompensation.remainingWithBonus(
        goalKcal, eatenKcal, state.exerciseKcal, exerciseCompensation, exerciseCompensationPct
    )
    // 超出/剩余只由主数字表达，下方不再重复「反超/预期缺口」同一件事

    // 进度条分母也带上运动加成：挣了额度后，进度条应该涨得慢一点，
    // 不然主数字说「还剩很多」、进度条却快满了，两处对不上。
    val effectiveGoal = (goalKcal + exerciseBonus).coerceAtLeast(1)
    // 「进度条动效」设置：开了就 400ms 补间，关了直接跳到位
    val rawProgress = eatenKcal.toFloat() / effectiveGoal
    // v7：切 Tab 回首页时 Composable 重建，animateFloatAsState 会从 0 重新
    // 补间一遍——主人看到的「闪一下」主要就是它和水杯涨水。首帧用 snap
    // 直接落在当前值，之后数据变化才走 400ms 补间。
    var kcalAnimReady by remember { mutableStateOf(false) }
    val animatedProgress = if (animateProgress) {
        androidx.compose.animation.core.animateFloatAsState(
            targetValue = rawProgress,
            animationSpec = if (kcalAnimReady) {
                androidx.compose.animation.core.tween(400)
            } else {
                androidx.compose.animation.core.snap()
            },
            label = "kcal-progress"
        ).value
    } else {
        rawProgress
    }
    androidx.compose.runtime.LaunchedEffect(Unit) { kcalAnimReady = true }

    // 2026-12-21 首页重排第一版（mulin 定）：饮水卡开启时热量、营养素、水杯分开三张卡——
    // 热量卡整宽（连续天数进卡右上、轻断食条仍在卡底），
    // 下方营养素卡与水杯卡并排等高，水杯不再挤在热量卡右侧被悬浮列挡。
    // 关闭饮水卡时按之前版本原样：营养素回到热量卡内，灰线隔开，不再单独成卡。
    Column(modifier = Modifier.fillMaxWidth()) {
    SectionCard(contentPadding = com.qingji.app.ui.theme.Dimens.CardPadding, onClick = { onOpenTodayData() }) {
        // ---------- 标题行：今日剩余 › ----------
        // 2026-12-20 mulin 定：首页不再显示减脂/增肌/保持绿色状态胶囊；
        // 目标模式本身仍在目标与热量页设置、参与热量计算，只是不在首页挂状态。
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = s("今日剩余"),
                fontSize = TextSizes.CardTitle,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
            Spacer(Modifier.width(4.dp))
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.weight(1f))
            // 连续天数进今日剩余卡右上（2026-12-21 首页重排第一版）：
            // 口径不变——截至今天往回数连续有记录（饮食或体重）的天数，
            // 今天还没记容忍到昨天；不是加入天数。
            Text(
                text = "🔥 ${state.streakDays} " + s("连续天数"),
                fontSize = 11.sp,
                color = MultiColor.StreakText,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    // 卡内胶囊不用近实心容器色：半透明语义色调 + 同色淡描边，
                    // 卡面透出来，不再像一块奶油色贴纸（与轻断食胶囊同口径）
                    .background(MultiColor.StreakText.copy(alpha = 0.12f))
                    .border(
                        1.dp,
                        MultiColor.StreakText.copy(alpha = 0.22f),
                        RoundedCornerShape(999.dp)
                    )
                    .padding(horizontal = 8.dp, vertical = 5.dp)
            )
        }

        Spacer(Modifier.height(2.dp))

        // 数字变化时上下滚动一下：吃完记一笔，能明显看到剩余额度往下掉
        com.qingji.app.ui.components.AnimatedNumber(
            value = remainingKcal,
            style = androidx.compose.ui.text.TextStyle(
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold
            ),
            color = if (remainingKcal < 0) DangerRed else TextPrimary,
            suffix = s(" 千卡")
        )

        // 运动消耗一行灰色小字：只留消耗与加回额度两个数字，
        // 比例解释在设置里看，首页不再写一长句橙字。
        if (state.exerciseKcal > 0.0) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (exerciseBonus > 0) {
                    s("运动消耗 ") + "${state.exerciseKcal.toInt()}" +
                        s(" 千卡 · 额度 +") + exerciseBonus
                } else {
                    s("运动消耗 ") + "${state.exerciseKcal.toInt()}" + s(" 千卡")
                },
                fontSize = 12.sp,
                color = TextSecondary,
                maxLines = 2
            )
        }

        Spacer(Modifier.height(6.dp))

        // QJ-PROGRESS-V2：主 kcal 进度条使用七种特效。
        // 原先叠在条上的小圆点已移除：它会盖住彗星光核/流光高光，让特效看起来「开了跟没开一样」；
        // 进度位置现在由特效自身的末端光核表达，barHeight 加大到 10dp 让差异真正可见。
        com.qingji.app.ui.components.StyledProgressBar(
            progress = animatedProgress,
            // 超标语义色与主数字一致：剩余为负时条变红，不再红字配绿条
            // （2026-12-26 真机截图 -2560 千卡仍是满格绿条）。
            color = if (remainingKcal < 0) DangerRed else QingJiGreen,
            style = progressBarStyle,
            barHeight = 10.dp,
            // progressAnimation 仍只管补间（外层 animatedProgress），语义不扩大
            animationEnabled = animateProgress
        )
        Spacer(Modifier.height(4.dp))
        // 只写已吃与目标：还剩/超出多少主数字已经说了，
        // 不再在右边重复「反超/预期缺口」；加回额度见上方小字。
        Text(
            text = s("已吃 ") + eatenKcal + s(" / 目标 ") + goalKcal + s(" 千卡"),
            fontSize = 12.sp,
            color = TextSecondary
        )

        if (!showWater) {
            Spacer(Modifier.height(10.dp))
            // 灰线隔开热量区和「营养素」，但不分成两块卡片（之前版本原样）
            androidx.compose.material3.HorizontalDivider(color = DividerColor)
            Spacer(Modifier.height(10.dp))
            NutrientSection(
                state = state,
                proteinGoal = profile?.proteinGoalG ?: 0,
                carbGoal = profile?.carbGoalG ?: 0,
                fatGoal = profile?.fatGoalG ?: 0,
                progressBarStyle = progressBarStyle,
                animateProgress = animateProgress,
                titleSpacer = 8.dp
            )
            Spacer(Modifier.height(10.dp))
        } else {
            Spacer(Modifier.height(6.dp))
        }

        // ---------- 轻断食状态条（2026-11-12 三态，对标竞品） ----------
        // 进食中 = 主题色半透明调、断食中 = 橙色半透明调、未开始 = 全透明
        // 只留淡描边（不再用分隔线灰当底色）。自由断食优先于方案显示
        // （它有自己的秒表）。点一下进断食页。倒计时保留：方案显示
        // 「剩 xx:xx」，自由断食直接走秒表。

        // 自由断食进行中每秒走表；其余状态每分钟刷一次就够
        var statusNow by remember { mutableStateOf(System.currentTimeMillis()) }
        LaunchedEffect(fastingEnabled, fastingFreeStart) {
            while (true) {
                statusNow = System.currentTimeMillis()
                kotlinx.coroutines.delay(if (fastingFreeStart > 0L) 1_000L else 60_000L)
            }
        }
        val freeStart = fastingFreeStart
        val freeRunning = freeStart > 0L && freeStart <= statusNow
        val freeScheduled = freeStart > 0L && freeStart > statusNow
        val fasting = com.qingji.app.domain.FastingRules.status(
            // P1-05：断食时段按业务时区，与 FastingService 同口径
            now = com.qingji.app.domain.AppClock.now().toLocalTime(),
            planHours = fastingPlanHours,
            eatStartMinute = fastingEatStart,
            eatEndMinute = fastingEatEnd,
            enabled = fastingEnabled && freeStart <= 0L,   // 自由断食优先，方案状态让位
            endedUntilMillis = fastingPlanEndedUntil,
            nowMillis = statusNow
        )
        val fastingDaySet = fastingDays.split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()
        val isFastingDay = com.qingji.app.domain.AppClock.today().dayOfWeek.value in fastingDaySet

        val freeClock = TimeFormat.clock((statusNow - freeStart) / 1000L)
        val streakState = when {
            freeRunning -> Triple(
                WarnOrange.copy(alpha = 0.12f),
                WarnOrange,
                s("自由断食 · 断食中 · ") + freeClock
            )
            freeScheduled -> Triple(
                WarnOrange.copy(alpha = 0.12f),
                WarnOrange,
                s("自由断食 · ") + com.qingji.app.domain.FastingRules.freeScheduleLabel(freeStart, statusNow)
            )
            fastingEnabled && isFastingDay && fasting.active -> Triple(
                WarnOrange.copy(alpha = 0.12f),
                WarnOrange,
                com.qingji.app.domain.FastingRules.planLabel(fastingPlanHours) +
                    s(" 轻断食 · 断食中 · 剩 ") +
                    com.qingji.app.domain.FastingRules.durationLabel(fasting.remainMinutes)
            )
            fastingEnabled && isFastingDay -> Triple(
                QingJiGreen.copy(alpha = 0.12f),
                QingJiGreenDark,
                com.qingji.app.domain.FastingRules.planLabel(fastingPlanHours) + s(" 轻断食 · 进食中")
            )
            fastingEnabled && !isFastingDay -> Triple(
                QingJiGreen.copy(alpha = 0.12f),
                QingJiGreenDark,
                s("轻断食 · 今日休息")
            )
            else -> Triple(
                Color.Transparent,
                TextSecondary,
                s("轻断食 · 未开始")
            )
        }
        val (streakBg, streakFg, streakText) = streakState

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center
        ) {
            // 与回到今天/复盘同款胶囊组件，但这是卡内胶囊：走 flatInCard
            // 去投影、描边同色系。旧版把三态底色 alpha 强改成卡片同档
            // （约 92% 近实心），未开始的分隔线灰、断食中的奶油容器色
            // 因此变成一块灰/奶油遮罩贴在卡里；现底色是半透明语义色调
            // （未开始全透明），卡面与壁纸透出来，与卡片同一材质。
            com.qingji.app.ui.components.QingJiCapsuleButton(
                text = "⏱ " + streakText,
                fontSize = 10.sp,
                backgroundColor = streakBg,
                contentColor = streakFg,
                flatInCard = true,
                onClick = onOpenFasting
            )
        }
    } // 热量卡结束

    if (showWater) {
    Spacer(Modifier.height(10.dp))

    // 不用 IntrinsicSize：子级一旦出现 SubcomposeLayout（BoxWithConstraints/
    // Lazy/AnimatedContent）内在测量直接抛 IllegalStateException 打开闪退
    // （2026-12-26 真机连崩3次）。两卡内容高固定，按字号缩放定高保等高。
    val nutrientRowHeight = (148f * androidx.compose.ui.platform.LocalDensity.current.fontScale
        .coerceIn(1f, 1.4f)).dp
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(nutrientRowHeight),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(modifier = Modifier.weight(1.55f).fillMaxHeight()) {
            SectionCard(
                modifier = Modifier.fillMaxHeight(),
                contentPadding = com.qingji.app.ui.theme.Dimens.CardPadding,
                onClick = { onOpenTodayData() }
            ) {
        NutrientSection(
            state = state,
            proteinGoal = profile?.proteinGoalG ?: 0,
            carbGoal = profile?.carbGoalG ?: 0,
            fatGoal = profile?.fatGoalG ?: 0,
            progressBarStyle = progressBarStyle,
            animateProgress = animateProgress,
            titleSpacer = 6.dp
        )
            }
        }
        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                SectionCard(
                    modifier = Modifier.fillMaxHeight(),
                    contentPadding = com.qingji.app.ui.theme.Dimens.CardPadding,
                    onClick = { onCupClick() }
                ) {
                    // 大字版半宽卡里「饮水」与「0/3200ml」左右对排会贴死截断，
                    // 特大字改上下堆叠（工单 QJ-UI-RECEIPT-HUGEFONT-V1 Batch 2）。
                    if (com.qingji.app.ui.components.isHugeFont()) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = s("饮水"),
                                fontSize = TextSizes.CardTitle,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary,
                                maxLines = 1
                            )
                            Text(
                                text = "${state.waterMl}/${goalWater} ml",
                                fontSize = 11.sp,
                                color = TextSecondary,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = s("饮水"),
                                fontSize = TextSizes.CardTitle,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = "${state.waterMl}/${goalWater}ml",
                                fontSize = 10.sp,
                                color = TextSecondary,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(84.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        WaterCup(
                            ratio = state.waterMl.toFloat() / goalWater.coerceAtLeast(1),
                            bubbleLevel = waterBubbles,
                            modifier = Modifier.size(
                                width = if (com.qingji.app.ui.components.isHugeFont())
                                    com.qingji.app.ui.components.HomeWaterCupHugeFontWidth
                                else com.qingji.app.ui.components.HomeWaterCupWidth,
                                height = com.qingji.app.ui.components.HomeWaterCupHeight
                            ),
                            onClick = onCupClick,
                            // 参考图里水是蓝色的：固定语义色，不跟主题变
                            fillColor = MultiColor.WaterFill,
                            surfaceColor = MultiColor.WaterSurface,
                            outlineColor = MultiColor.WaterOutline,
                            bubbleTint = MultiColor.WaterSurface.copy(alpha = 0.9f),
                            animationEnabled = waterCupAnimation,
                            style = waterCupStyle
                        )
                    }
                }
        }
    }
    }
    } // 今日数据 Column 结束
}


/** 营养素区：三卡时在营养素卡内，关饮水卡时按旧版在热量卡内，内容同一份。 */
@Composable
private fun NutrientSection(
    state: HomeUiState,
    proteinGoal: Int,
    carbGoal: Int,
    fatGoal: Int,
    progressBarStyle: com.qingji.app.ui.components.ProgressBarStyle,
    animateProgress: Boolean,
    titleSpacer: androidx.compose.ui.unit.Dp
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = s("营养素 (g)"),
            fontSize = TextSizes.CardTitle,
            fontWeight = FontWeight.SemiBold,
            color = TextPrimary
        )
        Spacer(Modifier.width(4.dp))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(20.dp))
    }
    Spacer(Modifier.height(titleSpacer))
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(if (com.qingji.app.ui.components.isHugeFont()) 4.dp else 8.dp)) {
        NutrientColumn(
            name = s("蛋白质"),
            current = state.totalProtein,
            goal = proteinGoal,
            dotColor = MacroProtein,
            progressBarStyle = progressBarStyle,
            animationEnabled = animateProgress,
            modifier = Modifier.weight(1f)
        )
        NutrientColumn(
            name = s("碳水"),
            current = state.totalCarb,
            goal = carbGoal,
            dotColor = MacroCarb,
            progressBarStyle = progressBarStyle,
            animationEnabled = animateProgress,
            modifier = Modifier.weight(1f)
        )
        NutrientColumn(
            name = s("脂肪"),
            current = state.totalFat,
            goal = fatGoal,
            dotColor = MacroFat,
            progressBarStyle = progressBarStyle,
            animationEnabled = animateProgress,
            modifier = Modifier.weight(1f)
        )
    }
}


/**
 * 营养素一列：色点+彩色名称 → 重点大数字（已吃，营养素色）→
 * 分色进度条 → 已吃/目标小字。2026-12-26 mulin 截图：三列整体
 * 一样可读性差重点不突出——名称/大数字/条同营养素色区分，
 * 大数字 24sp 为重点，吃超整列标红。
 * 首页汇总四舍五入取整不带小数，非零小于 1 显「约 1」；
 * 详情保留一位小数。小字写「163/132」原式，不再写「目标 132 · 超 31」。
 * 档案没算过目标（=0）时小字写暂无目标，不显示 0 冒充目标。
 */
@Composable
internal fun NutrientColumn(
    name: String,
    current: Double,
    goal: Int,
    /** 进度条用跟主题走的三大营养素色 */
    dotColor: Color,
    /** QJ-PROGRESS-V2：与首页其它进度条共用特效样式 */
    progressBarStyle: com.qingji.app.ui.components.ProgressBarStyle =
        com.qingji.app.ui.components.ProgressBarStyle.SIMPLE,
    animationEnabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val fraction = if (goal == 0) 0f else (current.toFloat() / goal).coerceIn(0f, 1f)
    val overGoal = goal > 0 && current > goal
    val accent = if (overGoal) DangerRed else dotColor
    // 首页取整：非零小于 1 显「约 1」，不显 0 也不带小数
    val homeText = if (current > 0.0 && current < 1.0) {
        s("约 ") + "1"
    } else {
        com.qingji.app.ui.components.formatHomeMacroGrams(current)
    }
    // 标签与目标必须全显不省略：按列宽自适应字号（英文 Protein 更长同理），
    // 色点缩小让宽，softWrap=false 禁省略号。
    // 禁用 BoxWithConstraints：本列在固定高行内，
    // BoxWithConstraints 是 SubcomposeLayout，内在测量直接抛
    // IllegalStateException 打开即闪退（2026-12-26 崩溃日志实证）。
    // 改按屏幕宽估算列宽定字号，不做子组合测量。
    val screenWidthDp = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    val estColWidthDp = ((screenWidthDp - 44) * 1.55f / 2.55f - 28f - 16f) / 3f
    val labelFont = when {
        estColWidthDp < 52f -> 10.sp
        estColWidthDp < 62f -> 11.sp
        else -> 12.sp
    }
    val goalFont = labelFont
    val bigFont = if (estColWidthDp < 52f) 20.sp else 24.sp
    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
            Spacer(Modifier.width(3.dp))
            Text(
                text = name, fontSize = labelFont, fontWeight = FontWeight.SemiBold,
                color = accent, maxLines = 1, softWrap = false
            )
        }
        Spacer(Modifier.height(3.dp))
        Text(
            text = homeText,
            fontSize = bigFont,
            fontWeight = FontWeight.Bold,
            color = accent,
            maxLines = 1,
            softWrap = false
        )
        Spacer(Modifier.height(5.dp))
        // QJ-PROGRESS-V2：营养素条接入同一套七种特效，颜色仍用本列标注色（浅→深渐变由特效色派生）
        com.qingji.app.ui.components.StyledProgressBar(
            progress = fraction,
            // 超目标整列同口径：数字/小字已标红，条也变红，不留原色满格
            color = accent,
            barHeight = 8.dp,
            style = progressBarStyle,
            animationEnabled = animationEnabled
        )
        // 已吃/目标小字：原式 163/132，吃超标红（大数字同口径）
        Spacer(Modifier.height(5.dp))
        Text(
            text = if (goal <= 0) s("暂无目标") else "$homeText/$goal",
            fontSize = goalFont,
            color = if (overGoal) DangerRed else TextSecondary,
            maxLines = 1,
            softWrap = false
        )
    }
}


/** 一餐的卡片：列出这一餐吃过的每一条，右侧 × 可以删；整张卡片点进去看用餐详情。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MealCard(
    type: String,
    items: List<FoodLog>,
    /** 识别占位任务：餐卡内嵌占位行，未确认不计小计/统计。 */
    recognitionTasks: List<RecognitionTaskEntity> = emptyList(),
    onOpenRecognitionTask: (String) -> Unit = {},
    onDelete: (Long) -> Unit,
    onOpenDetail: () -> Unit,
    /** P1-4：「+ 添加」带当前日期+餐次进记录页 */
    onAdd: () -> Unit = {},
    /** 是否在这一餐底部显示蛋白/碳水/脂肪的比例条（首页显示设置里可关） */
    showMacro: Boolean = true,
    /** 折叠态由外层按「日期+餐次」管理，切换日期不串状态 */
    expanded: Boolean = true,
    onToggleExpand: () -> Unit = {},
    /** QJ-FOOD-LOG-SWIPE-V2：首页全局唯一的删除展开项 id（父级提升，跨餐次统一管理） */
    expandedFoodLogId: Long? = null,
    onExpandedFoodLogIdChange: (Long?) -> Unit = {},
    /** 日期切换时父级递增，用于清空本卡内部状态 */
    dateKey: String = ""
) {
    // QJ 动态列表治理：每餐独立展开状态（前3条/查看全部），与整卡折叠相互独立
    var expandedFoods by remember { mutableStateOf(false) }
    // F 阶段：点菜式摘要 chip 定位到对应食物行。用 id 而不是名字，重名菜不会串位。
    var selectedFoodId by remember { mutableStateOf<Long?>(null) }
    // 删除二次确认弹窗（点删除按钮后弹，确认后才真删）。
    var pendingDeleteLog by remember { mutableStateOf<FoodLog?>(null) }
    // 日期切换时清掉本卡内部状态，避免串日期残留。
    LaunchedEffect(dateKey) {
        expandedFoods = false
        selectedFoodId = null
        pendingDeleteLog = null
    }
    val foodIds = items.map { it.id }
    val rowRequesters = remember(foodIds) {
        foodIds.associateWith { BringIntoViewRequester() }
    }
    LaunchedEffect(selectedFoodId, expanded, expandedFoods) {
        val target = selectedFoodId ?: return@LaunchedEffect
        // 整卡或列表折叠时目标行还没上屏，等展开后的重组再滚过去
        rowRequesters[target]?.bringIntoView()
    }
    // 折叠箭头轻量旋转动画（不改测量高度）
    val arrowRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(180),
        label = "meal_expand_arrow"
    )
    // 四餐恢复参考图的固定语义色：早餐橙 / 午餐绿 / 晚餐蓝 / 加餐紫
    val badgeColor = when (type) {
        MealRules.BREAKFAST -> MultiColor.Breakfast
        MealRules.LUNCH -> MultiColor.Lunch
        MealRules.DINNER -> MultiColor.Dinner
        else -> MultiColor.Snack
    }
    // 参考图每餐都是一枚图形图标，以前这里只放「早/午/晚」一个字
    val badgeIcon = when (type) {
        MealRules.BREAKFAST -> Icons.Outlined.WbSunny
        MealRules.LUNCH -> Icons.Outlined.Restaurant
        MealRules.DINNER -> Icons.Outlined.NightsStay
        else -> Icons.Outlined.Cake
    }
    val subtitle = items.sumOf { it.kcal }.toInt()

    SectionCard(
        contentPadding = com.qingji.app.ui.theme.Dimens.CardPadding
        // 折叠改造：解除整卡统一点击，改为 header 折叠 / 右侧小计进详情 / 食物区保留滑动删除
    ) {
        // v10：右侧 44dp 让位取消——快捷按钮已默认收起，点开展开时浮到内容
        // 上层即可，主人明确「不要怕遮挡」；餐卡内容恢复满宽。
        Column(modifier = Modifier.animateContentSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // 左侧：点餐次名/图标控制展开收起（带清晰点击区域，不误进详情）
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .weight(1f)
                    .pressable { onToggleExpand() }
                    .padding(vertical = 2.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(badgeColor.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = badgeIcon,
                        contentDescription = null,
                        tint = badgeColor,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Spacer(Modifier.size(10.dp))
                Text(
                    text = "${s(MealRules.label(type))} (${items.size})",
                    fontSize = TextSizes.CardTitle,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    maxLines = 1,
                    softWrap = false
                )
                Spacer(Modifier.size(4.dp))
                QingJiChevronDown(
                    tint = TextSecondary,
                    modifier = Modifier.size(16.dp)
                        .graphicsLayer { rotationZ = arrowRotation },
                    contentDescription = if (expanded) s("收起") else s("展开")
                )
                Spacer(Modifier.size(8.dp))
                // 小计热量跟标题同行，不再右侧单独占一行
                Text(
                    text = s("小计 ") + subtitle + s(" 千卡"),
                    fontSize = 11.sp,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }
            // 右侧：有记录只显示「查看明细」（添加走底部「记一笔」，不再重复）；
            // 空餐次保留「+ 添加」入口，点进去带餐次直接记。
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 8.dp)
            ) {
                if (items.isNotEmpty()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .pressable { onOpenDetail() }
                            .padding(vertical = 4.dp)
                    ) {
                        Text(
                            text = if (com.qingji.app.ui.components.isHugeFont()) s("明细") else s("查看明细"),
                            fontSize = 12.sp,
                            color = QingJiGreenDark,
                            maxLines = 1,
                            softWrap = false
                        )
                        Spacer(Modifier.size(2.dp))
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = QingJiGreenDark, modifier = Modifier.size(20.dp))
                    }
                } else {
                    Text(
                        text = s("+ 添加"),
                        fontSize = 12.sp,
                        color = QingJiGreenDark,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.pressable { onAdd() }.padding(vertical = 4.dp)
                    )
                }
            }
        }

        // 识别占位行 v2（mulin 确认）：浅底 + 缩略图 + 右侧状态小字，
        // 无彩色胶囊、无热量营养、不计统计，整行进任务页；失败仅小字标红。
        if (recognitionTasks.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            recognitionTasks.forEach { task ->
                androidx.compose.runtime.key(task.id) {
                    RecognitionPlaceholderRow(task) { onOpenRecognitionTask(task.id) }
                    Spacer(Modifier.height(6.dp))
                }
            }
        }

        // F 阶段：菜式摘要 chips（折叠/展开态都显示）。横滑不占主按钮宽度；
        // 每条显示 菜名 + 单项 kcal + 置信度状态，低置信度只用柔和颜色提示，普通列表不展示状态文字。
        if (!expanded && items.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items.take(6).forEach { log ->
                    val lowConfidence = log.aiConfidence?.let { it < 0.6 } == true
                    val selected = selectedFoodId == log.id
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            // 未选中不再铺灰底：全透明 + 弱描边，选中才上主题色调
                            .background(
                                if (selected) QingJiGreen.copy(alpha = 0.12f)
                                else Color.Transparent
                            )
                            .border(
                                1.dp,
                                if (selected) QingJiGreen.copy(alpha = 0.22f)
                                else OutlineVariantColor,
                                RoundedCornerShape(999.dp)
                            )
                            .pressable { onOpenDetail() }
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = buildString {
                                append(log.displayName(com.qingji.app.ui.i18n.LocalUiLang.current).ifBlank { s("未命名食物") })
                                append(" ${log.kcal.toInt()}" + s(" 千卡"))
                            },
                            fontSize = 11.sp,
                            color = if (lowConfidence) WarnOrange else TextSecondary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                if (items.size > 6) {
                    Text(
                        text = "+${items.size - 6}" + s(" 道"),
                        fontSize = 11.sp,
                        color = QingJiGreen,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(QingJiGreen.copy(alpha = 0.12f))
                            .border(
                                1.dp,
                                QingJiGreen.copy(alpha = 0.22f),
                                RoundedCornerShape(999.dp)
                            )
                            .pressable {
                                expandedFoods = !expandedFoods
                                if (!expanded) onToggleExpand()
                            }
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    )
                }
            }
        }

        // 收起态隐藏食物明细，但保留餐次名/数量/小计热量与下方三大营养素信息
        if (expanded) {
        Spacer(Modifier.height(8.dp))

        if (items.isEmpty()) {
            if (recognitionTasks.isEmpty()) {
                Text(text = s("暂无记录"), fontSize = 13.sp, color = TextSecondary)
            }
        } else {
            // QJ 动态列表治理：默认显示前3条；超出时「查看全部」展开（300dp 内滚 + 收起 + 动画）。
            // 只约束展示层，食物删除 / 点击 / 营养统计全部保留，数据一条不删。
            val shownFoods = if (expandedFoods) items else items.take(3)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (expandedFoods) Modifier.heightIn(max = 300.dp) else Modifier)
                    .then(if (expandedFoods) {
                        Modifier.qingJiVerticalScrollWithEdgeFade()
                    } else Modifier)
                    .animateContentSize()
            ) {
            // 餐食逐条成卡（2026-12-22 mulin 真机看过同图合卡后改回原来）：
            // 每道菜一张内层卡、卡间留空隙，同图照片各自显示。
            shownFoods.forEach { log ->
                // QJ-FOOD-LOG-SWIPE-ENGINE-V4：稳定组合身份。
                // 旧版 forEachIndexed 以下标做身份，删除/插入后 Compose 复用错位，
                // 会出现"多条同时展开"或残留动画。用 log.id 作 key，折叠态增删
                // 只影响真正变化的条目；分隔线改按首条 id 判断，不再依赖 index。
                androidx.compose.runtime.key(log.id) {
                // 左滑删除（QJ-FOOD-LOG-SWIPE-ENGINE-V4）：左滑露出、右滑收回。
                // 手势引擎已换成 AnchoredDraggable，横纵仲裁交给 Foundation：
                // 竖滑交还父级整页滚动，横滑进入锚点拖动，松手按过半/速度吸附。
                // 常驻图标太拥挤已废弃；父级 expandedFoodLogId 是全局唯一展开态。
                com.qingji.app.ui.components.SwipeToRevealDelete(
                    onDelete = { pendingDeleteLog = log },
                    // 受控展开：只有当前 id 匹配才展开，右滑新条目时父级换 id，旧项自动收回。
                    isRevealed = expandedFoodLogId == log.id,
                    onRevealChanged = { reveal ->
                        onExpandedFoodLogIdChange(if (reveal) log.id else null)
                    },
                    softStyle = true,
                    // V3：圆角跟随卡片体系（Dimens.ItemCorner），不再写死 8dp
                    cornerRadius = com.qingji.app.ui.theme.Dimens.ItemCorner
                ) {
                // 食物行是餐卡内的次级卡（Swipe 容器铺 CardWhite 底）：内容必须留
                // 内边距，否则缩略图和文字贴着内层卡边缘。以前外层卡不透明时
                // 内层底色和外层同色看不出来，自定义背景+卡片透明后内层卡显形，
                // 贴边就很明显（2026-12-20 mulin 截图）。口径同自定义食物行 12/10，
                // 这里缩略图 44dp 略大，取 10/8。
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pressable { onOpenDetail() }
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                        .then(
                            if (selectedFoodId == log.id) {
                                Modifier.background(QingJiGreenLight, RoundedCornerShape(8.dp))
                            } else Modifier
                        )
                        .then(
                            rowRequesters[log.id]?.let { Modifier.bringIntoViewRequester(it) }
                                ?: Modifier
                        ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 与首页时间轴/日历同一贴纸共用件：有贴纸显无底贴纸，
                    // 没贴纸方图白描边圆角降级，无图 emoji 同槽同中心。
                    // 旧版这里裸方图 44dp 满槽 vs emoji 22sp 灰底盒，
                    // 且完全不认已生成的贴纸，与其他页混排口径不一致。
                    FoodStickerThumb(log = log, sizeDp = 44)
                    Spacer(Modifier.size(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(text = log.displayName(com.qingji.app.ui.i18n.LocalUiLang.current).ifBlank { s("未命名食物") }, fontSize = 14.sp, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        // 三大营养一排完整显示、份量下方；整行进详情，无方向符号。
                        com.qingji.app.ui.components.FoodMacroLines(log.grams, log.proteinG, log.carbG, log.fatG)
                    }
                    Text(
                        text = "${log.kcal.toInt()}" + s(" 千卡"),
                        fontSize = 13.sp,
                        color = TextPrimary,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
                }   // SwipeToRevealDelete content 结束
                Spacer(Modifier.height(8.dp))
                }   // key(log.id) 结束
                }   // shownFoods.forEach 结束
            // QJ：超过3条才显示展开入口；F 阶段 N>=6 统一叫「展开全部 / 收起」
            if (items.size > 3) {
                Text(
                    text = if (expandedFoods) s("收起") else if (items.size >= 6) {
                        s("展开全部（") + "${items.size}" + s(" 道菜）")
                    } else s("查看全部（") + "${items.size}）",
                    fontSize = 12.sp, color = QingJiGreen,
                    modifier = Modifier
                        .fillMaxWidth()
                        .pressable { expandedFoods = !expandedFoods }
                        .padding(vertical = 4.dp)
                )
            }
            }   // Column 结束（QJ 动态列表高度约束）
        }
        }   // if (expanded) 结束：收起态不显示食物明细


        pendingDeleteLog?.let { target ->
            AlertDialog(
                onDismissRequest = { pendingDeleteLog = null },
                containerColor = SurfaceElevated,
                shape = RoundedCornerShape(18.dp),
                title = { Text(s("删除这条食物记录？")) },
                text = { Text(s("「") + target.foodName.ifBlank { s("未命名食物") } + s("」删除后不可恢复。")) },
                confirmButton = {
                    TextButton(onClick = {
                        onDelete(target.id)
                        pendingDeleteLog = null
                        // 删除后清理全局展开状态，避免已删记录的 id 残留。
                        if (expandedFoodLogId == target.id) onExpandedFoodLogIdChange(null)
                    }) { Text(s("删除"), color = Color(0xFFD64545)) }
                },
                dismissButton = {
                    TextButton(onClick = { pendingDeleteLog = null }) { Text(s("取消")) }
                }
            )
        }

        // 营养素比例条：收起/展开都保留，一眼看出这一餐是碳水多、还是蛋白多
        if (showMacro && items.isNotEmpty()) {
            val proteinKcal = items.sumOf { it.proteinG } * NutritionCalculator.KCAL_PER_G_PROTEIN
            val carbKcal = items.sumOf { it.carbG } * NutritionCalculator.KCAL_PER_G_CARB
            val fatKcal = items.sumOf { it.fatG } * NutritionCalculator.KCAL_PER_G_FAT
            val total = proteinKcal + carbKcal + fatKcal
            if (total > 0) {
                // 收起态没有明细区，营养条紧贴 header，避免多余空白
                Spacer(Modifier.height(if (expanded) 10.dp else 6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                ) {
                    Box(
                        Modifier
                            .weight((proteinKcal / total).toFloat().coerceAtLeast(0.001f))
                            .fillMaxHeight()
                            .background(MacroProtein)
                    )
                    Box(
                        Modifier
                            .weight((carbKcal / total).toFloat().coerceAtLeast(0.001f))
                            .fillMaxHeight()
                            .background(MacroCarb)
                    )
                    Box(
                        Modifier
                            .weight((fatKcal / total).toFloat().coerceAtLeast(0.001f))
                            .fillMaxHeight()
                            .background(MacroFat)
                    )
                }
            }
        }
        }   // Column：悬浮按钮安全区结束
    }
}


/** 这条记录是不是 AI 识别出来的（手动搜索/条码不算）。 */
internal fun isAiGenerated(log: FoodLog): Boolean =
    log.source in setOf("text", "image", "voice")




/** 首页识别占位行（v2 弱化版）：状态只留右侧小字，整行点进任务页。 */
@Composable
internal fun RecognitionPlaceholderRow(
    task: RecognitionTaskEntity,
    onClick: () -> Unit
) {
    val statusText = when (task.executionStatus) {
        RecognitionTaskStatus.QUEUED -> s("排队中")
        RecognitionTaskStatus.RUNNING -> s("识别中…")
        RecognitionTaskStatus.FAILED -> s("识别失败")
        else -> when (task.reviewStatus) {
            RecognitionReviewStatus.PARTIAL -> s("部分待确认")
            else -> s("待确认")
        }
    }
    val thumbPath = RecognitionImagePaths.decode(task.imagePathsJson)
        .firstOrNull()?.archivePath
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(SurfaceVariant)
            .pressable { onClick() }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!thumbPath.isNullOrBlank()) {
            AsyncImage(
                model = java.io.File(thumbPath),
                contentDescription = s("识别依据的照片"),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(8.dp))
            )
            Spacer(Modifier.size(10.dp))
        } else if (task.kind == "TEXT" || task.kind == "VOICE") {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(QingJiGreenLight),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (task.kind == "VOICE") "🎤" else s("文"),
                    fontSize = 15.sp,
                    color = TextPrimary
                )
            }
            Spacer(Modifier.size(10.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = when (task.kind) {
                    "TEXT" -> s("文字识别")
                    "VOICE" -> s("语音识别")
                    else -> s("图片识别") + if (task.photoCount > 1) {
                        " · ${task.photoCount} " + s("张")
                    } else ""
                },
                fontSize = 13.sp,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val summary = task.inputSummary.ifBlank { task.userHint }
            if (summary.isNotBlank() && task.kind != "IMAGE") {
                Text(
                    text = summary,
                    fontSize = 11.sp,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else if (task.userHint.isNotBlank()) {
                Text(
                    text = task.userHint,
                    fontSize = 11.sp,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Text(
            text = statusText,
            fontSize = 12.sp,
            color = if (task.executionStatus == RecognitionTaskStatus.FAILED) {
                DangerRed
            } else {
                TextSecondary
            },
            maxLines = 1
        )
    }
}
