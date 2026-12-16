package com.qingji.app.data.local

import com.qingji.app.data.local.ai.AiDatabase

/**
 * ============================================================
 * 清表对账清单（审计 P1-7，2026-12-13）
 * ------------------------------------------------------------
 * 主库 50 表 + AI 库 9 表，每张表在三种操作下清不清，必须在这里
 * 有明确归类，不许再出现「新表加了、清表清单忘了跟」：
 *
 * - 清除记录 clearRecords：清记录类（32），留档案/配置/自建资产（18）；
 *   AI 库整库不动（对话/记忆不是「记录」，恢复出厂才清）。
 * - 恢复出厂 factoryReset：主库 50 + AI 库 9 全清。唯一例外是
 *   exercise_calorie_config 的类型级 MET 种子行（exerciseId=''，
 *   App 自带参数，只清用户动作覆盖行；同 exercise_preset 清完
 *   重灌预置的口径，种子行删了没人重灌）。
 * - 备份覆盖恢复 REPLACE：无条件清 15、按段/版本条件清 30、
 *   部分合并 3（exercise_preset 只换自建、exercise 只合自建与
 *   收藏、exercise_calorie_config 只清孤儿覆盖行——有效覆盖与
 *   合并保留的自建动作配对，且它不进备份，清了就是丢用户 MET）、
 *   保留 2（food_search_history 不进备份、library_meta 是动作库
 *   版本标记）。AI 库：aiData 段存在时 9 表
 *   全清再灌，段缺失（老备份）整库不动。
 *
 * 下面的集合不是装饰：TableClearingReconciliationTest 用它们和
 * sqlite_master 实际表清单对账，并给每张表塞一行真跑清除验证。
 * 新增表时对账单测会先红，逼着在这里归类 + 补清除调用。
 * ============================================================
 */
object TableClearing {

    /** 主库全部表（AppDatabase，Room v32）。 */
    val MAIN_TABLES: Set<String> = setOf(
        "user_profile", "weight_log", "food_log", "water_log", "diary",
        "ai_config", "usage_stat", "body_measure", "progress_photo",
        "exercise_log", "fasting_log", "exercise_preset", "user_food",
        "food_favorite", "food_search_history", "exercise", "library_meta",
        "training_plan", "training_plan_day", "training_plan_template",
        "plan_exercise", "workout_session", "workout_exercise",
        "self_discipline_goals", "self_discipline_periods",
        "self_discipline_checkins", "self_discipline_urge_logs",
        "self_discipline_settings", "self_discipline_milestones",
        "self_discipline_interventions", "exercise_calorie_config",
        "exercise_session_calorie", "sleep_record", "daily_health_summary",
        "user_brand", "user_brand_dish", "user_food_group",
        "user_food_group_item", "workout_cardio_detail",
        "ai_proposal_execution", "ai_operation_log",
        "health_connect_sync_record", "health_connect_sync_state",
        "health_connect_sync_log", "health_connect_daily_snapshot",
        "external_health_record",
        "recognition_task", "recognition_candidate",
        "cycle_period", "cycle_day_log"
    )

    /** AI 库全部表（AiDatabase，Room v6）。 */
    val AI_TABLES: Set<String> = setOf(
        "ai_conversation", "ai_message", "ai_tool_call", "ai_proposal",
        "ai_token_usage", "ai_memory", "ai_nudge",
        "ai_agent_task", "ai_agent_task_proposal"
    )

    /** 清除记录要清的 32 张：一切「记下来的事」+ 由记录派生的缓存/账本/同步游标/识别任务。 */
    val CLEAR_RECORDS_CLEARED: Set<String> = setOf(
        "food_log", "water_log", "weight_log", "diary", "body_measure",
        "progress_photo", "exercise_log", "fasting_log", "usage_stat",
        "food_search_history", "workout_session", "workout_exercise",
        "workout_cardio_detail",
        "self_discipline_goals", "self_discipline_periods",
        "self_discipline_checkins", "self_discipline_urge_logs",
        "self_discipline_settings", "self_discipline_milestones",
        "self_discipline_interventions",
        "sleep_record", "exercise_session_calorie", "daily_health_summary",
        "external_health_record",
        "health_connect_sync_record", "health_connect_sync_state",
        "health_connect_sync_log", "health_connect_daily_snapshot",
        "recognition_task", "recognition_candidate",
        "cycle_period", "cycle_day_log"
    )

    /**
     * 清除记录保留的 18 张：档案/AI 配置/自建食物与品牌/食物组/收藏/
     * 动作库与训练计划/用户 MET 覆盖——是配置与资产，不是记录。
     * ai_proposal_execution / ai_operation_log 保留：它们是提案幂等
     * 台账与审计，AI 对话本身不在「清除记录」范围内，清了反而可能
     * 让已执行卡片被重复确认。
     */
    val CLEAR_RECORDS_KEPT: Set<String> = MAIN_TABLES - CLEAR_RECORDS_CLEARED

    /** 恢复出厂：主库 50 表全清（exercise_calorie_config 只清用户覆盖行，见类头）。 */
    val FACTORY_RESET_CLEARED: Set<String> = MAIN_TABLES

    /** 恢复出厂：AI 库 9 表全清。 */
    val FACTORY_RESET_AI_CLEARED: Set<String> = AI_TABLES

    /**
     * 备份覆盖恢复（REPLACE）无条件清的 15 张：记录类 + 派生账本/缓存
     * + 提案台账/审计（业务数据整包换掉后，旧台账指向的记录已不存在）。
     */
    val BACKUP_REPLACE_CLEARED: Set<String> = setOf(
        "food_log", "weight_log", "water_log", "diary", "usage_stat",
        "user_food", "food_favorite", "body_measure", "progress_photo",
        "exercise_log", "fasting_log", "daily_health_summary",
        "exercise_session_calorie", "ai_proposal_execution", "ai_operation_log"
    )

    /**
     * 备份覆盖恢复按段/版本条件清的 30 张：段在备份里才整段覆盖，
     * 老备份没有该段时一行不动，避免导旧备份清掉本机新数据。
     */
    val BACKUP_REPLACE_CONDITIONAL: Set<String> = setOf(
        "user_profile", "ai_config",
        "user_brand", "user_brand_dish",
        "user_food_group", "user_food_group_item",
        "training_plan", "training_plan_day", "plan_exercise",
        "workout_session", "workout_exercise", "workout_cardio_detail",
        "training_plan_template",
        "self_discipline_goals", "self_discipline_periods",
        "self_discipline_checkins", "self_discipline_urge_logs",
        "self_discipline_settings", "self_discipline_milestones",
        "self_discipline_interventions",
        "sleep_record", "external_health_record",
        "health_connect_sync_record", "health_connect_sync_state",
        "health_connect_sync_log", "health_connect_daily_snapshot",
        "recognition_task", "recognition_candidate",
        "cycle_period", "cycle_day_log"
    )

    /** 备份覆盖恢复部分合并的 3 张（口径见类头）。 */
    val BACKUP_REPLACE_PARTIAL: Set<String> = setOf(
        "exercise_preset", "exercise", "exercise_calorie_config"
    )

    /** 备份覆盖恢复保留的 2 张（不进备份、非覆盖范围，见类头）。 */
    val BACKUP_REPLACE_KEPT: Set<String> = setOf(
        "food_search_history", "library_meta"
    )

    /** AI 备份段存在时整库清的 9 表（段缺失时整库不动）。 */
    val BACKUP_AI_CLEARED: Set<String> = AI_TABLES

    /** 「清除全部 AI 数据」整库清的 9 表（AI 服务配置与 Key 在主库/DataStore，不在此列）。 */
    val CLEAR_AI_DATA_CLEARED: Set<String> = AI_TABLES

    /**
     * 清除记录的主库清表（调用方保证在事务里）。
     * 与 [CLEAR_RECORDS_CLEARED] 一一对应，对账单测逐表验证。
     */
    suspend fun clearRecordTables(db: AppDatabase) {
        db.foodLogDao().clearAll()
        db.waterLogDao().clearAll()
        db.weightLogDao().clearAll()
        db.diaryDao().clearAll()
        db.bodyMeasureDao().clearAll()
        db.progressPhotoDao().clearAll()
        db.exerciseLogDao().clearAll()
        db.fastingLogDao().clearAll()
        db.usageStatDao().clearAll()
        db.foodSearchHistoryDao().clearAll()
        // 训练中心：记录清掉，动作库与计划保留
        db.workoutSessionDao().clearAll()
        db.workoutExerciseDao().clearAll()
        db.workoutCardioDetailDao().clearAll()
        // 自律模块 7 张表全清（含设置与孤立行）
        db.selfDisciplineGoalDao().clearAll()
        db.selfDisciplinePeriodDao().clearAll()
        db.selfDisciplineCheckinDao().clearAll()
        db.selfDisciplineUrgeDao().clearAll()
        db.selfDisciplineSettingDao().clearAll()
        db.selfDisciplineMilestoneDao().clearAll()
        db.selfDisciplineInterventionDao().clearAll()
        // P1-7：睡眠 / 消耗账本 / 每日汇总缓存 / 外部健康与 HC 同步 4 表
        // 以前漏清，点「清除记录」后睡眠与外部健康还在。
        db.sleepDao().clearAll()
        db.exerciseSessionCalorieDao().clearAll()
        db.dailyHealthSummaryDao().clearAll()
        db.externalHealthRecordDao().clearAll()
        db.healthConnectSyncRecordDao().clearAll()
        db.healthConnectSyncStateDao().clearAll()
        db.healthConnectSyncLogDao().clearAll()
        db.healthConnectDailySnapshotDao().clearAll()
        // 识别任务/候选：先候选后任务（外键）
        db.recognitionDao().clearAllCandidates()
        db.recognitionDao().clearAllTasks()
        db.cycleDao().clearDayLogs()
        db.cycleDao().clearPeriods()
    }

    /**
     * 恢复出厂的主库清表（调用方保证在事务里）：50 表全清，
     * exercise_calorie_config 只清用户覆盖行、保留类型级 MET 种子。
     */
    suspend fun factoryResetTables(db: AppDatabase) {
        db.foodLogDao().clearAll()
        db.waterLogDao().clearAll()
        db.weightLogDao().clearAll()
        db.diaryDao().clearAll()
        db.bodyMeasureDao().clearAll()
        db.progressPhotoDao().clearAll()
        db.exerciseLogDao().clearAll()
        db.fastingLogDao().clearAll()
        db.usageStatDao().clearAll()
        db.foodSearchHistoryDao().clearAll()
        db.userFoodDao().clearAll()
        db.foodFavoriteDao().clearAll()
        db.aiConfigDao().clearAll()
        db.exercisePresetDao().clearAll()
        db.userProfileDao().clear()
        // 训练中心全清（下次进训练页会重新灌内置动作库；
        // library_meta 一并清，否则版本标记还在、重灌可能被跳过）
        db.exerciseDao().clearAll()
        db.libraryMetaDao().clearAll()
        db.trainingPlanDao().clearAll()
        db.trainingPlanDayDao().clearAll()
        db.trainingTemplateDao().clearAll()
        db.planExerciseDao().clearAll()
        db.workoutSessionDao().clearAll()
        db.workoutExerciseDao().clearAll()
        db.workoutCardioDetailDao().clearAll()
        // 自律模块 7 张表全清（含设置与孤立行）
        db.selfDisciplineGoalDao().clearAll()
        db.selfDisciplinePeriodDao().clearAll()
        db.selfDisciplineCheckinDao().clearAll()
        db.selfDisciplineUrgeDao().clearAll()
        db.selfDisciplineSettingDao().clearAll()
        db.selfDisciplineMilestoneDao().clearAll()
        db.selfDisciplineInterventionDao().clearAll()
        // 睡眠 / 外部健康记录 / HC 同步游标
        db.sleepDao().clearAll()
        db.externalHealthRecordDao().clearAll()
        db.healthConnectSyncRecordDao().clearAll()
        db.healthConnectSyncStateDao().clearAll()
        db.healthConnectSyncLogDao().clearAll()
        db.healthConnectDailySnapshotDao().clearAll()
        // 用户自建品牌/菜品与食物分组
        db.userBrandDao().clearAll()
        db.userFoodGroupDao().clearAll()
        // P1-7：运动热量 2 表（配置只清用户覆盖行）+ 每日汇总缓存
        db.exerciseCalorieConfigDao().clearUserOverrides()
        db.exerciseSessionCalorieDao().clearAll()
        db.dailyHealthSummaryDao().clearAll()
        // 提案执行台账 + 审计
        db.aiProposalDao().clearExecutions()
        db.aiProposalDao().clearLogs()
        db.recognitionDao().clearAllCandidates()
        db.recognitionDao().clearAllTasks()
        db.cycleDao().clearDayLogs()
        db.cycleDao().clearPeriods()
    }

    /** AI 库整库清表（调用方保证在事务里）：9 表全清。恢复出厂与「清除全部 AI 数据」共用。 */
    suspend fun clearAiTables(aiDb: AiDatabase) {
        aiDb.aiChatDao().clearAll()
        aiDb.aiAgentTaskDao().clearAll()
        aiDb.aiAgentTaskProposalDao().clearAll()
    }
}
