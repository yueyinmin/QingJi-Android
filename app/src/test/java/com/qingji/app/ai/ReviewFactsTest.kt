package com.qingji.app.ai

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.local.entity.Diary
import com.qingji.app.data.local.entity.ExerciseLog
import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.data.local.entity.UserProfile
import com.qingji.app.data.local.entity.WaterLog
import com.qingji.app.data.local.entity.WeightLog
import com.qingji.app.data.remote.ai.AiPrompts
import com.qingji.app.data.repository.QingJiRepository
import com.qingji.app.domain.AppClock
import com.qingji.app.domain.ai.AiPromptLayers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

/**
 * 复盘完整版：周事实逐日聚合 + 缺失日期、今日档案/趋势/缺口、异常数据提示核对、
 * 解读模板结构。缺失只能说无记录，不能解读为未执行。
 */
@RunWith(RobolectricTestRunner::class)
class ReviewFactsTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: QingJiRepository
    private lateinit var today: LocalDate

    @Before
    fun setUp() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries().build()
        repo = QingJiRepository(context, dbOverride = db)
        today = AppClock.today()
        db.userProfileDao().save(
            UserProfile(
                id = 1, gender = "male", birthday = today.minusYears(24),
                heightCm = 187.0, startWeight = 99.0, targetWeight = 70.0,
                activityLevel = 2, dailyKcalGoal = 1874, proteinGoalG = 84,
                carbGoalG = 234, fatGoalG = 63, waterGoalMl = 2050, unit = "kg"
            )
        )
    }

    @After
    fun tearDown() { db.close() }

    @Test
    fun `周事实逐日聚合且缺失日期明确列出`() = runBlocking {
        db.foodLogDao().insert(FoodLog(date = today, mealType = "lunch",
            foodName = "米饭", grams = 200.0, kcal = 600.0, proteinG = 20.0, carbG = 80.0, fatG = 15.0))
        db.foodLogDao().insert(FoodLog(date = today.minusDays(2), mealType = "dinner",
            foodName = "面条", grams = 300.0, kcal = 500.0, proteinG = 15.0, carbG = 70.0, fatG = 12.0))
        db.waterLogDao().insert(WaterLog(date = today, ml = 800))
        db.exerciseLogDao().insert(ExerciseLog(date = today, type = "跑步", minutes = 30, kcal = 300.0))
        db.weightLogDao().save(WeightLog(date = today.minusDays(6), weightKg = 83.0))
        db.weightLogDao().save(WeightLog(date = today, weightKg = 82.0))

        val facts = repo.buildWeeklyFacts()
        assertTrue(facts.contains("本周复盘"))
        assertTrue(facts.contains("$today：摄入 600千卡"))
        assertTrue(facts.contains("饮食无记录"))
        assertTrue(facts.contains("有饮食记录 2/7 天"))
        // 记录日平均 = (600+500)/2，未记录日不摊薄
        assertTrue(facts.contains("记录日平均 550 千卡"))
        assertTrue(facts.contains("饮食无记录日期：${today.minusDays(6)}"))
        assertTrue(facts.contains("绝不能解读为用户当天没有吃"))
        assertTrue(facts.contains("83.0kg → ${today} 82.0kg") || facts.contains("83.0kg"))
        assertFalse("周事实不应冒充日复盘", facts.contains("今日复盘"))
    }

    @Test
    fun `今日事实含档案趋势缺口与缺失标注`() = runBlocking {
        db.weightLogDao().save(WeightLog(date = today.minusDays(20), weightKg = 85.0))
        db.weightLogDao().save(WeightLog(date = today, weightKg = 82.0))
        val facts = repo.buildDailyFacts(today)
        assertTrue(facts.contains("男性"))
        assertTrue(facts.contains("24岁"))
        assertTrue(facts.contains("187cm"))
        assertTrue(facts.contains("目标体重70.0kg"))
        assertTrue(facts.contains("基础代谢约"))
        assertTrue(facts.contains("目标缺口约"))
        assertTrue(facts.contains("近30天"))
        assertTrue(facts.contains("85.0kg"))
        // 今天没记饮食/饮水/运动：只能说无记录
        assertTrue(facts.contains("数据缺失"))
        assertTrue(facts.contains("绝不能解读为用户没有吃"))
    }

    @Test
    fun `三十天减十七公斤触发异常核对提示`() = runBlocking {
        db.weightLogDao().save(WeightLog(date = today.minusDays(29), weightKg = 99.0))
        db.weightLogDao().save(WeightLog(date = today, weightKg = 82.0))
        val facts = repo.buildDailyFacts(today)
        assertTrue(facts.contains("数据异常提示"))
        assertTrue(facts.contains("提示用户核对"))
        assertTrue(facts.contains("不得把异常变化当作减重"))
    }

    @Test
    fun `正常速度不触发异常提示`() = runBlocking {
        db.weightLogDao().save(WeightLog(date = today.minusDays(29), weightKg = 85.0))
        db.weightLogDao().save(WeightLog(date = today, weightKg = 82.0))
        val facts = repo.buildDailyFacts(today)
        assertFalse(facts.contains("数据异常提示"))
    }

    @Test
    fun `解读模板含完整版结构与硬规则`() {
        listOf(AiPrompts.ANALYSIS_RULE, AiPromptLayers.REVIEW_RULE).forEach { rule ->
            assertTrue(rule.contains("综合评估"))
            assertTrue(rule.contains("配餐"))
            assertTrue(rule.contains("运动与饮水"))
            assertTrue(rule.contains("风险与注意"))
            assertTrue(rule.contains("小行动"))
            assertTrue(rule.contains("无记录"))
            assertTrue(rule.contains("数据不足"))
            assertTrue(rule.contains("核对"))
        }
        assertTrue(AiPromptLayers.REVIEW_RULE.contains("proposals 必须为空数组"))
    }

    @Test
    fun `复盘事实含心情与睡眠且不硬归因`() = runBlocking {
        db.diaryDao().save(Diary(date = today, rating = 2, mood = "有点糟"))
        db.diaryDao().save(Diary(date = today.minusDays(1), rating = 5, mood = "很好"))
        db.foodLogDao().insert(FoodLog(date = today, mealType = "dinner",
            foodName = "面条", grams = 400.0, kcal = 900.0, proteinG = 20.0, carbG = 100.0, fatG = 30.0))
        db.foodLogDao().insert(FoodLog(date = today.minusDays(1), mealType = "dinner",
            foodName = "米饭", grams = 200.0, kcal = 500.0, proteinG = 15.0, carbG = 70.0, fatG = 10.0))

        val daily = repo.buildDailyFacts(today)
        assertTrue(daily.contains("心情评分 2/5"))
        assertTrue(daily.contains("不做医疗判断"))

        val weekly = repo.buildWeeklyFacts()
        assertTrue(weekly.contains("心情汇总"))
        assertTrue(weekly.contains("伴随现象，不代表因果"))

        listOf(AiPrompts.ANALYSIS_RULE, AiPromptLayers.REVIEW_RULE).forEach { rule ->
            assertTrue(rule.contains("心情维度"))
            assertTrue(rule.contains("不做心理或医疗诊断"))
        }
    }
}
