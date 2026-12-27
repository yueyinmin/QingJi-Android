package com.qingji.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.qingji.app.data.local.entity.ExerciseEntity
import com.qingji.app.data.local.entity.LibraryMeta
import com.qingji.app.data.local.entity.PlanExercise
import com.qingji.app.data.local.entity.TrainingPlan
import com.qingji.app.data.local.entity.TrainingPlanDay
import com.qingji.app.data.local.entity.TrainingTemplateEntity
import com.qingji.app.data.local.entity.WorkoutCardioDetail
import com.qingji.app.data.local.entity.WorkoutExercise
import com.qingji.app.data.local.entity.WorkoutSession
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/**
 * 训练中心六张表的读写入口。
 * 跟 Daos.kt 保持同一套规矩：界面不写 SQL；返回 Flow 的会自动通知界面。
 */

@Dao
interface ExerciseDao {
    @Query("SELECT * FROM exercise ORDER BY isFavorite DESC, name ASC")
    fun observeAll(): Flow<List<ExerciseEntity>>

    @Query("SELECT * FROM exercise ORDER BY isFavorite DESC, name ASC")
    suspend fun findAll(): List<ExerciseEntity>

    @Query("SELECT * FROM exercise WHERE uuid = :uuid LIMIT 1")
    suspend fun findByUuid(uuid: String): ExerciseEntity?

    @Query("SELECT COUNT(*) FROM exercise")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<ExerciseEntity>)

    /**
     * 增量补齐内置动作：冲突（uuid 主键 / name 唯一索引）一律 IGNORE 跳过，
     * 绝不 REPLACE——否则会把用户改过的要点、收藏状态、自建同名动作覆盖掉。
     * 老用户升级时用它把新增的 candidate-* 动作灌进来。
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMissing(items: List<ExerciseEntity>)

    @Update
    suspend fun update(item: ExerciseEntity)

    @Query("DELETE FROM exercise WHERE uuid = :uuid AND isBuiltIn = 0")
    suspend fun deleteCustom(uuid: String)

    /** P1：我的页「动作收藏」入口。 */
    @Query("SELECT * FROM exercise WHERE isFavorite = 1 ORDER BY name ASC")
    fun observeFavorites(): Flow<List<ExerciseEntity>>

    /** 备份恢复：只改收藏状态，不覆盖用户或动作库的其他字段。 */
    @Query("UPDATE exercise SET isFavorite = :favorite, updatedAt = :updatedAt WHERE uuid = :uuid AND isBuiltIn = 1")
    suspend fun setBuiltInFavorite(uuid: String, favorite: Boolean, updatedAt: Long)

    @Query("DELETE FROM exercise")
    suspend fun clearAll()
}

/** Room 12：动作库版本标记，只存一行，用于跳过重复导入。 */
@Dao
interface LibraryMetaDao {
    @Query("SELECT value FROM library_meta WHERE key = :key LIMIT 1")
    suspend fun get(key: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(meta: LibraryMeta)

    /** P1-7 恢复出厂：版本标记一并清，否则动作库清了、重灌却可能被跳过。 */
    @Query("DELETE FROM library_meta")
    suspend fun clearAll()
}

@Dao
interface TrainingPlanDao {
    @Query("SELECT * FROM training_plan ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<TrainingPlan>>

    @Query("SELECT * FROM training_plan ORDER BY createdAt DESC")
    suspend fun findAll(): List<TrainingPlan>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<TrainingPlan>)

    /** P1：首页「今日训练」卡只读当前启用的那一个计划。 */
    @Query("SELECT * FROM training_plan WHERE isActive = 1 LIMIT 1")
    fun observeActive(): Flow<TrainingPlan?>

    @Query("SELECT * FROM training_plan WHERE isActive = 1 LIMIT 1")
    suspend fun findActive(): TrainingPlan?

    @Query("SELECT * FROM training_plan WHERE uuid = :uuid LIMIT 1")
    suspend fun findByUuid(uuid: String): TrainingPlan?

    @Query("SELECT version FROM training_plan WHERE uuid = :uuid LIMIT 1")
    suspend fun versionOf(uuid: String): Long?

    /** 启用新计划前，先把旧的置 false 并递增版本（调用方包在事务里）。 */
    @Query("UPDATE training_plan SET isActive = 0, version = version + 1, updatedAt = :now WHERE isActive = 1")
    suspend fun deactivateAllWithVersion(now: Long)

    @Query("UPDATE training_plan SET isActive = 0")
    suspend fun deactivateAll()

    @Query("UPDATE training_plan SET isActive = :active WHERE uuid = :uuid")
    suspend fun setActive(uuid: String, active: Boolean)

    /** 阶段 E：isActive 变更也走 CAS，防止提案确认前人工改过计划。 */
    @Query(
        """UPDATE training_plan SET isActive = :active, version = version + 1,
        updatedAt = :now WHERE uuid = :uuid AND version = :baseVersion"""
    )
    suspend fun casSetActive(uuid: String, active: Boolean, baseVersion: Long, now: Long): Int

    /**
     * QJ-TRAINING-PLAN-UX-V1：只改计划名，不碰 source/isActive。
     * 不能复用 casReplaceContent —— 那会覆盖 source，破坏 history:<uuid> 防重与 UI 来源标签。
     */
    @Query(
        """UPDATE training_plan SET name = :name, version = version + 1,
        updatedAt = :now WHERE uuid = :uuid AND version = :baseVersion"""
    )
    suspend fun casRename(uuid: String, name: String, baseVersion: Long, now: Long): Int

    /** 阶段 E：整包替换父计划内容，子表写入由调用方在同一事务内完成。 */
    @Query(
        """UPDATE training_plan SET name = :name, source = :source,
        version = version + 1, updatedAt = :now WHERE uuid = :uuid AND version = :baseVersion"""
    )
    suspend fun casReplaceContent(
        uuid: String,
        name: String,
        source: String,
        baseVersion: Long,
        now: Long
    ): Int

    /** 存在即冲突语义：版本不匹配不删。 */
    @Query("DELETE FROM training_plan WHERE uuid = :uuid AND version = :baseVersion")
    suspend fun deleteByVersion(uuid: String, baseVersion: Long): Int

    /** V6.1：只递增版本（用于「内容子表另行更新」的提案），CAS 失败即 STALE。 */
    @Query(
        """UPDATE training_plan SET version = version + 1, updatedAt = :now
        WHERE uuid = :uuid AND version = :baseVersion"""
    )
    suspend fun casBumpVersion(uuid: String, baseVersion: Long, now: Long): Int

    @Query("DELETE FROM training_plan WHERE uuid = :uuid")
    suspend fun deleteByUuid(uuid: String)

    @Query("DELETE FROM training_plan")
    suspend fun clearAll()
}

@Dao
interface TrainingPlanDayDao {
    @Query("SELECT * FROM training_plan_day ORDER BY planUuid, weekday")
    suspend fun findAll(): List<TrainingPlanDay>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<TrainingPlanDay>)

    /** 逐条插才能拿到自增 id，给 plan_exercise 当外键用。 */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOne(item: TrainingPlanDay): Long

    @Query("SELECT * FROM training_plan_day ORDER BY planUuid, weekday")
    fun observeAll(): Flow<List<TrainingPlanDay>>

    @Query("SELECT * FROM training_plan_day WHERE planUuid = :planUuid ORDER BY weekday ASC")
    fun observeByPlan(planUuid: String): Flow<List<TrainingPlanDay>>

    @Query("SELECT * FROM training_plan_day WHERE planUuid = :planUuid ORDER BY weekday ASC")
    suspend fun findByPlan(planUuid: String): List<TrainingPlanDay>

    /** QJ-TRAINING-PLAN-UX-V1：批量复制时把目标日从休息日改成训练日并同步标题。 */
    @Query("UPDATE training_plan_day SET title = :title, isRest = 0 WHERE id = :id")
    suspend fun markDayTraining(id: Long, title: String)

    @Query("DELETE FROM training_plan_day WHERE planUuid = :planUuid")
    suspend fun deleteByPlan(planUuid: String)

    @Query("DELETE FROM training_plan_day")
    suspend fun clearAll()
}

@Dao
interface PlanExerciseDao {
    @Query("SELECT * FROM plan_exercise ORDER BY dayId, orderInDay")
    suspend fun findAll(): List<PlanExercise>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<PlanExercise>)

    @Query("SELECT * FROM plan_exercise ORDER BY dayId, orderInDay")
    fun observeAll(): Flow<List<PlanExercise>>

    @Query("SELECT * FROM plan_exercise WHERE dayId = :dayId ORDER BY orderInDay")
    suspend fun findByDay(dayId: Long): List<PlanExercise>

    @Query("DELETE FROM plan_exercise WHERE dayId IN (:dayIds)")
    suspend fun deleteByDayIds(dayIds: List<Long>)

    /** V6.1：更新一个计划动作的目标组数/重量（提案执行用，调用方负责事务）。 */
    @Query("UPDATE plan_exercise SET targetSets = :sets, targetWeightKg = :weight WHERE id = :id")
    suspend fun updateTarget(id: Long, sets: Int, weight: Double): Int

    @Query("SELECT * FROM plan_exercise WHERE id = :id LIMIT 1")
    suspend fun findById(id: Long): PlanExercise?

    /** v1.5.8 渐进超负荷：用户确认建议后写目标三列 + 策略配置（调用方包事务并先 CAS 父计划版本）。 */
    @Query(
        "UPDATE plan_exercise SET targetSets = :sets, targetReps = :reps, " +
        "targetWeightKg = :weight, targetConfigJson = :configJson WHERE id = :id"
    )
    suspend fun updateTargetFull(id: Long, sets: Int, reps: Int, weight: Double, configJson: String): Int

    /** QJ-UNIFIED-REPAIR-V1：删除自定义动作前检查训练计划引用。 */
    @Query("SELECT COUNT(*) FROM plan_exercise WHERE exerciseUuid = :uuid")
    suspend fun countByExerciseUuid(uuid: String): Int

    @Query("DELETE FROM plan_exercise")
    suspend fun clearAll()
}

@Dao
interface WorkoutSessionDao {
    @Query("SELECT * FROM workout_session ORDER BY date DESC, createdAt DESC")
    fun observeAll(): Flow<List<WorkoutSession>>

    @Query("SELECT * FROM workout_session ORDER BY date DESC, createdAt DESC")
    suspend fun findAll(): List<WorkoutSession>

    @Query("SELECT * FROM workout_session WHERE date = :date ORDER BY createdAt DESC")
    fun observeByDate(date: LocalDate): Flow<List<WorkoutSession>>

    @Query("SELECT * FROM workout_session WHERE uuid = :uuid LIMIT 1")
    suspend fun findByUuid(uuid: String): WorkoutSession?

    @Query("SELECT DISTINCT date FROM workout_session")
    suspend fun findAllDates(): List<LocalDate>

    /**
     * 训练日记「标题/速记」专用：只更新 note 一列。
     * 刻意不复用 saveSession 的整包 REPLACE——那会重新结算运动消耗、写账本和
     * exercise_log，改个备注不该碰这些。无表结构变更、无 Migration。
     */
    @Query("UPDATE workout_session SET note = :note WHERE uuid = :uuid")
    suspend fun updateSessionNote(uuid: String, note: String)

    /** 健康体系 V1.1：当日训练场次轻量聚合（次数+时长和），供每日汇总共用。 */
    @Query(
        "SELECT COUNT(*) AS count, " +
        "COALESCE(SUM(durationMinutes),0) AS durationSum " +
        "FROM workout_session WHERE date = :date"
    )
    suspend fun dayAggregate(date: String): WorkoutDayAgg?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: WorkoutSession)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<WorkoutSession>)

    @Query("DELETE FROM workout_session WHERE uuid = :uuid")
    suspend fun deleteByUuid(uuid: String)

    @Query("DELETE FROM workout_session")
    suspend fun clearAll()
}

@Dao
interface WorkoutExerciseDao {
    @Query("SELECT * FROM workout_exercise WHERE sessionUuid = :sessionUuid ORDER BY orderInSession ASC, id ASC")
    fun observeBySession(sessionUuid: String): Flow<List<WorkoutExercise>>

    @Query("SELECT * FROM workout_exercise WHERE sessionUuid = :sessionUuid ORDER BY orderInSession ASC, id ASC")
    suspend fun findBySession(sessionUuid: String): List<WorkoutExercise>

    @Query("SELECT * FROM workout_exercise ORDER BY id ASC")
    suspend fun findAll(): List<WorkoutExercise>

    /** 训练日记列表要按会话聚合算「组数 / 训练量」，一次取全量比逐条查快。 */
    @Query("SELECT * FROM workout_exercise ORDER BY id ASC")
    fun observeAll(): Flow<List<WorkoutExercise>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<WorkoutExercise>)

    @Query("DELETE FROM workout_exercise WHERE sessionUuid = :sessionUuid")
    suspend fun deleteBySession(sessionUuid: String)

    @Query("DELETE FROM workout_exercise")
    suspend fun clearAll()

    /**
     * 健康体系 V1.1（每日汇总工单 10.2）：当日所有场次的组 JSON。
     * JOIN 场次表拿日期；容量 kg 在仓库层用 TrainingMath 解析（JSON 无法 SQL 聚合）。
     */
    @Query(
        "SELECT we.setsJson FROM workout_exercise we " +
        "JOIN workout_session ws ON we.sessionUuid = ws.uuid " +
        "WHERE ws.date = :date"
    )
    suspend fun findSetsBySessionDate(date: String): List<String>

    /**
     * 「上次成绩自动带出」：同一个动作，取最近一次训练里最后保存的那包组数据。
     * 有 uuid 优先按 uuid 找；自建动作被删过（uuid 为空串）时，退回按名字快照精确匹配。
     */
    @Query(
        """
        SELECT we.setsJson FROM workout_exercise we
        INNER JOIN workout_session ws ON ws.uuid = we.sessionUuid
        WHERE ((:exerciseUuid <> '' AND we.exerciseUuid = :exerciseUuid)
           OR (:exerciseUuid = '' AND we.exerciseNameSnapshot = :nameSnapshot))
          AND we.setsJson <> ''
        ORDER BY ws.date DESC, ws.createdAt DESC, we.id DESC
        LIMIT 1
        """
    )
    suspend fun findLatestSets(exerciseUuid: String, nameSnapshot: String): String?
}

/**
 * 统一训练体系（Room 20）：有氧项目明细的读写入口。
 * 与 WorkoutExerciseDao 对称——力量明细写 workout_exercise，有氧明细写本表，
 * 两者都挂同一个 sessionUuid。按会话读取、整包替换，和无力量明细同一套事务纪律。
 */
@Dao
interface WorkoutCardioDetailDao {
    @Query("SELECT * FROM workout_cardio_detail WHERE sessionUuid = :sessionUuid ORDER BY orderInSession ASC, id ASC")
    fun observeBySession(sessionUuid: String): Flow<List<WorkoutCardioDetail>>

    @Query("SELECT * FROM workout_cardio_detail WHERE sessionUuid = :sessionUuid ORDER BY orderInSession ASC, id ASC")
    suspend fun findBySession(sessionUuid: String): List<WorkoutCardioDetail>

    @Query("SELECT * FROM workout_cardio_detail ORDER BY id ASC")
    suspend fun findAll(): List<WorkoutCardioDetail>

    @Query("SELECT * FROM workout_cardio_detail ORDER BY id ASC")
    fun observeAll(): Flow<List<WorkoutCardioDetail>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<WorkoutCardioDetail>)

    @Query("DELETE FROM workout_cardio_detail WHERE sessionUuid = :sessionUuid")
    suspend fun deleteBySession(sessionUuid: String)

    @Query("DELETE FROM workout_cardio_detail")
    suspend fun clearAll()
}

/** QJ-TRAINING-PLAN-UX-V1：用户训练日模板（独立于训练计划，不参与激活/历史）。 */
@Dao
interface TrainingTemplateDao {
    @Query("SELECT * FROM training_plan_template ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<TrainingTemplateEntity>>

    @Query("SELECT * FROM training_plan_template ORDER BY updatedAt DESC")
    suspend fun findAll(): List<TrainingTemplateEntity>

    @Query("SELECT * FROM training_plan_template WHERE uuid = :uuid LIMIT 1")
    suspend fun findByUuid(uuid: String): TrainingTemplateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: TrainingTemplateEntity)

    @Query("DELETE FROM training_plan_template WHERE uuid = :uuid")
    suspend fun deleteByUuid(uuid: String)

    @Query("UPDATE training_plan_template SET name = :name, updatedAt = :now WHERE uuid = :uuid")
    suspend fun rename(uuid: String, name: String, now: Long): Int

    @Query("DELETE FROM training_plan_template")
    suspend fun clearAll()
}

/** 每日汇总：训练场次当日聚合（健康体系 V1.1）。 */
data class WorkoutDayAgg(
    val count: Int,
    val durationSum: Int
)
