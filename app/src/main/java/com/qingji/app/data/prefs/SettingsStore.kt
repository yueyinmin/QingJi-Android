package com.qingji.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

/**
 * ============================================================
 * M7 的统一偏好仓库（DataStore Preferences）
 * ------------------------------------------------------------
 * 以前设置页只是一堆点了没反应的菜单；现在每个开关都存到这里，
 * 而且是一份 Flow —— 改一下，所有订阅的界面立刻跟着变。
 *
 * 注意职责边界：
 * - 这里只存「设置项」；个人资料、体重、饮食等仍归 Room 管。
 * - API Key 不在这里，单独走 ApiKeyStore 硬件加密。
 * ============================================================
 */

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "qingji_settings"
)

object SettingsKeys {
    val THEME_MODE = stringPreferencesKey("theme_mode")            // light / dark / system
    /** QJ-HOME-UX-V2：首页显示模式 FULL / SIMPLE；空值或非法值回落 FULL */
    val HOME_DISPLAY_MODE = stringPreferencesKey("home_display_mode")
    val UNIT = stringPreferencesKey("weight_unit")                 // kg / jin / lb
    /** 每周开始：1 周一（默认）/ 7 周日，只影响日历与周统计起算 */
    val WEEK_START_DAY = intPreferencesKey("week_start_day")
    val WATER_GOAL = intPreferencesKey("water_goal_ml")
    val PROTEIN_PCT = intPreferencesKey("protein_pct")
    val CARB_PCT = intPreferencesKey("carb_pct")
    val FAT_PCT = intPreferencesKey("fat_pct")
    val EXERCISE_COMPENSATION = booleanPreferencesKey("exercise_compensation")
    /** 运动消耗补偿比例（0-100，默认 50）：设备普遍高估消耗，全额加回会让人越练越多吃 */
    val EXERCISE_COMPENSATION_PCT = intPreferencesKey("exercise_compensation_pct")
    val DIET_PREFERENCE = stringPreferencesKey("diet_preference")
    val AUTO_MEAL = booleanPreferencesKey("auto_meal")
    val CONSERVATIVE_ESTIMATE = booleanPreferencesKey("conservative_estimate")
    /** 饮料和汤自动计入饮水（识别偏好，默认关，老用户行为不变） */
    val DRINK_WATER_AUTO = booleanPreferencesKey("drink_water_auto")
    val WEIGH_REMINDER = booleanPreferencesKey("weigh_reminder")
    val FASTING_REMINDER = booleanPreferencesKey("fasting_reminder")
    /** 轻断食是否启用 */
    val FASTING_ENABLED = booleanPreferencesKey("fasting_enabled")
    /** 断食小时数：16 / 14 / 12 */
    val FASTING_PLAN_HOURS = intPreferencesKey("fasting_plan_hours")
    /** 进食窗口开始（当天第几分钟） */
    val FASTING_EAT_START = intPreferencesKey("fasting_eat_start")
    /** 进食窗口结束（当天第几分钟） */
    val FASTING_EAT_END = intPreferencesKey("fasting_eat_end")
    val KCAL_REMINDER = booleanPreferencesKey("kcal_reminder")
    val REMINDER_HOUR = intPreferencesKey("reminder_hour")
    /** 称重提醒分钟（v3.3.1：滚轮可选小时 + 分钟） */
    val REMINDER_MINUTE = intPreferencesKey("reminder_minute")
    val WEIGH_WEEKDAY = intPreferencesKey("weigh_weekday")          // 1=周一 … 7=周日
    val FAST_START_HOUR = intPreferencesKey("fast_start_hour")      // 断食开始/结束时刻
    /** 断食提醒分钟 */
    val FAST_START_MINUTE = intPreferencesKey("fast_start_minute")
    val KCAL_REMINDER_HOUR = intPreferencesKey("kcal_reminder_hour")
    /** 热量提醒分钟 */
    val KCAL_REMINDER_MINUTE = intPreferencesKey("kcal_reminder_minute")
    val TIME_ZONE = stringPreferencesKey("record_timezone")
    val ICON_VARIANT = stringPreferencesKey("icon_variant")
    val SHOW_AI_ANALYSIS = booleanPreferencesKey("show_ai_analysis")
    val SHOW_WATER_CARD = booleanPreferencesKey("show_water_card")
    /** 水杯气泡量：0 关 / 1 少 / 2 标准 / 3 多 */
    /** 主题色：green / blue / purple / orange / pink */
    val THEME_COLOR = stringPreferencesKey("theme_color")
    /** 过敏原，逗号分隔（花生,海鲜…） */
    val ALLERGENS = stringPreferencesKey("allergens")
    /** 忌口食物，逗号分隔 */
    val AVOID_FOODS = stringPreferencesKey("avoid_foods")
    /** 最长烹饪时长（分钟），0 = 不限 */
    val MAX_COOK_MINUTES = intPreferencesKey("max_cook_minutes")
    /** 是否在首页显示实时刷新率（调试/玩机用） */
    val SHOW_REFRESH_RATE = booleanPreferencesKey("show_refresh_rate")
    /** 首次引导是否完成 */
    val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
    /** AI 返回语言：zh 强制简体中文 / auto 跟随用户输入 */
    val AI_LANGUAGE = stringPreferencesKey("ai_language")
    /** 禁用所有通知（总开关） */
    val ALL_NOTIFICATIONS_DISABLED = booleanPreferencesKey("all_notifications_disabled")
    /** 自定义字体文件路径（空 = 系统默认字体） */
    val CUSTOM_FONT_PATH = stringPreferencesKey("custom_font_path")
    /** 偏好菜系，逗号分隔 */
    val CUISINES = stringPreferencesKey("cuisines")
    val WATER_BUBBLES = intPreferencesKey("water_bubbles")
    /** 首页每餐卡片是否显示蛋白/碳水/脂肪比例条 */
    val SHOW_MEAL_MACRO = booleanPreferencesKey("show_meal_macro")
    /** 首页底部是否显示「本周小结」卡片（v3.4.0） */
    val SHOW_WEEKLY_SUMMARY = booleanPreferencesKey("show_weekly_summary")
    val SHOW_QUICK_BUTTONS = booleanPreferencesKey("show_quick_buttons")
    val SHOW_WATCH_SYNC_BUTTON = booleanPreferencesKey("show_watch_sync_button")
    /** 悬浮快捷列显示的按钮 id（逗号分隔；没存过 = 默认三颗，空串 = 一颗都不显示） */
    val QUICK_ACTION_VISIBLE = stringPreferencesKey("quick_action_visible")
    val SHOW_PROGRESS_TAB = booleanPreferencesKey("show_progress_tab")
    val SHOW_DIARY_TAB = booleanPreferencesKey("show_diary_tab")
    val SHOW_MINE_TAB = booleanPreferencesKey("show_mine_tab")
    val PROGRESS_ANIMATION = booleanPreferencesKey("progress_animation")
    /** QJ-PROGRESS-V2：进度条特效样式 key（simple/comet/...）；未知值回落 simple。 */
    val PROGRESS_BAR_STYLE = stringPreferencesKey("progress_bar_style")
    /** QJ-WATERCUP-V2：水杯动效开关（波浪/气泡/按压/水位补间），独立于进度条动效。 */
    val WATER_CUP_ANIMATION = booleanPreferencesKey("water_cup_animation")
    /** 水杯样式：trapezoid 梯形（默认，旧版）/ straight 直筒。 */
    val WATER_CUP_STYLE = stringPreferencesKey("water_cup_style")
    /** 触感反馈开关（v1.5.8 分级触感）：默认开，关掉全 App 不震（系统开关另算）。 */
    val HAPTICS_ENABLED = booleanPreferencesKey("haptics_enabled")
    val SWIPE_NAVIGATE = booleanPreferencesKey("swipe_navigate")
    val PAGE_TRANSITION = booleanPreferencesKey("page_transition")
    /** 底栏悬浮 Dock 皮肤（设置 → 显示与外观）：关 = 经典通栏，开 = 悬浮圆角栏 */
    val FLOATING_BOTTOM_BAR = booleanPreferencesKey("floating_bottom_bar")
    /** v12：进展页卡片管理——卡片顺序（逗号分隔 id，空 = 默认顺序） */
    val PROGRESS_CARD_ORDER = stringPreferencesKey("progress_card_order")
    /** v12：进展页卡片管理——被隐藏的卡片 id（逗号分隔，空 = 全显示） */
    val PROGRESS_CARD_HIDDEN = stringPreferencesKey("progress_card_hidden")
    val NICKNAME = stringPreferencesKey("nickname")
    val AVATAR_PATH = stringPreferencesKey("avatar_path")

    // ---------- v3.4.0 新增 ----------
    /** 喝水提醒开关（第四类提醒，默认关，老用户行为不变） */
    val WATER_REMINDER = booleanPreferencesKey("water_reminder")
    val WATER_REMINDER_HOUR = intPreferencesKey("water_reminder_hour")
    val WATER_REMINDER_MINUTE = intPreferencesKey("water_reminder_minute")
    /** 小组件卡片背景不透明度，存百分比 30..100（用 Int 避免引 float 键） */
    val WIDGET_ALPHA = intPreferencesKey("widget_alpha")
    /** 小组件展示内容：总览卡里的饮水 / 营养条，体重卡里的体重 */
    val WIDGET_SHOW_WATER = booleanPreferencesKey("widget_show_water")
    val WIDGET_SHOW_MACRO = booleanPreferencesKey("widget_show_macro")
    val WIDGET_SHOW_WEIGHT = booleanPreferencesKey("widget_show_weight")
    /** AI 识别纠错：每行「AI原名=>用户改后名」，纯文本，不建表 */
    val AI_NAME_CORRECTIONS = stringPreferencesKey("ai_name_corrections")
    /** 份量校准样本：每行「归一化菜名\tAI克数\t用户克数\tepochDay\t显示名」，只存本机不进备份 */
    val PORTION_CALIBRATION = stringPreferencesKey("portion_calibration")
    /** 目标模式（引导第 1 问）：lose / gain / keep，影响热量预算与蛋白目标 */
    val GOAL_MODE = stringPreferencesKey("goal_mode")
    /** 轻断食生效周期，逗号分隔 1..7（周一=1），默认全选 */
    val FASTING_DAYS = stringPreferencesKey("fasting_days")
    /** 时段切换提醒：按进食窗口自动在开始/结束时提醒 */
    val FASTING_PHASE_ALERT = booleanPreferencesKey("fasting_phase_alert")
    /** 断食常驻通知：前台服务在通知栏显示已断食时长（只读现有方案，不改断食规则） */
    val FASTING_ONGOING_NOTIFICATION = booleanPreferencesKey("fasting_ongoing_notification")
    /** 自由断食开始时刻（毫秒）；0 = 当前没有进行中的自由断食。放 DataStore 所以进程重启也能恢复 */
    val FASTING_FREE_START = longPreferencesKey("fasting_free_start")
    /** 本段方案断食被进食提前结束的截止时刻（毫秒）；0 = 没有，段尾后自动失效 */
    val FASTING_PLAN_ENDED_UNTIL = longPreferencesKey("fasting_plan_ended_until")
    /** 界面语言：zh 简体中文（默认）/ en English。只影响核心页文案，未翻译条目回落中文 */
    val UI_LANGUAGE = stringPreferencesKey("ui_language")
    /**
     * AI 多服务：当前激活的 ai_config.id。默认 0 = 未配置/需迁移老 id=1。
     * 只存 ID，配置本体在 Room、Key 在加密 SP——切换服务只改这个值，不碰其它数据。
     */
    val AI_ACTIVE_PROVIDER_ID = intPreferencesKey("ai_active_provider_id")
    /**
     * 已庆祝过的成就 id（逗号分隔）。键不存在 = 还没种子：
     * 首次判定把当时已解锁的全部记为已庆祝、不弹窗，避免老用户升级后被历史成就连环弹。
     */
    val ACHIEVEMENT_CELEBRATED_IDS = stringPreferencesKey("achievement_celebrated_ids")
    /** QJ-ONBOARDING-3STEP-V1 三步引导状态；键不存在=老用户，不自动弹。 */
    val GUIDE_3STEP_STATE = stringPreferencesKey("guide_3step_state")
    /** AI 服务配置页填写引导是否看过（首次进入自动展示，可跳过，页内可重看） */
    val AI_CONFIG_GUIDE_SEEN = booleanPreferencesKey("ai_config_guide_seen")
    val COMPLETED_GUIDES = stringPreferencesKey("completed_guides")
    /** 生理周期：完整引导是否看过 / 当前阶段 regular·perimenopause·postmenopause / 平常周期天数 / 暂停预测 */
    val CYCLE_GUIDE_SEEN = booleanPreferencesKey("cycle_guide_seen")
    val CYCLE_STAGE = stringPreferencesKey("cycle_stage")
    val CYCLE_TYPICAL_DAYS = intPreferencesKey("cycle_typical_days")
    val CYCLE_PAUSE_PREDICTION = booleanPreferencesKey("cycle_pause_prediction")
    /** 生理周期功能开关：关 = 首页/月历不标生理期、周期页只留开启入口，记录保留不删（删数据是另一回事）。 */
    val CYCLE_ENABLED = booleanPreferencesKey("cycle_enabled")
    /**
     * 目标时长热量预算计划（2026-12-18）：目标体重复用档案 user_profile.targetWeight，
     * 这里只存计划时长与起点快照，不新增 Room 表、不做迁移。
     * VALUE=0 表示未启用（按固定减 500 / 增 300 算预算，老用户行为不变）；
     * UNIT=week/month；START_EPOCH_DAY/START_WEIGHT_KG 是启用/重设计划时的起点，
     * 进展页据此算已减/剩余/预计达成。单次 edit 原子写入（见 saveGoalPlan）。
     */
    val GOAL_PLAN_VALUE = intPreferencesKey("goal_plan_value")
    val GOAL_PLAN_UNIT = stringPreferencesKey("goal_plan_unit")
    val GOAL_PLAN_START_EPOCH_DAY = longPreferencesKey("goal_plan_start_epoch_day")
    val GOAL_PLAN_START_WEIGHT_KG = doublePreferencesKey("goal_plan_start_weight_kg")
    /**
     * 自定义每日目标热量（2026-12-19）：0 = 未启用，按自动预算（固定缺口/
     * 目标时长计划）；>0 = 用户在设置里定的值，覆盖自动预算并写进档案
     * dailyKcalGoal，首页/进展/小组件读档案自然一致。进备份（档案段）。
     */
    val CUSTOM_KCAL_GOAL = intPreferencesKey("custom_kcal_goal")
    /**
     * 自适应 TDEE（v1.5.6）：开关默认开，但要攒够记录门槛才真正注入预算
     * （见 AdaptiveTdeeCalculator），记录不够时行为与纯公式完全一致。
     * APPLIED_* 是上次已应用的反推值快照：限速的锚 + 运动补偿闸门的判据
     * （反推消耗已含真实运动，再加补偿是重复计算）。派生值不进备份，
     * 开关属本机偏好同字体档位口径，也不进备份。
     */
    val ADAPTIVE_TDEE_ENABLED = booleanPreferencesKey("adaptive_tdee_enabled")
    val ADAPTIVE_TDEE_APPLIED_KCAL = intPreferencesKey("adaptive_tdee_applied_kcal")
    val ADAPTIVE_TDEE_APPLIED_EPOCH_DAY = longPreferencesKey("adaptive_tdee_applied_epoch_day")
    /**
     * 每周目标速度（v1.5.6 C批，kg/周带符号：减脂负/增肌正）：
     * 0 = 未设，走旧固定缺口（减-500/增+300），老用户升级不自动改；
     * 设了替代固定缺口、不与目标时长计划/自定义叠加（优先级见
     * EnergyCalculator）。属用户目标配置，进备份（档案段）。
     */
    val WEEKLY_TARGET_KG_PER_WEEK = doublePreferencesKey("weekly_target_kg_per_week")
    /**
     * 轻记字体大小档位（2026-12-19）：0 小 / 1 标准 / 2 大 / 3 特大，
     * 见 domain.AppFontScale。不存 = 还没落档，首次打开按系统字号就近落一档后固定，
     * 之后改系统字体不影响轻记。本机显示偏好，不进备份。
     */
    val FONT_SCALE_LEVEL = intPreferencesKey("font_scale_level")
    /**
     * 无系统语音自动改 AI 转写的耗额度提示（2026-12-20）：用户点
     * 「以后不再提示」后为 true，之后自动切换不再弹提示行。本机偏好，不进备份。
     */
    val AI_TRANSCRIBE_FALLBACK_HINT_DISMISSED =
        booleanPreferencesKey("ai_transcribe_fallback_hint_dismissed")
    /**
     * 自定义背景（2026-12-20 mulin 选纯黑 A 版）：浅/深各一张图，只存
     * filesDir/backgrounds 下的相对文件名（原图删了背景不能跟着没）；
     * 蒙版不透明度百分比浅/深各记一份（浅默认 58、深默认 78，深色拉高
     * 是为接近纯黑省电）。图片本体不进备份（与自定义人物图同口径），
     * 恢复后回落默认底色。
     */
    val BACKGROUND_LIGHT_FILE = stringPreferencesKey("background_light_file")
    val BACKGROUND_DARK_FILE = stringPreferencesKey("background_dark_file")
    val BACKGROUND_MASK_LIGHT = intPreferencesKey("background_mask_light")
    val BACKGROUND_MASK_DARK = intPreferencesKey("background_mask_dark")
    /** 卡片不透明度百分比浅/深各一份（默认 92，与原固定值一致）。 */
    val BACKGROUND_CARD_LIGHT = intPreferencesKey("background_card_light")
    val BACKGROUND_CARD_DARK = intPreferencesKey("background_card_dark")
    /** 全局毛玻璃开关（默认开）：关掉全 App 卡片/玻璃面板变实心。 */
    val BACKGROUND_GLASS = booleanPreferencesKey("background_glass")
    /** 语音识别引擎：native=手机原生免Key / cloud=AI服务商转写耗额度。默认 native。 */
    val VOICE_ENGINE = stringPreferencesKey("voice_engine")
    /** 语音停顿自动发送（AI管家识别完直接发）。默认关。 */
    val VOICE_AUTO_SEND = booleanPreferencesKey("voice_auto_send")
    /**
     * 饮食贴纸描边样式（v1.5.7）：none/thin_white/thick_white/theme/shadow，
     * 见 ui.components.StickerOutlineStyle。默认细白 = 贴纸 PNG 烘焙原样，
     * 其余档渲染时变换，切换后旧贴纸同样生效。本机显示偏好，不进备份。
     */
    val STICKER_OUTLINE_STYLE = stringPreferencesKey("sticker_outline_style")
    val FLOATING_QUICK_SIDE = stringPreferencesKey("floating_quick_side")
    val FLOATING_QUICK_Y_PERCENT = intPreferencesKey("floating_quick_y_percent")
    val FLOATING_QUICK_EXPANDED = booleanPreferencesKey("floating_quick_expanded")
    /** 悬浮列锚点横向百分比 0..100；-1=从未拖过，用默认右下位置。 */
    val FLOATING_QUICK_X_PERCENT = intPreferencesKey("floating_quick_x_percent")
    val WEEKLY_AUTO_BACKUP = booleanPreferencesKey("weekly_auto_backup")
    /** 旧饮食日历模式 key：只作兼容读取，统一归一化单一混排；不进 Room、不进备份。 */
    val FOOD_CALENDAR_DISPLAY_MODE = stringPreferencesKey("food_calendar_display_mode")
}

/** 饮食日历单一混排堆叠；旧 polaroid/sticker 存值一律归一化到这里。 */
enum class FoodCalendarDisplayMode(val key: String) {
    MIXED_STACK("mixed_stack");
    companion object {
        fun fromKey(key: String?): FoodCalendarDisplayMode = MIXED_STACK
    }
}

/** 一次性读出的完整设置快照，给界面和 ViewModel 用。 */
data class QingJiSettings(
    val themeMode: String = "system",
    /** QJ-HOME-UX-V2：FULL 完整 / SIMPLE 简洁，默认与老用户升级后均为 FULL */
    val homeDisplayMode: String = "FULL",
    val unit: String = "kg",
    /** 每周开始：1 周一 / 7 周日 */
    val weekStartDay: Int = 1,
    val waterGoalMl: Int = 3200,
    /**
     * 营养素分配默认 25/50/25（蛋白/碳水/脂肪）。
     * 《中国居民膳食指南（2022）》一般成人平衡膳食供能比为蛋白 10–15%、碳水 50–65%、脂肪 20–30%，
     * 默认蛋白高于指南上限、碳水在指南下限、脂肪在范围内；这是按减脂人群定的：
     * 热量缺口期蛋白约 1.6–2.4 g/kg 体重有助于保肌（ISSN 立场声明），
     * 例 70kg 吃 1800 千卡时 25% 正好约 1.6 g/kg，与 NutritionCalculator 的 1.6 g/kg 口径一致。
     * 界面「目标与热量」页已标注指南范围，用户可自行改。
     */
    val proteinPct: Int = 25,
    val carbPct: Int = 50,
    val fatPct: Int = 25,
    val exerciseCompensation: Boolean = false,
    /** 运动消耗补偿比例 0-100，默认 50（对标竞品：全额加回会放大设备高估误差） */
    val exerciseCompensationPct: Int = 50,
    val dietPreference: String = "",
    val autoMeal: Boolean = true,
    val conservativeEstimate: Boolean = true,
    /** 饮料和汤自动计入饮水：默认关，开启后记录饮料/汤自动加一条带餐食名的饮水记录。 */
    val drinkWaterAuto: Boolean = false,
    val weighReminder: Boolean = false,
    val fastingReminder: Boolean = false,
    val fastingEnabled: Boolean = false,
    val fastingPlanHours: Int = 16,
    val fastingEatStartMinute: Int = 460,
    val fastingEatEndMinute: Int = 940,
    val kcalReminder: Boolean = false,
    val reminderHour: Int = 20,
    /** 分钟默认 0：老用户没存过新键时，行为跟以前整点提醒完全一致 */
    val reminderMinute: Int = 0,
    val weighWeekday: Int = 7,
    val fastStartHour: Int = 12,
    val fastStartMinute: Int = 0,
    val kcalReminderHour: Int = 20,
    val kcalReminderMinute: Int = 0,
    val timeZone: String = "Asia/Shanghai",
    val iconVariant: String = "default",
    val showAiAnalysis: Boolean = true,
    val showWaterCard: Boolean = true,
    val themeColor: String = "green",
    val allergens: String = "",
    val avoidFoods: String = "",
    val maxCookMinutes: Int = 0,
    val showRefreshRate: Boolean = false,
    val onboardingDone: Boolean = false,
    val aiLanguage: String = "zh",
    val allNotificationsDisabled: Boolean = false,
    val customFontPath: String = "",
    val cuisines: String = "",
    val waterBubbles: Int = 2,
    val showMealMacro: Boolean = true,
    val showWeeklySummary: Boolean = true,
    val showQuickButtons: Boolean = true,
    val showWatchSyncButton: Boolean = true,
    /** 悬浮快捷列显示的按钮 id 串；null = 没选过，走默认三颗（饮水/食物库/拍照） */
    val quickActionVisible: String? = null,
    val showProgressTab: Boolean = true,
    val showDiaryTab: Boolean = true,
    val showMineTab: Boolean = true,
    val progressAnimation: Boolean = true,
    /** QJ-PROGRESS-V2：进度条特效样式 key，默认 simple（与旧版静态细条一致）。 */
    val progressBarStyle: String = com.qingji.app.ui.components.ProgressBarStyle.DEFAULT_KEY,
    /** QJ-WATERCUP-V2：水杯动效开关，默认开（老用户行为不变）。 */
    val waterCupAnimation: Boolean = true,
    val waterCupStyle: String = com.qingji.app.ui.components.WaterCupStyle.TRAPEZOID.key,
    /** 触感反馈（v1.5.8）：默认开，与系统触感开关叠加（任一关都不震）。 */
    val hapticsEnabled: Boolean = true,
    // 一级页面左右滑动切换（默认开）
    val swipeNavigate: Boolean = true,
    // 页面切换动画（关掉只留淡入淡出，老机器更稳）
    val pageTransition: Boolean = true,
    // 悬浮底栏（Dock 皮肤），v10 起默认开：新装用户直接用悬浮款
    val floatingBottomBar: Boolean = true,
    // v12：进展页卡片管理（空串 = 默认顺序 / 全显示）
    val progressCardOrder: String = "",
    val progressCardHidden: String = "",
    val nickname: String = "轻er~",
    val avatarPath: String = "",
    // ---------- v3.4.0 新增 ----------
    val waterReminder: Boolean = false,
    val waterReminderHour: Int = 15,
    val waterReminderMinute: Int = 0,
    val widgetAlpha: Int = 100,
    val widgetShowWater: Boolean = true,
    val widgetShowMacro: Boolean = true,
    val widgetShowWeight: Boolean = true,
    val aiNameCorrections: String = "",
    val portionCalibration: String = "",
    val uiLanguage: String = "zh",
    /** 目标模式：lose / gain / keep */
    val goalMode: String = "lose",
    /** 轻断食生效周期（1..7 逗号分隔）与时段切换提醒 */
    val fastingDays: String = "1,2,3,4,5,6,7",
    val fastingPhaseAlert: Boolean = false,
    /** 断食常驻通知开关（前台服务显示计时）；自由断食开始时刻（0 = 未进行） */
    val fastingOngoingNotification: Boolean = false,
    val fastingFreeStart: Long = 0L,
    /** 本段方案断食提前结束截止（毫秒，0 = 没有）；记录进食后写入，下一段照常 */
    val fastingPlanEndedUntil: Long = 0L,
    /** 当前激活的 AI 服务 ID（0 = 未配置/待迁移）。 */
    val aiActiveProviderId: Int = 0,
    /** 已庆祝成就 id 串；null = 还没种子（与空串「种子过、当时一枚没解锁」严格区分）。 */
    val achievementCelebratedIds: String? = null,
    /** 三步引导状态；null=老用户未武装，不自动弹，只可设置重看。 */
    val guide3StepState: String? = null,
    /** AI 配置填写引导是否看过；老用户升级后首次进配置页也会看到一次，可跳过。 */
    val aiConfigGuideSeen: Boolean = false,
    /** Spotlight 已完成引导 id 集合；与 onboardingDone/版本更新标记完全独立。 */
    val completedGuides: Set<String> = emptySet(),
    val cycleGuideSeen: Boolean = false,
    val cycleStage: String = "regular",
    val cycleTypicalDays: Int = 29,
    val cyclePausePrediction: Boolean = false,
    val cycleEnabled: Boolean = true,
    /** 目标时长计划：时长数值（0=未启用）/ 单位 week·month / 起点日期与起点体重kg */
    val goalPlanValue: Int = 0,
    val goalPlanUnit: String = "month",
    val goalPlanStartEpochDay: Long = 0L,
    val goalPlanStartWeightKg: Double = 0.0,
    /** 自定义每日目标热量千卡；0 = 未启用走自动预算。 */
    val customKcalGoal: Int = 0,
    /** 自适应 TDEE 开关，默认开（门槛不够不注入，见 AdaptiveTdeeCalculator）。 */
    val adaptiveTdeeEnabled: Boolean = true,
    /** 上次已应用的自适应 TDEE 快照千卡；0 = 没应用过/已回退公式。 */
    val adaptiveTdeeAppliedKcal: Int = 0,
    /** 快照应用日期（epochDay），限速与每日刷新判据。 */
    val adaptiveTdeeAppliedEpochDay: Long = 0L,
    /** 每周目标速度 kg/周（带符号）；0 = 未设走旧固定缺口。 */
    val weeklyTargetKgPerWeek: Double = 0.0,
    /** 字体大小档位存值；null = 还没落档（首次打开按系统字号就近落档）。 */
    val fontScaleLevel: Int? = null,
    /** 无系统语音自动 AI 转写提示是否已选「以后不再提示」。 */
    val aiTranscribeFallbackHintDismissed: Boolean = false,
    /** 自定义背景图相对文件名（filesDir/backgrounds 下）；空串 = 没设，用默认底色。 */
    val backgroundLightFile: String = "",
    val backgroundDarkFile: String = "",
    /** 蒙版不透明度百分比 0..95，浅/深各一份。 */
    val backgroundMaskLight: Int = 58,
    val backgroundMaskDark: Int = 78,
    /** 卡片不透明度百分比 40..100，浅/深各一份；没设背景图也生效，弹窗/抽屉始终不透明。 */
    val backgroundCardLight: Int = 92,
    val backgroundCardDark: Int = 92,
    /** 全局毛玻璃：开=卡片半透明透背景，关=卡片实心（弹窗始终不透）。 */
    val backgroundGlass: Boolean = true,
    val voiceEngine: String = "cloud",
    val voiceAutoSend: Boolean = false,
    /** 贴纸描边样式 key，默认细白（烘焙原样）；非法值读取时回落细白。 */
    val stickerOutlineStyle: String =
        com.qingji.app.ui.components.StickerOutlineStyle.THIN_WHITE.key,
    val floatingQuickSide: String = "right",
    val floatingQuickYPercent: Int = 22,
    val floatingQuickExpanded: Boolean = true,
    /** -1 表示从未保存过悬浮位置（默认右下）；>=0 时按百分比恢复锚点。 */
    val floatingQuickXPercent: Int = -1,
    val weeklyAutoBackup: Boolean = true,
    /** 饮食日历单一混排；旧模式存值读取时归一化。 */
    val foodCalendarDisplayMode: FoodCalendarDisplayMode = FoodCalendarDisplayMode.MIXED_STACK
) {
    /**
     * 悬浮快捷列实际显示的 id 集合；没选过默认三颗，未知 id 直接忽略。
     * 存的正好是旧默认四颗（含 AI 管家）时按新默认三颗算：AI 已是首页
     * 主角区入口，默认不重复；用户自己在设置里加回过（集合不同）则照存的显示。
     */
    val quickActionVisibleIds: Set<String>
        get() {
            val stored = quickActionVisible?.split(',')?.map { it.trim() }
                ?.filter { it in QuickActionIds.ALL }?.toSet()
                ?: return QuickActionIds.DEFAULT_VISIBLE.toSet()
            return if (stored == QuickActionIds.LEGACY_DEFAULT_VISIBLE.toSet()) {
                QuickActionIds.DEFAULT_VISIBLE.toSet()
            } else {
                stored
            }
        }

    /** 计划天数；未启用或存了非法值时为 null，调用方回落固定预算。 */
    val goalPlanDays: Int?
        get() = com.qingji.app.domain.NutritionCalculator.planDays(goalPlanValue, goalPlanUnit)
}

object SettingsStore {

    /** 读全量设置；文件损坏时给默认值，绝不抛异常让 App 崩。 */
    fun observe(context: Context): Flow<QingJiSettings> =
        context.settingsDataStore.data
            .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
            .map { p ->
                QingJiSettings(
                    themeMode = p[SettingsKeys.THEME_MODE] ?: "system",
                    // 非法值统一回落 FULL，老用户没有这个 key 时也拿 FULL
                    homeDisplayMode = p[SettingsKeys.HOME_DISPLAY_MODE]
                        ?.takeIf { it == "FULL" || it == "SIMPLE" } ?: "FULL",
                    unit = com.qingji.app.domain.WeightUnit.normalize(p[SettingsKeys.UNIT]),
                    weekStartDay = com.qingji.app.domain.WeekStart.normalize(p[SettingsKeys.WEEK_START_DAY]),
                    waterGoalMl = p[SettingsKeys.WATER_GOAL] ?: 3200,
                    proteinPct = p[SettingsKeys.PROTEIN_PCT] ?: 25,
                    carbPct = p[SettingsKeys.CARB_PCT] ?: 50,
                    fatPct = p[SettingsKeys.FAT_PCT] ?: 25,
                    // 2026-11-18 修复：补偿开关以比例为唯一真源（比例 >0 即开启，
                    // 0% = 关闭）。旧逻辑只读布尔键，而设置页从来没有开关 UI，
                    // 只能调比例——导致布尔键永远是 false，补偿永远不加回额度，
                    // 主人「开了补偿但今日剩余纹丝不动」就是这里。
                    // 自适应 TDEE 已应用（且非自定义预算）时补偿自动停用：
                    // 反推消耗已含全部真实运动消耗，再按比例加回是重复计算。
                    // 比例本身保留，关自适应/切自定义后恢复；四处加回点
                    // （首页/今日表/小组件/周报）都读这个布尔，一处闸门全口径一致。
                    exerciseCompensation =
                        ((p[SettingsKeys.EXERCISE_COMPENSATION] ?: false) ||
                            (p[SettingsKeys.EXERCISE_COMPENSATION_PCT] ?: 50) > 0) &&
                            !((p[SettingsKeys.ADAPTIVE_TDEE_ENABLED] ?: true) &&
                                (p[SettingsKeys.ADAPTIVE_TDEE_APPLIED_KCAL] ?: 0) > 0 &&
                                (p[SettingsKeys.CUSTOM_KCAL_GOAL] ?: 0) <= 0),
                    exerciseCompensationPct = p[SettingsKeys.EXERCISE_COMPENSATION_PCT] ?: 50,
                    dietPreference = p[SettingsKeys.DIET_PREFERENCE] ?: "",
                    autoMeal = p[SettingsKeys.AUTO_MEAL] ?: true,
                    conservativeEstimate = p[SettingsKeys.CONSERVATIVE_ESTIMATE] ?: true,
                    drinkWaterAuto = p[SettingsKeys.DRINK_WATER_AUTO] ?: false,
                    weighReminder = p[SettingsKeys.WEIGH_REMINDER] ?: false,
                    fastingReminder = p[SettingsKeys.FASTING_REMINDER] ?: false,
                    fastingEnabled = p[SettingsKeys.FASTING_ENABLED] ?: false,
                    fastingPlanHours = p[SettingsKeys.FASTING_PLAN_HOURS] ?: 16,
                    fastingEatStartMinute = p[SettingsKeys.FASTING_EAT_START] ?: 460,
                    fastingEatEndMinute = p[SettingsKeys.FASTING_EAT_END] ?: 940,
                    kcalReminder = p[SettingsKeys.KCAL_REMINDER] ?: false,
                    reminderHour = p[SettingsKeys.REMINDER_HOUR] ?: 20,
                    reminderMinute = p[SettingsKeys.REMINDER_MINUTE] ?: 0,
                    weighWeekday = p[SettingsKeys.WEIGH_WEEKDAY] ?: 7,
                    fastStartHour = p[SettingsKeys.FAST_START_HOUR] ?: 12,
                    fastStartMinute = p[SettingsKeys.FAST_START_MINUTE] ?: 0,
                    kcalReminderHour = p[SettingsKeys.KCAL_REMINDER_HOUR] ?: 20,
                    kcalReminderMinute = p[SettingsKeys.KCAL_REMINDER_MINUTE] ?: 0,
                    timeZone = p[SettingsKeys.TIME_ZONE] ?: "Asia/Shanghai",
                    iconVariant = p[SettingsKeys.ICON_VARIANT] ?: "default",
                    showAiAnalysis = p[SettingsKeys.SHOW_AI_ANALYSIS] ?: true,
                    showWaterCard = p[SettingsKeys.SHOW_WATER_CARD] ?: true,
                    themeColor = p[SettingsKeys.THEME_COLOR] ?: "green",
                    allergens = p[SettingsKeys.ALLERGENS] ?: "",
                    avoidFoods = p[SettingsKeys.AVOID_FOODS] ?: "",
                    maxCookMinutes = p[SettingsKeys.MAX_COOK_MINUTES] ?: 0,
                    showRefreshRate = p[SettingsKeys.SHOW_REFRESH_RATE] ?: false,
                    onboardingDone = p[SettingsKeys.ONBOARDING_DONE] ?: false,
                    aiLanguage = p[SettingsKeys.AI_LANGUAGE] ?: "zh",
                    allNotificationsDisabled = p[SettingsKeys.ALL_NOTIFICATIONS_DISABLED] ?: false,
                    customFontPath = p[SettingsKeys.CUSTOM_FONT_PATH] ?: "",
                    cuisines = p[SettingsKeys.CUISINES] ?: "",
                    waterBubbles = p[SettingsKeys.WATER_BUBBLES] ?: 2,
                    showMealMacro = p[SettingsKeys.SHOW_MEAL_MACRO] ?: true,
                    showWeeklySummary = p[SettingsKeys.SHOW_WEEKLY_SUMMARY] ?: true,
                    showQuickButtons = p[SettingsKeys.SHOW_QUICK_BUTTONS] ?: true,
                    showWatchSyncButton = p[SettingsKeys.SHOW_WATCH_SYNC_BUTTON] ?: true,
                    quickActionVisible = p[SettingsKeys.QUICK_ACTION_VISIBLE],
                    showProgressTab = p[SettingsKeys.SHOW_PROGRESS_TAB] ?: true,
                    showDiaryTab = p[SettingsKeys.SHOW_DIARY_TAB] ?: true,
                    showMineTab = p[SettingsKeys.SHOW_MINE_TAB] ?: true,
                    progressAnimation = p[SettingsKeys.PROGRESS_ANIMATION] ?: true,
                    progressBarStyle = com.qingji.app.ui.components.ProgressBarStyle.fromKey(
                        p[SettingsKeys.PROGRESS_BAR_STYLE]
                    ).key,
                    waterCupAnimation = p[SettingsKeys.WATER_CUP_ANIMATION] ?: true,
                    hapticsEnabled = p[SettingsKeys.HAPTICS_ENABLED] ?: true,
                    waterCupStyle = com.qingji.app.ui.components.WaterCupStyle.fromKey(
                        p[SettingsKeys.WATER_CUP_STYLE]
                    ).key,
                    swipeNavigate = p[SettingsKeys.SWIPE_NAVIGATE] ?: true,
                    pageTransition = p[SettingsKeys.PAGE_TRANSITION] ?: true,
                    floatingBottomBar = p[SettingsKeys.FLOATING_BOTTOM_BAR] ?: true,
                    progressCardOrder = p[SettingsKeys.PROGRESS_CARD_ORDER] ?: "",
                    progressCardHidden = p[SettingsKeys.PROGRESS_CARD_HIDDEN] ?: "",
                    nickname = p[SettingsKeys.NICKNAME] ?: "轻er~",
                    avatarPath = p[SettingsKeys.AVATAR_PATH] ?: "",
                    waterReminder = p[SettingsKeys.WATER_REMINDER] ?: false,
                    waterReminderHour = p[SettingsKeys.WATER_REMINDER_HOUR] ?: 15,
                    waterReminderMinute = p[SettingsKeys.WATER_REMINDER_MINUTE] ?: 0,
                    widgetAlpha = (p[SettingsKeys.WIDGET_ALPHA] ?: 100).coerceIn(com.qingji.app.widget.WidgetSpec.ALPHA_MIN, com.qingji.app.widget.WidgetSpec.ALPHA_MAX),
                    widgetShowWater = p[SettingsKeys.WIDGET_SHOW_WATER] ?: true,
                    widgetShowMacro = p[SettingsKeys.WIDGET_SHOW_MACRO] ?: true,
                    widgetShowWeight = p[SettingsKeys.WIDGET_SHOW_WEIGHT] ?: true,
                    aiNameCorrections = p[SettingsKeys.AI_NAME_CORRECTIONS] ?: "",
                    portionCalibration = p[SettingsKeys.PORTION_CALIBRATION] ?: "",
                    uiLanguage = p[SettingsKeys.UI_LANGUAGE] ?: "zh",
                    goalMode = p[SettingsKeys.GOAL_MODE] ?: "lose",
                    fastingDays = p[SettingsKeys.FASTING_DAYS] ?: "1,2,3,4,5,6,7",
                    fastingPhaseAlert = p[SettingsKeys.FASTING_PHASE_ALERT] ?: false,
                    fastingOngoingNotification = p[SettingsKeys.FASTING_ONGOING_NOTIFICATION] ?: false,
                    fastingFreeStart = p[SettingsKeys.FASTING_FREE_START] ?: 0L,
                    fastingPlanEndedUntil = p[SettingsKeys.FASTING_PLAN_ENDED_UNTIL] ?: 0L,
                    aiActiveProviderId = p[SettingsKeys.AI_ACTIVE_PROVIDER_ID] ?: 0,
                    achievementCelebratedIds = p[SettingsKeys.ACHIEVEMENT_CELEBRATED_IDS],
                    guide3StepState = p[SettingsKeys.GUIDE_3STEP_STATE],
                    aiConfigGuideSeen = p[SettingsKeys.AI_CONFIG_GUIDE_SEEN] ?: false,
                    completedGuides = (p[SettingsKeys.COMPLETED_GUIDES]
                        ?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet()
                        ?: emptySet()) +
                        if (p[SettingsKeys.AI_CONFIG_GUIDE_SEEN] == true) setOf("ai_config") else emptySet(),
                    cycleGuideSeen = p[SettingsKeys.CYCLE_GUIDE_SEEN] ?: false,
                    cycleStage = p[SettingsKeys.CYCLE_STAGE]
                        ?.takeIf { it in setOf("regular", "perimenopause", "postmenopause") }
                        ?: "regular",
                    cycleTypicalDays = (p[SettingsKeys.CYCLE_TYPICAL_DAYS] ?: 29).coerceIn(15, 60),
                    cyclePausePrediction = p[SettingsKeys.CYCLE_PAUSE_PREDICTION] ?: false,
                    cycleEnabled = p[SettingsKeys.CYCLE_ENABLED] ?: true,
                    goalPlanValue = (p[SettingsKeys.GOAL_PLAN_VALUE] ?: 0).coerceAtLeast(0),
                    goalPlanUnit = p[SettingsKeys.GOAL_PLAN_UNIT]
                        ?.takeIf { it == "week" || it == "month" } ?: "month",
                    goalPlanStartEpochDay = p[SettingsKeys.GOAL_PLAN_START_EPOCH_DAY] ?: 0L,
                    goalPlanStartWeightKg = p[SettingsKeys.GOAL_PLAN_START_WEIGHT_KG] ?: 0.0,
                    customKcalGoal = (p[SettingsKeys.CUSTOM_KCAL_GOAL] ?: 0).coerceAtLeast(0),
                    adaptiveTdeeEnabled = p[SettingsKeys.ADAPTIVE_TDEE_ENABLED] ?: true,
                    adaptiveTdeeAppliedKcal =
                        (p[SettingsKeys.ADAPTIVE_TDEE_APPLIED_KCAL] ?: 0).coerceAtLeast(0),
                    adaptiveTdeeAppliedEpochDay =
                        (p[SettingsKeys.ADAPTIVE_TDEE_APPLIED_EPOCH_DAY] ?: 0L).coerceAtLeast(0L),
                    // 非法存值（NaN/极端）清洗到合理范围，方向与模式矛盾的
                    // 由 EnergyCalculator 在计算时判未设，这里只防脏数
                    weeklyTargetKgPerWeek =
                        (p[SettingsKeys.WEEKLY_TARGET_KG_PER_WEEK] ?: 0.0)
                            .takeIf { it.isFinite() }?.coerceIn(-1.0, 0.5) ?: 0.0,
                    // 非法存值按没落档处理，MainActivity 会重新就近落一档，绝不崩
                    fontScaleLevel = com.qingji.app.domain.AppFontScale
                        .fromStored(p[SettingsKeys.FONT_SCALE_LEVEL])?.storedValue,
                    aiTranscribeFallbackHintDismissed =
                        p[SettingsKeys.AI_TRANSCRIBE_FALLBACK_HINT_DISMISSED] ?: false,
                    backgroundLightFile = p[SettingsKeys.BACKGROUND_LIGHT_FILE] ?: "",
                    backgroundDarkFile = p[SettingsKeys.BACKGROUND_DARK_FILE] ?: "",
                    backgroundMaskLight = (p[SettingsKeys.BACKGROUND_MASK_LIGHT] ?: 58)
                        .coerceIn(0, 95),
                    backgroundMaskDark = (p[SettingsKeys.BACKGROUND_MASK_DARK] ?: 78)
                        .coerceIn(0, 95),
                    backgroundCardLight = (p[SettingsKeys.BACKGROUND_CARD_LIGHT] ?: 92)
                        .coerceIn(40, 100),
                    backgroundCardDark = (p[SettingsKeys.BACKGROUND_CARD_DARK] ?: 92)
                        .coerceIn(40, 100),
                    backgroundGlass = p[SettingsKeys.BACKGROUND_GLASS] ?: true,
                    voiceEngine = "cloud", // 语音默认只用 AI 转写，旧 native 存值归一化
                    voiceAutoSend = p[SettingsKeys.VOICE_AUTO_SEND] ?: false,
                    stickerOutlineStyle = com.qingji.app.ui.components
                        .StickerOutlineStyle.fromKey(p[SettingsKeys.STICKER_OUTLINE_STYLE]).key,
                    floatingQuickSide = p[SettingsKeys.FLOATING_QUICK_SIDE]
                        ?.takeIf { it == "left" || it == "right" } ?: "right",
                    floatingQuickYPercent = (p[SettingsKeys.FLOATING_QUICK_Y_PERCENT] ?: 22)
                        .coerceIn(0, 100),
                    floatingQuickExpanded = p[SettingsKeys.FLOATING_QUICK_EXPANDED] ?: true,
                    floatingQuickXPercent = (p[SettingsKeys.FLOATING_QUICK_X_PERCENT] ?: -1)
                        .coerceIn(-1, 100),
                    weeklyAutoBackup = p[SettingsKeys.WEEKLY_AUTO_BACKUP] ?: true,
                    foodCalendarDisplayMode = FoodCalendarDisplayMode.fromKey(
                        p[SettingsKeys.FOOD_CALENDAR_DISPLAY_MODE])
                )
            }

    suspend fun <T> set(context: Context, key: Preferences.Key<T>, value: T) {
        context.settingsDataStore.edit { it[key] = value }
    }

    /**
     * 引导完成时一次性写目标模式和昵称。
     *
     * 用单次 edit 而不是连续几次 set：DataStore 每次 edit 都是一次磁盘写，
     * 分开写既慢，中间断电还会出现「目标模式存了、昵称没存」的半截状态。
     *
     * 刻意**不碰**过敏原 / 忌口 / 菜系这三项——引导新版已经不问了，
     * 这里往里写空串会把老用户之前填过的偏好直接清掉。要改去
     * 「设置 → 饮食偏好与忌口」那个页面。
     */
    suspend fun saveOnboardingBasics(context: Context, goalMode: String, nickname: String) {
        context.settingsDataStore.edit { p ->
            p[SettingsKeys.GOAL_MODE] = goalMode
            if (nickname.isNotBlank()) p[SettingsKeys.NICKNAME] = nickname
        }
    }

    suspend fun markGuideCompleted(context: Context, guideKey: String) {
        context.settingsDataStore.edit { p ->
            val done = (p[SettingsKeys.COMPLETED_GUIDES]
                ?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.toMutableSet()
                ?: mutableSetOf())
            done += guideKey
            p[SettingsKeys.COMPLETED_GUIDES] = done.sorted().joinToString(",")
            if (guideKey == "ai_config") p[SettingsKeys.AI_CONFIG_GUIDE_SEEN] = true
        }
    }

    /** 单页重看：只清这一条 Spotlight 完成标记。 */
    suspend fun resetGuide(context: Context, guideKey: String) {
        context.settingsDataStore.edit { p ->
            val done = (p[SettingsKeys.COMPLETED_GUIDES]
                ?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.toMutableSet()
                ?: mutableSetOf())
            done -= guideKey
            if (done.isEmpty()) p.remove(SettingsKeys.COMPLETED_GUIDES)
            else p[SettingsKeys.COMPLETED_GUIDES] = done.sorted().joinToString(",")
            if (guideKey == "ai_config") p[SettingsKeys.AI_CONFIG_GUIDE_SEEN] = false
        }
    }

    /** 设置页重看：只清 Spotlight 完成集，不动 onboardingDone 与版本更新已读标记。 */
    suspend fun resetGuides(context: Context) {
        context.settingsDataStore.edit { p ->
            p.remove(SettingsKeys.COMPLETED_GUIDES)
            p[SettingsKeys.AI_CONFIG_GUIDE_SEEN] = false
        }
    }

    /** 首次设置完成：开闸 + 武装三步引导，单次 edit 原子写入。 */
    suspend fun completeOnboarding(context: Context) {
        context.settingsDataStore.edit { p ->
            p[SettingsKeys.ONBOARDING_DONE] = true
            if (p[SettingsKeys.GUIDE_3STEP_STATE] == null) {
                p[SettingsKeys.GUIDE_3STEP_STATE] = com.qingji.app.domain.Guide3StepRules.PENDING
            }
        }
    }

    /**
     * 保存/清除目标时长计划，单次 edit 原子写入四个键，避免出现
     * 「时长存了、起点没存」的半截状态。value<=0 = 清除计划（回固定预算）。
     */
    suspend fun saveGoalPlan(
        context: Context,
        value: Int,
        unit: String,
        startEpochDay: Long,
        startWeightKg: Double
    ) {
        context.settingsDataStore.edit { p ->
            if (value <= 0) {
                p.remove(SettingsKeys.GOAL_PLAN_VALUE)
                p.remove(SettingsKeys.GOAL_PLAN_UNIT)
                p.remove(SettingsKeys.GOAL_PLAN_START_EPOCH_DAY)
                p.remove(SettingsKeys.GOAL_PLAN_START_WEIGHT_KG)
            } else {
                p[SettingsKeys.GOAL_PLAN_VALUE] = value
                p[SettingsKeys.GOAL_PLAN_UNIT] = if (unit == "week") "week" else "month"
                p[SettingsKeys.GOAL_PLAN_START_EPOCH_DAY] = startEpochDay
                p[SettingsKeys.GOAL_PLAN_START_WEIGHT_KG] = startWeightKg
            }
        }
    }

    /**
     * 右下快捷列单颗显隐：单次 edit 里读当前显示串再改，避免连点两颗时
     * 后一次拿旧快照覆盖前一次（设置页连拨开关是常态）。
     * 没存过（或存的是旧默认四颗）时以新默认三颗为底再增减，
     * 第一次拨开关不会把其它默认颗弄丢，也不会把 AI 管家带回来。
     */
    suspend fun setQuickActionVisible(context: Context, id: String, visible: Boolean) {
        if (id !in QuickActionIds.ALL) return
        context.settingsDataStore.edit { p ->
            val stored = p[SettingsKeys.QUICK_ACTION_VISIBLE]
                ?.split(',')?.map { it.trim() }?.filter { it in QuickActionIds.ALL }
                ?.toMutableSet()
            val shown = if (stored == null ||
                stored == QuickActionIds.LEGACY_DEFAULT_VISIBLE.toMutableSet()
            ) {
                QuickActionIds.DEFAULT_VISIBLE.toMutableSet()
            } else {
                stored
            }
            if (visible) shown.add(id) else shown.remove(id)
            // 按固定顺序存，串内容稳定、好排查；全关存空串（与没存过严格区分）
            p[SettingsKeys.QUICK_ACTION_VISIBLE] =
                QuickActionIds.ALL.filter { it in shown }.joinToString(",")
        }
    }

    /** 导出备份时不含任何设置里的敏感内容；Key 本来也不在这里。 */
    suspend fun setFloatingQuickWindow(
        context: Context,
        side: String,
        yPercent: Int,
        expanded: Boolean,
        xPercent: Int = -1
    ) {
        context.settingsDataStore.edit { p ->
            p[SettingsKeys.FLOATING_QUICK_SIDE] = if (side == "left") "left" else "right"
            p[SettingsKeys.FLOATING_QUICK_Y_PERCENT] = yPercent.coerceIn(0, 100)
            p[SettingsKeys.FLOATING_QUICK_EXPANDED] = expanded
            p[SettingsKeys.FLOATING_QUICK_X_PERCENT] = xPercent.coerceIn(-1, 100)
        }
    }

    suspend fun setWeeklyAutoBackup(context: Context, enabled: Boolean) {
        context.settingsDataStore.edit { p -> p[SettingsKeys.WEEKLY_AUTO_BACKUP] = enabled }
    }

    suspend fun clear(context: Context) {
        context.settingsDataStore.edit { it.clear() }
    }
}

/**
 * 悬浮快捷列按钮的稳定 id（设置里逐颗勾选显示用）。
 * 候选 = 「记一笔」全部记录入口；顺序即列里从上到下的顺序，
 * 默认三颗（饮水/食物库/拍照）排在最前，其余按记一笔顺序跟在后面。
 * 存的是「显示的 id」，没存过 = 默认三颗。
 */
object QuickActionIds {
    const val WATER = "water"
    const val FOOD_LIBRARY = "food_library"
    const val PHOTO = "photo"
    const val AI_CHAT = "ai_chat"
    const val VOICE = "voice"
    const val TEXT = "text"
    const val BARCODE = "barcode"
    const val CHECKIN = "checkin"
    const val SLEEP = "sleep"
    const val AEROBIC = "aerobic"
    const val TRAINING = "training"
    const val WEIGHT = "weight"
    const val MOOD = "mood"
    val ALL: List<String> = listOf(
        WATER, FOOD_LIBRARY, PHOTO, AI_CHAT,
        VOICE, TEXT, BARCODE, CHECKIN, SLEEP, AEROBIC, TRAINING, WEIGHT, MOOD
    )
    /**
     * 默认显示三颗：饮水 / 食物库 / 拍照。
     * AI 管家自首页重排第一版起是主角区整块入口，默认不再重复放悬浮颗，
     * 设置 → 首页布局 → 快捷按钮显示里可加回。
     */
    val DEFAULT_VISIBLE: List<String> = listOf(WATER, FOOD_LIBRARY, PHOTO)

    /** 旧默认四颗（含 AI 管家）：存量正好是这套时迁移到新默认，用户自选的不动。 */
    val LEGACY_DEFAULT_VISIBLE: List<String> = listOf(WATER, FOOD_LIBRARY, PHOTO, AI_CHAT)
}
