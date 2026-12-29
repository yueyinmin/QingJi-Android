package com.qingji.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.qingji.app.data.local.entity.AiConfig
import com.qingji.app.data.local.entity.BodyMeasure
import com.qingji.app.data.local.entity.ExerciseLog
import com.qingji.app.data.local.entity.ProgressPhoto
import com.qingji.app.data.local.entity.Diary
import com.qingji.app.data.local.entity.ExercisePreset
import com.qingji.app.data.local.entity.FastingLog
import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.data.local.entity.UsageStat
import com.qingji.app.data.local.entity.UserProfile
import com.qingji.app.data.local.entity.WaterLog
import com.qingji.app.data.local.entity.WeightLog
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/**
 * ============================================================
 * 所有数据库操作入口
 * ------------------------------------------------------------
 * 规矩：界面层不许直接写 SQL，一切读写都从这里走。
 * 返回 Flow 的表示"数据变了会自动通知界面"，返回普通值的表示一次性查询。
 * ============================================================
 */

/** 用户档案：只有一行，读出来若为空说明还没初始化。 */
@Dao
interface UserProfileDao {
    @Query("SELECT * FROM user_profile WHERE id = 1")
    fun observe(): Flow<UserProfile?>

    @Query("SELECT * FROM user_profile WHERE id = 1")
    suspend fun get(): UserProfile?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(profile: UserProfile)

    /**
     * 阶段 E：营养目标 CAS。影响 1 行 = 成功，0 行 = 版本冲突（STALE）。
     * 字段名用 camelCase，与 Room schema 逐字一致。
     */
    @Query(
        """UPDATE user_profile SET dailyKcalGoal = :kcal, proteinGoalG = :protein,
        carbGoalG = :carb, fatGoalG = :fat, goalVersion = goalVersion + 1,
        goalUpdatedAt = :now WHERE id = 1 AND goalVersion = :baseVersion"""
    )
    suspend fun casUpdateGoals(
        kcal: Int,
        protein: Int,
        carb: Int,
        fat: Int,
        baseVersion: Long,
        now: Long
    ): Int

    /**
     * V6.1：健康目标（体重/饮水/热量/三大营养素）CAS 更新。
     * 传 null 表示「本次不改这一项」，用 COALESCE 保留原值 ——
     * 不能把没提到的目标一起写成 0。
     */
    @Query(
        """UPDATE user_profile SET
        targetWeight = COALESCE(:targetWeight, targetWeight),
        waterGoalMl = COALESCE(:waterGoalMl, waterGoalMl),
        dailyKcalGoal = COALESCE(:kcal, dailyKcalGoal),
        proteinGoalG = COALESCE(:protein, proteinGoalG),
        carbGoalG = COALESCE(:carb, carbGoalG),
        fatGoalG = COALESCE(:fat, fatGoalG),
        goalVersion = goalVersion + 1, goalUpdatedAt = :now
        WHERE id = 1 AND goalVersion = :baseVersion"""
    )
    suspend fun casUpdateHealthGoals(
        targetWeight: Double?,
        waterGoalMl: Int?,
        kcal: Int?,
        protein: Int?,
        carb: Int?,
        fat: Int?,
        baseVersion: Long,
        now: Long
    ): Int

    @Query("DELETE FROM user_profile")
    suspend fun clear()
}

/** 体重记录。 */
@Dao
interface WeightLogDao {
    @Query("SELECT * FROM weight_log ORDER BY date DESC")
    fun observeAll(): Flow<List<WeightLog>>

    @Query("SELECT * FROM weight_log WHERE date BETWEEN :from AND :to ORDER BY date ASC")
    fun observeRange(from: LocalDate, to: LocalDate): Flow<List<WeightLog>>

    @Query("SELECT * FROM weight_log ORDER BY date DESC LIMIT 1")
    suspend fun latest(): WeightLog?

    /**
     * Widget 专用「当前有效体重」：只取业务日期 <= today 的记录，
     * 同日多条按 createdAt 再按 id 倒序取最新一条。
     * 未来日期的回填/误录不会覆盖今天的有效体重（工单 A3）。
     * 不改动 [latest] 的既有语义，避免影响首页/图表等其他页面。
     */
    @Query(
        "SELECT * FROM weight_log WHERE date <= :today " +
            "ORDER BY date DESC, createdAt DESC, id DESC LIMIT 1"
    )
    suspend fun latestEffective(today: LocalDate): WeightLog?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(log: WeightLog)

    @Query("DELETE FROM weight_log WHERE date = :date")
    suspend fun deleteByDate(date: LocalDate)

    /** 备份导出用：一次读全部（数据量小，几千条也就几毫秒）。 */
    @Query("SELECT * FROM weight_log ORDER BY date ASC")
    suspend fun findAll(): List<WeightLog>

    /** 导入前清空（覆盖恢复）。 */
    @Query("DELETE FROM weight_log")
    suspend fun clearAll()
}

/*
 * v1.0.4 拆库说明：原来的 FoodDao 已经拆成三处，这里不再有 food 表。
 *   · 标准食物（只读，654 条）→ FoodCatalogDao，独立数据库 food_catalog.db
 *   · 用户自建食物           → UserFoodDao，用户库 user_food 表
 *   · 收藏 / 搜索历史        → FoodFavoriteDao / FoodSearchHistoryDao
 * 界面拿到的仍然是统一的 Food 模型，由 QingJiRepository 把两路数据合并好。
 */

/** 一天的热量汇总，字段可空是因为一条都没记时 SUM 会返回 null。 */
data class DailySummary(
    val totalKcal: Double?,
    val totalProtein: Double?,
    val totalCarb: Double?,
    val totalFat: Double?
)

/** 按餐次分组的小计。 */
data class MealSummary(
    val mealType: String,
    val kcal: Double?,
    val itemCount: Int
)

/** 饮食记录。 */
@Dao
interface FoodLogDao {
    @Query("SELECT * FROM food_log WHERE date = :date ORDER BY createdAt ASC")
    fun observeByDate(date: LocalDate): Flow<List<FoodLog>>

    /** 周报用：取一段日期内的全部记录，在仓库层聚合，不在 SQL 里堆复杂统计。 */
    @Query("SELECT * FROM food_log WHERE date BETWEEN :from AND :to ORDER BY date ASC")
    fun observeRange(from: LocalDate, to: LocalDate): Flow<List<FoodLog>>

    /** 常吃食物置顶（M3.5）：最近 30 天出现过的食物名，按名字返回，界面层计数排序。 */
    @Query("SELECT foodName FROM food_log WHERE date >= :from")
    fun observeRecentNames(from: LocalDate): Flow<List<String>>

    @Query(
        """
        SELECT SUM(kcal) AS totalKcal, SUM(proteinG) AS totalProtein,
               SUM(carbG) AS totalCarb, SUM(fatG) AS totalFat
        FROM food_log WHERE date = :date
        """
    )
    fun observeDailySummary(date: LocalDate): Flow<DailySummary?>

    @Query(
        """
        SELECT mealType, SUM(kcal) AS kcal, COUNT(*) AS itemCount
        FROM food_log WHERE date = :date GROUP BY mealType
        """
    )
    fun observeMealSummary(date: LocalDate): Flow<List<MealSummary>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: FoodLog): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(logs: List<FoodLog>): List<Long>

    @Update
    suspend fun update(log: FoodLog)

    @Query("SELECT * FROM food_log WHERE id = :id LIMIT 1")
    suspend fun findById(id: Long): FoodLog?

    @Query("SELECT * FROM food_log WHERE date = :date AND mealType = :mealType")
    suspend fun findByMeal(date: LocalDate, mealType: String): List<FoodLog>

    /** 相机历史抽屉：已保存餐食照片去重、最近优先。只选不删，删照片去对应记录。 */
    @Query(
        "SELECT imagePath FROM food_log WHERE imagePath IS NOT NULL AND imagePath != '' " +
        "GROUP BY imagePath ORDER BY MAX(createdAt) DESC LIMIT 30"
    )
    suspend fun recentImagePaths(): List<String>

    /** A2 图片引用检查：还有几条记录引用这张图。 */
    @Query("SELECT COUNT(*) FROM food_log WHERE imagePath = :path")
    suspend fun countByImagePath(path: String): Int

    /** v1.5.7 贴纸引用检查：分不开回退共用时多道菜指同一文件，删餐前先数引用。 */
    @Query("SELECT COUNT(*) FROM food_log WHERE stickerPath = :path")
    suspend fun countByStickerPath(path: String): Int

    /** 同一张原图的全部记录：一图多道菜整组分件贴纸（各自指代，不共用整图）。 */
    @Query("SELECT * FROM food_log WHERE imagePath = :imagePath")
    suspend fun findByImagePath(imagePath: String): List<FoodLog>

    /** 历史是否已有 ML Kit 贴纸：升级首次加载回填 ml_ever_succeeded 用。 */
    @Query("SELECT COUNT(*) FROM food_log WHERE stickerKind LIKE 'ML_KIT%'")
    suspend fun countMlKitStickers(): Int

    /** 最近带贴纸的记录：抠图成功后顺带扫旧方图重抠（有界，不全表扫）。 */
    @Query(
        "SELECT * FROM food_log WHERE stickerPath IS NOT NULL AND stickerPath != '' " +
            "AND imagePath IS NOT NULL AND imagePath != '' ORDER BY id DESC LIMIT :limit"
    )
    suspend fun recentWithSticker(limit: Int): List<FoodLog>

    /** 后台抠图完成回写；记录已被删时返回 0，调用方删掉刚生成的贴纸文件。 */
    @Query("UPDATE food_log SET stickerPath = :stickerPath WHERE id = :id")
    suspend fun updateStickerPath(id: Long, stickerPath: String?): Int

    /** 贴纸生成完成回写：路径+kind+算法版本一并写，判定不再靠文件名前缀。 */
    @Query(
        "UPDATE food_log SET stickerPath = :stickerPath, stickerKind = :stickerKind, " +
            "stickerAlgoVer = :stickerAlgoVer WHERE id = :id"
    )
    suspend fun updateSticker(
        id: Long, stickerPath: String?, stickerKind: String?, stickerAlgoVer: Int
    ): Int

    /** 设置清缓存：贴纸文件删掉后路径一并清空，不留死路径。 */
    @Query(
        "UPDATE food_log SET stickerPath = NULL, stickerKind = NULL, stickerAlgoVer = 0 " +
            "WHERE stickerPath IS NOT NULL"
    )
    suspend fun clearAllStickerPaths(): Int

    @Query("DELETE FROM food_log WHERE id = :id")
    suspend fun deleteById(id: Long)

    /** 返回实际删除行数：0 = 记录不存在；>0 = 删除成功。仅供「删成功才刷新 Widget」判定。 */
    @Query("DELETE FROM food_log WHERE id = :id")
    suspend fun deleteByIdCount(id: Long): Int

    /** 用餐详情：把这一餐的几条记录整体挪到别的日期/餐次。 */
    @Query("UPDATE food_log SET date = :newDate, mealType = :newMealType WHERE id IN (:ids)")
    suspend fun moveLogs(ids: List<Long>, newDate: LocalDate, newMealType: String)

    /** 用餐详情：重新识别前先清掉这一餐的旧记录。 */
    @Query("DELETE FROM food_log WHERE date = :date AND mealType = :mealType")
    suspend fun deleteByMeal(date: LocalDate, mealType: String)

    /** 备份导出 / 成就统计用：全部记录。 */
    @Query("SELECT * FROM food_log ORDER BY date ASC, createdAt ASC")
    suspend fun findAll(): List<FoodLog>

    @Query("SELECT COUNT(*) FROM food_log")
    suspend fun countAll(): Int

    @Query("SELECT COUNT(DISTINCT foodName) FROM food_log")
    suspend fun countDistinctNames(): Int

    @Query("SELECT DISTINCT date FROM food_log")
    suspend fun distinctDates(): List<LocalDate>

    /** 连续天数用：饮食有记录的日期集合，记/删/补记都会触发重算。 */
    @Query("SELECT DISTINCT date FROM food_log")
    fun observeDistinctDates(): kotlinx.coroutines.flow.Flow<List<LocalDate>>

    @Query("SELECT COUNT(*) FROM food_log WHERE date = :date")
    suspend fun countOn(date: LocalDate): Int


    @Query("DELETE FROM food_log")
    suspend fun clearAll()

    /**
     * 健康体系 V1.1：当日饮食轻量聚合（一条 SQL，供每日汇总的值+签名共用）。
     */
    @Query(
        "SELECT COUNT(*) AS count, " +
        "COALESCE(SUM(kcal),0.0) AS kcalSum, " +
        "COALESCE(SUM(proteinG),0.0) AS proteinSum, " +
        "COALESCE(SUM(carbG),0.0) AS carbSum, " +
        "COALESCE(SUM(fatG),0.0) AS fatSum " +
        "FROM food_log WHERE date = :date"
    )
    suspend fun dayAggregate(date: LocalDate): FoodDayAgg?
}

/** 饮水记录。 */
@Dao
interface WaterLogDao {
    @Query("SELECT SUM(ml) FROM water_log WHERE date = :date")
    fun observeTodayMl(date: LocalDate): Flow<Int?>

    /** QJ-HEALTH-DATE-WATER-004：饮水详情逐笔明细（当前查看日期，按时间升序）。 */
    @Query("SELECT * FROM water_log WHERE date = :date ORDER BY createdAt ASC")
    fun observeByDate(date: LocalDate): Flow<List<WaterLog>>

    /** 进展页「近一周饮水」：按日期区间取原始记录，在仓库层按天汇总。 */
    @Query("SELECT * FROM water_log WHERE date BETWEEN :from AND :to ORDER BY date ASC")
    fun observeRange(from: LocalDate, to: LocalDate): Flow<List<WaterLog>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: WaterLog)

    @Query("SELECT * FROM water_log ORDER BY date ASC")
    suspend fun findAll(): List<WaterLog>

    @Query("SELECT COUNT(*) FROM water_log")
    suspend fun countAll(): Int

    @Query("DELETE FROM water_log")
    suspend fun clearAll()

    /** 饮料/汤自动计入的那条饮水（按关联餐食查，改/删餐食时同步）。 */
    @Query("SELECT * FROM water_log WHERE foodLogId = :foodLogId LIMIT 1")
    suspend fun findByFoodLogId(foodLogId: Long): WaterLog?

    @Query("DELETE FROM water_log WHERE foodLogId = :foodLogId")
    suspend fun deleteByFoodLogId(foodLogId: Long)

    @Query("DELETE FROM water_log WHERE foodLogId IN (:foodLogIds)")
    suspend fun deleteByFoodLogIds(foodLogIds: List<Long>)

    @Update
    suspend fun update(log: WaterLog)

    @Query("SELECT * FROM water_log WHERE id = :id")
    suspend fun findById(id: Long): WaterLog?

    /** 单条饮水删除（v1.5.9 可逆）：返回删掉的行数。 */
    @Query("DELETE FROM water_log WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    /** 整餐挪日期时，自动计入的饮水跟着挪到同一天。 */
    @Query("UPDATE water_log SET date = :newDate WHERE foodLogId IN (:foodLogIds)")
    suspend fun moveByFoodLogIds(foodLogIds: List<Long>, newDate: LocalDate)
}

/** 日记。 */
@Dao
interface DiaryDao {
    @Query("SELECT * FROM diary ORDER BY date DESC, updatedAt DESC")
    fun observeAll(): Flow<List<Diary>>

    @Query("SELECT * FROM diary WHERE date BETWEEN :from AND :to ORDER BY date DESC")
    fun observeRange(from: LocalDate, to: LocalDate): Flow<List<Diary>>

    /** 编辑页打开时读一次旧内容。 */
    @Query("SELECT * FROM diary WHERE id = :id")
    suspend fun findById(id: Long): Diary?

    @Query("SELECT * FROM diary WHERE date = :date ORDER BY updatedAt DESC LIMIT 1")
    suspend fun findLatestByDate(date: LocalDate): Diary?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(diary: Diary): Long

    @Query("DELETE FROM diary WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT * FROM diary ORDER BY date ASC")
    suspend fun findAll(): List<Diary>

    @Query("SELECT COUNT(*) FROM diary")
    suspend fun countAll(): Int

    @Query("DELETE FROM diary")
    suspend fun clearAll()
}

/**
 * AI 配置（多服务）。
 * 老方法 observe()/get() 保留兼容：语义变为「按指定 id 取」，由 Repository 传当前激活 id。
 * 不再有写死 id=1 的查询——切换服务只改激活 id，不动任何配置行。
 */
@Dao
interface AiConfigDao {
    @Query("SELECT * FROM ai_config ORDER BY id ASC")
    fun observeAll(): Flow<List<AiConfig>>

    @Query("SELECT * FROM ai_config ORDER BY id ASC")
    suspend fun getAll(): List<AiConfig>

    @Query("SELECT * FROM ai_config WHERE id = :id LIMIT 1")
    suspend fun getById(id: Int): AiConfig?

    @Query("SELECT * FROM ai_config WHERE id = :id LIMIT 1")
    fun observeById(id: Int): Flow<AiConfig?>

    @Query("SELECT MAX(id) FROM ai_config")
    suspend fun maxId(): Int?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(config: AiConfig)

    @Query("DELETE FROM ai_config WHERE id = :id")
    suspend fun deleteById(id: Int)

    @Query("DELETE FROM ai_config")
    suspend fun clearAll()
}

/** 调用次数统计。 */
@Dao
interface UsageStatDao {
    @Query("SELECT * FROM usage_stat WHERE date = :date")
    fun observeByDate(date: LocalDate): Flow<List<UsageStat>>

    /** 「我的」页八格统计要累计历史所有记录，所以全表读出来在界面层按类型求和。 */
    @Query("SELECT * FROM usage_stat")
    fun observeAll(): Flow<List<UsageStat>>

    /** 备份导出用。 */
    @Query("SELECT * FROM usage_stat")
    suspend fun findAll(): List<UsageStat>

    /** 「我的」页要看「本月 AI 调用多少次」，按日期区间求和。 */
    @Query("SELECT SUM(count) FROM usage_stat WHERE type = :type AND date BETWEEN :from AND :to")
    suspend fun sumByType(type: String, from: LocalDate, to: LocalDate): Int?

    @Query("DELETE FROM usage_stat")
    suspend fun clearAll()

    /** 查某个类型今天用了几次：AI 单日调用上限熔断要用。没有记录时返回 null。 */
    @Query("SELECT count FROM usage_stat WHERE date = :date AND type = :type")
    suspend fun countByType(date: LocalDate, type: String): Int?

    /** 先尝试插入一行 0，已存在就忽略（配合下面的 +1 用）。 */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(stat: UsageStat)

    @Query("UPDATE usage_stat SET count = count + 1 WHERE date = :date AND type = :type")
    suspend fun increase(date: LocalDate, type: String)

    /**
     * 计数 +1。
     * 没用 SQL 的 UPSERT 语法，因为那要求手机系统里的数据库版本较新，
     * 老安卓（8.0 / 9.0）不支持会直接崩。分两步最稳，而且包在事务里。
     */
    @Transaction
    suspend fun increment(date: LocalDate, type: String) {
        insertIfAbsent(UsageStat(date = date, type = type, count = 0))
        increase(date, type)
    }
}

/**
 * 身体维度（围度）。
 * 一天一条：同一天再记直接覆盖，和体重一个规矩。
 */
@Dao
interface BodyMeasureDao {
    @Query("SELECT * FROM body_measure WHERE date = :date LIMIT 1")
    fun observe(date: LocalDate): Flow<BodyMeasure?>

    @Query("SELECT * FROM body_measure ORDER BY date DESC")
    fun observeAll(): Flow<List<BodyMeasure>>

    @Query("SELECT * FROM body_measure WHERE date = :date LIMIT 1")
    suspend fun get(date: LocalDate): BodyMeasure?

    /** 最近一次量围度是哪天。进展页展示「最新围度」用。 */
    @Query("SELECT * FROM body_measure ORDER BY date DESC LIMIT 1")
    suspend fun latest(): BodyMeasure?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(item: BodyMeasure)

    @Query("SELECT * FROM body_measure ORDER BY date ASC")
    suspend fun findAll(): List<BodyMeasure>

    /** v1.0.6：「清除记录」要连围度一起清，以前这张表没有清空入口，漏掉了。 */
    @Query("DELETE FROM body_measure")
    suspend fun clearAll()
}

/** 进度照片。一天可以放多张，按时间倒序展示。 */
@Dao
interface ProgressPhotoDao {
    @Query("SELECT * FROM progress_photo ORDER BY date DESC, createdAt DESC")
    fun observeAll(): Flow<List<ProgressPhoto>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: ProgressPhoto): Long

    @Query("DELETE FROM progress_photo WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT * FROM progress_photo ORDER BY date ASC")
    suspend fun findAll(): List<ProgressPhoto>

    @Query("DELETE FROM progress_photo")
    suspend fun clearAll()
}

/** 运动记录。进展页只看最近一周，所以按区间查。 */
@Dao
interface ExerciseLogDao {
    @Query("SELECT * FROM exercise_log WHERE date BETWEEN :from AND :to ORDER BY date ASC, createdAt ASC")
    fun observeRange(from: LocalDate, to: LocalDate): Flow<List<ExerciseLog>>

    @Query("SELECT * FROM exercise_log WHERE date BETWEEN :from AND :to ORDER BY date ASC")
    suspend fun findRange(from: LocalDate, to: LocalDate): List<ExerciseLog>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: ExerciseLog): Long

    /** v1.3.7：改一条有氧记录（工单 4.4「增查改删」补上「改」）。 */
    @Update
    suspend fun update(item: ExerciseLog)

    @Query("SELECT * FROM exercise_log WHERE id = :id")
    suspend fun findById(id: Long): ExerciseLog?

    @Query("DELETE FROM exercise_log WHERE id = :id")
    suspend fun deleteById(id: Long)

    /** 返回实际删除行数，供删除成功后的定向刷新判定（0 = 记录不存在）。 */
    @Query("DELETE FROM exercise_log WHERE id = :id")
    suspend fun deleteByIdCount(id: Long): Int

    @Query("SELECT * FROM exercise_log ORDER BY date ASC")
    suspend fun findAll(): List<ExerciseLog>

    /** v3.3.0：「最近」页签按写入时间倒序取最近记录过的运动。 */
    @Query("SELECT * FROM exercise_log ORDER BY createdAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<ExerciseLog>>

    /** v1.4.2：力量训练写进运动日记，按来源 ID 找那条日志（防重复 / 编辑复用）。 */
    @Query("SELECT * FROM exercise_log WHERE sourceId = :sourceId LIMIT 1")
    suspend fun findBySourceId(sourceId: String): ExerciseLog?

    /** v1.4.2：删除训练时联动删掉它写进运动日记的那条日志。 */
    @Query("DELETE FROM exercise_log WHERE sourceId = :sourceId")
    suspend fun deleteBySourceId(sourceId: String)

    /** v1.0.6：清除记录 / 恢复出厂要能整表清空。 */
    @Query("DELETE FROM exercise_log")
    suspend fun clearAll()
}

/** 断食记录：一天一条，按日期主键覆盖。 */
@Dao
interface FastingLogDao {
    @Query("SELECT * FROM fasting_log WHERE date = :date LIMIT 1")
    fun observe(date: LocalDate): Flow<FastingLog?>

    @Query("SELECT * FROM fasting_log WHERE date BETWEEN :from AND :to ORDER BY date ASC")
    fun observeRange(from: LocalDate, to: LocalDate): Flow<List<FastingLog>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(log: FastingLog)

    @Query("SELECT * FROM fasting_log WHERE date = :date LIMIT 1")
    suspend fun findByDate(date: LocalDate): FastingLog?

    /** 单条断食删除（v1.5.9 可逆，一天一条按日期删）：返回行数。 */
    @Query("DELETE FROM fasting_log WHERE date = :date")
    suspend fun deleteByDate(date: LocalDate): Int

    @Query("SELECT * FROM fasting_log ORDER BY date DESC")
    suspend fun findAll(): List<FastingLog>

    /** v1.0.6：清除记录 / 恢复出厂要能整表清空。 */
    @Query("DELETE FROM fasting_log")
    suspend fun clearAll()
}

/** 运动库 DAO。 */
@Dao
interface ExercisePresetDao {
    @Query("SELECT * FROM exercise_preset ORDER BY favorite DESC, name")
    fun observeAll(): Flow<List<ExercisePreset>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(list: List<ExercisePreset>)

    @Query("UPDATE exercise_preset SET favorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: Long, favorite: Boolean)

    @Query("SELECT COUNT(*) FROM exercise_preset")
    suspend fun count(): Int

    /** v3.3.0：右上角「新建」插入一条自定义运动。 */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOne(item: ExercisePreset): Long

    /** v1.0.6：恢复出厂时整表清空（清完立刻用 SeedData 重灌预置运动）。 */
    @Query("DELETE FROM exercise_preset")
    suspend fun clearAll()

    /**
     * v1.0.6：只删用户自建的运动（category = 「自定义」），预置的留着。
     * 导入备份时用它 —— 备份里带的是自建运动，预置那 30 条随 APK 走，不该被清。
     */
    @Query("DELETE FROM exercise_preset WHERE category = :category")
    suspend fun deleteByCategory(category: String)

    /** QJ-UNIFIED-REPAIR-V1：只删用户自建预设（category = 自定义），按 id 精确删除。 */
    @Query("DELETE FROM exercise_preset WHERE id = :id AND category = '自定义'")
    suspend fun deleteCustomById(id: Long): Int
}

/** 每日汇总：饮食当日聚合（健康体系 V1.1）。 */
data class FoodDayAgg(
    val count: Int,
    val kcalSum: Double,
    val proteinSum: Double,
    val carbSum: Double,
    val fatSum: Double
)
