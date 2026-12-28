package com.qingji.app.ui.screen
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Star

import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.ScrollState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.AccessibilityNew
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MonitorWeight
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.QrCode
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.qingji.app.data.local.entity.UserProfile
import com.qingji.app.data.prefs.QingJiSettings
import com.qingji.app.data.prefs.SettingsStore
import com.qingji.app.domain.Achievement
import com.qingji.app.domain.AppClock
import com.qingji.app.ui.components.GroupCard
import com.qingji.app.ui.components.GroupDivider
import com.qingji.app.ui.components.GroupHeader
import com.qingji.app.ui.components.IconTones
import com.qingji.app.ui.components.SettingsRow
import com.qingji.app.ui.components.StatCell
import com.qingji.app.ui.components.ThinProgressBar
import com.qingji.app.ui.theme.DividerColor
import com.qingji.app.ui.theme.SurfaceVariant
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSizes
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.Dimens
import com.qingji.app.ui.viewmodel.MineViewModel
import java.io.File
import java.time.LocalDate
import java.time.Period
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.i18n.sNow

/**
 * ============================================================
 * 我的（M6 增强完成）
 * ------------------------------------------------------------
 * 这一版补上了需求文档 M6 里原来「点了没反应」的三处：
 * 1. 目标与热量：直达统一页（原我的目标弹窗只有目标体重/活动量/模式，
 *    没有计划时长与自定义热量，2026-12-20 入口整理后删除弹窗）；
 * 2. 我的成就：13 枚徽章按真实数据解锁，规则在 domain/Achievements.kt；
 * 3. 调用统计卡：补上「本月 AI 调用」这个真数字（v3.2.5 起放在整页最下方）。
 * 另外头像支持选本地图，昵称读设置里填的。
 * ============================================================
 */
@Composable
fun MineScreen(
    onOpenSettings: () -> Unit,
    onOpenProfile: () -> Unit,
    /** 目标与热量统一页（原「我的目标」弹窗已删，直达完整页） */
    onOpenGoalCalorie: () -> Unit = {},
    /** 训练中心 8 个入口（「我的」页就地展开下拉，与设置页分类同款，不再进二级页） */
    onOpenTrainingHistory: () -> Unit = {},
    onStartTraining: () -> Unit = {},
    onOpenTrainingPlan: () -> Unit = {},
    onOpenExerciseLibrary: () -> Unit = {},
    onOpenAerobicLibrary: () -> Unit = {},
    onOpenExerciseFavorites: () -> Unit = {},
    onOpenCustomExerciseManage: () -> Unit = {},
    onOpenPersonalBest: () -> Unit = {},
    /** 生理周期（2026-12-20 入口整理：从工具页挪到「我的 → 健康」组） */
    onOpenCycle: () -> Unit = {},
    /** 2026-11-24：工具页（卡路里换算等，只留计算器） */
    onOpenTools: () -> Unit = {},
    /** 自律管理（SD-001）：模块首页 */
    onOpenSelfDiscipline: () -> Unit = {},
    /** 自律管理（SD-001）：模块设置 */
    onOpenSelfDisciplineSettings: () -> Unit = {},
    modifier: Modifier = Modifier,
    /** tabfix：滚动状态由 Root 持有，切 Tab 回来不丢位置。 */
    scrollState: ScrollState = rememberScrollState(),
    vm: MineViewModel = viewModel()
) {
    val totals by vm.totals.collectAsState()
    val profile by vm.profile.collectAsState()
    val monthAi by vm.monthAi.collectAsState()
    val tokenTotals by vm.tokenTotals.collectAsState()
    val achievements by vm.achievements.collectAsState()
    val streakInfo by vm.streakInfo.collectAsState()

    val context = LocalContext.current
    // TASK-05：统一从 LocalAppSettings 取，不再单独订阅 SettingsStore。
    val settings = com.qingji.app.ui.LocalAppSettings.current

    var showAchievementDialog by remember { mutableStateOf(false) }
    var trainingExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ScreenBackground)
            .qingJiVerticalScrollWithEdgeFade(scrollState)
            .padding(horizontal = Dimens.ScreenPadding)
    ) {
        Spacer(Modifier.height(Dimens.PageTopPadding))

        // 与进展/日记同一页眉：标题左对齐、右上 40dp 图标热区，不再居中
        Row(
            modifier = Modifier.fillMaxWidth().height(Dimens.PageHeaderHeight),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = s("我的"),
                fontSize = TextSizes.PageTitle,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                modifier = Modifier.weight(1f)
            )
            androidx.compose.material3.IconButton(
                onClick = onOpenSettings,
                modifier = Modifier.size(Dimens.HeaderActionSize)
            ) {
                Icon(
                    imageVector = Icons.Filled.Settings,
                    contentDescription = s("设置"),
                    tint = TextPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        Spacer(Modifier.height(Dimens.Gap))

        // 资料卡：横向布局、头像 58dp、整张卡可点进个人资料；
        // v6 起使用情况统计并入这张卡（图标-名称-数字横排一条）。
        ProfileHeaderCard(
            nickname = settings.nickname,
            profile = profile,
            settings = settings,
            totals = totals,
            onOpenProfile = onOpenProfile
        )

        GroupHeader(s("数据"))
        DataGroup(
            goalLabel = when (settings.goalMode) {
                "gain" -> s("增肌计划")
                "keep" -> s("保持计划")
                else -> s("减脂计划")
            },
            onOpenGoal = onOpenGoalCalorie,
            onOpenAchievements = { showAchievementDialog = true },
            unlockedCount = achievements.count { it.unlocked },
            totalCount = achievements.size
        )

        GroupHeader(s("自律管理"))
        GroupCard {
            SettingsRow(
                title = s("目标与打卡"),
                icon = Icons.Outlined.CheckCircle,
                tone = IconTones.Green,
                trailing = s("计时 / 历史"),
                onClick = onOpenSelfDiscipline
            )
            GroupDivider()
            SettingsRow(
                title = s("模块设置"),
                icon = Icons.Outlined.Tune,
                tone = IconTones.Gray,
                trailing = s("隐私 / 提醒"),
                onClick = onOpenSelfDisciplineSettings
            )
        }

        // 训练中心改设置页同款就地展开下拉（2026-12-22 mulin 定）：
        // 点「训练中心」在原地展开 8 个入口，再点收起，不跳二级页；
        // 入口列表与训练中心页共用 TrainingCenterEntries 一份。
        GroupHeader(s("训练管理"))
        GroupCard {
            Column(Modifier.animateContentSize(tween(200))) {
                SettingsRow(
                    title = s("训练中心"),
                    icon = Icons.Outlined.FitnessCenter,
                    tone = IconTones.Orange,
                    trailing = s(if (trainingExpanded) "收起" else "展开"),
                    onClick = { trainingExpanded = !trainingExpanded }
                )
                if (trainingExpanded) {
                    com.qingji.app.ui.screen.training.TrainingCenterEntries(
                        onOpenTrainingHistory = onOpenTrainingHistory,
                        onStartTraining = onStartTraining,
                        onOpenTrainingPlan = onOpenTrainingPlan,
                        onOpenExerciseLibrary = onOpenExerciseLibrary,
                        onOpenAerobicLibrary = onOpenAerobicLibrary,
                        onOpenFavorites = onOpenExerciseFavorites,
                        onOpenCustomExerciseManage = onOpenCustomExerciseManage,
                        onOpenPersonalBest = onOpenPersonalBest
                    )
                }
            }
        }

        // 生理周期是健康记录不是计算器：从工具页挪到健康组，
        // 工具页只留四个计算器；设置 → 饮食与健康另有路标行可达。
        GroupHeader(s("健康"))
        GroupCard {
            SettingsRow(
                title = s("生理周期"),
                icon = Icons.Outlined.CalendarMonth,
                tone = IconTones.Pink,
                subtitle = s("经期记录、预测与周期分析，只存本机"),
                onClick = onOpenCycle
            )
        }

        GroupHeader(s("工具"))
        GroupCard {
            SettingsRow(
                title = s("工具"),
                icon = Icons.Outlined.Calculate,
                tone = IconTones.Gray,
                trailing = s("卡路里换算"),
                onClick = onOpenTools
            )
        }

        // 使用情况已并入顶部资料卡（v6）；调用统计卡仍放整页最下方：
        // 平时不挡视线，想看 AI 调用次数往下滑到底即可。
        // v7：补回 12dp 间距——删使用情况分组时把它一起删了，
        // 导致训练管理和调用统计两张卡叠在一起（主人反馈）。
        Spacer(Modifier.height(12.dp))
        UsageCard(totalAi = totals["ai"] ?: 0, monthAi = monthAi, tokenTotals = tokenTotals)

        // v9：悬浮底栏会盖住页面最后一段内容（调用统计正好在页尾）。
        // 悬浮模式让滚动尾部多让出 Dock 高度（60+底悬10+手势条24+间距12）。
        Spacer(Modifier.height(if (settings.floatingBottomBar) com.qingji.app.ui.theme.Dimens.BottomSafeSpace else 24.dp))
    }


    if (showAchievementDialog) {
        AchievementDialog(
            achievements = achievements,
            streakInfo = streakInfo,
            onDismiss = { showAchievementDialog = false }
        )
    }
}

/** v1.0.7：头像 + 昵称（整块可点，进个人资料页）+ 性别年龄身高 + 加入天数。 */
@Composable
private fun ProfileHeaderCard(
    nickname: String,
    profile: UserProfile?,
    settings: QingJiSettings,
    /** v6：使用情况统计并入资料卡（8 项，图标-名称-数字横排一条）。 */
    totals: Map<String, Int>,
    onOpenProfile: () -> Unit
) {
    val genderText = if (profile?.gender == "female") s("女") else s("男")
    val age = profile?.birthday?.let { Period.between(it, AppClock.today()).years } ?: 0
    val height = profile?.heightCm?.toInt() ?: 0
    val joinedDays = profile?.let {
        val created = LocalDate.ofEpochDay(it.createdAt / 86_400_000L)
        (AppClock.today().toEpochDay() - created.toEpochDay()).toInt() + 1
    } ?: 1

    // 统一工单：头像缩小到 58dp、横向布局、昵称做主信息、整张卡可点、右侧统一箭头
    GroupCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onOpenProfile() }
                .padding(horizontal = Dimens.CardPadding, vertical = Dimens.CardPadding),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .clip(CircleShape)
                    .background(QingJiGreenLight)
                    .border(1.dp, QingJiGreen.copy(alpha = 0.25f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (settings.avatarPath.isNotBlank() && File(settings.avatarPath).exists()) {
                    AsyncImage(
                        model = File(settings.avatarPath),
                        contentDescription = s("头像"),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(58.dp)
                            .clip(CircleShape)
                    )
                } else {
                    Text(
                        text = settings.nickname.take(1),
                        fontSize = 22.sp,
                        color = QingJiGreen,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp)
            ) {
                Text(
                    text = nickname,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "$genderText · ${if (age > 0) "$age" + s("岁") else s("未填生日")} · " +
                        "${if (height > 0) "${height}cm" else s("未填身高")}",
                    fontSize = 12.sp,
                    color = TextSecondary
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = s("加入轻记 ") + (joinedDays) + s(" 天"),
                    fontSize = 11.sp,
                    color = TextSecondary
                )
            }

            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = TextSecondary.copy(alpha = 0.55f),
                modifier = Modifier.size(20.dp)
            )
        }

        // v6：使用情况并入资料卡（主人指定）——图标-名称-数字横排一条、两列四排。
        // v8：去掉分割线（主人反馈）；底部补 14dp——最后一排格子原先贴着卡片
        // 圆角被裁（主人反馈「看着异常」）。
        Spacer(Modifier.height(12.dp))
        UsageSectionCard(
            totals = totals,
            modifier = Modifier.padding(horizontal = Dimens.CardPadding)
        )
        Spacer(Modifier.height(Dimens.CardPadding))
    }
}

/**
 * 使用情况：图标 - 文字说明 - 数字 横排一条，两列四排。
 * v6 并入头像资料卡：不再自带 GroupCard 底板；顺序、数据来源、统计口径一条没动。
 */
@Composable
private fun UsageSectionCard(
    totals: Map<String, Int>,
    modifier: Modifier = Modifier
) {
    val items = listOf(
        StatCell(s("图像识别"), (totals["image"] ?: 0).toString(), Icons.Outlined.PhotoCamera, IconTones.Blue),
        StatCell(s("文字识别"), (totals["text"] ?: 0).toString(), Icons.Outlined.Description, IconTones.Teal),
        StatCell(s("语音识别"), (totals["voice"] ?: 0).toString(), Icons.Outlined.Mic, IconTones.Purple),
        StatCell(s("条码"), (totals["barcode"] ?: 0).toString(), Icons.Outlined.QrCode, IconTones.Gray),
        StatCell(s("AI 分析"), (totals["ai"] ?: 0).toString(), Icons.Outlined.AutoAwesome, IconTones.Teal),
        StatCell(s("日记"), (totals["diary"] ?: 0).toString(), Icons.AutoMirrored.Outlined.MenuBook, IconTones.Green),
        StatCell(s("体型图"), (totals["body"] ?: 0).toString(), Icons.Outlined.AccessibilityNew, IconTones.Pink),
        StatCell(s("体重"), (totals["weight"] ?: 0).toString(), Icons.Outlined.MonitorWeight, IconTones.Orange)
    )
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // v7：按主人参考图排版——卡内「使用情况」标题 + 两列浅灰圆角格子，
        // 每格「图标 + 名称」在左、数字贴右；图标沿用本 app 自己的一套。
        Text(
            text = s("使用情况"),
            fontSize = TextSizes.SectionTitle,
            fontWeight = FontWeight.SemiBold,
            color = TextPrimary
        )
        items.chunked(2).forEach { rowItems ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rowItems.forEach { cell ->
                    UsageMiniRow(cell = cell, modifier = Modifier.weight(1f))
                }
                // 末行只有一项时补一个空位，保持两列对齐
                if (rowItems.size < 2) Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

/** 单格：玻璃灰圆角底（跟卡片透明度），图标 + 名称在左、数字贴右。 */
@Composable
private fun UsageMiniRow(cell: StatCell, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(Dimens.ItemCorner))
            // 灰块跟卡片透明度/全局毛玻璃走：旧版写死不透明 PageBackground，
            // 设了背景图或调卡片透明度时这八格还是实心灰块，和整页玻璃不一致。
            .background(SurfaceVariant)
            .border(1.dp, DividerColor.copy(alpha = 0.55f), RoundedCornerShape(Dimens.ItemCorner))
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = cell.icon,
            contentDescription = null,
            tint = cell.tone.icon,
            modifier = Modifier.size(14.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = cell.label,
            fontSize = 11.sp,
            color = TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = cell.value,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextPrimary
        )
    }
}

/**
 * 调用统计：v8 改成和其他分组一致的行式布局，去掉「本月 X 次」徽章。
 * token 读 ai_token_usage 真实聚合（管家对话 + 识别/修正/分析，只含
 * 服务商返回过 usage 的调用）；此前两行写死「—」，有数据也看不见。
 * 花费没有价格表就不估金额——各模型单价不同且会变，写死价格算出的
 * 钱数是假精确，如实说未设价格、以服务商账单为准。
 */
@Composable
private fun UsageCard(
    totalAi: Int,
    monthAi: Int,
    tokenTotals: com.qingji.app.data.local.ai.AiTokenUsageTotals
) {
    GroupCard {
        SettingsRow(
            title = s("累计 AI 调用"),
            icon = Icons.Outlined.AutoAwesome,
            tone = IconTones.Teal,
            trailing = "" + (totalAi) + s(" 次"),
            showArrow = false,
            onClick = {}
        )
        GroupDivider()
        SettingsRow(
            title = s("消耗 token"),
            icon = Icons.Outlined.Description,
            tone = IconTones.Blue,
            subtitle = if (tokenTotals.hasData) {
                s("输入 ") + formatTokenCount(tokenTotals.inputTokens ?: 0L) +
                    s(" · 输出 ") + formatTokenCount(tokenTotals.outputTokens ?: 0L) +
                    s("（仅统计服务商返回的用量）")
            } else {
                s("旧调用未记录、无法回补，新调用起累计")
            },
            trailing = if (tokenTotals.hasData) {
                formatTokenCount(tokenTotals.totalTokens)
            } else {
                s("暂无记录")
            },
            showArrow = false,
            onClick = {}
        )
        GroupDivider()
        SettingsRow(
            title = s("估算花费"),
            icon = Icons.Outlined.Payments,
            tone = IconTones.Orange,
            subtitle = s("未设模型价格，以服务商账单为准"),
            trailing = s("未设价格"),
            showArrow = false,
            onClick = {}
        )
    }
}

/** token 数千分位展示（1234567 → 1,234,567），不缩写成万以免对不上账单。 */
private fun formatTokenCount(value: Long): String =
    java.text.NumberFormat.getIntegerInstance(java.util.Locale.US).format(value)

/** 数据：目标 + 成就两个入口。 */
@Composable
private fun DataGroup(
    goalLabel: String,
    onOpenGoal: () -> Unit,
    onOpenAchievements: () -> Unit,
    unlockedCount: Int,
    totalCount: Int
) {
    GroupCard {
        SettingsRow(
            title = s("目标与热量"),
            icon = Icons.Outlined.Flag,
            tone = IconTones.Orange,
            trailing = goalLabel,
            onClick = onOpenGoal
        )
        GroupDivider()
        SettingsRow(
            title = s("我的成就"),
            icon = Icons.Outlined.EmojiEvents,
            tone = IconTones.Purple,
            trailing = if (totalCount > 0) "$unlockedCount/$totalCount" else "",
            onClick = onOpenAchievements
        )
    }
}

// ============================================================
// 成就弹窗
// ============================================================
@Composable
private fun AchievementDialog(
    achievements: List<Achievement>,
    streakInfo: com.qingji.app.domain.StreakInfo,
    onDismiss: () -> Unit
) {
    val unlocked = achievements.count { it.unlocked }

    com.qingji.app.ui.components.AppBottomSheet(
        title = s("我的成就（") + (unlocked) + "/" + (achievements.size) + "）",
        // 成就列表可能超屏：限高滚动，不撑满也不藏下半截
        scrollableContent = true,
        onDismiss = onDismiss
    ) {
        Column {
                // 历史最长连续：和首页当前连续同一口径（饮食或体重任一有记，
                // 补记接回、删记录断开）。当前连续首页胶囊已有，这里不重复展示。
                Text(
                    text = s("历史最长连续 ") + streakInfo.max + s(" 天"),
                    fontSize = 12.sp,
                    color = TextSecondary,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
                if (achievements.isEmpty()) {
                    Text(s("还在算…记一笔就会有了"), fontSize = 13.sp, color = TextSecondary)
                }
                achievements.forEach { item ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (item.unlocked) Icons.Filled.Star else Icons.Outlined.RadioButtonUnchecked,
                                contentDescription = null,
                                tint = if (item.unlocked) Color(0xFFF5A623) else TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = s(item.title),
                                fontSize = 14.sp,
                                fontWeight = if (item.unlocked) {
                                    FontWeight.SemiBold
                                } else {
                                    FontWeight.Normal
                                },
                                color = if (item.unlocked) TextPrimary else TextSecondary,
                                modifier = Modifier.padding(start = 6.dp)
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = item.progressText,
                                fontSize = 11.sp,
                                color = if (item.unlocked) QingJiGreen else TextSecondary
                            )
                        }
                        Text(
                            text = s(item.desc),
                            fontSize = 11.sp,
                            color = TextSecondary,
                            modifier = Modifier.padding(start = 20.dp, top = 2.dp)
                        )
                        Spacer(Modifier.height(4.dp))
                        ThinProgressBar(
                            progress = item.progress,
                            barHeight = 4.dp,
                            modifier = Modifier.padding(start = 20.dp)
                        )
                    }
                }
        }
    }
}

/** 把用户选的头像压缩后存进 App 私有目录（长边 512），返回文件路径。 */
suspend fun copyAvatarToPrivate(context: Context, uri: Uri): String? =
    com.qingji.app.data.remote.ImageRecorder.saveCompressed(
        context, uri, "images", "avatar_", 512, 80
    )
