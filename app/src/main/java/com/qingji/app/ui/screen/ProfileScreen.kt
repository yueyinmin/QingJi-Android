package com.qingji.app.ui.screen

import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qingji.app.data.local.entity.UserProfile
import com.qingji.app.data.prefs.SettingsKeys
import com.qingji.app.data.prefs.SettingsStore
import com.qingji.app.domain.NutritionCalculator
import com.qingji.app.domain.ProfileInputRules
import com.qingji.app.ui.components.HintBox
import com.qingji.app.ui.components.LabeledTextField
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.components.PrimaryButton
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.theme.DividerColor
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.viewmodel.ProfileViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import com.qingji.app.ui.components.ChoiceRow
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.i18n.sNow

/**
 * ============================================================
 * 个人资料（M1）
 * ------------------------------------------------------------
 * 这里只管基本信息（头像/昵称/性别/生日/身高/起始体重）。
 * 目标体重、模式、活动量、热量算法、饮水等 2026-12-20 入口
 * 整理后只在「目标与热量」统一页改，本页目标卡只是路标；
 * 保存基本信息时原样保留目标字段并按新身高/体重重算预算，
 * 不冲掉统一页定的自定义热量等设置。
 *
 * 计算结果只是自用估算，不是医疗建议；界面上也写明了这一点。
 * ============================================================
 */
@Composable
fun ProfileScreen(
    onBack: () -> Unit,
    /** 目标与热量统一页：原「目标」卡改路标，目标相关只在那一页改 */
    onOpenGoalCalorie: () -> Unit = {},
    vm: ProfileViewModel = viewModel()
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val saved by vm.profile.collectAsState()
    // TASK-05：统一从 LocalAppSettings 取，不再单独订阅 SettingsStore。
    val settings = com.qingji.app.ui.LocalAppSettings.current

    // 头像选择：系统相册选一张，拷进 App 私有目录，只存路径
    //（copyAvatarToPrivate 与「我的」页共用，放在 MineScreen.kt，同包可直接调）
    val pickAvatar = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val path = copyAvatarToPrivate(context, uri)
                if (path != null) {
                    SettingsStore.set(context, SettingsKeys.AVATAR_PATH, path)
                }
            }
        }
    }
    var showNicknameSheet by remember { mutableStateOf(false) }
    var showBirthdayPicker by remember { mutableStateOf(false) }

    var gender by remember { mutableStateOf("male") }
    var birthday by remember { mutableStateOf("") }
    var height by remember { mutableStateOf("") }
    var startWeight by remember { mutableStateOf("") }
    var activityLevel by remember { mutableStateOf(2) }
    var mode by remember { mutableStateOf(NutritionCalculator.MODE_LOSE) }
    // 目标时长计划：是否启用 / 时长数值 / 单位（week·month），初值从设置读
    var planEnabled by remember { mutableStateOf(false) }
    var planValueText by remember { mutableStateOf("3") }
    var planUnit by remember { mutableStateOf(NutritionCalculator.PLAN_UNIT_MONTH) }
    var errorText by remember { mutableStateOf("") }
    var loaded by remember { mutableStateOf(false) }

    LaunchedEffect(saved) {
        if (!loaded && saved != null) {
            val p = saved!!
            gender = p.gender
            birthday = p.birthday?.toString().orEmpty()
            height = p.heightCm.toString()
            // 档案存公斤，界面按全局重量单位显示；保存时再换回公斤
            startWeight = com.qingji.app.domain.WeightUnit.format(p.startWeight, settings.unit)
            activityLevel = p.activityLevel
            loaded = true
        }
    }

    // 目标模式的初值跟着设置走。
    // 以前这里写死 MODE_LOSE：引导里明明选了「增肌」，进这个页面却显示「减重」，
    // 用户不改直接点保存，就会把引导选的目标又覆盖回减重，热量预算也跟着变了。
    LaunchedEffect(Unit) {
        val storedSettings = SettingsStore.observe(context).first()
        mode = ProfileInputRules.normalizeMode(storedSettings.goalMode)
        if (storedSettings.goalPlanValue > 0) {
            planEnabled = true
            planValueText = storedSettings.goalPlanValue.toString()
            planUnit = storedSettings.goalPlanUnit
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ScreenBackground)
    ) {
        PageTopBar(title = s("个人资料"), onBack = onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .qingJiVerticalScrollWithEdgeFade()
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(14.dp))

            // v1.0.7：头像 / 昵称并入个人资料，放在整页最上面两项
            SectionCard {
                ProfileMenuRow(
                    title = s("更换头像"),
                    value = if (settings.avatarPath.isNotBlank()) s("已设置") else s("未设置"),
                    onClick = { pickAvatar.launch("image/*") }
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(DividerColor)
                )
                ProfileMenuRow(
                    title = s("昵称"),
                    value = settings.nickname,
                    onClick = { showNicknameSheet = true }
                )
            }

            Spacer(Modifier.height(12.dp))

            SectionCard {
                Text(text = s("基本信息"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Spacer(Modifier.height(12.dp))

                Text(text = s("性别"), fontSize = 13.sp, color = TextSecondary)
                Spacer(Modifier.height(6.dp))
                ChoiceRow(
                    options = listOf(s("男") to "male", s("女") to "female"),
                    selected = gender,
                    onSelect = { gender = it }
                )

                Spacer(Modifier.height(12.dp))
                // 生日改宽年份滚轮选择器（v1.5.9 P2）：不再手打格式，
                // 点行打开、能改能清；已存旧值原样回填（BirthdayRules）。
                Text(text = s("生日"), fontSize = 13.sp, color = TextSecondary)
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(PageBackground)
                        .clickable { showBirthdayPicker = true }
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = parseBirthday(birthday)?.toString() ?: s("未设置"),
                        fontSize = 14.sp,
                        color = if (birthday.isBlank()) TextSecondary else TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    if (birthday.isNotBlank()) {
                        Text(
                            text = s("清除"),
                            fontSize = 13.sp,
                            color = TextSecondary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { birthday = "" }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = s("选择生日"),
                        tint = TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(Modifier.height(12.dp))
                LabeledTextField(
                    label = s("身高（cm）"),
                    value = height,
                    onValueChange = { height = it },
                    hint = "175",
                    decimalOnly = true
                )
                Spacer(Modifier.height(12.dp))
                LabeledTextField(
                    label = s("起始体重（") + com.qingji.app.domain.WeightUnit.symbol(settings.unit) + "）",
                    value = startWeight,
                    onValueChange = { startWeight = it },
                    decimalOnly = true
                )
            }

            Spacer(Modifier.height(12.dp))

            // 目标与热量路标：只展示当前值，点进去在统一页改，
            // 本页不再有第二处能改同一批数（2026-12-20 入口整理）。
            SectionCard {
                ProfileMenuRow(
                    title = s("目标与热量"),
                    value = buildString {
                        val p = saved
                        if (p != null && p.dailyKcalGoal > 0) {
                            append(p.dailyKcalGoal).append(s(" 千卡"))
                        }
                        if (p != null && p.targetWeight > 0) {
                            if (isNotEmpty()) append(" · ")
                            append(s("目标 "))
                            append(
                                com.qingji.app.domain.WeightUnit.formatWithSymbol(
                                    p.targetWeight, settings.unit
                                )
                            )
                        }
                    },
                    onClick = onOpenGoalCalorie
                )
                Text(
                    text = s("目标体重、热量算法、饮水、营养素和运动补偿都在这一页改"),
                    fontSize = 11.sp,
                    color = TextSecondary
                )
            }

            Spacer(Modifier.height(12.dp))

            if (errorText.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                HintBox(text = errorText, isError = true)
            }

            Spacer(Modifier.height(14.dp))

            PrimaryButton(
                text = s("保存"),
                onClick = {
                    val parsedBirthday = parseBirthday(birthday)
                    // 校验统一走 ProfileInputRules：和首次引导同一套范围、同一套文案。
                    // 目标体重在「保持」模式下允许留空，留空就按当前体重算。
                    val h = ProfileInputRules.parseHeight(height)
                    val sw = ProfileInputRules.parseWeight(
                        com.qingji.app.domain.WeightUnit.toKg(
                            startWeight.toDoubleOrNull() ?: 0.0, settings.unit
                        ).toString()
                    )
                    // 目标字段不在本页编辑：原样保留档案与设置里的值，
                    // 保存基本信息不能把统一页定的目标冲掉。
                    val planValue = planValueText.toIntOrNull() ?: 0
                    val planActive = planEnabled && mode != NutritionCalculator.MODE_KEEP
                    when {
                        birthday.isNotBlank() && parsedBirthday == null ->
                            errorText = sNow("生日格式不对，要写成 2000-01-01")
                        h == null ->
                            errorText = ProfileInputRules.heightError(height) ?: sNow("身高不对")
                        sw == null ->
                            errorText = ProfileInputRules.weightError(startWeight) ?: sNow("体重不对")
                        else -> {
                            errorText = ""
                            scope.launch {
                                val ok = vm.save(
                                    profile = UserProfile(
                                        id = 1,
                                        gender = gender,
                                        birthday = parsedBirthday,
                                        heightCm = h,
                                        startWeight = sw,
                                        targetWeight = saved?.targetWeight ?: sw,
                                        activityLevel = activityLevel,
                                        dailyKcalGoal = saved?.dailyKcalGoal ?: 0,
                                        proteinGoalG = saved?.proteinGoalG ?: 0,
                                        carbGoalG = saved?.carbGoalG ?: 0,
                                        fatGoalG = saved?.fatGoalG ?: 0,
                                        waterGoalMl = saved?.waterGoalMl ?: 2000,
                                        unit = settings.unit,
                                        // 不传会用「当前时间」当创建时间，导致「加入天数」每次保存都归 1
                                        createdAt = saved?.createdAt ?: System.currentTimeMillis()
                                    ),
                                    mode = mode,
                                    planValue = if (planActive) planValue else 0,
                                    planUnit = planUnit
                                )
                                if (ok) {
                                    Toast.makeText(context, sNow("已保存，首页目标已更新"), Toast.LENGTH_SHORT).show()
                                    onBack()
                                } else {
                                    // 保存失败已进可导出日志，这里只提示，不假装已保存
                                    errorText = sNow("保存失败，原设置没有改动。检查数值后重试")
                                }
                            }
                        }
                    }
                }
            )

            Spacer(Modifier.height(24.dp))
        }
    }

    if (showBirthdayPicker) {
        BirthdayPickerDialog(
            existing = parseBirthday(birthday),
            onDismiss = { showBirthdayPicker = false },
            onConfirm = { picked ->
                birthday = picked.toString()
                showBirthdayPicker = false
            },
            onClear = {
                birthday = ""
                showBirthdayPicker = false
            }
        )
    }

    // 昵称：点顶部第二行菜单弹出；留空随机生成「轻er~XXX」
    if (showNicknameSheet) {
        var nameInput by remember { mutableStateOf(settings.nickname) }
        com.qingji.app.ui.components.AppBottomSheet(
            title = s("改个称呼"),
            subtitle = s("留空就随机给你一个"),
            confirmText = s("保存"),
            onConfirm = {
                val finalName = nameInput.trim().ifBlank { "轻er~" + (100..999).random() }
                scope.launch {
                    SettingsStore.set(context, SettingsKeys.NICKNAME, finalName)
                }
                showNicknameSheet = false
            },
            onDismiss = { showNicknameSheet = false }
        ) {
            OutlinedTextField(
                value = nameInput,
                onValueChange = { nameInput = it },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("轻er~888", fontSize = 13.sp, color = TextSecondary) }
            )
        }
    }
}

/** 个人资料顶部的菜单行：左边标题，右边当前值 + 箭头。 */
@Composable
private fun ProfileMenuRow(title: String, value: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = s(title),
            fontSize = 14.sp,
            color = TextPrimary,
            modifier = Modifier.weight(1f)
        )
        Text(text = s(value), fontSize = 12.sp, color = TextSecondary)
        Spacer(Modifier.size(4.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = TextSecondary.copy(alpha = 0.55f),
            modifier = Modifier.size(18.dp)
        )
    }
}

/** 旧手打文本兼容解析，规则收 BirthdayRules（单测覆盖）。 */
private fun parseBirthday(text: String): LocalDate? =
    com.qingji.app.domain.BirthdayRules.parseLegacy(text)

/**
 * 生日宽年份滚轮（v1.5.9 P2）：复用 WheelDatePicker，范围 120 年前~今年；
 * 非法组合/未来日期确定置灰；「清除生日」与行内清除同义（保存时落 null）。
 */
@Composable
private fun BirthdayPickerDialog(
    existing: LocalDate?,
    onDismiss: () -> Unit,
    onConfirm: (LocalDate) -> Unit,
    onClear: () -> Unit
) {
    val today = com.qingji.app.domain.AppClock.today()
    val initial = com.qingji.app.domain.BirthdayRules.initialDate(existing, today)
    var year by remember { mutableStateOf(initial.year) }
    var month by remember { mutableStateOf(initial.monthValue) }
    var day by remember { mutableStateOf(initial.dayOfMonth) }
    val resolved = com.qingji.app.domain.BirthdayRules.resolve(year, month, day, today)
    com.qingji.app.ui.components.AppDialog(
        title = s("选择生日"),
        confirmText = s("确定"),
        confirmEnabled = resolved != null,
        onConfirm = { resolved?.let(onConfirm) },
        onDismiss = onDismiss
    ) {
        com.qingji.app.ui.components.WheelDatePicker(
            initialDate = initial,
            yearRange = com.qingji.app.domain.BirthdayRules.yearRange(today)
        ) { y, m, d -> year = y; month = m; day = d }
        if (existing != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = s("清除生日"),
                fontSize = 13.sp,
                color = TextSecondary,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onClear() }
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            )
        }
    }
}
