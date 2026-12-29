package com.qingji.app.ui.viewmodel

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import com.qingji.app.data.local.entity.Food
import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.data.repository.QingJiRepository
import com.qingji.app.domain.AppClock
import com.qingji.app.domain.BarcodeRules
import com.qingji.app.domain.FoodNutritionCalculator
import java.time.LocalDate

/** 条码（M3.4）。先本地后联网；远程命中先给用户确认，确认后才缓存进食物表。 */
class BarcodeViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = QingJiRepository(app)

    suspend fun resolve(rawCode: String): Result<Food> {
        val code = BarcodeRules.normalize(rawCode)
        if (code.isEmpty()) return Result.failure(IllegalArgumentException("请先输入或扫出一个条码"))

        // 本机已确认缓存过的先命中（用户自建条码不套 EAN 校验）。
        repo.findFoodByBarcode(code)?.let { return Result.success(it) }

        // 未命中再验 EAN 校验位：错码明说，不拿去联网查。
        BarcodeRules.validationError(code)?.let {
            return Result.failure(IllegalArgumentException(it))
        }

        return repo.lookupBarcodeRemote(code).fold(
            onSuccess = { product ->
                // 远程命中未确认先不缓存：id=0 表示还没进本机库，
                // 用户点保存/记一笔确认后才缓存并回填 id。宏量缺失
                // 保持未知标记，占位 0 不冒充测得值。
                Result.success(
                    Food(
                        id = 0L,
                        name = product.name,
                        barcode = code,
                        kcalPer100g = product.kcalPer100g,
                        proteinPer100g = product.proteinPer100g ?: 0.0,
                        carbPer100g = product.carbPer100g ?: 0.0,
                        fatPer100g = product.fatPer100g ?: 0.0,
                        defaultGrams = 100.0,
                        source = "openfoodfacts",
                        unknownMacroFields = product.unknownMacroFields
                    )
                )
            },
            onFailure = { Result.failure(it) }
        )
    }

    /**
     * 用户确认远程命中（保存营养修改 / 记一笔）后才缓存进本机库，
     * 并把自增 id 回填到返回的 Food。宏量仍有未知项时拒绝缓存，
     * 占位 0 不进库；已缓存的（id>0）走更新写回。
     */
    suspend fun confirmScanned(food: Food): Food {
        require(food.unknownMacroFields.isEmpty()) {
            com.qingji.app.ui.i18n.sNow("三大营养素没给全，补齐后才能保存，不会按 0 记录")
        }
        if (food.id > 0L) {
            updateScannedFood(food)
            return food
        }
        val id = repo.saveFood(food)
        return food.copy(id = id)
    }

    /**
     * v1.5 阶段三：手动录入改为完整营养表单（命中/未命中共用）。
     * 条码保留并与食物关联（下次扫同条码优先命中本地）。
     * 三大营养素独立可选，基准可选，数据缺失时不冒充 0（由 UI 显示「暂无营养数据」）。
     */
    suspend fun saveManual(
        name: String,
        kcal: Double,
        code: String,
        protein: Double = 0.0,
        carb: Double = 0.0,
        fat: Double = 0.0,
        basis: String = FoodNutritionCalculator.PER_100G,
        servingGrams: Double = 100.0,
        category: String = com.qingji.app.domain.FoodCategory.OTHER,
        note: String = ""
    ): Food {
        BarcodeRules.validationError(code)?.let {
            if (BarcodeRules.normalize(code).isNotEmpty()) {
                throw IllegalArgumentException(it)
            }
        }
        val id = repo.saveCustomFood(
            id = 0L,
            name = name,
            kcalPerBasis = kcal,
            protein = protein,
            carb = carb,
            fat = fat,
            basis = basis,
            servingGrams = servingGrams,
            barcode = code,
            category = category,
            note = note
        )
        return repo.findCustomFood(id) ?: Food(
            name = name.trim(),
            barcode = BarcodeRules.normalize(code).ifBlank { null },
            kcalPer100g = kcal,
            source = "user"
        )
    }

    /**
     * v1.5 阶段三：扫码命中结果可编辑——用户保存修改即确认：
     * 未缓存的远程命中（id=0）此时才缓存并回填 id；已缓存的写回。
     */
    suspend fun updateScannedFood(food: Food): Food {
        if (food.id == 0L) return confirmScanned(food)
        if (food.id > 0 && food.id < QingJiRepository.CATALOG_ID_START) {
            repo.saveCustomFood(
                id = food.id,
                name = food.name,
                kcalPerBasis = food.kcalPer100g,
                protein = food.proteinPer100g,
                carb = food.carbPer100g,
                fat = food.fatPer100g,
                basis = FoodNutritionCalculator.normalizeBasis(food.nutritionBasis),
                servingGrams = food.defaultGrams,
                barcode = food.barcode ?: "",
                category = food.category,
                note = food.note
            )
        }
        return food
    }

    /** v1.5：加餐折算走统一工具，支持计量基准，热量+三宏量同一倍率。 */
    suspend fun add(food: Food, grams: Double, mealType: String, date: LocalDate = AppClock.today()): Food {
        // 记一笔即确认：远程命中先缓存并回填 id（未知宏量在此拦截，
        // 不落 0），再按确认后的食物折算记录。
        val confirmed = if (food.id == 0L) confirmScanned(food) else food
        val consumed = FoodNutritionCalculator.compute(
            kcalPerBasis = confirmed.kcalPer100g,
            proteinPerBasis = confirmed.proteinPer100g,
            carbPerBasis = confirmed.carbPer100g,
            fatPerBasis = confirmed.fatPer100g,
            basis = FoodNutritionCalculator.normalizeBasis(confirmed.nutritionBasis),
            servingGrams = confirmed.defaultGrams,
            grams = grams
        )
        repo.addFoodLog(
            FoodLog(
                date = date,
                mealType = mealType,
                foodName = confirmed.name,
                grams = grams,
                kcal = consumed.kcal,
                proteinG = consumed.proteinG,
                carbG = consumed.carbG,
                fatG = consumed.fatG,
                source = "barcode"
            )
        )
        return confirmed
    }
}