package com.qingji.app.ui.screen

import com.qingji.app.domain.AppClock
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import com.qingji.app.ui.theme.DividerColor
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.viewmodel.ProfileViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.Period
import com.qingji.app.ui.components.ChoiceRow
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.i18n.sNow

/**
 * ============================================================
 * 个人资料（M1）
 * ------------------------------------------------------------
 * 填完点保存，会自动按 Mifflin-St Jeor 公式算出：
 *   基础代谢 BMR → 每日总消耗 TDEE → 减重/维持/增重的热量预算
 *   → 蛋白 / 碳水 / 脂肪目标
 * 这些数字写回 user_profile，首页仪表盘立刻按新目标显示。
 *
 * 计算结果只是自用估算，不是医疗建议；界面上也写明了这一点。
 * ============================================================
 */
@Composable
fun ProfileScreen(
    onBack: () -> Unit,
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

    var gender by remember { mutableStateOf("male") }
    var birthday by remember { mutableStateOf("") }
    var height by remember { mutableStateOf("") }
    var startWeight by remember { mutableStateOf("") }
    var targetWeight by remember { mutableStateOf("") }
    var activityLevel by remember { mutableStateOf(2) }
    var waterGoal by remember { mutableStateOf("2000") }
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
            targetWeight = com.qingji.app.domain.WeightUnit.format(p.targetWeight, settings.unit)
            activityLevel = p.activityLevel
            waterGoal = p.waterGoalMl.toString()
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

    // 实时预览：不写库，纯粹算给使用者看，改一个数立刻变
    val age = parseBirthday(birthday)?.let { Period.between(it, AppClock.today()).years } ?: 25
    val startWeightKg = com.qingji.app.domain.WeightUnit.toKg(
        startWeight.toDoubleOrNull() ?: 0.0, settings.unit
    )
    val fixedPreview = NutritionCalculator.compute(
        gender = gender,
        age = age,
        heightCm = height.toDoubleOrNull() ?: 0.0,
        weightKg = startWeightKg,
        activityLevel = activityLevel,
        mode = mode
    )
    // 目标时长计划预览：从最近一次体重（没有才用起始体重）反推，与保存口径一致。
    // 输入不合法时 planPreview 为 null，预览回落固定预算，保存时再给校验提示。
    val latestWeightKg by vm.latestWeightKg.collectAsState()
    val planCurrentKg = latestWeightKg ?: startWeightKg
    val planTargetKg = com.qingji.app.domain.WeightUnit.toKg(
        targetWeight.toDoubleOrNull() ?: 0.0, settings.unit
    )
    val planPreview = if (planEnabled && mode != NutritionCalculator.MODE_KEEP) {
        NutritionCalculator.planDays(planValueText.toIntOrNull() ?: 0, planUnit)?.let { days ->
            NutritionCalculator.computePlan(
                gender = gender,
                age = age,
                heightCm = height.toDoubleOrNull() ?: 0.0,
                currentWeightKg = planCurrentKg,
                targetWeightKg = planTargetKg,
                planDays = days,
                activityLevel = activityLevel
            )
        }
    } else null
    val autoPreview = planPreview?.goal ?: fixedPreview
    // 自定义每日目标热量启用时预览就是最终预算，与保存口径一致；
    // 目标时长速度/预计达成仍按自动计划展示，进展页预计按自定义预算算。
    val preview = NutritionCalculator.applyCustomKcal(
        autoPreview, settings.customKcalGoal, planCurrentKg,
        height.toDoubleOrNull() ?: 0.0
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PageBackground)
    ) {
        PageTopBar(title = s("个人资料"), onBack = onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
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
                LabeledTextField(
                    label = s("生日（yyyy-MM-dd）"),
                    value = birthday,
                    onValueChange = { birthday = it },
                    hint = "2000-01-01"
                )
                Spacer(Modifier.height(12.dp))
                LabeledTextField(
                    label = s("身高（cm）"),
                    value = height,
                    onValueChange = { height = it },
                    hint = "175",
                    decimalOnly = true
                )
            }

            Spacer(Modifier.height(12.dp))

            SectionCard {
                Text(text = s("目标"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Spacer(Modifier.height(12.dp))
                LabeledTextField(
                    label = s("起始体重（") + com.qingji.app.domain.WeightUnit.symbol(settings.unit) + "）",
                    value = startWeight,
                    onValueChange = { startWeight = it },
                    decimalOnly = true
                )
                Spacer(Modifier.height(12.dp))
                LabeledTextField(
                    label = s("目标体重（") + com.qingji.app.domain.WeightUnit.symbol(settings.unit) + "）",
                    value = targetWeight,
                    onValueChange = { targetWeight = it },
                    decimalOnly = true
                )
                Spacer(Modifier.height(12.dp))
                Text(text = s("目标模式"), fontSize = 13.sp, color = TextSecondary)
                Spacer(Modifier.height(6.dp))
                ChoiceRow(
                    options = listOf(
                        // 三处入口（引导 / 这里 / 我的目标弹窗）跟首页顶栏用同一套叫法：
                        // 减脂 / 保持 / 增肌。以前这里写减重、维持、增重，同一个状态三种说法。
                        s("减脂") to NutritionCalculator.MODE_LOSE,
                        s("保持") to NutritionCalculator.MODE_KEEP,
                        s("增肌") to NutritionCalculator.MODE_GAIN
                    ),
                    selected = mode,
                    onSelect = { mode = it }
                )
                Spacer(Modifier.height(12.dp))
                Text(text = s("热量预算算法"), fontSize = 13.sp, color = TextSecondary)
                Spacer(Modifier.height(6.dp))
                ChoiceRow(
                    options = listOf(
                        s("固定缺口/盈余") to "fixed",
                        s("按目标时长") to "plan"
                    ),
                    selected = if (planEnabled) "plan" else "fixed",
                    onSelect = { planEnabled = it == "plan" }
                )
                if (planEnabled) {
                    Spacer(Modifier.height(12.dp))
                    if (mode == NutritionCalculator.MODE_KEEP) {
                        Text(
                            text = s("保持模式不启用目标时长计划，保存后按固定预算计算"),
                            fontSize = 12.sp,
                            color = TextSecondary
                        )
                    } else {
                        Text(text = s("计划时长"), fontSize = 13.sp, color = TextSecondary)
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            LabeledTextField(
                                label = "",
                                value = planValueText,
                                onValueChange = { planValueText = it },
                                hint = "3",
                                numberOnly = true,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.size(8.dp))
                            ChoiceRow(
                                options = listOf(
                                    s("周") to NutritionCalculator.PLAN_UNIT_WEEK,
                                    s("个月") to NutritionCalculator.PLAN_UNIT_MONTH
                                ),
                                selected = planUnit,
                                onSelect = { planUnit = it },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = s("按目标体重与时长反推每日预算；太激进时会钳到安全边界，并给出实际可达速度"),
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                LabeledTextField(
                    label = s("每日饮水目标（ml）"),
                    value = waterGoal,
                    onValueChange = { waterGoal = it },
                    numberOnly = true
                )
            }

            Spacer(Modifier.height(12.dp))

            SectionCard {
                Text(text = s("活动量"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Spacer(Modifier.height(10.dp))
                (1..4).forEach { level ->
                    val selected = level == activityLevel
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) com.qingji.app.ui.theme.QingJiGreenLight else Color.Transparent)
                            .clickable { activityLevel = level }
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = s(NutritionCalculator.activityLabel(level)),
                            fontSize = 13.sp,
                            color = if (selected) com.qingji.app.ui.theme.QingJiGreenDark else TextSecondary
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }

            Spacer(Modifier.height(12.dp))

            SectionCard {
                Text(text = s("按公式自动算出的每日目标"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Spacer(Modifier.height(10.dp))
                PreviewRow(s("基础代谢 BMR"), "" + (preview.bmr) + s(" 千卡"))
                PreviewRow(s("每日总消耗 TDEE"), "" + (preview.tdee) + s(" 千卡"))
                PreviewRow(
                    if (settings.customKcalGoal > 0) s("热量预算（自定义）") else s("热量预算"),
                    "" + (preview.kcal) + s(" 千卡")
                )
                if (settings.customKcalGoal > 0) {
                    Text(
                        text = s("自动计算是 ") + autoPreview.kcal +
                            s(" 千卡，你在设置里定了自定义值，保存资料不会冲掉它；想改去设置 → 饮食与健康 → 每日目标热量。"),
                        fontSize = 11.sp, color = TextSecondary
                    )
                    Spacer(Modifier.height(4.dp))
                }
                PreviewRow(s("蛋白 / 碳水 / 脂肪"), "${preview.proteinG} / ${preview.carbG} / ${preview.fatG} g")
                if (planPreview != null) {
                    PreviewRow(
                        s("按当前体重计算"),
                        com.qingji.app.domain.WeightUnit.formatWithSymbol(planCurrentKg, settings.unit)
                    )
                    PreviewRow(s("目标速度"), planSpeedText(planPreview.targetKgPerWeek, settings.unit))
                    PreviewRow(s("实际可达速度"), planSpeedText(planPreview.achievableKgPerWeek, settings.unit))
                    PreviewRow(
                        s("预计达成"),
                        when {
                            planPreview.estimatedDays == null -> s("按当前预算达不到")
                            planPreview.estimatedDays == 0 -> s("已达成目标")
                            else -> s("约 ") + planPreview.estimatedWeeks + s(" 周（") +
                                AppClock.today().plusDays(planPreview.estimatedDays.toLong()) + s("）")
                        }
                    )
                    if (planPreview.clamped) {
                        Spacer(Modifier.height(8.dp))
                        HintBox(
                            text = s("这个速度太激进了：预算已钳到安全边界，不会硬给撞穿下限或上限的吃法；延长期限可以更接近目标速度")
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = s("自用估算，不是医疗建议；身体不适请找医生。"),
                    fontSize = 11.sp,
                    color = TextSecondary
                )
            }

            if (errorText.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                HintBox(text = errorText, isError = true)
            }

            Spacer(Modifier.height(14.dp))

            PrimaryButton(
                text = s("保存并把目标应用到首页"),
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
                    val tw = ProfileInputRules.parseTargetWeight(
                        mode, sw,
                        if (targetWeight.isBlank()) "" else com.qingji.app.domain.WeightUnit.toKg(
                            targetWeight.toDoubleOrNull() ?: 0.0, settings.unit
                        ).toString()
                    )
                    // 目标时长计划的校验（输入校验不算故障，不进错误日志）：
                    // 时长范围 + 目标方向必须和模式一致（从当前体重算，不从起始体重）。
                    val planValue = planValueText.toIntOrNull() ?: 0
                    val planActive = planEnabled && mode != NutritionCalculator.MODE_KEEP
                    val planDaysValid = !planActive ||
                        NutritionCalculator.planDays(planValue, planUnit) != null
                    val planDirectionError = if (planActive && tw != null) {
                        when (mode) {
                            NutritionCalculator.MODE_LOSE ->
                                if (tw >= planCurrentKg) sNow("减脂模式下，目标体重要比现在轻一点") else null
                            NutritionCalculator.MODE_GAIN ->
                                if (tw <= planCurrentKg) sNow("增肌模式下，目标体重要比现在重一点") else null
                            else -> null
                        }
                    } else null
                    when {
                        birthday.isNotBlank() && parsedBirthday == null ->
                            errorText = sNow("生日格式不对，要写成 2000-01-01")
                        h == null ->
                            errorText = ProfileInputRules.heightError(height) ?: sNow("身高不对")
                        sw == null ->
                            errorText = ProfileInputRules.weightError(startWeight) ?: sNow("体重不对")
                        tw == null ->
                            errorText = ProfileInputRules.targetWeightError(mode, sw, targetWeight)
                                ?: sNow("目标体重不对")
                        !planDaysValid ->
                            errorText = sNow("计划时长请填 1~104 周或 1~24 个月")
                        planDirectionError != null ->
                            errorText = planDirectionError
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
                                        targetWeight = tw,
                                        activityLevel = activityLevel,
                                        dailyKcalGoal = saved?.dailyKcalGoal ?: 0,
                                        proteinGoalG = saved?.proteinGoalG ?: 0,
                                        carbGoalG = saved?.carbGoalG ?: 0,
                                        fatGoalG = saved?.fatGoalG ?: 0,
                                        waterGoalMl = waterGoal.toIntOrNull()?.coerceIn(200, 8000) ?: 2000,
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
                                    errorText = sNow("保存失败，已记录日志，可在设置里导出")
                                }
                            }
                        }
                    }
                }
            )

            Spacer(Modifier.height(24.dp))
        }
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

/** 把 "2000-01-01" 解析成日期；填错就返回 null，绝不抛异常崩页面。 */
private fun parseBirthday(text: String): LocalDate? = try {
    if (text.isBlank()) null else LocalDate.parse(text.trim())
} catch (e: Exception) {
    null
}

/** 一行两列/三列的小选择按钮。 */

@Composable
private fun PreviewRow(label: String, value: String) {
    // 大字版：标签与数值左右对排会互相挤断，特大字改上下堆叠
    if (com.qingji.app.ui.components.isHugeFont()) {
        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Text(text = s(label), fontSize = 13.sp, color = TextSecondary)
            Text(text = value, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TextPrimary)
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = s(label), fontSize = 13.sp, color = TextSecondary,
                modifier = Modifier.weight(1f).padding(end = 12.dp))
            Text(text = value, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TextPrimary,
                textAlign = androidx.compose.ui.text.style.TextAlign.End)
        }
    }
}

/** 计划速度文案：减/增 + 数值（按全局重量单位）+ 单位/周。 */
@Composable
private fun planSpeedText(kgPerWeek: Double, unit: String): String {
    val direction = when {
        kgPerWeek < -0.005 -> s("减 ")
        kgPerWeek > 0.005 -> s("增 ")
        else -> ""
    }
    return direction +
        com.qingji.app.domain.WeightUnit.format(kotlin.math.abs(kgPerWeek), unit, 2) +
        " " + s(com.qingji.app.domain.WeightUnit.symbol(unit)) + s("/周")
}
