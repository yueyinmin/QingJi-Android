package com.qingji.app.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qingji.app.data.local.entity.Food
import com.qingji.app.data.local.entity.UserBrandDish
import com.qingji.app.domain.FoodDataSource
import com.qingji.app.domain.FoodNutritionCalculator
import com.qingji.app.domain.FoodSearchResult
import com.qingji.app.ui.components.HintBox
import com.qingji.app.ui.components.PrimaryButton
import com.qingji.app.ui.theme.pressable
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.Dimens
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.viewmodel.FoodLibrarySearchViewModel
import com.qingji.app.ui.i18n.foodDisplayName
import com.qingji.app.ui.i18n.s

/**
 * v1.5 阶段四：食物库独立全局搜索页。
 *
 * 工单要点：
 *   · 独立全屏页，不再往食物库页面插搜索框，原页布局/状态不受破坏
 *   · 顶部搜索框 + 取消返回，范围选择（全部/家庭厨房/外卖快餐/自定义）
 *   · 最近搜索 + 空状态
 *   · 一次覆盖：标准食物/自定义/自建品牌/品牌菜品，单列统一列表
 *   · 无结果：创建自定义食物 / 创建外卖品牌 / 重新搜索
 *   · imePadding + 键盘搜索动作，键盘不遮挡结果
 *   · 退出即 pop，底下食物库 Composable 一直在栈里，状态天然恢复
 */
@Composable
fun FoodLibrarySearchScreen(
    onBack: () -> Unit,
    onAddCustomFood: () -> Unit,
    onManageBrands: () -> Unit,
    onOpenFoodDetail: (Food) -> Unit = {},
    /** QJ-RECORD-INPUT-UNIFIED-V3：从记录弹层进「饮食日详情」，返回后弹层按草稿恢复 */
    onOpenFoodDayDetail: (java.time.LocalDate) -> Unit = {},
    vm: FoodLibrarySearchViewModel = viewModel()
) {
    val keyword by vm.keyword.collectAsState()
    val scope by vm.scope.collectAsState()
    val results by vm.results.collectAsState()
    val history by vm.searchHistory.collectAsState()

    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    var pickFood by remember { mutableStateOf<Food?>(null) }
    var pickDish by remember { mutableStateOf<UserBrandDish?>(null) }
    // QJ-RECORD-INPUT-UNIFIED-V3 / B4：草稿 + 开关都进 rememberSaveable，
    // 进「饮食日详情」返回、旋转屏幕、进程回收后都能恢复未确认的记录。
    var recordDraft by androidx.compose.runtime.saveable.rememberSaveable(
        stateSaver = com.qingji.app.ui.screen.food.FoodRecordDraft.Saver
    ) { mutableStateOf(com.qingji.app.ui.screen.food.FoodRecordDraft()) }
    var recordOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ScreenBackground)
            .imePadding()
    ) {
        // 顶部：搜索框 + 取消
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(CardWhite)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = keyword,
                onValueChange = vm::setKeyword,
                singleLine = true,
                placeholder = { Text(s("搜食物、品牌、菜品…"), fontSize = 13.sp, color = TextSecondary) },
                leadingIcon = { Icon(Icons.Filled.Search, null, tint = QingJiGreen, modifier = Modifier.size(18.dp)) },
                trailingIcon = {
                    if (keyword.isNotEmpty()) {
                        Icon(
                            Icons.Filled.Close, s("清空"),
                            modifier = Modifier.size(18.dp).pressable { vm.clearKeyword() },
                            tint = TextSecondary
                        )
                    }
                },
                shape = RoundedCornerShape(10.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                modifier = Modifier.weight(1f).focusRequester(focusRequester)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                s("取消"), fontSize = 14.sp, color = QingJiGreen,
                modifier = Modifier.clickable { keyboard?.hide(); onBack() }
            )
        }

        // 范围选择：横排胶囊
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(CardWhite)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FoodSearchResult.Scope.entries.forEach { s ->
                val active = s == scope
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (active) QingJiGreen else PageBackground)
                        .clickable { vm.setScope(s) }
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(s.label, fontSize = 13.sp, color = if (active) Color.White else TextPrimary)
                }
            }
        }

        when {
            keyword.isBlank() -> {
                // 初始：最近搜索 + 空态提示
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = Dimens.ScreenPadding)
                ) {
                    Spacer(Modifier.height(16.dp))
                    Text(s("最近搜索"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    Spacer(Modifier.height(10.dp))
                    if (history.isEmpty()) {
                        HintBox(text = s("输入食物名、品牌名或菜品名开始搜索"))
                    } else {
                        HistoryChips(history = history, onUse = vm::useHistory)
                    }
                }
            }
            results.isEmpty() -> {
                // 无结果：创建引导
                Column(
                    Modifier.fillMaxSize().padding(horizontal = Dimens.ScreenPadding, vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("🔍", fontSize = 40.sp)
                    Spacer(Modifier.height(12.dp))
                    Text(s("没有找到相关食物"), fontSize = 16.sp, fontWeight = FontWeight.Medium, color = TextPrimary)
                    Spacer(Modifier.height(6.dp))
                    Text(s("换个词试试，或者自己建一个"), fontSize = 13.sp, color = TextSecondary)
                    Spacer(Modifier.height(24.dp))
                    PrimaryButton(text = s("创建自定义食物"), onClick = onAddCustomFood)
                    Spacer(Modifier.height(10.dp))
                    // QJ-FOOD-UI-003：删除「创建外卖品牌」入口；已有品牌仍可从食物库正常浏览。
                    Text(s("重新搜索"), fontSize = 13.sp, color = QingJiGreen,
                        modifier = Modifier.clickable { vm.clearKeyword() })
                }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(horizontal = Dimens.ScreenPadding),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item { Spacer(Modifier.height(8.dp)) }
                    items(results, key = {
                        when (it) {
                            is FoodSearchResult.FoodItem -> "f${it.food.id}_${it.food.name}"
                            is FoodSearchResult.BrandItem -> "b${it.brand.id}"
                            is FoodSearchResult.DishItem -> "d${it.dish.id}"
                        }
                    }) { r ->
                        when (r) {
                            is FoodSearchResult.FoodItem -> SearchFoodRow(
                                food = r.food,
                                onClick = { vm.rememberCurrent(); pickFood = r.food },
                                onDetail = { vm.rememberCurrent(); onOpenFoodDetail(r.food) }
                            )
                            is FoodSearchResult.BrandItem -> SearchBrandRow(
                                name = r.brand.name, icon = r.brand.icon, onClick = onManageBrands
                            )
                            is FoodSearchResult.DishItem -> SearchDishRow(
                                dish = r.dish, brandName = r.brandName,
                                onClick = { vm.rememberCurrent(); pickDish = r.dish }
                            )
                        }
                    }
                    item { Spacer(Modifier.height(40.dp)) }
                }
            }
        }
    }

    // ---------- 统一食物记录弹层（食物 / 品牌菜品共用） ----------
    androidx.compose.runtime.LaunchedEffect(pickFood, pickDish) {
        val food = pickFood
        val dish = pickDish
        when {
            food != null -> {
                recordDraft = com.qingji.app.ui.screen.food.FoodRecordDraft.create(
                    foodName = food.name,
                    basis = food.nutritionBasis,
                    defaultGrams = food.defaultGrams,
                    // 与旧路径一致：按每 100g 折算时 servingGrams 传 defaultGrams
                    servingGrams = food.defaultGrams,
                    kcalPerBasis = food.kcalPer100g,
                    proteinPerBasis = food.proteinPer100g,
                    carbPerBasis = food.carbPer100g,
                    fatPerBasis = food.fatPer100g
                )
                recordOpen = true
            }
            dish != null -> {
                recordDraft = com.qingji.app.ui.screen.food.FoodRecordDraft.create(
                    foodName = dish.name,
                    basis = dish.nutritionBasis,
                    defaultGrams = dish.servingGrams,
                    servingGrams = dish.servingGrams,
                    kcalPerBasis = dish.kcal,
                    proteinPerBasis = dish.protein,
                    carbPerBasis = dish.carb,
                    fatPerBasis = dish.fat
                )
                recordOpen = true
            }
        }
    }

    if (recordOpen) {
        com.qingji.app.ui.screen.food.FoodRecordSheet(
            draft = recordDraft,
            onDraftChange = { recordDraft = it },
            onCancel = {
                recordOpen = false
                pickFood = null
                pickDish = null
                recordDraft = com.qingji.app.ui.screen.food.FoodRecordDraft()
            },
            onConfirm = { d ->
                val grams = d.grams ?: return@FoodRecordSheet
                vm.addMealEntryAt(
                    foodName = d.foodName,
                    kcalPerBasis = d.kcalPerBasis,
                    proteinPerBasis = d.proteinPerBasis,
                    carbPerBasis = d.carbPerBasis,
                    fatPerBasis = d.fatPerBasis,
                    basis = d.basis,
                    servingGrams = d.servingGrams,
                    grams = grams,
                    mealType = d.meal,
                    date = d.date,
                    time = d.time
                )
                recordOpen = false
                pickFood = null
                pickDish = null
                recordDraft = com.qingji.app.ui.screen.food.FoodRecordDraft()
            },
            onOpenDetail = { d -> onOpenFoodDayDetail(d.date) }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HistoryChips(history: List<String>, onUse: (String) -> Unit) {
    androidx.compose.foundation.layout.FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        history.forEach { h ->
            Box(
                Modifier.clip(RoundedCornerShape(999.dp)).background(CardWhite)
                    .clickable { onUse(h) }.padding(horizontal = 12.dp, vertical = 7.dp)
            ) { Text(h, fontSize = 12.sp, color = TextSecondary) }
        }
    }
}

@Composable
private fun SearchFoodRow(food: Food, onClick: () -> Unit, onDetail: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Dimens.ItemCorner)).background(CardWhite)
            .clickable(onClick = onClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(PageBackground),
            contentAlignment = Alignment.Center) { Text("🍽", fontSize = 20.sp) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(foodDisplayName(food.name, food.nameEn), fontSize = 14.sp, fontWeight = FontWeight.Medium, color = TextPrimary)
            val kcal = if (food.kcalPer100g > 0) (food.kcalPer100g.toInt()).toString() + s(" 千卡 · ") + s(FoodNutritionCalculator.basisLabel(food.nutritionBasis)) else s("暂无营养数据")
            Text(kcal, fontSize = 12.sp, color = TextSecondary)
            Text(s(FoodDataSource.label(food.source)), fontSize = 11.sp, color = TextSecondary)
        }
        Text(s("详情"), fontSize = 12.sp, color = QingJiGreen, modifier = Modifier.clickable(onClick = onDetail))
    }
}

@Composable
private fun SearchBrandRow(name: String, icon: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Dimens.ItemCorner)).background(CardWhite)
            .clickable(onClick = onClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(PageBackground),
            contentAlignment = Alignment.Center) { Text(icon, fontSize = 20.sp) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(name, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = TextPrimary)
            Text(s("外卖品牌"), fontSize = 12.sp, color = TextSecondary)
        }
    }
}

@Composable
private fun SearchDishRow(dish: UserBrandDish, brandName: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Dimens.ItemCorner)).background(CardWhite)
            .clickable(onClick = onClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(PageBackground),
            contentAlignment = Alignment.Center) { Text("🍲", fontSize = 20.sp) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(dish.name, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = TextPrimary)
            val kcal = if (dish.kcal > 0) (dish.kcal.toInt()).toString() + s(" 千卡 · ") + s(FoodNutritionCalculator.basisLabel(dish.nutritionBasis)) else s("暂无营养数据")
            Text(kcal, fontSize = 12.sp, color = TextSecondary)
            Text("${brandName} · ${FoodDataSource.label(dish.source)}", fontSize = 11.sp, color = TextSecondary)
        }
    }
}

