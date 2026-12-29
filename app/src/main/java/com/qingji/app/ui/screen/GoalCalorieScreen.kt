package com.qingji.app.ui.screen

import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qingji.app.data.prefs.SettingsStore
import com.qingji.app.domain.AdaptiveTdeeCalculator
import com.qingji.app.domain.AppClock
import com.qingji.app.domain.GoalCalorieRules
import com.qingji.app.domain.NutritionCalculator
import com.qingji.app.domain.ProfileInputRules
import com.qingji.app.domain.WeightUnit
import com.qingji.app.ui.components.AppDialog
import com.qingji.app.ui.components.ChoiceRow
import com.qingji.app.ui.components.HintBox
import com.qingji.app.ui.components.LabeledTextField
import com.qingji.app.ui.components.NumericKeypadInput
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.components.PrimaryButton
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.i18n.sNow
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.viewmodel.ProfileViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Period

/**
 * ============================================================
 * 目标与热量（2026-12-20 入口整理批次 1，mulin 批准中档）
 * ------------------------------------------------------------
 * 「每天吃多少」以前散在三处各改一半：我的目标弹窗没有计划
 * 时长、个人资料目标卡改不了自定义热量、设置里自定义/营养素/
 * 补偿/饮水四行又和预算公式拆开。现在只留这一页收拢全部：
 * 目标体重、模式、活动量、算法（固定/按目标时长/自定义）、
 * 计划时长、自定义热量、饮水目标、营养素分配、运动消耗补偿。
 * 我的目标、设置饮食与健康、个人资料目标卡都只是路标跳这里。
 * 预览实时算且含补偿（预算 + 运动消耗×比例，与首页剩余同
 * 公式）；保存走 ProfileViewModel.saveGoalCalorie 一条写入，
 * 存储与数据模型不动。
 * ============================================================
 */
@Composable
fun GoalCalorieScreen(
    onBack: () -> Unit,
    vm: ProfileViewModel = viewModel()
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val saved by vm.profile.collectAsState()
    val latestWeightKg by vm.latestWeightKg.collectAsState()

    var profileLoaded by remember { mutableStateOf(false) }
    var settingsLoaded by remember { mutableStateOf(false) }
    val loaded = profileLoaded && settingsLoaded
    // 单位跟全局设置走（与个人资料页同一来源），不单独存一份
    val unit = com.qingji.app.ui.LocalAppSettings.current.unit
    var targetWeight by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(NutritionCalculator.MODE_LOSE) }
    var activityLevel by remember { mutableStateOf(2) }
    var algorithm by remember { mutableStateOf(GoalCalorieRules.ALGO_FIXED) }
    var planValueText by remember { mutableStateOf("3") }
    var planUnit by remember { mutableStateOf(NutritionCalculator.PLAN_UNIT_MONTH) }
    var customKcalText by remember { mutableStateOf("") }
    var waterGoal by remember { mutableStateOf("2000") }
    var proteinPct by remember { mutableStateOf("25") }
    var carbPct by remember { mutableStateOf("50") }
    var fatPct by remember { mutableStateOf("25") }
    var compensationPct by remember { mutableStateOf(50) }
    var adaptiveEnabled by remember { mutableStateOf(true) }
    // 每周目标速度（带符号 kg/周）；0 = 未设。选「按每周速度」时才生效
    var weeklyKg by remember { mutableStateOf(0.0) }
    var adaptiveResult by remember {
        mutableStateOf<AdaptiveTdeeCalculator.Result?>(null)
    }
    var errorText by remember { mutableStateOf("") }
    var showLowConfirm by remember { mutableStateOf(false) }

    // 初值一次性从档案 + 设置读全，读完才可编辑：
    // 没读完就让改，保存会把默认值写回去冲掉用户原来的设置。
    LaunchedEffect(Unit) {
        val stored = SettingsStore.observe(context).first()
        mode = ProfileInputRules.normalizeMode(stored.goalMode)
        algorithm = GoalCalorieRules.initialAlgorithm(
            stored.customKcalGoal, stored.goalPlanValue, mode,
            stored.weeklyTargetKgPerWeek
        )
        weeklyKg = stored.weeklyTargetKgPerWeek
        if (stored.goalPlanValue > 0) {
            planValueText = stored.goalPlanValue.toString()
            planUnit = stored.goalPlanUnit
        }
        if (stored.customKcalGoal > 0) customKcalText = stored.customKcalGoal.toString()
        // 饮水以设置为准（首页读设置），保存时双写同步档案
        waterGoal = stored.waterGoalMl.toString()
        proteinPct = stored.proteinPct.toString()
        carbPct = stored.carbPct.toString()
        fatPct = stored.fatPct.toString()
        compensationPct = stored.exerciseCompensationPct
        adaptiveEnabled = stored.adaptiveTdeeEnabled
        settingsLoaded = true
    }
    LaunchedEffect(saved) {
        val p = saved
        if (!profileLoaded && p != null) {
            targetWeight = WeightUnit.format(p.targetWeight, unit)
            activityLevel = p.activityLevel
            profileLoaded = true
        }
    }

    // ---- 实时预览（不写库）----
    val profile = saved
    val age = profile?.birthday?.let { Period.between(it, AppClock.today()).years } ?: 25
    val currentKg = latestWeightKg ?: profile?.startWeight?.takeIf { it > 0 } ?: 70.0
    val heightCm = profile?.heightCm ?: 170.0
    val targetKg = WeightUnit.toKg(targetWeight.toDoubleOrNull() ?: 0.0, unit)
    val fixedPreview = NutritionCalculator.compute(
        gender = profile?.gender ?: "male",
        age = age,
        heightCm = heightCm,
        weightKg = currentKg,
        activityLevel = activityLevel,
        mode = mode
    )
    // 自适应评估：公式 TDEE 变（活动量/体重变）就重算，依据天数随之刷新；
    // 评估只读记录不写库，保存时 ProfileViewModel 用同一服务再算一遍注入。
    LaunchedEffect(loaded, fixedPreview.tdee) {
        if (loaded) {
            val stored = SettingsStore.observe(context).first()
            adaptiveResult = runCatching {
                com.qingji.app.data.AdaptiveTdeeService.evaluate(
                    context, fixedPreview.tdee, stored
                )
            }.getOrNull()
        }
    }
    val adaptiveTdee = if (adaptiveEnabled &&
        algorithm != GoalCalorieRules.ALGO_CUSTOM
    ) adaptiveResult?.adaptiveTdeeKcal else null
    val planPreview = if (algorithm == GoalCalorieRules.ALGO_PLAN &&
        mode != NutritionCalculator.MODE_KEEP
    ) {
        NutritionCalculator.planDays(planValueText.toIntOrNull() ?: 0, planUnit)?.let { days ->
            NutritionCalculator.computePlan(
                gender = profile?.gender ?: "male",
                age = age,
                heightCm = heightCm,
                currentWeightKg = currentKg,
                targetWeightKg = targetKg,
                planDays = days,
                activityLevel = activityLevel,
                tdeeOverrideKcal = adaptiveTdee
            )
        }
    } else null
    val autoPreview = planPreview?.goal ?: NutritionCalculator.compute(
        gender = profile?.gender ?: "male",
        age = age,
        heightCm = heightCm,
        weightKg = currentKg,
        activityLevel = activityLevel,
        mode = mode,
        tdeeOverrideKcal = adaptiveTdee,
        weeklyTargetKgPerWeek = if (algorithm == GoalCalorieRules.ALGO_WEEKLY) {
            weeklyKg
        } else 0.0
    )
    // 每周速度预览的预计达成区间（给范围不给保证日期，同 EnergyCalculator 口径）
    val effectiveTdeePreview = adaptiveTdee ?: fixedPreview.tdee
    val weeklyAchievable = (autoPreview.kcal - effectiveTdeePreview) * 7.0 /
        NutritionCalculator.KCAL_PER_KG_BODY
    val weeklyEstimateRange = if (algorithm == GoalCalorieRules.ALGO_WEEKLY) {
        com.qingji.app.domain.EnergyCalculator.estimateDaysRange(
            currentKg, targetKg, weeklyAchievable
        )
    } else null
    val customKcal = customKcalText.toIntOrNull() ?: 0
    val budgetKcal = if (algorithm == GoalCalorieRules.ALGO_CUSTOM && customKcal > 0) {
        customKcal.coerceIn(NutritionCalculator.CUSTOM_KCAL_MIN, NutritionCalculator.CUSTOM_KCAL_MAX)
    } else autoPreview.kcal
    val pPct = proteinPct.toIntOrNull() ?: 0
    val cPct = carbPct.toIntOrNull() ?: 0
    val fPct = fatPct.toIntOrNull() ?: 0
    val macroValid = GoalCalorieRules.isMacroValid(pPct, cPct, fPct)
    val (proteinG, carbG, fatG) = GoalCalorieRules.macroGrams(budgetKcal, pPct, cPct, fPct)
    // 自适应已注入时补偿停用（反推消耗已含真实运动），预览与首页同口径
    val compensation = GoalCalorieRules.compensationPreview(
        budgetKcal, if (adaptiveTdee != null) 0 else compensationPct
    )
    val safetyFloor = NutritionCalculator.safetyFloorKcalInt(
        profile?.gender ?: "male", autoPreview.bmr
    )

    fun doSave() {
        val tw = ProfileInputRules.parseTargetWeight(
            mode, currentKg,
            if (targetWeight.isBlank()) "" else targetKg.toString()
        )
        val planValue = planValueText.toIntOrNull() ?: 0
        val planActive = algorithm == GoalCalorieRules.ALGO_PLAN &&
            mode != NutritionCalculator.MODE_KEEP
        val planDirectionError = if (planActive && tw != null) {
            when (mode) {
                NutritionCalculator.MODE_LOSE ->
                    if (tw >= currentKg) sNow("减脂模式下，目标体重要比现在轻一点") else null
                NutritionCalculator.MODE_GAIN ->
                    if (tw <= currentKg) sNow("增肌模式下，目标体重要比现在重一点") else null
                else -> null
            }
        } else null
        when {
            tw == null ->
                errorText = ProfileInputRules.targetWeightError(mode, currentKg, targetWeight)
                    ?: sNow("目标体重不对")
            planActive && NutritionCalculator.planDays(planValue, planUnit) == null ->
                errorText = sNow("计划时长请填 1~104 周或 1~24 个月")
            planDirectionError != null -> errorText = planDirectionError
            algorithm == GoalCalorieRules.ALGO_WEEKLY &&
                com.qingji.app.domain.EnergyCalculator
                    .sanitizeWeeklyTargetKg(mode, weeklyKg) == 0.0 ->
                errorText = sNow("先选一个每周速度，或者换回固定缺口")
            algorithm == GoalCalorieRules.ALGO_CUSTOM && customKcal <= 0 ->
                errorText = sNow("自定义热量填得不太对，检查一下数字")
            !macroValid ->
                errorText = sNow("营养素三项加起来要是 100%")
            algorithm == GoalCalorieRules.ALGO_CUSTOM && customKcal < safetyFloor &&
                !showLowConfirm -> showLowConfirm = true
            else -> {
                errorText = ""
                scope.launch {
                    val ok = vm.saveGoalCalorie(
                        targetWeightKg = tw,
                        mode = mode,
                        activityLevel = activityLevel,
                        algorithm = algorithm,
                        planValue = planValue,
                        planUnit = planUnit,
                        customKcal = customKcal,
                        waterGoalMl = waterGoal.toIntOrNull() ?: 2000,
                        proteinPct = pPct,
                        carbPct = cPct,
                        fatPct = fPct,
                        compensationPct = compensationPct,
                        adaptiveEnabled = adaptiveEnabled,
                        weeklyTargetKgPerWeek = weeklyKg
                    )
                    if (ok) {
                        Toast.makeText(
                            context, sNow("已保存，首页目标已更新"), Toast.LENGTH_SHORT
                        ).show()
                        onBack()
                    } else {
                        errorText = sNow("保存失败，原设置没有改动。检查数值后重试")
                    }
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ScreenBackground)
    ) {
        PageTopBar(title = s("目标与热量"), onBack = onBack)

        if (!loaded) {
            Text(
                text = s("正在读取你的目标…"),
                fontSize = 13.sp,
                color = TextSecondary,
                modifier = Modifier.padding(16.dp)
            )
            return@Column
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .qingJiVerticalScrollWithEdgeFade()
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(14.dp))

            SectionCard {
                Text(
                    text = s("目标"),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Spacer(Modifier.height(12.dp))
                LabeledTextField(
                    label = s("目标体重（") + WeightUnit.symbol(unit) + "）",
                    value = targetWeight,
                    onValueChange = { targetWeight = it },
                    decimalOnly = true
                )
                Spacer(Modifier.height(12.dp))
                Text(text = s("目标模式"), fontSize = 13.sp, color = TextSecondary)
                Spacer(Modifier.height(6.dp))
                ChoiceRow(
                    options = listOf(
                        s("减脂") to NutritionCalculator.MODE_LOSE,
                        s("保持") to NutritionCalculator.MODE_KEEP,
                        s("增肌") to NutritionCalculator.MODE_GAIN
                    ),
                    selected = mode,
                    onSelect = {
                        mode = it
                        // 速度方向与新模式对不上就给该模式的常用档，不留矛盾值
                        if (com.qingji.app.domain.EnergyCalculator
                                .sanitizeWeeklyTargetKg(it, weeklyKg) == 0.0
                        ) {
                            weeklyKg = when (it) {
                                NutritionCalculator.MODE_LOSE -> -0.5
                                NutritionCalculator.MODE_GAIN -> 0.25
                                else -> 0.0
                            }
                        }
                    }
                )
                Spacer(Modifier.height(12.dp))
                Text(text = s("活动量"), fontSize = 13.sp, color = TextSecondary)
                Spacer(Modifier.height(6.dp))
                (1..4).forEach { level ->
                    val selected = level == activityLevel
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) QingJiGreenLight else Color.Transparent)
                            .clickable { activityLevel = level }
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = s(NutritionCalculator.activityLabel(level)),
                            fontSize = 13.sp,
                            color = if (selected) QingJiGreenDark else TextSecondary
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }

            Spacer(Modifier.height(12.dp))

            SectionCard {
                Text(
                    text = s("热量预算算法"),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Spacer(Modifier.height(10.dp))
                ChoiceRow(
                    options = listOf(
                        s("固定缺口/盈余") to GoalCalorieRules.ALGO_FIXED,
                        s("按目标时长") to GoalCalorieRules.ALGO_PLAN,
                        s("按每周速度") to GoalCalorieRules.ALGO_WEEKLY,
                        s("自定义") to GoalCalorieRules.ALGO_CUSTOM
                    ),
                    selected = algorithm,
                    onSelect = { picked ->
                        algorithm = picked
                        // 切到自定义且还没填数：先给自动值，从自动值加减顺手
                        if (picked == GoalCalorieRules.ALGO_CUSTOM && customKcalText.isBlank()) {
                            customKcalText = autoPreview.kcal.toString()
                        }
                        // 第一次选每周速度没存过值：给常用档，保存前还能改
                        if (picked == GoalCalorieRules.ALGO_WEEKLY &&
                            com.qingji.app.domain.EnergyCalculator
                                .sanitizeWeeklyTargetKg(mode, weeklyKg) == 0.0
                        ) {
                            weeklyKg = when (mode) {
                                NutritionCalculator.MODE_LOSE -> -0.5
                                NutritionCalculator.MODE_GAIN -> 0.25
                                else -> 0.0
                            }
                        }
                    }
                )
                when (algorithm) {
                    GoalCalorieRules.ALGO_PLAN -> {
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
                                text = s("按目标体重与时长反推，太激进会钳到安全边界"),
                                fontSize = 11.sp,
                                color = TextSecondary
                            )
                        }
                    }
                    GoalCalorieRules.ALGO_WEEKLY -> {
                        Spacer(Modifier.height(12.dp))
                        if (mode == NutritionCalculator.MODE_KEEP) {
                            Text(
                                text = s("保持模式按总消耗算，不用设速度"),
                                fontSize = 12.sp,
                                color = TextSecondary
                            )
                        } else {
                            Text(
                                text = if (mode == NutritionCalculator.MODE_LOSE) {
                                    s("每周减多少")
                                } else s("每周增多少"),
                                fontSize = 13.sp,
                                color = TextSecondary
                            )
                            Spacer(Modifier.height(6.dp))
                            val magnitudes = if (mode == NutritionCalculator.MODE_LOSE) {
                                listOf(0.25, 0.5, 0.75, 1.0)
                            } else listOf(0.1, 0.25, 0.5)
                            ChoiceRow(
                                options = magnitudes.map { mag ->
                                    (WeightUnit.format(mag, unit, 2) + " " +
                                        s(WeightUnit.symbol(unit)) + s("/周")) to mag.toString()
                                },
                                selected = kotlin.math.abs(weeklyKg).toString(),
                                onSelect = { picked ->
                                    val mag = picked.toDoubleOrNull() ?: 0.5
                                    weeklyKg = if (mode == NutritionCalculator.MODE_LOSE) {
                                        -mag
                                    } else mag
                                }
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = s("每天") +
                                    (if (mode == NutritionCalculator.MODE_LOSE) {
                                        s("少吃约 ")
                                    } else s("多吃约 ")) +
                                    kotlin.math.abs(
                                        com.qingji.app.domain.EnergyCalculator
                                            .dailyDeltaKcal(weeklyKg)
                                    ).toInt() + s(" 千卡；太激进会钳到安全下限，预计达成只给范围不保证日期"),
                                fontSize = 11.sp,
                                color = TextSecondary,
                                lineHeight = 16.sp
                            )
                        }
                    }
                    GoalCalorieRules.ALGO_CUSTOM -> {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = s("自动计算 ") + autoPreview.kcal + s(" 千卡，可直接改"),
                            fontSize = 12.sp,
                            color = TextSecondary
                        )
                        Spacer(Modifier.height(8.dp))
                        NumericKeypadInput(
                            value = customKcalText,
                            onValueChange = { customKcalText = it },
                            unit = s("千卡"),
                            min = NutritionCalculator.CUSTOM_KCAL_MIN.toDouble(),
                            max = NutritionCalculator.CUSTOM_KCAL_MAX.toDouble(),
                            step = 50.0,
                            decimals = 0
                        )
                        if (customKcal in 1 until safetyFloor) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = s("低于安全下限 ") + safetyFloor + s(" 千卡，保存时会再确认"),
                                fontSize = 12.sp,
                                color = TextSecondary
                            )
                        }
                    }
                    else -> {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = s("减脂每天少吃 500 千卡、增肌多吃 300 千卡、保持按总消耗算"),
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = s("自适应消耗"),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = s("用你最近的饮食和体重记录反推真实消耗，校准公式估算"),
                            fontSize = 12.sp,
                            color = TextSecondary,
                            lineHeight = 18.sp
                        )
                    }
                    Switch(
                        checked = adaptiveEnabled,
                        onCheckedChange = { adaptiveEnabled = it }
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = adaptiveBasisText(adaptiveEnabled, adaptiveResult),
                    fontSize = 12.sp,
                    color = TextSecondary,
                    lineHeight = 18.sp
                )
                if (adaptiveTdee != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = s("反推消耗已含运动，运动消耗补偿先停用，关掉自适应后按原比例恢复"),
                        fontSize = 12.sp,
                        color = TextSecondary,
                        lineHeight = 18.sp
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            SectionCard {
                Text(
                    text = s("营养素分配"),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = s("三项加起来要是 100%"),
                    fontSize = 12.sp,
                    color = TextSecondary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = s("《中国居民膳食指南（2022）》一般成人：蛋白质 10–15% · 碳水 50–65% · 脂肪 20–30%。默认蛋白 25% 按减脂保肌（约 1.6–2.4 g/kg）定，可改"),
                    fontSize = 12.sp,
                    color = TextSecondary,
                    lineHeight = 18.sp
                )
                Spacer(Modifier.height(10.dp))
                MacroField(s("蛋白质"), proteinPct, "%") { proteinPct = it }
                Spacer(Modifier.height(10.dp))
                MacroField(s("碳水"), carbPct, "%") { carbPct = it }
                Spacer(Modifier.height(10.dp))
                MacroField(s("脂肪"), fatPct, "%") { fatPct = it }
                Spacer(Modifier.height(12.dp))
                val macroSum = pPct + cPct + fPct
                Text(
                    text = s("当前合计 ") + "$macroSum%" +
                        if (macroSum == 100) "" else s("（需要调整到 100）"),
                    fontSize = 12.sp,
                    color = if (macroSum == 100) QingJiGreen else Color(0xFFD64545)
                )
            }

            Spacer(Modifier.height(12.dp))

            SectionCard {
                Text(
                    text = s("运动消耗补偿"),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = s("运动消耗按比例加回饮食额度"),
                    fontSize = 12.sp,
                    color = TextSecondary,
                    lineHeight = 18.sp
                )
                Spacer(Modifier.height(12.dp))
                // 大字版：五档一行会把 50% 断成两行，特大字改 3+2 两行
                val pctColumns = com.qingji.app.ui.components.adaptiveColumns(
                    normal = 5, large = 5, huge = 3
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0, 25, 50, 75, 100).chunked(pctColumns).forEach { rowOptions ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            rowOptions.forEach { option ->
                                val selected = compensationPct == option
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (selected) QingJiGreenLight else PageBackground
                                        )
                                        .clickable { compensationPct = option }
                                        .padding(vertical = 12.dp, horizontal = 4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = "$option%",
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (selected) QingJiGreenDark else TextPrimary,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                    // 默认只补一半写在 50% 档位旁，不再占页首三行说明
                                    Text(
                                        text = if (option == 50) s("默认") else " ",
                                        fontSize = 10.sp,
                                        color = TextSecondary,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                            repeat(pctColumns - rowOptions.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            SectionCard {
                Text(
                    text = s("饮水目标"),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Spacer(Modifier.height(10.dp))
                LabeledTextField(
                    label = s("每日饮水目标（ml）"),
                    value = waterGoal,
                    onValueChange = { waterGoal = it },
                    numberOnly = true
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = s("首页水杯按这个目标灌满，常见范围 1500～3000 毫升"),
                    fontSize = 11.sp,
                    color = TextSecondary
                )
            }

            Spacer(Modifier.height(12.dp))

            SectionCard {
                Text(
                    text = s("预览"),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Spacer(Modifier.height(10.dp))
                GoalPreviewRow(s("基础代谢 BMR"), "" + autoPreview.bmr + s(" 千卡"))
                GoalPreviewRow(
                    s("每日总消耗 TDEE（公式）"),
                    "" + fixedPreview.tdee + s(" 千卡")
                )
                if (adaptiveEnabled) {
                    val readyTdee = adaptiveResult?.adaptiveTdeeKcal
                    GoalPreviewRow(
                        s("每日总消耗 TDEE（自适应）"),
                        if (readyTdee != null) "" + readyTdee + s(" 千卡")
                        else s("记录还不够，先按公式")
                    )
                }
                GoalPreviewRow(
                    when (algorithm) {
                        GoalCalorieRules.ALGO_CUSTOM -> s("热量预算（自定义）")
                        GoalCalorieRules.ALGO_PLAN -> s("热量预算（按目标时长）")
                        GoalCalorieRules.ALGO_WEEKLY -> s("热量预算（按每周速度）")
                        else -> s("热量预算")
                    },
                    "" + budgetKcal + s(" 千卡")
                )
                if (algorithm == GoalCalorieRules.ALGO_CUSTOM) {
                    GoalPreviewRow(
                        s("自动计算参考"),
                        "" + autoPreview.kcal + s(" 千卡")
                    )
                }
                GoalPreviewRow(
                    s("蛋白 / 碳水 / 脂肪"),
                    "$proteinG / $carbG / $fatG g"
                )
                GoalPreviewRow(
                    s("饮水目标"),
                    (waterGoal.toIntOrNull()?.coerceIn(500, 6000) ?: 2000).toString() + " ml"
                )
                // 预览含补偿：和首页「今日剩余 = 预算 + 运动消耗×比例 − 已吃」同一公式
                GoalPreviewRow(
                    s("运动消耗补偿"),
                    "$compensationPct%"
                )
                Text(
                    text = s("举例：今天运动消耗 ") +
                        GoalCalorieRules.COMPENSATION_EXAMPLE_KCAL +
                        s(" 千卡、补偿 ") + compensationPct + "% → " +
                        s("当天额度加 ") + compensation.bonusKcal +
                        s(" 千卡，变成 ") + compensation.totalKcal + s(" 千卡"),
                    fontSize = 12.sp,
                    color = TextSecondary,
                    lineHeight = 18.sp
                )
                if (algorithm == GoalCalorieRules.ALGO_WEEKLY &&
                    mode != NutritionCalculator.MODE_KEEP
                ) {
                    GoalPreviewRow(
                        s("目标速度"),
                        goalPlanSpeedText(weeklyKg, unit)
                    )
                    GoalPreviewRow(
                        s("实际可达速度"),
                        goalPlanSpeedText(weeklyAchievable, unit)
                    )
                    GoalPreviewRow(
                        s("预计达成"),
                        when {
                            weeklyEstimateRange == null -> s("按当前预算达不到")
                            else -> s("约 ") +
                                ((weeklyEstimateRange.first + 6) / 7) + "~" +
                                ((weeklyEstimateRange.last + 6) / 7) + s(" 周（估算范围）")
                        }
                    )
                    if (kotlin.math.abs(weeklyAchievable) <
                        kotlin.math.abs(weeklyKg) - 0.01
                    ) {
                        Spacer(Modifier.height(8.dp))
                        HintBox(
                            text = s("这个速度太激进了：预算已钳到安全边界，实际速度会慢一些；选慢一档更接近目标速度")
                        )
                    }
                }
                if (planPreview != null) {
                    Spacer(Modifier.height(4.dp))
                    GoalPreviewRow(
                        s("按当前体重计算"),
                        WeightUnit.formatWithSymbol(currentKg, unit)
                    )
                    GoalPreviewRow(
                        s("目标速度"),
                        goalPlanSpeedText(planPreview.targetKgPerWeek, unit)
                    )
                    GoalPreviewRow(
                        s("实际可达速度"),
                        goalPlanSpeedText(planPreview.achievableKgPerWeek, unit)
                    )
                    GoalPreviewRow(
                        s("预计达成"),
                        when {
                            planPreview.estimatedDays == null -> s("按当前预算达不到")
                            planPreview.estimatedDays == 0 -> s("已达成目标")
                            else -> s("约 ") + planPreview.estimatedWeeks + s(" 周（") +
                                AppClock.today().plusDays(planPreview.estimatedDays.toLong()) +
                                s("）")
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
            PrimaryButton(text = s("保存并把目标应用到首页"), onClick = { doSave() })
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showLowConfirm) {
        AppDialog(
            title = s("这个目标有点低"),
            onDismiss = { showLowConfirm = false },
            confirmText = s("就按这个"),
            onConfirm = {
                showLowConfirm = false
                // 已确认过低目标：直接保存，不再走 doSave 的低值拦截
                val tw = ProfileInputRules.parseTargetWeight(
                    mode, currentKg,
                    if (targetWeight.isBlank()) "" else targetKg.toString()
                )
                if (tw == null) {
                    errorText = sNow("目标体重不对")
                } else {
                    scope.launch {
                        val ok = vm.saveGoalCalorie(
                            targetWeightKg = tw,
                            mode = mode,
                            activityLevel = activityLevel,
                            algorithm = algorithm,
                            planValue = planValueText.toIntOrNull() ?: 0,
                            planUnit = planUnit,
                            customKcal = customKcal,
                            waterGoalMl = waterGoal.toIntOrNull() ?: 2000,
                            proteinPct = pPct,
                            carbPct = cPct,
                            fatPct = fPct,
                            compensationPct = compensationPct,
                            adaptiveEnabled = adaptiveEnabled,
                            weeklyTargetKgPerWeek = weeklyKg
                        )
                        if (ok) {
                            Toast.makeText(
                                context, sNow("已保存，首页目标已更新"), Toast.LENGTH_SHORT
                            ).show()
                            onBack()
                        } else {
                            errorText = sNow("保存失败，原设置没有改动。检查数值后重试")
                        }
                    }
                }
            },
            dismissText = s("我再改改")
        ) {
            Text(
                text = s("每天 ") + customKcal + s(" 千卡低于安全下限 ") + safetyFloor +
                    s(" 千卡。长期吃这么少容易饿、掉肌肉，也难坚持。心里有数就按这个来，不确定先定在下限附近。"),
                fontSize = 14.sp,
                color = TextPrimary
            )
        }
    }
}

/** 营养素分配一行：标签 + 百分比输入（原设置营养素页组件，迁到统一页）。 */
@Composable
internal fun MacroField(label: String, value: String, unit: String = "%", onChange: (String) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text = label, fontSize = 14.sp, color = TextPrimary, modifier = Modifier.weight(1f))
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.width(96.dp)
        )
        Spacer(Modifier.size(6.dp))
        Text(text = unit, fontSize = 14.sp, color = TextSecondary)
    }
}

@Composable
private fun GoalPreviewRow(label: String, value: String) {
    // 大字版：标签与数值左右对排会互相挤断，特大字改上下堆叠
    if (com.qingji.app.ui.components.isHugeFont()) {
        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Text(text = s(label), fontSize = 13.sp, color = TextSecondary)
            Text(
                text = value,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = TextPrimary
            )
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = s(label),
                fontSize = 13.sp,
                color = TextSecondary,
                modifier = Modifier.weight(1f).padding(end = 12.dp)
            )
            Text(
                text = value,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = TextPrimary,
                textAlign = androidx.compose.ui.text.style.TextAlign.End
            )
        }
    }
}

/** 计划速度文案：减/增 + 数值（按全局重量单位）+ 单位/周。 */
@Composable
private fun goalPlanSpeedText(kgPerWeek: Double, unit: String): String {
    val direction = when {
        kgPerWeek < -0.005 -> s("减 ")
        kgPerWeek > 0.005 -> s("增 ")
        else -> ""
    }
    return direction +
        WeightUnit.format(kotlin.math.abs(kgPerWeek), unit, 2) +
        " " + s(WeightUnit.symbol(unit)) + s("/周")
}

/** 自适应依据一行：算出来了说清依据天数，没算出来说清还差什么，不假装。 */
@Composable
private fun adaptiveBasisText(
    enabled: Boolean,
    result: AdaptiveTdeeCalculator.Result?
): String {
    if (!enabled) return s("关着时按公式算消耗，打开后记录够了自动校准")
    if (result == null) return s("正在看你最近的记录…")
    return when (result.status) {
        AdaptiveTdeeCalculator.Status.READY ->
            s("依据近 ") + AdaptiveTdeeCalculator.WINDOW_DAYS + s(" 天：有效饮食记录 ") +
                result.validDays + s(" 天、称重 ") + result.weightSamples + s(" 次") +
                (result.meanIntakeKcal?.let { s("，平均每天吃 ") + it + s(" 千卡") } ?: "") +
                (result.slopeKgPerWeek?.let {
                    s("，体重趋势每周 ") +
                        (if (it < -0.005) s("减 ") else if (it > 0.005) s("增 ") else "") +
                        WeightUnit.format(
                            kotlin.math.abs(it),
                            com.qingji.app.ui.LocalAppSettings.current.unit, 2
                        ) + " " + s(
                            WeightUnit.symbol(
                                com.qingji.app.ui.LocalAppSettings.current.unit
                            )
                        )
                } ?: "")
        AdaptiveTdeeCalculator.Status.INSUFFICIENT_INTAKE ->
            s("还差 ") +
                (AdaptiveTdeeCalculator.MIN_VALID_DAYS - result.validDays).coerceAtLeast(0) +
                s(" 天有效饮食记录（记满一天的日子才算），攒够后自动校准，先按公式算")
        AdaptiveTdeeCalculator.Status.INSUFFICIENT_WEIGHT ->
            s("饮食记录够了，还差称重：至少 ") +
                AdaptiveTdeeCalculator.MIN_WEIGHT_SAMPLES + s(" 次、跨 ") +
                AdaptiveTdeeCalculator.MIN_WEIGHT_SPAN_DAYS +
                s(" 天、最近一周内称过（现在 ") + result.weightSamples +
                s(" 次），先按公式算")
    }
}
