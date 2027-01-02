package com.qingji.app.data.backup

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.room.withTransaction
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.local.entity.ExerciseEntity
import com.qingji.app.domain.AppClock
import com.qingji.app.domain.BackupFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import com.qingji.app.ui.i18n.sNow

/**
 * ============================================================
 * 数据备份 / 导出 / 导入（M9）
 * ------------------------------------------------------------
 * 三件事：
 * 1. 导出记录类 JSON（档案 / 饮食 / 体重 / 饮水 / 日记 / 围度 / 运动 / 断食 /
 *    照片条目 / 训练 / 自律等；不含设置项、搜索历史、照片文件本身、API Key），换手机能带走；
 * 2. 导出饮食记录 CSV（Excel 能直接开）；
 * 3. 从 JSON 覆盖恢复（导入前界面会弹二次确认）。
 *
 * 两条铁律：
 * - **API Key 绝不进备份**：Key 在加密存储里，这里根本读不到，也就不可能漏。
 * - 导入是「先清空再灌」，但动作库例外：302 条内置动作不清，只合并自建动作与收藏标记。
 *
 * 备份放在 App 自己的外部目录（Android/data/…/files/backup），
 * 用系统分享面板发到微信 / 网盘 / 电脑，不需要存储权限。
 * ============================================================
 */
/**
 * B1.1.2.1：恢复落库阶段产生的、必须等 Room 事务提交后才能应用的外部存储副作用。
 * 不放进 ParsedBackup，也不写新表——只是一次性把待写值带回调用方。
 */
internal data class RestoreSideEffects(
    val aiActiveProviderId: Int? = null,
    /** 自定义每日目标热量标记，事务提交后写 DataStore；null = 备份没写档案段，不动本机。 */
    val customKcalGoal: Int? = null,
    /** 每周目标速度标记，事务提交后写 DataStore；null = 备份没写档案段，不动本机。 */
    val weeklyTargetKgPerWeek: Double? = null
)

/**
 * P1-9：备份恢复会覆盖 AI 服务地址（baseUrl），而备份无签名。
 * 构造备份可把地址指向攻击者服务器，用户恢复后重填 Key，
 * Key 与健康数据就会发给对方。因此只要备份里的地址与本机现状不同
 * （含本机还没有配置、备份新带入地址），预览与恢复结果都必须显式提醒。
 * 地址相同（含仅尾斜杠差异）不提醒，避免自用恢复被噪音淹没。
 */
internal fun aiBaseUrlChangeWarnings(
    current: List<com.qingji.app.data.local.entity.AiConfig>,
    parsed: ParsedBackup
): List<String> {
    val incoming = when {
        parsed.version >= 7 && parsed.hasAiConfigs -> parsed.aiConfigs
        parsed.hasAiConfig -> listOfNotNull(parsed.aiConfig)
        else -> emptyList()
    }
    if (incoming.isEmpty()) return emptyList()
    fun norm(url: String) = url.trim().trimEnd('/')
    val currentById = current.associateBy { it.id }
    val currentUrls = current.map { norm(it.baseUrl) }.filter { it.isNotEmpty() }.toSet()
    return incoming.mapNotNull { cfg ->
        val newUrl = norm(cfg.baseUrl)
        if (newUrl.isEmpty() || newUrl in currentUrls) return@mapNotNull null
        val oldUrl = currentById[cfg.id]?.baseUrl?.let { norm(it) }?.takeIf { it.isNotEmpty() }
        val name = cfg.displayName.ifBlank { cfg.provider }
        if (oldUrl != null) {
            sNow("AI 服务地址将变更（") + name + sNow("）：") + oldUrl + " → " + newUrl +
                sNow("。覆盖导入后填入的 API Key 和健康数据会发送到新地址，请确认这是你信任的服务商；不认识就不要导入、不要填 Key。")
        } else {
            sNow("这份备份将把 AI 服务地址设为（") + name + sNow("）：") + newUrl +
                sNow("。填入的 API Key 和健康数据会发送到该地址，请确认这是你信任的服务商；不认识就不要填 Key。")
        }
    }
}

/**
 * P1-8：导出 JSON 的结果。warnings 是「这份备份不完整」的原因（如 AI 库读失败），
 * 必须一路传到导出 UI，不能只记日志后仍报成功。
 */
internal data class ExportJsonResult(
    val text: String,
    val warnings: List<String> = emptyList()
)

private const val TAG = "BackupManager"

class BackupManager(
    private val context: Context,
    /** B1.1.2.2：生产不传；测试注入独立 Room 实例，验证 importJson() 真实入口。 */
    dbOverride: AppDatabase? = null,
    /**
     * 阶段 L：AI 库同样可注入。
     * 测试如果走 `AppDatabase.get(context)` / `AiDatabase.get(context)` 这类全局单例，
     * Robolectric 下会跨测试类共用已关闭的连接（Illegal connection pointer），
     * 所以导出/恢复测试一律用内存库，不碰单例。
     */
    aiDbOverride: com.qingji.app.data.local.ai.AiDatabase? = null,
    /** B1.1.2.2：生产写真实 DataStore；测试可注入失败，验证副作用失败不误报恢复失败。 */
    private val aiSettingWriter: suspend (Int) -> Unit = { id ->
        com.qingji.app.data.prefs.SettingsStore.set(
            context, com.qingji.app.data.prefs.SettingsKeys.AI_ACTIVE_PROVIDER_ID, id
        )
    },
    /** B1.1.2.2：生产刷新真实桌面组件；测试可注入失败，验证两类日志可区分。 */
    private val widgetRefresher: () -> Unit = { com.qingji.app.widget.WidgetRefresher.refresh(context) }
) {

    private val db = dbOverride ?: AppDatabase.get(context)

    private val aiDb: com.qingji.app.data.local.ai.AiDatabase by lazy {
        aiDbOverride ?: com.qingji.app.data.local.ai.AiDatabase.get(context)
    }

    /** QJ-NEXT-A：给备份 V2 复用，不新增第二套数据库实例。 */
    internal val appContext: Context get() = context
    internal val database: AppDatabase get() = db
    internal val aiDatabase: com.qingji.app.data.local.ai.AiDatabase get() = aiDb

    /**
     * B1.1.2：恢复事务中途钩子，生产为空操作。
     * internal + 默认空操作，仅测试可注入异常；测试在训练段清表之后、灌入之前注入异常，
     * 真实验证 db.withTransaction 的整事务回滚，不暴露给业务 UI。
     */
    internal var restoreHook: suspend () -> Unit = {}

    /**
     * P1-8：AI 库读取钩子，生产为空操作。仅测试注入异常，
     * 验证 AI 库读失败时导出带 warning 上 UI、不静默报成功（关库会被 Room 重开，造不出失败）。
     */
    internal var aiBackupHook: suspend () -> Unit = {}

    /**
     * FIX-02：AI 库恢复钩子，生产为空操作。仅测试注入异常，验证主库已
     * 提交、AI 库失败时如实报跨库部分完成，而不是整单成功/整单失败。
     */
    internal var aiRestoreHook: suspend () -> Unit = {}

    /**
     * 新导出先落内部缓存暂存，不再往 Android/data 写用户文件：
     * 那里普通文件管理器进不去，导出完留一份源文件残留等于双份还找不到。
     * 暂存只供紧接着的「分享出去 / 另存到」用，另存成功即删，下次导出前清旧暂存；
     * 用户真正拿到的那份在 Download/QingJi 或他自己选的位置。
     */
    private fun backupDir(): File =
        File(context.cacheDir, "backup_export").apply { if (!exists()) mkdirs() }

    /** 旧版本导出困住的目录（Android/data/.../files/backup），只读列出供清理，不再往里写。 */
    private fun legacyBackupDir(): File {
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        return File(base, "backup")
    }

    /** 旧目录路径。普通文件管理器进不去，只留作内部/兼容用途，不再展示给用户找。 */
    fun backupDirPath(): String = legacyBackupDir().absolutePath

    /**
     * 旧目录里残留的备份/导出/日志文件（新在前）。
     * 界面列出来让用户分享/另存/删除，不用去文件管理器里翻 Android/data。
     */
    fun existingBackups(): List<File> =
        legacyBackupDir().listFiles()
            ?.filter { it.isFile && BackupFormat.isBackupFileName(it.name) }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()

    /**
     * 删一份导出源文件：只允许删旧残留目录或导出暂存目录里的文件，
     * 另存成功后清源文件不留双份，界面上的「删除」也走这里。
     */
    fun deleteExportSource(file: File): Boolean {
        val parent = runCatching { file.canonicalFile.parentFile }.getOrNull() ?: return false
        val allowed = listOf(legacyBackupDir(), backupDir())
            .mapNotNull { runCatching { it.canonicalFile }.getOrNull() }
        if (parent !in allowed) return false
        return runCatching { file.delete() }.getOrDefault(false)
    }

    /** 新导出前清掉上次的暂存源文件，缓存里不攒双份。 */
    fun clearExportStaging() {
        backupDir().listFiles()?.forEach { runCatching { it.delete() } }
    }

    // ============================================================
    // 导出
    // ============================================================

    /** 记录类 JSON 备份（不含设置项、搜索历史、照片文件、API Key）。返回文件，界面拿去分享。 */
    suspend fun exportJson(): Result<File> = withContext(Dispatchers.IO) {
        try {
            val text = buildJson().text
            val name = BackupFormat.backupFileName(
                "backup", "json", BackupFormat.stamp(AppClock.now())
            )
            val file = File(backupDir(), name)
            file.writeText(text, Charsets.UTF_8)
            Result.success(file)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * 饮食记录 CSV（Excel 能开）。
     *
     * v3.4.0 加了按月 / 按餐次筛选：
     * - month 为 null = 全部时间；
     * - mealTypes 为空 = 全部餐次。
     * 两个参数都有默认值，老调用 exportCsv() 行为完全不变。
     *
     * 这里仍然先 findAll() 再在内存里过滤，而不是改 DAO 加 SQL：
     * 饮食记录是本地单机数据，量级很小，少一条 SQL 就少一处 Room 编译期校验风险。
     */
    suspend fun exportCsv(
        month: java.time.YearMonth? = null,
        mealTypes: Set<String> = emptySet()
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val logs = db.foodLogDao().findAll().filter {
                com.qingji.app.domain.ExportFilter.matches(it.date, it.mealType, month, mealTypes)
            }
            val rows = logs.map {
                BackupFormat.CsvRow(
                    date = it.date.toString(),
                    meal = com.qingji.app.domain.MealRules.label(it.mealType),
                    name = it.foodName,
                    grams = trimNumber(it.grams),
                    kcal = trimNumber(it.kcal),
                    protein = trimNumber(it.proteinG),
                    carb = trimNumber(it.carbG),
                    fat = trimNumber(it.fatG),
                    source = it.source
                )
            }
            val name = BackupFormat.backupFileName(
                com.qingji.app.domain.ExportFilter.filePrefix(month),
                "csv",
                BackupFormat.stamp(AppClock.now())
            )
            val file = File(backupDir(), name)
            // 加 BOM：不加的话 Excel 打开中文会变乱码（这是国内最常见的坑）
            file.writeText("\uFEFF" + BackupFormat.foodLogCsv(rows), Charsets.UTF_8)
            Result.success(file)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun trimNumber(value: Double): String {
        return if (value == value.toLong().toDouble()) value.toLong().toString()
        else String.format(java.util.Locale.US, "%.1f", value)
    }

    /** 拼 JSON。手工拼是为了让备份文件可读、字段顺序稳定。 */
    private suspend fun buildJson(): ExportJsonResult {
        val warnings = mutableListOf<String>()
        val profile = db.userProfileDao().get()
        val backupSettings = com.qingji.app.data.prefs.SettingsStore
            .observe(context).first()
        val customKcalGoal = backupSettings.customKcalGoal
        val weeklyTargetKgPerWeek = backupSettings.weeklyTargetKgPerWeek
        val weights = db.weightLogDao().findAll()
        // v1.0.4：只备份「用户自己的」食物。标准食物随 App 预置，不进备份文件，
        // 备份体积从几百条缩到几条，也不会因为换食物库版本把旧数据带回来。
        val foods = db.userFoodDao().findAll()
        // v5：用户自建外卖品牌 + 菜品，换手机不丢
        val userBrands = db.userBrandDao().allBrands()
        val userBrandDishes = userBrands.flatMap { db.userBrandDao().dishesOfBrand(it.id) }
        // v6：自定义食物组 + 组食物关联，换手机不丢
        val userFoodGroups = db.userFoodGroupDao().backupGroups()
        val userFoodGroupItems = db.userFoodGroupDao().backupItems()
        val favorites = db.foodFavoriteDao().allNames()
        val foodLogs = db.foodLogDao().findAll()
        val waters = db.waterLogDao().findAll()
        val diaries = db.diaryDao().findAll()
        val usage = db.usageStatDao().findAll()
        val ai = db.aiConfigDao().getAll().firstOrNull()
        val aiConfigs = db.aiConfigDao().getAll()
        // v1.0.6：下面这五类以前完全没进备份，换手机就静默丢了（界面上还写着「全量」）
        val bodyMeasures = db.bodyMeasureDao().findAll()
        val photos = db.progressPhotoDao().findAll()
        val exercises = db.exerciseLogDao().findAll()
        val fastings = db.fastingLogDao().findAll()
        // QJ-NEXT-A 遗留修复：睡眠与外部健康记录也是用户数据，v10 起整段带走
        // v11：识别占位未终结任务 + 未确认候选（已确认走 foodLogs 段）
        val recognition = RecognitionBackup.forExport(
            db.recognitionDao().allTasks(), db.recognitionDao().allCandidates()
        )
        // v12：生理周期整段带走（敏感健康数据，恢复预览明示）
        val cycle = CycleBackup(db.cycleDao().allPeriods(), db.cycleDao().allDayLogs())
        val sleep = db.sleepDao().findAll()
        val externalHealthRecords = db.externalHealthRecordDao().findAll()
        // 只导用户自己新建的运动：预置那 30 条是 App 自带的，
        // 导回去反而会和下次启动重灌的预置打架（同名的会变成两条）
        val customPresets = db.exercisePresetDao().observeAll().first()
            .filter { it.category == com.qingji.app.domain.ExerciseCalculator.CUSTOM_CATEGORY }
        // v3：训练中心 6 张表整包带走，换手机不丢训练记录
        val training = TrainingBackup(
            exercises = db.exerciseDao().findAll(),
            plans = db.trainingPlanDao().findAll(),
            planDays = db.trainingPlanDayDao().findAll(),
            planExercises = db.planExerciseDao().findAll(),
            sessions = db.workoutSessionDao().findAll(),
            workoutExercises = db.workoutExerciseDao().findAll(),
            cardioDetails = db.workoutCardioDetailDao().findAll(),
            templates = db.trainingTemplateDao().findAll()
        )
        // v4：自律模块 7 张表整包带走，换手机不丢自律记录（settings 用已有的 getAll()）
        val selfDiscipline = SelfDisciplineBackup(
            goals = db.selfDisciplineGoalDao().findAll(),
            periods = db.selfDisciplinePeriodDao().findAll(),
            checkins = db.selfDisciplineCheckinDao().findAll(),
            urgeLogs = db.selfDisciplineUrgeDao().findAll(),
            settings = db.selfDisciplineSettingDao().getAll(),
            milestones = db.selfDisciplineMilestoneDao().findAll(),
            interventions = db.selfDisciplineInterventionDao().findAll()
        )

        val sb = StringBuilder(1024)
        sb.append("{\n")
        sb.append("  \"app\": \"qingji\",\n")
        sb.append("  \"version\": ").append(BackupFormat.VERSION).append(",\n")
        sb.append("  \"exportedAt\": ")
            .append(BackupFormat.jsonString(AppClock.now().toString())).append(",\n")
        sb.append("  \"note\": ")
            .append(BackupFormat.jsonString("不含 API Key；导入会覆盖本机记录类数据"))
            .append(",\n")

        // 档案
        sb.append("  \"profile\": ")
        sb.append(
            if (profile == null) "null" else JSONObject().apply {
                put("gender", profile.gender)
                put("birthday", profile.birthday?.toString() ?: JSONObject.NULL)
                put("heightCm", profile.heightCm)
                put("startWeight", profile.startWeight)
                put("targetWeight", profile.targetWeight)
                put("activityLevel", profile.activityLevel)
                put("dailyKcalGoal", profile.dailyKcalGoal)
                // 自定义标记随档案走：只恢复数值不恢复标记，下次改资料会被自动值冲掉
                put("customKcalGoal", customKcalGoal)
                // 每周速度同理随档案走；自适应开关/快照是本机偏好+派生值不进备份
                put("weeklyTargetKgPerWeek", weeklyTargetKgPerWeek)
                put("proteinGoalG", profile.proteinGoalG)
                put("carbGoalG", profile.carbGoalG)
                put("fatGoalG", profile.fatGoalG)
                put("waterGoalMl", profile.waterGoalMl)
                // v1.0.6：这三项以前漏了，恢复完用户设过的营养目标会变回默认
                put("fiberGoalG", profile.fiberGoalG)
                put("sodiumGoalMg", profile.sodiumGoalMg)
                put("calciumGoalMg", profile.calciumGoalMg)
                put("unit", profile.unit)
                put("createdAt", profile.createdAt)
            }.toString()
        ).append(",\n")

        sb.append("  \"weights\": ").append(
            JSONArray().apply {
                weights.forEach { w ->
                    put(JSONObject().apply {
                        put("date", w.date.toString())
                        put("weightKg", w.weightKg)
                        put("bodyFat", w.bodyFat ?: JSONObject.NULL)
                        put("note", w.note ?: JSONObject.NULL)
                        put("createdAt", w.createdAt)
                    })
                }
            }.toString()
        ).append(",\n")

        sb.append("  \"foods\": ").append(
            JSONArray().apply {
                foods.forEach { f ->
                    put(JSONObject().apply {
                        put("name", f.name)
                        put("pinyin", f.pinyin)
                        put("barcode", f.barcode ?: JSONObject.NULL)
                        put("kcalPer100g", f.kcalPer100g)
                        put("proteinPer100g", f.proteinPer100g)
                        put("carbPer100g", f.carbPer100g)
                        put("fatPer100g", f.fatPer100g)
                        // v1.0.6 之前这四列在导出端整个漏了，导入端却会读，
                        // 备份往返一定丢值。现在原样导出：数值写数值，未收录写 JSON null。
                        put("fiberPer100g", f.fiberPer100g ?: JSONObject.NULL)
                        put("sodiumMgPer100g", f.sodiumMgPer100g ?: JSONObject.NULL)
                        put("sugarPer100g", f.sugarPer100g ?: JSONObject.NULL)
                        put("calciumMgPer100g", f.calciumMgPer100g ?: JSONObject.NULL)
                        put("defaultGrams", f.defaultGrams)
                        put("source", f.source)
                        put("category", f.category)
                        put("brand", f.brand)
                        put("favorite", f.favorite)
                        put("createdAt", f.createdAt)
                        // v1.5：计量基准 + 备注，老备份缺这两键时导入端有默认值兜底
                        put("nutritionBasis", f.nutritionBasis)
                        put("note", f.note)
                    })
                }
            }.toString()
        ).append(",\n")

        // v5：用户自建外卖品牌 + 品牌菜品整段导出
        sb.append("  \"userBrands\": ").append(
            JSONArray().apply {
                userBrands.forEach { b ->
                    put(JSONObject().apply {
                        put("id", b.id)
                        put("name", b.name)
                        put("icon", b.icon)
                        put("note", b.note)
                        put("sourceLabel", b.sourceLabel)
                        put("sortOrder", b.sortOrder)
                        put("createdAt", b.createdAt)
                    })
                }
            }.toString()
        ).append(",\n")
        sb.append("  \"userBrandDishes\": ").append(
            JSONArray().apply {
                userBrandDishes.forEach { d ->
                    put(JSONObject().apply {
                        put("id", d.id)
                        put("brandId", d.brandId)
                        put("name", d.name)
                        put("category", d.category)
                        put("kcal", d.kcal)
                        put("protein", d.protein)
                        put("fat", d.fat)
                        put("carb", d.carb)
                        put("nutritionBasis", d.nutritionBasis)
                        put("servingGrams", d.servingGrams)
                        put("source", d.source)
                        put("note", d.note)
                        put("favorite", d.favorite)
                        put("createdAt", d.createdAt)
                    })
                }
            }.toString()
        ).append(",\n")

        // v6：自定义食物组 + 组食物关联整段导出
        sb.append("  \"userFoodGroups\": ").append(
            JSONArray().apply {
                userFoodGroups.forEach { g ->
                    put(JSONObject().apply {
                        put("id", g.id)
                        put("name", g.name)
                        put("coverUri", g.coverUri)
                        put("sortOrder", g.sortOrder)
                        put("createdAt", g.createdAt)
                        put("updatedAt", g.updatedAt)
                    })
                }
            }.toString()
        ).append(",\n")
        sb.append("  \"userFoodGroupItems\": ").append(
            JSONArray().apply {
                userFoodGroupItems.forEach { it2 ->
                    put(JSONObject().apply {
                        put("id", it2.id)
                        put("groupId", it2.groupId)
                        put("foodId", it2.foodId)
                        put("createdAt", it2.createdAt)
                    })
                }
            }.toString()
        ).append(",\n")

        // 收藏按名字存（标准库只读，收藏只能记在用户库里），换设备后照样能对上
        sb.append("  \"foodFavorites\": ").append(
            JSONArray().apply { favorites.forEach { put(it) } }.toString()
        ).append(",\n")

        sb.append("  \"foodLogs\": ").append(
            JSONArray().apply {
                foodLogs.forEach { l ->
                    put(JSONObject().apply {
                        put("date", l.date.toString())
                        put("mealType", l.mealType)
                        put("foodName", l.foodName)
                        put("foodNameEn", l.foodNameEn)
                        put("grams", l.grams)
                        put("kcal", l.kcal)
                        put("proteinG", l.proteinG)
                        put("carbG", l.carbG)
                        put("fatG", l.fatG)
                        // v1.0.6：这三项 + 图片路径以前漏了，恢复完纤维/钠/钙全变 0
                        put("fiberG", l.fiberG)
                        put("sodiumMg", l.sodiumMg)
                        put("calciumMg", l.calciumMg)
                        put("source", l.source)
                        put("aiConfidence", l.aiConfidence ?: JSONObject.NULL)
                        put("imagePath", l.imagePath ?: JSONObject.NULL)
                        // v1.5.7：饮食贴纸进备份（附件本体由 BackupArchive 打包，
                        // 这里只带路径引用，恢复时重映射到新文件）
                        put("stickerPath", l.stickerPath ?: JSONObject.NULL)
                        put("stickerRegion", l.stickerRegion ?: JSONObject.NULL)
                        // Room 38：贴纸 kind/算法版本进备份，恢复改名后判定不失效
                        put("stickerKind", l.stickerKind ?: JSONObject.NULL)
                        put("stickerAlgoVer", l.stickerAlgoVer)
                        put("createdAt", l.createdAt)
                    })
                }
            }.toString()
        ).append(",\n")

        sb.append("  \"water\": ").append(
            JSONArray().apply {
                waters.forEach { w ->
                    put(JSONObject().apply {
                        put("date", w.date.toString())
                        put("ml", w.ml)
                        put("createdAt", w.createdAt)
                        put("note", w.note)
                    })
                }
            }.toString()
        ).append(",\n")

        sb.append("  \"diaries\": ").append(
            JSONArray().apply {
                diaries.forEach { d ->
                    put(JSONObject().apply {
                        put("date", d.date.toString())
                        put("rating", d.rating)
                        put("mood", d.mood)
                        put("content", d.content)
                        put("imagePaths", d.imagePaths)
                        put("weightKg", d.weightKg ?: JSONObject.NULL)
                        put("updatedAt", d.updatedAt)
                    })
                }
            }.toString()
        ).append(",\n")

        sb.append("  \"usage\": ").append(
            JSONArray().apply {
                usage.forEach { u ->
                    put(JSONObject().apply {
                        put("date", u.date.toString())
                        put("type", u.type)
                        put("count", u.count)
                    })
                }
            }.toString()
        ).append(",\n")

        // AI 配置：只留服务商和模型名，Key 不在数据库里，天然导不出去。
        // aiConfig 单对象段保留给老版本读；aiConfigs 数组是多服务完整数据（v7）。
        fun aiJson(c: com.qingji.app.data.local.entity.AiConfig) = JSONObject().apply {
            put("id", c.id)
            put("displayName", c.displayName)
            put("provider", c.provider)
            put("baseUrl", c.baseUrl)
            put("textModel", c.textModel)
            put("visionModel", c.visionModel)
            put("speechModel", c.speechModel)
            put("temperature", c.temperature)
            put("timeoutSec", c.timeoutSec)
            put("dailyLimit", c.dailyLimit)
            put("enabled", c.enabled)
        }
        sb.append("  \"aiConfig\": ").append(if (ai == null) "null" else aiJson(ai).toString()).append(",\n")
        sb.append("  \"aiConfigs\": [")
        aiConfigs.forEachIndexed { idx, c ->
            if (idx > 0) sb.append(",")
            sb.append(aiJson(c).toString())
        }
        sb.append("],\n")

        // ---------- v2 新增的五段 ----------

        sb.append("  \"bodyMeasures\": ").append(
            JSONArray().apply {
                bodyMeasures.forEach { b ->
                    put(JSONObject().apply {
                        put("date", b.date.toString())
                        put("waistCm", b.waistCm ?: JSONObject.NULL)
                        put("neckCm", b.neckCm ?: JSONObject.NULL)
                        put("chestCm", b.chestCm ?: JSONObject.NULL)
                        put("hipCm", b.hipCm ?: JSONObject.NULL)
                        put("thighCm", b.thighCm ?: JSONObject.NULL)
                        put("armCm", b.armCm ?: JSONObject.NULL)
                        put("note", b.note)
                        put("createdAt", b.createdAt)
                    })
                }
            }.toString()
        ).append(",\n")

        // 照片只带路径：文件本身在 App 私有目录里，备份文件没法把 jpg 一起塞进来
        sb.append("  \"photos\": ").append(
            JSONArray().apply {
                photos.forEach { p ->
                    put(JSONObject().apply {
                        put("date", p.date.toString())
                        put("path", p.path)
                        put("note", p.note)
                        put("createdAt", p.createdAt)
                    })
                }
            }.toString()
        ).append(",\n")

        sb.append("  \"exercises\": ").append(
            JSONArray().apply {
                exercises.forEach { e ->
                    put(JSONObject().apply {
                        put("date", e.date.toString())
                        put("type", e.type)
                        put("minutes", e.minutes)
                        put("kcal", e.kcal)
                        put("steps", e.steps)
                        put("distanceKm", e.distanceKm)
                        put("sourceId", e.sourceId)
                        put("createdAt", e.createdAt)
                    })
                }
            }.toString()
        ).append(",\n")

        sb.append("  \"fastings\": ").append(
            JSONArray().apply {
                fastings.forEach { f ->
                    put(JSONObject().apply {
                        put("date", f.date.toString())
                        put("planHours", f.planHours)
                        put("eatStartMinute", f.eatStartMinute)
                        put("eatEndMinute", f.eatEndMinute)
                        put("completed", f.completed)
                        put("freeMode", f.freeMode)
                        put("actualMinutes", f.actualMinutes)
                        put("createdAt", f.createdAt)
                    })
                }
            }.toString()
        ).append(",\n")

        sb.append("  \"exercisePresets\": ").append(
            JSONArray().apply {
                customPresets.forEach { p ->
                    put(JSONObject().apply {
                        put("name", p.name)
                        put("met", p.met)
                        put("category", p.category)
                        put("favorite", p.favorite)
                    })
                }
            }.toString()
        ).append(",\n")

        // ---------- v4 新增：自律模块 7 张表 ----------
        // 放在 training 之前：training 是最后一段、结尾不带逗号，新段必须以逗号收尾，
        // 否则会拼出段段相接的非法 JSON。
        sb.append("  \"selfDiscipline\": ").append(selfDiscipline.toJson().toString()).append(",\n")

        // ---------- v3 新增：训练中心 ----------
        sb.append("  \"training\": ").append(training.toJson().toString()).append(",\n")

        // ---------- v10 新增：睡眠与外部健康记录 ----------
        sb.append("  \"sleep\": ").append(
            JSONArray().apply {
                sleep.forEach { put(HealthBackup.sleepToJson(it)) }
            }.toString()
        ).append(",\n")
        sb.append("  \"externalHealthRecords\": ").append(
            JSONArray().apply {
                externalHealthRecords.forEach { put(HealthBackup.externalToJson(it)) }
            }.toString()
        ).append(",\n")

        // ---------- v11 新增：识别占位任务 ----------
        sb.append("  \"recognition\": ").append(recognition.toJson().toString()).append(",\n")
        sb.append("  \"cycle\": ").append(cycle.toJson().toString()).append(",\n")

        // ---------- v9 新增：AI 数据（阶段 L）----------
        // 放在最后一段：上面所有段都以逗号收尾，这一段是唯一不带逗号的。
        val (aiBackup, aiWarning) = buildAiBackup()
        if (aiWarning != null) warnings += aiWarning
        sb.append("  \"aiData\": ").append(aiBackup.toJson().toString()).append("\n")

        sb.append("}\n")
        return ExportJsonResult(sb.toString(), warnings)
    }

    /**
     * 阶段 L：把 AI 库的「内容类」数据整段取出。
     *
     * 只取会话 / 消息 / 记忆 / 提醒；工具调用与 Token 用量属于过程数据，
     * 提案是待确认的展示镜像（恢复后一律作废），都不进备份。
     * AI 库读失败时返回空段——不能因为 AI 库坏了就让整份业务备份导不出来；
     * 但 P1-8 起失败原因必须作为 warning 返回并上 UI，不许静默报成功。
     */
    private suspend fun buildAiBackup(): Pair<AiBackup, String?> = runCatching {
        aiBackupHook()
        val dao = aiDb.aiChatDao()
        val conversations = dao.conversations()
        // B3：自定义人物名称/人设进备份，图片不进。读不到人格偏好时
        // customPersonas 留 null（不写键），恢复端不会误清本机人物；
        // 失败单独记日志 + warning，不拖垮整段 aiData。
        var personaWarning: String? = null
        val personaPrefs = runCatching {
            com.qingji.app.data.prefs.PersonaPrefs.observe(context).first()
        }.onFailure { e ->
            com.qingji.app.util.AppErrorLog.record(
                "备份", "自定义人物读取失败，本次备份不含自定义人物", e
            )
personaWarning = sNow("自定义人物读取失败，本次备份不含自定义人物。其他数据仍会备份；需要人物时修好后重新导出")
        }.getOrNull()
        // v1.6.0 世界书进备份。读不到时 worldBook 留 null（不写键），
        // 恢复端不会误清本机世界书；失败单独记日志 + warning，不拖垮整段。
        var worldBookWarning: String? = null
        val worldBookEntries = runCatching {
            com.qingji.app.data.prefs.WorldBookPrefs.entries(context)
        }.onFailure { e ->
            com.qingji.app.util.AppErrorLog.record(
                "备份", "世界书读取失败，本次备份不含世界书", e
            )
            worldBookWarning = sNow("世界书读取失败，本次备份不含世界书。其他数据仍会备份；需要世界书时修好后重新导出")
        }.getOrNull()
        AiBackup(
            conversations = conversations,
            messages = conversations.flatMap { dao.messages(it.id) },
            memories = aiDb.aiMemoryDao().all(),
            nudges = aiDb.aiNudgeDao().all(),
            customPersonas = personaPrefs?.customs,
            defaultPersonaId = personaPrefs?.defaultPersonaId,
            worldBook = worldBookEntries
        ) to listOfNotNull(personaWarning, worldBookWarning)
            .joinToString("\n").takeIf { it.isNotEmpty() }
    }.getOrElse { e ->
        com.qingji.app.util.AppErrorLog.record("备份", "AI 数据读取失败，本次备份不含 aiData 段内容", e)
AiBackup() to sNow("AI 数据读取失败，本次备份不含 AI 对话、记忆与提醒。业务数据仍会备份；需要 AI 数据时稍后重新导出")
    }

    // ============================================================
    // 导入（覆盖恢复）
    // ============================================================

    /**
     * 从用户选中的文件恢复。
     * 返回成功时的摘要文字（导入了多少条），失败抛异常由界面翻成中文提示。
     */
    suspend fun importJson(uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        try {
            val text = context.contentResolver.openInputStream(uri)?.use {
                it.readBytes().toString(Charsets.UTF_8)
            } ?: return@withContext Result.failure(IllegalStateException(sNow("打不开这个文件")))

            // ---------- 第一步：整份解析（完全不碰数据库） ----------
            // 这一步失败就原样返回，用户数据库一个字节都没动。
            // 旧版是把「清表」摆在最前面，解析到一半出错就变成
            // 「老数据没了、新数据只进一半」，找都找不回来。
            val parsedRaw = parseBackup(text).getOrElse {
                return@withContext Result.failure(it)
            }
            // P1-9：旧 JSON 无附件包，图片引用只保留白名单内且文件还在的；
            // 同时算出 AI 服务地址变更提醒，恢复摘要里必须带上。
            val parsed = parsedRaw.withOnlyExistingAllowedImages(
                com.qingji.app.data.local.PhotoDirs.allowedImageRoots(context)
            )
            val baseUrlWarnings = aiBaseUrlChangeWarnings(
                runCatching { db.aiConfigDao().getAll() }.getOrDefault(emptyList()), parsedRaw
            )

            // ---------- 第二步：解析全部成功，才开事务落库 ----------
            // 清「记录类」+ 灌入新数据都在 restoreInto 里，任何一步失败整事务回滚。
            // restoreInto 只返回「待应用的外部存储副作用」，不在事务内写 SettingsStore(DataStore)。
            val sideEffects = db.withTransaction {
                restoreInto(db, parsed)
            }
            // 阶段B：仅在整份恢复事务成功提交后才应用外部存储副作用/刷新。
            // 外部存储（DataStore / 桌面组件）不属于 Room 事务，无法被它回滚；
            // 这两步失败只分别记日志，绝不把已经提交的数据库恢复误报成整体失败（B1.1.2.2）。
            applySideEffects(sideEffects)

            // ---------- 第三步：AI 库（独立数据库，不在主库事务里） ----------
            // 顺序刻意放在最后：主库先提交成功，才写 AI 库。
            // 反过来如果 AI 库先写、主库回滚，会出现「对话指向一套已经不存在的记录」的错位。
            // AI 库失败不推翻已提交的业务恢复，但要如实告诉用户（摘要里加一句）。
            val aiResult = runCatching { restoreAiData(parsed) }.onFailure { e ->
                val reason = e.message ?: sNow("未知原因")
                com.qingji.app.util.AppErrorLog.record("备份", "业务数据已恢复，AI 数据恢复失败（$reason）", e)
            }
            val aiRestored = aiResult.isSuccess
            val aiWarnings = aiResult.getOrDefault(emptyList())

            Result.success(
                summaryText(parsed, aiRestored) +
                    (if (aiWarnings.isEmpty()) "" else "\n" + aiWarnings.joinToString("\n")) +
                    (if (baseUrlWarnings.isEmpty()) "" else "\n" + baseUrlWarnings.joinToString("\n"))
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * 阶段 L：恢复 AI 数据。
     *
     * 兼容：version < 9 或文件里没有 aiData 段 → 一行都不动（老备份不该清空现在的对话）。
     * 恢复后做两件收尾：
     * 1. 主库卡在 EXECUTING 的执行台账标 STALE —— 业务数据已经整包换掉，不可能再有结果；
     * 2. 记忆来源自检 —— 备份里的记忆可能指向已经不存在的消息（比如用户删过会话）。
     *
     * internal + 可注入 aiDb：单测用内存库验证，不碰真实文件库。
     */
    /**
     * @return 收尾警告（可空）。AI 库事务本身失败抛异常，调用方按跨库
     * 部分失败报告；事务已提交后的收尾（台账标 STALE / 记忆来源自检）
     * 失败只警告不抛——数据已经恢复了，不能误报成整段 AI 恢复失败。
     */
    internal suspend fun restoreAiData(
        p: ParsedBackup,
        aiDb: com.qingji.app.data.local.ai.AiDatabase = this.aiDb
    ): List<String> {
        if (p.version < AiBackup.VERSION || !p.hasAiData) return emptyList()
        aiRestoreHook()
        val now = System.currentTimeMillis()
        aiDb.withTransaction { p.aiData.restoreInto(aiDb) }
        val warnings = mutableListOf<String>()
        // B3：自定义人物名称/人设整表恢复（图片不带过来，缺失标记已在
        // 解析时打好）。老备份无此段（null）不动本机人物。写 DataStore
        // 失败只警告：AI 库已经恢复了，不能误报整段失败。
        p.aiData.customPersonas?.let { customs ->
            runCatching {
                com.qingji.app.data.prefs.PersonaPrefs.replaceCustoms(
                    context, customs, p.aiData.defaultPersonaId
                )
            }.onFailure { e ->
                val reason = e.message ?: sNow("未知原因")
                com.qingji.app.util.AppErrorLog.record(
                    "备份", "AI 数据已恢复，自定义人物恢复失败（$reason）", e
                )
                warnings += sNow("自定义人物没能恢复，不影响对话与记忆")
            }
        }
        // v1.6.0 世界书整表恢复。老备份无此段（null）不动本机世界书。
        // 写 DataStore 失败只警告：AI 库已经恢复了，不能误报整段失败。
        p.aiData.worldBook?.let { entries ->
            runCatching {
                com.qingji.app.data.prefs.WorldBookPrefs.replaceAll(context, entries)
            }.onFailure { e ->
                val reason = e.message ?: sNow("未知原因")
                com.qingji.app.util.AppErrorLog.record(
                    "备份", "AI 数据已恢复，世界书恢复失败（$reason）", e
                )
                warnings += sNow("世界书没能恢复，不影响对话与记忆")
            }
        }
        runCatching {
            db.aiProposalDao().markExecutingStale(
                status = com.qingji.app.ai.proposal.ProposalStatus.STALE,
                errorCode = "RESTORED",
                errorMessage = sNow("恢复了备份，这条执行记录已作废"),
                updatedAt = now
            )
        }.onFailure { e ->
            com.qingji.app.util.AppErrorLog.record("备份", "AI 数据已恢复，执行台账收尾失败", e)
            warnings += sNow("AI 数据已恢复，旧执行记录收尾失败，不影响对话与记忆")
        }
        runCatching {
            aiDb.aiMemoryDao().invalidateDanglingSourceRefs(now)
        }.onFailure { e ->
            com.qingji.app.util.AppErrorLog.record("备份", "AI 数据已恢复，记忆来源自检失败", e)
            warnings += sNow("AI 数据已恢复，记忆来源自检失败，不影响对话与记忆")
        }
        return warnings
    }

    /**
     * 覆盖恢复的完整落库（先清后灌），**必须**在调用方的事务里执行：
     * 中途任何一条写失败，整个事务回滚，数据库回到导入前。
     *
     * v1.1.0 覆盖恢复语义收口（任务书 P0 风险 A）：
     * - 备份 JSON 里**明确写了** profile / aiConfig 段的：有数据就覆盖，
     *   明确 null 就清空本机对应数据（导出端永远写这两个键，null = 导出设备本来就没有）；
     * - 键缺失（第三方工具生成的文件）：保留本机现状，不做猜测；
     * - API Key 依然不进备份、不恢复，保留本机安全边界。
     * 抽成 internal 并显式传库：单测可以直接灌内存 Room 验证这套语义。
     */
    internal suspend fun restoreInto(target: AppDatabase, p: ParsedBackup): RestoreSideEffects {
        // B1.1.2.1：Room 事务内只改数据库；外部存储写入攒到副作用里，事务提交后再应用。
        var pendingAiActiveProviderId: Int? = null

        // 清「记录类」+ 用户自建食物/收藏。
        // 预置运动库不动 —— 它是 App 自带的，不是用户数据。
        target.foodLogDao().clearAll()
        target.weightLogDao().clearAll()
        target.waterLogDao().clearAll()
        target.diaryDao().clearAll()
        target.usageStatDao().clearAll()
        target.userFoodDao().clearAll()
        target.foodFavoriteDao().clearAll()
        target.bodyMeasureDao().clearAll()
        target.progressPhotoDao().clearAll()
        target.exerciseLogDao().clearAll()
        target.fastingLogDao().clearAll()
        // 只清用户自建的运动，预置的 30 条留着
        target.exercisePresetDao()
            .deleteByCategory(com.qingji.app.domain.ExerciseCalculator.CUSTOM_CATEGORY)

        // v5 自建品牌段：只有 version>=5 的备份才整段覆盖，
        // 老备份（那时还没有品牌功能）导入时不清本机品牌，避免误删。
        if (p.version >= 5 && p.hasUserBrands) {
            target.userBrandDao().clearAll()
            if (p.userBrands.isNotEmpty()) target.userBrandDao().insertAllBrands(p.userBrands)
            if (p.userBrandDishes.isNotEmpty()) target.userBrandDao().insertAllDishes(p.userBrandDishes)
        }

        // v6 食物组段：只有 version>=6 的备份才整段覆盖，
        // 老备份（那时还没有食物组功能）导入时绝不清本机食物组，避免误删用户刚建的组。
        // 红线：清表绝不能放进上面「无条件清记录」那批（那批对 v1~v5 老备份也执行）。
        if (p.version >= 6 && p.hasUserFoodGroups) {
            target.userFoodGroupDao().clearAllItems()
            target.userFoodGroupDao().clearAllGroups()
            if (p.userFoodGroups.isNotEmpty()) target.userFoodGroupDao().insertAllGroups(p.userFoodGroups)
            if (p.userFoodGroupItems.isNotEmpty()) target.userFoodGroupDao().insertAllItems(p.userFoodGroupItems)
        }

        if (p.hasProfile) {
            val dao = target.userProfileDao()
            if (p.profile != null) dao.save(p.profile!!) else dao.clear()
        }
        // AI 配置：v7 多服务数组优先（整包覆盖），老备份只有单条 aiConfig 时保留为一条服务。
        // Key 仍不随备份走——恢复后若没有对应 Key，界面会显示「Key 未保存」要求重填。
        if (p.version >= 7 && p.hasAiConfigs) {
            val dao = target.aiConfigDao()
            dao.clearAll()
            p.aiConfigs.forEach { dao.save(it) }
            // 激活 ID 重新校验：指向不存在的配置时回退到第一条，没有则置 0（未配置）
            val restoredIds = p.aiConfigs.map { it.id }
            val active = com.qingji.app.data.prefs.SettingsStore.observe(context).first().aiActiveProviderId
            val valid = if (active in restoredIds) active else (restoredIds.firstOrNull() ?: 0)
            // 只记录待写值：SettingsStore 是 DataStore，属于 Room 事务之外的存储系统，
            // 在事务内 set 会导致「DB 回滚了但设置已改」的不一致（B1.1.2.1 P1）。
            pendingAiActiveProviderId = valid
        } else if (p.hasAiConfig) {
            val dao = target.aiConfigDao()
            if (p.aiConfig != null) dao.save(p.aiConfig!!) else dao.clearAll()
        }

        if (p.foods.isNotEmpty()) target.userFoodDao().insertAll(p.foods)

        // 收藏按名字存（标准库只读，收藏只能记在用户库里）
        if (p.favorites.isNotEmpty()) {
            p.favorites.forEach { name ->
                target.foodFavoriteDao().add(com.qingji.app.data.local.entity.FoodFavorite(name))
            }
        } else if (p.version < 2) {
            // v1 的老备份没有 foodFavorites 段，用「用户食物里 favorite=1」兜底
            p.foods.filter { it.favorite }.forEach {
                target.foodFavoriteDao().add(com.qingji.app.data.local.entity.FoodFavorite(it.name))
            }
        }

        if (p.foodLogs.isNotEmpty()) target.foodLogDao().insertAll(p.foodLogs)
        p.weights.forEach { target.weightLogDao().save(it) }
        p.waters.forEach { target.waterLogDao().insert(it) }
        p.diaries.forEach { target.diaryDao().save(it) }
        p.usage.forEach { target.usageStatDao().insertIfAbsent(it) }

        // v2 的五段：老备份里没有，列表是空的，这里自然什么都不做
        p.bodyMeasures.forEach { target.bodyMeasureDao().save(it) }
        p.photos.forEach { target.progressPhotoDao().insert(it) }
        p.exercises.forEach { target.exerciseLogDao().insert(it) }
        p.fastings.forEach { target.fastingLogDao().save(it) }
        p.customPresets.forEach { target.exercisePresetDao().insertOne(it) }

        // ---------- v3 训练段 ----------
        // 老备份（version < 3）里根本没有训练数据，一行都不动，避免把新记的训练清掉。
        // 段本身读坏了（hasTraining=true 但 training=null）也选择保留本机数据，宁可不覆盖。
        val t = p.training
        if (p.version >= 3 && t != null) {
            // 动作库不再 clearAll：旧备份里的 38/200 条内置动作不能把新 302 条覆盖掉。
            // 只恢复两类用户数据：自建动作（整条，用户优先）与内置动作的收藏状态。
            val exerciseDao = target.exerciseDao()
            val localNames = exerciseDao.findAll().associate { it.name to it.uuid }.toMutableMap()
            val customToRestore = mutableListOf<ExerciseEntity>()
            t.exercises.filter { !it.isBuiltIn }.forEach { backup ->
                var name = backup.name
                if (localNames[name] != null && localNames[name] != backup.uuid) {
                    var n = 2
                    while (localNames.containsKey(name)) {
                        name = backup.name + "（自建" + n + "）"
                        n++
                    }
                }
                localNames[name] = backup.uuid
                customToRestore.add(backup.copy(name = name))
            }
            if (customToRestore.isNotEmpty()) exerciseDao.insertAll(customToRestore)
            val now = System.currentTimeMillis()
            t.exercises.filter { it.isBuiltIn && it.isFavorite }.forEach {
                exerciseDao.setBuiltInFavorite(it.uuid, true, now)
            }

            target.trainingPlanDao().clearAll()
            target.trainingPlanDayDao().clearAll()
            target.planExerciseDao().clearAll()
            target.workoutSessionDao().clearAll()
            target.workoutExerciseDao().clearAll()
            target.workoutCardioDetailDao().clearAll()
            target.trainingTemplateDao().clearAll()
            // B1.1.2：训练段「已清表、未灌入」的中途点注入异常，验证整事务回滚。
            restoreHook()
            if (t.plans.isNotEmpty()) target.trainingPlanDao().insertAll(t.plans)
            if (t.planDays.isNotEmpty()) target.trainingPlanDayDao().insertAll(t.planDays)
            if (t.planExercises.isNotEmpty()) target.planExerciseDao().insertAll(t.planExercises)
            if (t.sessions.isNotEmpty()) target.workoutSessionDao().insertAll(t.sessions)
            if (t.workoutExercises.isNotEmpty()) target.workoutExerciseDao().insertAll(t.workoutExercises)
            if (t.cardioDetails.isNotEmpty()) target.workoutCardioDetailDao().insertAll(t.cardioDetails)
            t.templates.forEach { target.trainingTemplateDao().upsert(it) }
        }

        // ---------- v4 自律段 ----------
        // 和 training 一样：version < 4 的老备份没有自律数据，而模块上线后本机可能已有记录，
        // 一行都不动，避免导旧备份把新记的自律数据清掉。
        // 段读坏了（hasSelfDiscipline=true 但 sd=null）也保留本机，宁可不覆盖。
        // 红线：清表绝不能放进上面「无条件清记录」那批——那批对 v1/v2/v3 老备份也执行。
        // 清灌都在调用方的 db.withTransaction 内，保持「整份解析成功才开事务」。
        val sd = p.selfDiscipline
        if (p.version >= 4 && sd != null) {
            target.selfDisciplineGoalDao().clearAll()
            target.selfDisciplinePeriodDao().clearAll()
            target.selfDisciplineCheckinDao().clearAll()
            target.selfDisciplineUrgeDao().clearAll()
            target.selfDisciplineSettingDao().clearAll()
            target.selfDisciplineMilestoneDao().clearAll()
            target.selfDisciplineInterventionDao().clearAll()
            // 恢复顺序：goals 先 → 6 张 goalId 关联 / 子表 → settings 最后
            if (sd.goals.isNotEmpty()) target.selfDisciplineGoalDao().insertAll(sd.goals)
            if (sd.periods.isNotEmpty()) target.selfDisciplinePeriodDao().insertAll(sd.periods)
            if (sd.checkins.isNotEmpty()) target.selfDisciplineCheckinDao().insertAll(sd.checkins)
            if (sd.urgeLogs.isNotEmpty()) target.selfDisciplineUrgeDao().insertAll(sd.urgeLogs)
            if (sd.milestones.isNotEmpty()) target.selfDisciplineMilestoneDao().insertAll(sd.milestones)
            if (sd.interventions.isNotEmpty()) target.selfDisciplineInterventionDao().insertAll(sd.interventions)
            if (sd.settings.isNotEmpty()) target.selfDisciplineSettingDao().insertAll(sd.settings)
        }

        // ---------- v10 睡眠 / 外部健康记录 ----------
        // 老备份没有这两段时一行都不动，避免导旧备份把新记的健康数据清掉。
        if (p.version >= 10 && p.hasSleep) {
            target.sleepDao().clearAll()
            p.sleep.forEach { target.sleepDao().insert(it) }
        }
        if (p.version >= 10 && p.hasExternalHealthRecords) {
            target.externalHealthRecordDao().clearAll()
            // 同步游标也要清：恢复的是另一台设备的记录，旧 token 会让新记录被当成已同步跳过。
            target.healthConnectSyncRecordDao().clearAll()
            target.healthConnectSyncStateDao().clearAll()
            target.healthConnectSyncLogDao().clearAll()
            target.healthConnectDailySnapshotDao().clearAll()
            p.externalHealthRecords.forEach { target.externalHealthRecordDao().insertIgnore(it) }
        }

        // ---------- v11 识别占位任务 ----------
        // 老备份没有这段时一行不动本机任务；有段才整段覆盖。
        // 恢复不自动执行：QUEUED/RUNNING 归一为 FAILED 等待手动重试。
        if (p.version >= RecognitionBackup.VERSION && p.hasRecognition) {
            val restored = RecognitionBackup.normalizedForRestore(
                p.recognition, System.currentTimeMillis()
            )
            target.recognitionDao().clearAllCandidates()
            target.recognitionDao().clearAllTasks()
            restored.tasks.forEach { target.recognitionDao().insertTask(it) }
            if (restored.candidates.isNotEmpty()) {
                target.recognitionDao().insertCandidates(restored.candidates)
            }
        }

        // ---------- v12 生理周期 ----------
        // 老备份没有这段时一行不动本机周期数据；有段才整段覆盖。
        if (p.version >= CycleBackup.VERSION && p.hasCycle) {
            target.cycleDao().clearDayLogs()
            target.cycleDao().clearPeriods()
            p.cycle.periods.forEach { target.cycleDao().insertPeriod(it.copy(id = 0)) }
            p.cycle.dayLogs.forEach { target.cycleDao().upsertDayLog(it) }
        }

        // P1-01：备份恢复后清掉每日健康汇总缓存，否则下次查询仍读到恢复前的旧汇总。
        // 仍在调用方的 db.withTransaction 内，整份恢复失败时连带回滚。
        target.dailyHealthSummaryDao().clearAll()

        // P1-7：以前漏清的 4 张表（逐表归类见 TableClearing）。
        // 消耗账本是可重算缓存：整表清掉，重置补算门闩让恢复出的
        // 训练/运动在下次进首页/训练页时重新补算，不留旧账本串账。
        target.exerciseSessionCalorieDao().clearAll()
        com.qingji.app.data.repository.HealthRepository.resetLedgerBackfillGate()
        // 提案台账/审计：业务数据整包换掉后，旧台账指向的记录已不存在，
        // 整表清（restoreAiData 的 EXECUTING 标 STALE 在整包导入时随之无行可标）。
        target.aiProposalDao().clearExecutions()
        target.aiProposalDao().clearLogs()
        // 运动热量配置不进备份：有效 MET 覆盖与合并保留的自建动作配对，
        // 不能整表清丢用户参数；只清对应动作已不存在的孤儿覆盖行。
        target.exerciseCalorieConfigDao().deleteOrphanUserOverrides()

        return RestoreSideEffects(
            pendingAiActiveProviderId,
            customKcalGoal = if (p.hasProfile) p.customKcalGoal else null,
            weeklyTargetKgPerWeek = if (p.hasProfile) p.weeklyTargetKgPerWeek else null
        )
    }

    /**
     * 导入完成后给用户看的一句话摘要：导进了多少、哪些东西没跟过来。
     * 只统计记录类数据（含 v4 自律摘要），与「记录类 JSON」的导出范围一致。
     */
    private fun summaryText(p: ParsedBackup, aiRestored: Boolean = true): String {
        val parts = mutableListOf<String>()
        if (p.foodLogs.isNotEmpty()) parts.add(sNow("饮食 ") + (p.foodLogs.size) + sNow(" 条"))
        if (p.weights.isNotEmpty()) parts.add(sNow("体重 ") + (p.weights.size) + sNow(" 条"))
        if (p.waters.isNotEmpty()) parts.add(sNow("饮水 ") + (p.waters.size) + sNow(" 条"))
        if (p.diaries.isNotEmpty()) parts.add(sNow("日记 ") + (p.diaries.size) + sNow(" 篇"))
        if (p.bodyMeasures.isNotEmpty()) parts.add(sNow("围度 ") + (p.bodyMeasures.size) + sNow(" 次"))
        if (p.exercises.isNotEmpty()) parts.add(sNow("运动 ") + (p.exercises.size) + sNow(" 次"))
        if (p.fastings.isNotEmpty()) parts.add(sNow("断食 ") + (p.fastings.size) + sNow(" 天"))
        if (p.photos.isNotEmpty()) parts.add(sNow("照片条目 ") + (p.photos.size) + sNow(" 张"))
        if (p.foods.isNotEmpty()) parts.add(sNow("自建食物 ") + (p.foods.size) + sNow(" 种"))
        if (p.training != null && p.training.sessions.isNotEmpty()) {
            parts.add(sNow("训练 ") + (p.training.sessions.size) + sNow(" 次"))
        }
        val sd = p.selfDiscipline
        if (sd != null) {
            val total = sd.goals.size + sd.periods.size + sd.checkins.size +
                sd.urgeLogs.size + sd.settings.size + sd.milestones.size + sd.interventions.size
            if (total > 0) parts.add(sNow("自律 ") + (total) + sNow(" 条"))
        }
        val brandTotal = p.userBrands.size + p.userBrandDishes.size
        if (brandTotal > 0) parts.add(sNow("自建品牌 ") + (brandTotal) + sNow(" 条"))
        if (p.userFoodGroups.isNotEmpty()) parts.add(sNow("食物组 ") + (p.userFoodGroups.size) + sNow(" 个"))
        // 阶段 L：AI 数据（会话 / 消息 / 记忆 / 提醒）
        if (p.aiData.conversations.isNotEmpty()) parts.add(sNow("AI 会话 ") + (p.aiData.conversations.size) + sNow(" 段"))
        if (p.aiData.memories.isNotEmpty()) parts.add(sNow("AI 记忆 ") + (p.aiData.memories.size) + sNow(" 条"))
        if (p.aiData.nudges.isNotEmpty()) parts.add(sNow("管家提醒 ") + (p.aiData.nudges.size) + sNow(" 条"))
        if (!p.aiData.customPersonas.isNullOrEmpty()) {
            parts.add(sNow("自定义人物 ") + (p.aiData.customPersonas.size) + sNow(" 个"))
        }
        if (!p.aiData.worldBook.isNullOrEmpty()) {
            parts.add(sNow("世界书 ") + (p.aiData.worldBook.size) + sNow(" 条"))
        }
        if (p.sleep.isNotEmpty()) parts.add(sNow("睡眠 ") + (p.sleep.size) + sNow(" 条"))
        if (p.recognition.tasks.isNotEmpty()) {
            parts.add(sNow("识别任务 ") + (p.recognition.tasks.size) + sNow(" 个"))
        }
        if (p.cycle.periods.isNotEmpty() || p.cycle.dayLogs.isNotEmpty()) {
            parts.add(sNow("生理周期 ") + (p.cycle.periods.size) + sNow(" 段"))
        }
        if (p.externalHealthRecords.isNotEmpty()) {
            parts.add(sNow("外部健康记录 ") + (p.externalHealthRecords.size) + sNow(" 条"))
        }

        val body = if (parts.isEmpty()) sNow("这份备份里没有记录") else parts.joinToString("、")
        val photoNote = if (p.photos.isNotEmpty()) sNow("照片文件本身不在备份里，需要从旧手机把图片拷过来。") else ""
        // B3：人物图片默认不进备份，恢复后在 AI 页点提示重新选图即可。
        val personaNote = if (p.aiData.customPersonas?.any { it.imageMissing } == true) {
            sNow("自定义人物的图片不在备份里，进 AI 管家重新选一张就行。")
        } else {
            ""
        }
        // AI 库写入失败：主库已经恢复成功，不能整单报失败，但必须让用户知道
        val aiNote = if (!aiRestored) sNow("AI 对话与记忆这次没能恢复，可以稍后重试。") else ""
        return sNow("导入完成：") + (body) + "。" + (photoNote) + (personaNote) + (aiNote) + sNow(" AI Key 不随备份走，需要重新填一次。")
    }

    /** QJ-NEXT-A：备份 V2 直接复用现有 JSON 生成逻辑，避免两份序列化实现漂移。 */
    internal suspend fun exportJsonText(): String = buildJson().text

    /** P1-8：V2 导出用带 warnings 的版本，AI 库读失败要上 UI 并写 manifest。 */
    internal suspend fun exportJsonWithWarnings(): ExportJsonResult = buildJson()

    /** QJ-NEXT-A：V2 导入摘要沿用现有统计口径，不在 UI 里另写一套。 */
    internal fun restoreSummary(p: ParsedBackup, aiRestored: Boolean): String =
        summaryText(p, aiRestored)

    /**
     * QJ-NEXT-A：把 Room 事务之外的副作用统一在这里应用，并返回给用户看的警告。
     * 这些方法无法被 Room 事务回滚，所以绝不把它们误报成「恢复失败」。
     */
    internal suspend fun applySideEffects(sideEffects: RestoreSideEffects): List<String> {
        val warnings = mutableListOf<String>()
        runCatching {
            sideEffects.aiActiveProviderId?.let { id -> aiSettingWriter(id) }
        }.onFailure { e ->
            val reason = e.message ?: sNow("未知原因")
            com.qingji.app.util.AppErrorLog.record("备份", "备份恢复已提交：AI 激活服务设置写入失败（$reason），请手动检查 AI 设置", e)
            warnings += sNow("AI 激活服务设置没能写入。请去 AI 服务配置手动确认当前服务")
        }
        runCatching {
            sideEffects.customKcalGoal?.let { kcal ->
                com.qingji.app.data.prefs.SettingsStore.set(
                    context, com.qingji.app.data.prefs.SettingsKeys.CUSTOM_KCAL_GOAL, kcal
                )
            }
        }.onFailure { e ->
            val reason = e.message ?: sNow("未知原因")
            com.qingji.app.util.AppErrorLog.record("备份", "备份恢复已提交：自定义目标热量标记写入失败（$reason），请手动检查设置", e)
            warnings += sNow("自定义目标热量标记没能写入。请去设置里手动确认热量目标")
        }
        runCatching {
            sideEffects.weeklyTargetKgPerWeek?.let { weekly ->
                com.qingji.app.data.prefs.SettingsStore.set(
                    context,
                    com.qingji.app.data.prefs.SettingsKeys.WEEKLY_TARGET_KG_PER_WEEK,
                    weekly
                )
            }
        }.onFailure { e ->
            val reason = e.message ?: sNow("未知原因")
            com.qingji.app.util.AppErrorLog.record("备份", "备份恢复已提交：每周目标速度写入失败（$reason），请手动检查设置", e)
            warnings += sNow("每周目标速度没能写入。请去设置里手动确认目标速度")
        }
        runCatching { widgetRefresher() }.onFailure { e ->
            val reason = e.message ?: sNow("未知原因")
            com.qingji.app.util.AppErrorLog.record("备份", "备份恢复已提交：桌面组件刷新失败（$reason），下次进入首页会自动刷新", e)
            warnings += sNow("桌面组件这次没能刷新。下次进入首页会自动刷新")
        }
        return warnings
    }


    // ============================================================
    // 缓存统计
    // ------------------------------------------------------------
    // 分享那块（FileProvider + ACTION_SEND）已于 TASK-06 搬到
    // ui/platform/BackupShare.kt —— 数据层不再碰 Intent。
    // ============================================================

    /** 临时拍照缓存有多大。 */
    fun cacheSize(): Long {
        val dir = File(context.cacheDir, "images")
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    /**
     * 清缓存：只清「拍照临时文件」。
     * 已经保存进饮食记录/日记的照片在 filesDir/images 里，**不能删**，
     * 删了记录里的图就白了。
     */
    fun clearCache(): Long {
        val freed = cacheSize()
        val dir = File(context.cacheDir, "images")
        if (dir.exists()) dir.deleteRecursively()
        return freed
    }

    /** v1.5.7 饮食贴纸占用（filesDir/stickers 全部 PNG）。 */
    fun stickerSize(): Long {
        val dir = File(context.filesDir, com.qingji.app.data.local.PhotoDirs.STICKERS_DIR)
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    /**
     * v1.5.7 设置清缓存连带清贴纸：先清库里 stickerPath 再删文件，
     * 任一步失败都记可导出日志；记录与原图不动。
     * 清掉后旧餐不自动补生成（历史餐不补口径），新记带图餐会重新生成。
     * 返回释放字节数。
     */
    suspend fun clearStickers(): Long = withContext(Dispatchers.IO) {
        val freed = stickerSize()
        runCatching { db.foodLogDao().clearAllStickerPaths() }
            .onFailure { e ->
                com.qingji.app.util.AppErrorLog.record(
                    "饮食贴纸", "清缓存时清空贴纸路径失败：${e.message}", e
                )
            }
        val dir = File(context.filesDir, com.qingji.app.data.local.PhotoDirs.STICKERS_DIR)
        if (dir.exists()) {
            runCatching { dir.deleteRecursively() }
                .onFailure { e ->
                    com.qingji.app.util.AppErrorLog.record(
                        "饮食贴纸", "清缓存时删除贴纸文件失败：${e.message}", e
                    )
                }
            runCatching { dir.mkdirs() }
        }
        freed
    }

    /** 人类看得懂的大小文案。 */
    fun sizeText(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> String.format(java.util.Locale.US, "%.0f KB", bytes / 1024.0)
        else -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0)
    }
}
