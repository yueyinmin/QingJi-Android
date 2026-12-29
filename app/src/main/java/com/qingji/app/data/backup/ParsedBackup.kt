package com.qingji.app.data.backup

import com.qingji.app.data.local.entity.AiConfig
import com.qingji.app.data.local.entity.BodyMeasure
import com.qingji.app.data.local.entity.Diary
import com.qingji.app.data.local.entity.ExternalHealthRecordEntity
import com.qingji.app.data.local.entity.ExerciseLog
import com.qingji.app.data.local.entity.ExercisePreset
import com.qingji.app.data.local.entity.FastingLog
import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.data.local.entity.ProgressPhoto
import com.qingji.app.data.local.entity.UsageStat
import com.qingji.app.data.local.entity.UserFood
import com.qingji.app.data.local.entity.UserFoodGroup
import com.qingji.app.data.local.entity.UserFoodGroupItem
import com.qingji.app.data.local.entity.UserBrand
import com.qingji.app.data.local.entity.UserBrandDish
import com.qingji.app.data.local.entity.UserProfile
import com.qingji.app.data.local.entity.SleepRecordEntity
import com.qingji.app.data.local.entity.WaterLog
import com.qingji.app.data.local.entity.WeightLog
import org.json.JSONObject
import java.time.LocalDate

/**
 * ============================================================
 * 备份文件的解析结果 + 解析器（v1.0.6）
 * ------------------------------------------------------------
 * 为什么要把「解析」和「写库」拆开：
 *
 * 旧版 importJson 是一边解析一边写库，顺序是
 *   ① 先 DELETE 掉 7 张表 → ② 再逐表解析 JSON、逐表 INSERT。
 * 中间任何一条数据坏掉（日期不是 ISO、数字写成字符串、字段超长），
 * 异常一抛，用户就停在「老数据已删、新数据只进了一半」的状态，
 * 而且原数据永远回不来了。
 *
 * 现在改成：先把整份 JSON 全部解析成下面这个 ParsedBackup 对象
 * （这一步完全不碰数据库，失败就失败，什么都不改），
 * 解析全部成功之后，才开一个事务清表 + 落库。
 *
 * 另一个好处是这一层能在电脑上直接跑 JUnit —— 它只依赖 org.json，
 * 不需要真机、不需要 Room。
 * ============================================================
 */

/** 一份备份文件里能读到的东西。哪一段缺失就是空列表（兼容 v1 的旧备份）。 */
data class ParsedBackup(
    /** 备份文件格式版本：1 = v1.0.5 及以前的备份，2 = 本次起 */
    val version: Int = 1,
    val exportedAt: String = "",
    val profile: UserProfile? = null,
    /** v1.1.0：备份 JSON 里是否真的写了 profile 段（区分「明确无档案」与「第三方工具生成的文件缺这段」）。 */
    val hasProfile: Boolean = true,
    /** 自定义每日目标热量（档案段 customKcalGoal）；0 = 未启用/老备份没有此字段。 */
    val customKcalGoal: Int = 0,
    /** 每周目标速度 kg/周带符号（档案段 weeklyTargetKgPerWeek）；0 = 未设/老备份无此字段。 */
    val weeklyTargetKgPerWeek: Double = 0.0,
    val weights: List<WeightLog> = emptyList(),
    val foods: List<UserFood> = emptyList(),
    val favorites: List<String> = emptyList(),
    val foodLogs: List<FoodLog> = emptyList(),
    val waters: List<WaterLog> = emptyList(),
    val diaries: List<Diary> = emptyList(),
    val usage: List<UsageStat> = emptyList(),
    val aiConfig: AiConfig? = null,
    /** v1.1.0：备份 JSON 里是否真的写了 aiConfig 段。 */
    val hasAiConfig: Boolean = true,
    /** v7：AI 多服务——全部配置数组（不含 Key）。老备份无此段时为空。 */
    val aiConfigs: List<AiConfig> = emptyList(),
    val hasAiConfigs: Boolean = false,
    // ---------- v2 新增的五段 ----------
    val bodyMeasures: List<BodyMeasure> = emptyList(),
    val photos: List<ProgressPhoto> = emptyList(),
    val exercises: List<ExerciseLog> = emptyList(),
    val fastings: List<FastingLog> = emptyList(),
    /** 只装用户自己新建的运动（预置的 30 条随 APK 走，不进备份） */
    val customPresets: List<ExercisePreset> = emptyList(),
    // ---------- v3 新增：训练中心 6 张表 ----------
    /** 备份 JSON 里是否真的写了 training 段（v2 及更老的文件没有）。 */
    val hasTraining: Boolean = false,
    val training: TrainingBackup? = null,
    // ---------- v4 新增：自律模块 7 张表 ----------
    /** 备份 JSON 里是否真的写了 selfDiscipline 段（v3 及更老的文件没有）。 */
    val hasSelfDiscipline: Boolean = false,
    val selfDiscipline: SelfDisciplineBackup? = null,
    // ---------- v5 新增：用户自建外卖品牌 + 品牌菜品 ----------
    /** 备份 JSON 里是否真的写了 userBrands 段（v4 及更老的文件没有）。 */
    val hasUserBrands: Boolean = false,
    val userBrands: List<UserBrand> = emptyList(),
    val userBrandDishes: List<UserBrandDish> = emptyList(),
    // ---------- v6 新增：自定义食物组 + 组食物关联 ----------
    /** 备份 JSON 里是否真的写了 userFoodGroups 段（v5 及更老的文件没有）。 */
    val hasUserFoodGroups: Boolean = false,
    val userFoodGroups: List<UserFoodGroup> = emptyList(),
    val userFoodGroupItems: List<UserFoodGroupItem> = emptyList(),
    // ---------- v9 新增：AI 数据（会话 / 消息 / 记忆 / 提醒） ----------
    /** 备份 JSON 里是否真的写了 aiData 段（v8 及更老的文件没有）。 */
    val hasAiData: Boolean = false,
    val aiData: AiBackup = AiBackup(),
    // ---------- v10 新增：QJ-NEXT-A 遗留修复 ----------
    val hasSleep: Boolean = false,
    val sleep: List<SleepRecordEntity> = emptyList(),
    val hasExternalHealthRecords: Boolean = false,
    val externalHealthRecords: List<ExternalHealthRecordEntity> = emptyList(),
    // ---------- v11 新增：识别占位未终结任务 + 未确认候选 ----------
    val hasRecognition: Boolean = false,
    val recognition: RecognitionBackup = RecognitionBackup(),
    // ---------- v12 新增：生理周期 ----------
    val hasCycle: Boolean = false,
    val cycle: CycleBackup = CycleBackup()
) {
    /** 有没有真的读到业务数据。全是空的时候导入没意义，界面上该给个提示。 */
    val isEmpty: Boolean
        get() = profile == null && weights.isEmpty() && foodLogs.isEmpty() &&
            waters.isEmpty() && diaries.isEmpty() && bodyMeasures.isEmpty() &&
            photos.isEmpty() && exercises.isEmpty() && fastings.isEmpty() &&
            (training == null || training.isEmpty()) &&
            (selfDiscipline == null || selfDiscipline.isEmpty()) &&
            userBrands.isEmpty() && userBrandDishes.isEmpty() &&
            userFoodGroups.isEmpty() && userFoodGroupItems.isEmpty() &&
            aiData.isEmpty() && sleep.isEmpty() && externalHealthRecords.isEmpty() &&
            recognition.isEmpty() && cycle.isEmpty()

    /**
     * QJ-NEXT-A：备份 V2 把附件实体迁到新设备后，用旧路径 → 新路径的映射重写引用。
     * 映射里没有的路径原样保留（老 JSON 备份、附件缺失、非附件字符串都不会被误改）。
     */
    internal fun withRemappedAttachments(remap: Map<String, String>): ParsedBackup = copy(
        foodLogs = foodLogs.map { log ->
            val old = log.imagePath
            val oldSticker = log.stickerPath
            log.copy(
                imagePath = if (old.isNullOrEmpty()) old else remap[old] ?: old,
                stickerPath = if (oldSticker.isNullOrEmpty()) oldSticker
                    else remap[oldSticker] ?: oldSticker
            )
        },
        diaries = diaries.map { diary ->
            if (diary.imagePaths.isEmpty()) diary else diary.copy(
                imagePaths = diary.imagePaths.split(",").joinToString(",") {
                    val key = it.trim()
                    if (key.isEmpty()) it else (remap[key] ?: it)
                }
            )
        },
        photos = photos.map { photo -> photo.copy(path = remap[photo.path] ?: photo.path) },
        userFoodGroups = userFoodGroups.map { group ->
            if (group.coverUri.isEmpty()) group else group.copy(coverUri = remap[group.coverUri] ?: group.coverUri)
        },
        aiData = aiData.withRemappedAttachments(remap),
        recognition = recognition.withRemappedAttachments(remap)
    )

    /**
     * A3：图片资源化恢复。remap 里没有的引用一律清空降级为无图，
     * 不把指向不存在文件的失效路径写进库（缺失/损坏/聊天附件未打包都走这里）。
     */
    /**
     * P1-9：旧 JSON 恢复（无附件包）时，只保留「文件还在且 canonical 路径
     * 在本 App 图片目录白名单内」的图片引用，其余清空降级。
     * 否则构造备份可把数据库/备份包等沙箱文件路径写成图片引用，
     * 之后删记录或导出打包就会动到它们。
     */
    internal fun withOnlyExistingAllowedImages(roots: List<java.io.File>): ParsedBackup {
        val existing = mutableMapOf<String, String>()
        fun keep(path: String?) {
            if (!path.isNullOrBlank() &&
                com.qingji.app.data.local.PhotoDirs.isAllowedImagePath(path, roots) &&
                java.io.File(path).exists()
            ) existing[path] = path
        }
        foodLogs.forEach { keep(it.imagePath); keep(it.stickerPath) }
        diaries.forEach { d -> d.imagePaths.split(",").forEach { keep(it.trim()) } }
        photos.forEach { keep(it.path) }
        userFoodGroups.forEach { keep(it.coverUri) }
        aiData.messages.forEach { keep(it.imagePath) }
        recognition.tasks.forEach { task ->
            com.qingji.app.data.recognition.RecognitionImagePaths.decode(task.imagePathsJson)
                .forEach { keep(it.archivePath); keep(it.uploadPath) }
        }
        return withRestoredImages(existing)
    }

    internal fun withRestoredImages(remap: Map<String, String>): ParsedBackup = copy(
        foodLogs = foodLogs.map { log ->
            val old = log.imagePath
            val oldSticker = log.stickerPath
            log.copy(
                imagePath = if (old.isNullOrEmpty()) old else remap[old],
                // 贴纸附件缺失/损坏降级为无贴纸，不留死路径（原图还在，后续批次可回退原图）
                stickerPath = if (oldSticker.isNullOrEmpty()) oldSticker else remap[oldSticker]
            )
        },
        diaries = diaries.map { diary ->
            if (diary.imagePaths.isEmpty()) diary else diary.copy(
                imagePaths = diary.imagePaths.split(",")
                    .mapNotNull { remap[it.trim()] }.joinToString(",")
            )
        },
        photos = photos.map { photo -> photo.copy(path = remap[photo.path] ?: "") },
        userFoodGroups = userFoodGroups.map { group ->
            if (group.coverUri.isEmpty()) group
            else group.copy(coverUri = remap[group.coverUri] ?: "")
        },
        aiData = aiData.withRestoredImages(remap),
        recognition = recognition.withRestoredImages(remap)
    )
}

/**
 * 解析一份备份 JSON。
 *
 * 原则：
 * 1. **不抛异常给界面**，一律用 Result 包着，失败带一句中文原因；
 * 2. 单条数据坏了只跳过那一条，不牵连整份文件（比如某条体重日期写错，
 *    不该让 3000 条饮食记录一起进不来）；
 * 3. 旧版备份缺的段直接当空列表，不报错。
 */
/**
 * 备份 payload 版本推断（v1.5.9 P2 系统）。
 *
 * 旧备份/第三方工具生成的文件可能缺 version 字段：此前一律默认 1，
 * 于是文件里明明有 training/cycle 等新段，也被 version 门禁当成
 * 「那时还没有这个模块」整段丢弃。现在按实际出现的段完整推断：
 * 每段对应它引入的格式版本（见 BackupFormat 版本表），取最大值；
 * 声明值与段证据不一致时以较高者为准（段在文件里就是数据在，
 * 丢段比多读一段代价大）；两者都没有才回退 1。
 */
internal object BackupVersionInference {

    /** 段名 -> 引入该段的 payload 格式版本。新增段时必须同步加一行。 */
    val SEGMENT_VERSIONS: Map<String, Int> = linkedMapOf(
        "bodyMeasures" to 2,
        "photos" to 2,
        "exercises" to 2,
        "fastings" to 2,
        "exercisePresets" to 2,
        "training" to 3,
        "selfDiscipline" to 4,
        "userBrands" to 5,
        "userFoodGroups" to 6,
        "aiConfigs" to 7,
        "aiData" to 9,
        "sleep" to 10,
        "externalHealthRecords" to 10,
        "recognition" to 11,
        "cycle" to 12
    )

    fun infer(root: JSONObject): Int {
        val declared = root.optInt("version", 0)
        val implied = SEGMENT_VERSIONS.entries
            .filter { (segment, _) -> root.has(segment) && !root.isNull(segment) }
            .maxOfOrNull { it.value } ?: 0
        return maxOf(declared, implied, 1)
    }
}

fun parseBackup(text: String): Result<ParsedBackup> {
    val root = try {
        JSONObject(text)
    } catch (e: Exception) {
        return Result.failure(IllegalStateException("这个文件不是有效的 JSON，可能下载时损坏了"))
    }

    // 只认自家文件：别的 App 导出的 JSON 结构完全不同，硬解析会读出一堆空表
    if (root.optString("app") != "qingji") {
        return Result.failure(
            IllegalStateException("这不是轻记的备份文件（缺少 app 标记）")
        )
    }

    return try {
        Result.success(
            ParsedBackup(
                version = BackupVersionInference.infer(root),
                exportedAt = root.optString("exportedAt", ""),
                profile = parseProfile(root.optJSONObject("profile")),
                hasProfile = root.has("profile"),
                customKcalGoal = root.optJSONObject("profile")
                    ?.optInt("customKcalGoal", 0)?.coerceAtLeast(0) ?: 0,
                // 老备份没有这个字段时 optDouble 给 0 = 未设，走旧固定缺口
                weeklyTargetKgPerWeek = root.optJSONObject("profile")
                    ?.optDouble("weeklyTargetKgPerWeek", 0.0)
                    ?.takeIf { it.isFinite() }?.coerceIn(-1.0, 0.5) ?: 0.0,
                weights = parseArray(root, "weights") { o -> parseWeight(o) },
                foods = parseArray(root, "foods") { o -> parseUserFood(o) },
                favorites = parseStringArray(root, "foodFavorites"),
                foodLogs = parseArray(root, "foodLogs") { o -> parseFoodLog(o) },
                waters = parseArray(root, "water") { o -> parseWater(o) },
                diaries = parseArray(root, "diaries") { o -> parseDiary(o) },
                usage = parseArray(root, "usage") { o -> parseUsage(o) },
                aiConfig = parseAiConfig(root.optJSONObject("aiConfig")),
                hasAiConfig = root.has("aiConfig"),
                aiConfigs = parseArray(root, "aiConfigs") { o -> parseAiConfig(o) },
                hasAiConfigs = root.has("aiConfigs"),
                bodyMeasures = parseArray(root, "bodyMeasures") { o -> parseBodyMeasure(o) },
                photos = parseArray(root, "photos") { o -> parsePhoto(o) },
                exercises = parseArray(root, "exercises") { o -> parseExercise(o) },
                fastings = parseArray(root, "fastings") { o -> parseFasting(o) },
                customPresets = parseArray(root, "exercisePresets") { o -> parsePreset(o) },
                hasTraining = root.has("training"),
                training = parseTraining(root.optJSONObject("training")),
                hasSelfDiscipline = root.has("selfDiscipline"),
                selfDiscipline = parseSelfDiscipline(root.optJSONObject("selfDiscipline")),
                hasUserBrands = root.has("userBrands"),
                userBrands = parseArray(root, "userBrands") { o -> parseUserBrand(o) },
                userBrandDishes = parseArray(root, "userBrandDishes") { o -> parseUserBrandDish(o) },
                hasUserFoodGroups = root.has("userFoodGroups"),
                userFoodGroups = parseArray(root, "userFoodGroups") { o -> parseUserFoodGroup(o) },
                userFoodGroupItems = parseArray(root, "userFoodGroupItems") { o -> parseUserFoodGroupItem(o) },
                hasAiData = root.has("aiData"),
                aiData = AiBackup.fromJson(root.optJSONObject("aiData")),
                hasSleep = root.has("sleep"),
                sleep = parseArray(root, "sleep") { HealthBackup.sleepFromJson(it) },
                hasExternalHealthRecords = root.has("externalHealthRecords"),
                externalHealthRecords = parseArray(root, "externalHealthRecords") {
                    HealthBackup.externalFromJson(it)
                },
                hasRecognition = root.has("recognition"),
                recognition = RecognitionBackup.fromJson(root.optJSONObject("recognition")),
                hasCycle = root.has("cycle"),
                cycle = CycleBackup.fromJson(root.optJSONObject("cycle"))
            )
        )
    } catch (e: Exception) {
        Result.failure(IllegalStateException("备份文件内容读不了：${e.message?.take(80) ?: "格式不对"}"))
    }
}

// ============================================================
// 下面每个 parseXxx 都遵守同一个约定：
// 返回 null = 这条数据没用，跳过它，不影响其它条目
// ============================================================

private fun <T> parseArray(
    root: JSONObject,
    key: String,
    mapper: (JSONObject) -> T?
): List<T> {
    val arr = root.optJSONArray(key) ?: return emptyList()
    val out = ArrayList<T>(arr.length())
    for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        val item = try {
            mapper(obj)
        } catch (e: Exception) {
            null
        }
        if (item != null) out.add(item)
    }
    return out
}

private fun parseStringArray(root: JSONObject, key: String): List<String> {
    val arr = root.optJSONArray(key) ?: return emptyList()
    val out = ArrayList<String>(arr.length())
    for (i in 0 until arr.length()) {
        val s = arr.optString(i, "").trim()
        if (s.isNotEmpty()) out.add(s)
    }
    return out
}

/** 空串 / "null" / 解析不了都当没有，别让一条坏日期废掉整份档案。 */
private fun dateOrNull(text: String?): LocalDate? {
    val raw = text?.trim().orEmpty()
    if (raw.isEmpty() || raw == "null") return null
    return try {
        LocalDate.parse(raw)
    } catch (e: Exception) {
        null
    }
}

/** JSON 里的 null 会被 optString 读成 "null" 四个字符，这里统一当空。 */
private fun cleanText(raw: String?): String {
    val v = raw?.trim().orEmpty()
    return if (v == "null") "" else v
}

/** 可空的 Double：字段缺失时返回 null（比如体脂率没填）。 */
private fun nullableDouble(obj: JSONObject, key: String): Double? {
    if (!obj.has(key) || obj.isNull(key)) return null
    val v = obj.optDouble(key, Double.NaN)
    return if (v.isNaN() || v.isInfinite()) null else v
}

private fun parseProfile(p: JSONObject?): UserProfile? {
    if (p == null) return null
    return UserProfile(
        gender = p.optString("gender", "male").let { if (it == "female") "female" else "male" },
        birthday = dateOrNull(p.optString("birthday", "")),
        heightCm = p.optDouble("heightCm", 175.0),
        startWeight = p.optDouble("startWeight", 0.0),
        targetWeight = p.optDouble("targetWeight", 0.0),
        activityLevel = p.optInt("activityLevel", 2),
        dailyKcalGoal = p.optInt("dailyKcalGoal", 0),
        proteinGoalG = p.optInt("proteinGoalG", 0),
        carbGoalG = p.optInt("carbGoalG", 0),
        fatGoalG = p.optInt("fatGoalG", 0),
        waterGoalMl = p.optInt("waterGoalMl", 2000),
        // v1.0.6：这三项以前导出和导入都漏了，恢复完用户设过的营养目标会变回默认
        fiberGoalG = p.optInt("fiberGoalG", 25),
        sodiumGoalMg = p.optInt("sodiumGoalMg", 2000),
        calciumGoalMg = p.optInt("calciumGoalMg", 800),
        unit = p.optString("unit", "kg"),
        createdAt = p.optLong("createdAt", System.currentTimeMillis())
    )
}

private fun parseWeight(o: JSONObject): WeightLog? {
    val date = dateOrNull(o.optString("date", "")) ?: return null
    val kg = o.optDouble("weightKg", 0.0)
    // 0 或负数的体重是坏数据，宁可不导，也别让它进趋势图把曲线拽到底
    if (kg <= 0.0 || kg > 500.0) return null
    return WeightLog(
        date = date,
        weightKg = kg,
        bodyFat = nullableDouble(o, "bodyFat"),
        note = cleanText(o.optString("note", "")).takeIf { it.isNotEmpty() },
        createdAt = o.optLong("createdAt", System.currentTimeMillis())
    )
}

private fun parseUserFood(o: JSONObject): UserFood? {
    val name = o.optString("name", "").trim()
    if (name.isEmpty()) return null
    return UserFood(
        name = name,
        pinyin = o.optString("pinyin", ""),
        barcode = cleanText(o.optString("barcode", "")).takeIf { it.isNotEmpty() },
        kcalPer100g = o.optDouble("kcalPer100g", 0.0),
        proteinPer100g = o.optDouble("proteinPer100g", 0.0),
        carbPer100g = o.optDouble("carbPer100g", 0.0),
        fatPer100g = o.optDouble("fatPer100g", 0.0),
        // 四列微量营养素：键缺失 / JSON null 都读成 null（未收录），
        // 不再回落 0.0 —— 0.0 在新语义里是「确实测得为 0」，不能冒充。
        // 顺带补上以前导出端漏写、这里也漏读的 sugarPer100g。
        fiberPer100g = nullableDouble(o, "fiberPer100g"),
        sodiumMgPer100g = nullableDouble(o, "sodiumMgPer100g"),
        sugarPer100g = nullableDouble(o, "sugarPer100g"),
        calciumMgPer100g = nullableDouble(o, "calciumMgPer100g"),
        defaultGrams = o.optDouble("defaultGrams", 100.0),
        // 老备份里可能混着预置食物；拆库后一律归为用户数据，不冒充标准库
        source = o.optString("source", "user").let { if (it == "preset") "user" else it },
        category = o.optString("category", "其他"),
        brand = o.optString("brand", ""),
        favorite = o.optBoolean("favorite", false),
        createdAt = o.optLong("createdAt", System.currentTimeMillis()),
        // v1.5：老备份没有这两键，计量基准默认按「每100g」，备注默认空
        nutritionBasis = cleanText(o.optString("nutritionBasis", "PER_100G")).ifBlank { "PER_100G" },
        note = o.optString("note", "")
    )
}

/** v5：用户自建外卖品牌。老备份没有这段，不会调用到这里。 */
private fun parseUserBrand(o: JSONObject): UserBrand? {
    val name = o.optString("name", "").trim()
    if (name.isEmpty()) return null
    return UserBrand(
        id = o.optLong("id", 0L),
        name = name,
        icon = o.optString("icon", "🏪").ifBlank { "🏪" },
        note = o.optString("note", ""),
        sourceLabel = o.optString("sourceLabel", ""),
        sortOrder = o.optInt("sortOrder", 0),
        createdAt = o.optLong("createdAt", System.currentTimeMillis())
    )
}

/** v5：品牌菜品。基准/来源非法值归一到默认值。 */
private fun parseUserBrandDish(o: JSONObject): UserBrandDish? {
    val name = o.optString("name", "").trim()
    if (name.isEmpty()) return null
    return UserBrandDish(
        id = o.optLong("id", 0L),
        brandId = o.optLong("brandId", 0L),
        name = name,
        category = o.optString("category", "其他").ifBlank { "其他" },
        kcal = o.optDouble("kcal", 0.0).coerceAtLeast(0.0),
        protein = o.optDouble("protein", 0.0).coerceAtLeast(0.0),
        fat = o.optDouble("fat", 0.0).coerceAtLeast(0.0),
        carb = o.optDouble("carb", 0.0).coerceAtLeast(0.0),
        nutritionBasis = cleanText(o.optString("nutritionBasis", "PER_100G")).let {
            if (it in com.qingji.app.domain.FoodNutritionCalculator.ALL_BASIS) it else "PER_100G"
        },
        servingGrams = o.optDouble("servingGrams", 100.0).takeIf { it.isFinite() && it > 0.0 } ?: 100.0,
        source = cleanText(o.optString("source", "USER_BRAND")).let {
            if (it in com.qingji.app.domain.FoodDataSource.ALL) it else "USER_BRAND"
        },
        note = o.optString("note", ""),
        favorite = o.optBoolean("favorite", false),
        createdAt = o.optLong("createdAt", System.currentTimeMillis())
    )
}

/** v6：自定义食物组。老备份没有这段，不会调用到这里。 */
private fun parseUserFoodGroup(o: JSONObject): UserFoodGroup? {
    val name = o.optString("name", "").trim()
    if (name.isEmpty()) return null
    return UserFoodGroup(
        id = o.optLong("id", 0L),
        name = name,
        coverUri = o.optString("coverUri", ""),
        sortOrder = o.optInt("sortOrder", 0),
        createdAt = o.optLong("createdAt", System.currentTimeMillis()),
        updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
    )
}

/** v6：组与食物的关联。 */
private fun parseUserFoodGroupItem(o: JSONObject): UserFoodGroupItem? {
    val groupId = o.optLong("groupId", 0L)
    val foodId = o.optLong("foodId", 0L)
    if (groupId <= 0L || foodId <= 0L) return null
    return UserFoodGroupItem(
        id = o.optLong("id", 0L),
        groupId = groupId,
        foodId = foodId,
        createdAt = o.optLong("createdAt", System.currentTimeMillis())
    )
}

private fun parseFoodLog(o: JSONObject): FoodLog? {
    val date = dateOrNull(o.optString("date", "")) ?: return null
    val name = o.optString("foodName", "").trim()
    if (name.isEmpty()) return null
    return FoodLog(
        date = date,
        mealType = o.optString("mealType", "snack"),
        foodName = name,
        foodNameEn = o.optString("foodNameEn", "").trim(),
        grams = o.optDouble("grams", 0.0),
        kcal = o.optDouble("kcal", 0.0),
        proteinG = o.optDouble("proteinG", 0.0),
        carbG = o.optDouble("carbG", 0.0),
        fatG = o.optDouble("fatG", 0.0),
        // v1.0.6：这三项以前漏了，恢复完纤维/钠/钙全变 0
        fiberG = o.optDouble("fiberG", 0.0),
        sodiumMg = o.optDouble("sodiumMg", 0.0),
        calciumMg = o.optDouble("calciumMg", 0.0),
        source = o.optString("source", "manual"),
        aiConfidence = nullableDouble(o, "aiConfidence"),
        imagePath = cleanText(o.optString("imagePath", "")).takeIf { it.isNotEmpty() },
        // v1.5.7：旧备份没有这一项，optString 默认空 → null，兼容老包
        stickerPath = cleanText(o.optString("stickerPath", "")).takeIf { it.isNotEmpty() },
        // 一图多道菜分件区域；旧备份没有这一项 → null，贴纸走连通域分件
        stickerRegion = cleanText(o.optString("stickerRegion", "")).takeIf { it.isNotEmpty() },
        // Room 38：旧备份无此项时按旧文件名前缀推断（恢复改名前推断，之后靠列判定）
        stickerKind = cleanText(o.optString("stickerKind", "")).takeIf { it.isNotEmpty() }
            ?: com.qingji.app.data.sticker.StickerKindCodec.legacyFromFileName(
                cleanText(o.optString("stickerPath", "")).takeIf { it.isNotEmpty() }
            ),
        stickerAlgoVer = o.optInt("stickerAlgoVer", 0).coerceAtLeast(0),
        createdAt = o.optLong("createdAt", System.currentTimeMillis())
    )
}

private fun parseWater(o: JSONObject): WaterLog? {
    val date = dateOrNull(o.optString("date", "")) ?: return null
    val ml = o.optInt("ml", 0)
    if (ml <= 0) return null
    return WaterLog(
        date = date, ml = ml,
        createdAt = o.optLong("createdAt", System.currentTimeMillis()),
        note = o.optString("note", "")
    )
}

private fun parseDiary(o: JSONObject): Diary? {
    val date = dateOrNull(o.optString("date", "")) ?: return null
    return Diary(
        date = date,
        rating = o.optInt("rating", 0),
        mood = o.optString("mood", ""),
        content = o.optString("content", ""),
        imagePaths = o.optString("imagePaths", ""),
        weightKg = nullableDouble(o, "weightKg"),
        updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
    )
}

private fun parseUsage(o: JSONObject): UsageStat? {
    val date = dateOrNull(o.optString("date", "")) ?: return null
    val type = o.optString("type", "").trim()
    if (type.isEmpty()) return null
    return UsageStat(date = date, type = type, count = o.optInt("count", 0))
}

    private fun parseAiConfig(o: JSONObject?): AiConfig? {
        if (o == null) return null
        return AiConfig(
            // v7 多服务：显式 id/displayName；老备份无这些字段时 id 回落 1（老单配置）、名称空
            id = o.optInt("id", 1),
            displayName = o.optString("displayName", ""),
            provider = o.optString("provider", "custom"),
        baseUrl = o.optString("baseUrl", ""),
        textModel = o.optString("textModel", ""),
        visionModel = o.optString("visionModel", ""),
        speechModel = o.optString("speechModel", ""),
        temperature = o.optDouble("temperature", 0.2),
        timeoutSec = o.optInt("timeoutSec", 90),
        dailyLimit = o.optInt("dailyLimit", 100),
        enabled = o.optBoolean("enabled", false)
    )
}

private fun parseBodyMeasure(o: JSONObject): BodyMeasure? {
    val date = dateOrNull(o.optString("date", "")) ?: return null
    return BodyMeasure(
        date = date,
        waistCm = nullableDouble(o, "waistCm"),
        neckCm = nullableDouble(o, "neckCm"),
        chestCm = nullableDouble(o, "chestCm"),
        hipCm = nullableDouble(o, "hipCm"),
        thighCm = nullableDouble(o, "thighCm"),
        armCm = nullableDouble(o, "armCm"),
        note = o.optString("note", ""),
        createdAt = o.optLong("createdAt", System.currentTimeMillis())
    )
}

private fun parsePhoto(o: JSONObject): ProgressPhoto? {
    val date = dateOrNull(o.optString("date", "")) ?: return null
    val path = o.optString("path", "").trim()
    if (path.isEmpty()) return null
    return ProgressPhoto(
        date = date,
        path = path,
        note = o.optString("note", ""),
        createdAt = o.optLong("createdAt", System.currentTimeMillis())
    )
}

private fun parseExercise(o: JSONObject): ExerciseLog? {
    val date = dateOrNull(o.optString("date", "")) ?: return null
    val type = o.optString("type", "").trim()
    if (type.isEmpty()) return null
    return ExerciseLog(
        date = date,
        type = type,
        minutes = o.optInt("minutes", 0),
        kcal = o.optDouble("kcal", 0.0),
        // 旧备份没有这两列，读出来是 0，表示「当时确实没存」
        steps = o.optInt("steps", 0),
        distanceKm = o.optDouble("distanceKm", 0.0),
        // v1.4.2：旧备份没有 sourceId，默认空串（手动运动）；训练日记日志恢复后仍保持关联
        sourceId = o.optString("sourceId", ""),
        createdAt = o.optLong("createdAt", System.currentTimeMillis())
    )
}

private fun parseFasting(o: JSONObject): FastingLog? {
    val date = dateOrNull(o.optString("date", "")) ?: return null
    return FastingLog(
        date = date,
        planHours = o.optInt("planHours", 16),
        eatStartMinute = o.optInt("eatStartMinute", 7 * 60 + 40),
        eatEndMinute = o.optInt("eatEndMinute", 15 * 60 + 40),
        completed = o.optBoolean("completed", false),
        freeMode = o.optBoolean("freeMode", false),
        actualMinutes = o.optInt("actualMinutes", 0),
        createdAt = o.optLong("createdAt", System.currentTimeMillis())
    )
}

private fun parsePreset(o: JSONObject): ExercisePreset? {
    val name = o.optString("name", "").trim()
    if (name.isEmpty()) return null
    val met = o.optDouble("met", 0.0)
    if (met <= 0.0) return null
    return ExercisePreset(
        name = name,
        met = met,
        category = o.optString("category", "有氧"),
        favorite = o.optBoolean("favorite", false)
    )
}
