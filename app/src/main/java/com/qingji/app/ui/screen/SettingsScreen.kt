package com.qingji.app.ui.screen

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween

import android.Manifest
import androidx.compose.foundation.background
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.DinnerDining
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.ImportExport
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.MonitorWeight
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewQuilt
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qingji.app.data.backup.BackupManager
import com.qingji.app.ui.screen.settings.GroupTitle
import com.qingji.app.ui.screen.settings.RowDivider
import com.qingji.app.ui.screen.settings.SettingIconRow
import com.qingji.app.ui.screen.settings.SettingsSearchBox
import com.qingji.app.ui.screen.settings.SettingsCard
import com.qingji.app.ui.screen.settings.ToggleItem
import com.qingji.app.ui.screen.settings.ToggleDetailPage
import com.qingji.app.ui.screen.settings.OptionItem
import com.qingji.app.ui.screen.settings.OptionDetailPage
import com.qingji.app.ui.screen.settings.InfoDetailPage
import com.qingji.app.ui.screen.settings.DetailGroupTitle
import com.qingji.app.ui.screen.settings.SettingIconBadge
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.clickableNoRipple
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.viewmodel.SettingsViewModel

/**
 * ============================================================
 * 设置中心（v1.4.2 整合重构）
 * ------------------------------------------------------------
 * 本次是「入口重组」，不是删功能：
 * - 主页由 7 个一级分类收敛为 6 个（工单 P0-01）：
 *     01 个人与安全 / 02 饮食与健康 / 03 通用设置 /
 *     04 显示与交互 / 05 AI 与数据 / 06 关于轻记
 * - 主页只放这 6 张分类卡片；点进去才是具体设置项（二级弹层）。
 * - 「显示与交互」内再分 4 个二级分类：
 *     主题与外观 / 首页布局 / 导航设置 / 动效与性能
 * - 每个设置字段只有一个正式管理入口（工单 P0-03）。原主题大杂烩
 *   （ThemeSettingsPage）里重复的「进度条动效 / 首页显示开关」已拆走。
 * - 搜索升级为统一注册表：支持中文 / 模糊 / 二级项，结果显示所属分类，
 *   点一下直接打开对应设置页（工单 P1-01）。
 *
 * 所有二级项依旧用底部弹层（AppBottomSheet）：列表不销毁、返回位置不丢。
 * 复杂功能（个人资料 / 饮食偏好 / AI 配置 / 备份 / 小组件）保留独立页面。
 * ============================================================
 */

// ---------- 设置页专用配色（只在设置首页用，不改全局主题） ----------
private val SettingsIconBlue = Color(0xFF5B8DEF)
private val SettingsIconBlueLight = Color(0xFF4AA8E0)
private val SettingsIconGreen = Color(0xFF4CAF88)
private val SettingsIconOrange = Color(0xFFF2A03D)
private val SettingsIconCoral = Color(0xFFF07C6E)
private val SettingsIconPurple = Color(0xFF9B7BE0)
private val SettingsIconPink = Color(0xFFE879A6)
private val SettingsIconRed = Color(0xFFE06A6A)
private val SettingsPageBg: Color get() = com.qingji.app.ui.theme.ScreenBackground

/** 6 个一级分类 + 4 个「显示与交互」二级分类 + 各类具体设置弹层。 */
private enum class DialogKind {
    // 一级分类落地列表
    CAT_PERSONAL, CAT_HEALTH, CAT_GENERAL, CAT_DISPLAY, CAT_AI_DATA, CAT_ABOUT,
    // 显示与交互下的 4 个二级分类
    CAT_THEME, CAT_HOME_LAYOUT, CAT_NAVIGATION, CAT_MOTION,
    // 具体设置弹层
    PRIVACY, RECOGNITION, REMINDERS,
    UI_LANG, TIMEZONE, UNIT_LIST, UNIT, WEEK_START, CACHE, ICON, GUIDE_LIST, GUIDE, GUIDE_HEALTH, GUIDE_RECORD,
    PROGRESS_STYLE, PORTION_CALIBRATION, QUICK_ACTIONS, CUSTOM_BACKGROUND, VOICE, DIAGNOSTIC
}

/** 独立页面目标（这些不在弹层里，走导航回调）。 */
private enum class PageRoute { PROFILE, GOAL_CALORIE, FOOD_PREF, AI_CONFIG, BACKUP, WIDGET, HEALTH_DATA, CYCLE }

/** 一级分类卡片定义——集中管理，避免多处维护重复列表。 */
private data class CategoryDef(
    val kind: DialogKind,
    val title: String,
    val icon: ImageVector,
    val color: Color,
    /** V2.8：非空时点击卡片直达该目标，不再展开分类（用于「个人资料」这类只有一个入口的分类）。 */
    val direct: EntryDest? = null
)

/** 分类落地页里的一行入口。 */
private data class EntryRow(
    val title: String,
    val subtitle: String = "",
    val icon: ImageVector? = null,
    val iconColor: Color = SettingsIconGreen,
    val dest: EntryDest
)

/** 一行入口的目标：打开弹层 / 打开独立页。 */
private sealed interface EntryDest {
    data class Dlg(val kind: DialogKind) : EntryDest
    data class Page(val route: PageRoute) : EntryDest
}

/** 搜索注册表条目——只负责入口索引，不保存任何设置状态。 */
private data class SettingIndexItem(
    val id: String,
    val title: String,
    val keywords: List<String>,
    val category: String,
    val subCategory: String = "",
    val dest: EntryDest,
    val searchable: Boolean = true
)

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenAiConfig: () -> Unit,
    onOpenProfile: () -> Unit,
    /** 目标与热量统一页：饮食与健康四行合并成一行路标跳这里 */
    onOpenGoalCalorie: () -> Unit = {},
    /** 生理周期路标：主页在我的 → 健康组，设置里留一行 + 搜索直达（原工具页入口已挪走） */
    onOpenCycle: () -> Unit = {},
    onOpenBackup: () -> Unit,
    onOpenFoodPreference: () -> Unit = {},
    onOpenWidget: () -> Unit = {},
    onOpenHealthData: () -> Unit = {},
    modifier: Modifier = Modifier,
    vm: SettingsViewModel = viewModel(),
    /** V1：日记隐私锁设置（Activity 作用域统一状态）。 */
    privacyVm: com.qingji.app.ui.viewmodel.DiaryPrivacyViewModel? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by vm.settings.collectAsState()
    val message by vm.message.collectAsState()

    var dialog by remember { mutableStateOf<DialogKind?>(null) }
    // 一级分类页面内就地展开（用户反馈：点分类弹 bottom sheet 很繁琐）。
    // 用户反馈：点开一个分类后点别的，原来那个会自动收起不合理——改为多个可同时展开。
    var expandedCategories by remember { mutableStateOf(setOf<DialogKind>()) }
    var cacheSize by remember { mutableStateOf(0L) }
    val backup = remember { BackupManager(context) }

    LaunchedEffect(message) {
        message?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            vm.consumeMessage()
        }
    }
    LaunchedEffect(dialog) {
        if (dialog == DialogKind.CACHE) cacheSize = backup.cacheSize()
    }

    // 安卓 13+ 开提醒先要通知权限，授权成功才执行开启动作
    var pendingNotifAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var showNotifRationale by remember { mutableStateOf(false) }
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val action = pendingNotifAction
        pendingNotifAction = null
        if (granted) action?.invoke()
        else Toast.makeText(context, com.qingji.app.ui.i18n.sNow("没给通知权限，提醒保持关闭"), Toast.LENGTH_LONG).show()
    }
    fun enableReminderWithPermission(action: () -> Unit) {
        val needAsk = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        if (needAsk) {
            // 先说明用途再弹系统框，不一开开关就直接要权限
            pendingNotifAction = action
            showNotifRationale = true
        } else action()
    }

    if (showNotifRationale) {
        com.qingji.app.ui.components.PermissionRationaleDialog(
            title = "用通知提醒你",
            body = "只用来发你开启的提醒（喝水、吃饭、断食结束等），不发广告、不推送无关内容。不授权提醒就保持关闭，其它功能不受影响。",
            onDismiss = { showNotifRationale = false; pendingNotifAction = null },
            onConfirm = {
                showNotifRationale = false
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        )
    }

    val listScroll = rememberScrollState()
    var query by remember { mutableStateOf("") }
    BackHandler(enabled = dialog != null || expandedCategories.isNotEmpty()) {
        // 进度条特效是动效页的子页，系统返回先回动效页，不直接跳回设置首页。
        if (dialog == DialogKind.PROGRESS_STYLE) dialog = DialogKind.CAT_MOTION
        // 快捷按钮显示是首页布局页的子页，系统返回先回首页布局页。
        else if (dialog == DialogKind.QUICK_ACTIONS) dialog = DialogKind.CAT_HOME_LAYOUT
        // 自定义背景是主题与外观的子页，系统返回先回主题页。
        else if (dialog == DialogKind.CUSTOM_BACKGROUND) dialog = DialogKind.CAT_THEME
        else if (dialog != null) dialog = null else expandedCategories = emptySet()
    }

    /** 打开某目标：弹层直接切 dialog，独立页走对应回调。 */
    fun go(dest: EntryDest) {
        when (dest) {
            is EntryDest.Dlg -> dialog = dest.kind
            is EntryDest.Page -> when (dest.route) {
                PageRoute.PROFILE -> onOpenProfile()
                PageRoute.GOAL_CALORIE -> onOpenGoalCalorie()
                PageRoute.FOOD_PREF -> onOpenFoodPreference()
                PageRoute.AI_CONFIG -> onOpenAiConfig()
                PageRoute.BACKUP -> onOpenBackup()
                PageRoute.WIDGET -> onOpenWidget()
                PageRoute.HEALTH_DATA -> onOpenHealthData()
                PageRoute.CYCLE -> onOpenCycle()
            }
        }
    }

    // ============================================================
    // 入口注册中心：主页 6 张分类卡片 + 全量搜索索引
    // ============================================================
    val categories = listOf(
        // V2.8：原「个人与安全」点进去只有一项，改为直接展示「个人资料」入口。
        CategoryDef(DialogKind.CAT_PERSONAL, s("个人资料"), Icons.Filled.Person, SettingsIconBlue,
            direct = EntryDest.Page(PageRoute.PROFILE)),
        CategoryDef(DialogKind.CAT_HEALTH, s("饮食与健康"), Icons.Filled.Restaurant, SettingsIconCoral),
        CategoryDef(DialogKind.CAT_GENERAL, s("通用设置"), Icons.Filled.Tune, SettingsIconPurple),
        CategoryDef(DialogKind.CAT_DISPLAY, s("显示与交互"), Icons.Filled.Dashboard, SettingsIconCyanSafe),
        CategoryDef(DialogKind.CAT_AI_DATA, s("AI 与数据"), Icons.Filled.SmartToy, SettingsIconBlueLight),
        // V2.8：关于轻记直达关于页（版本/更新/隐私都在里面），不再展开空壳分类。
        CategoryDef(DialogKind.CAT_ABOUT, s("关于轻记"), Icons.Filled.Info, SettingsIconPink,
            direct = EntryDest.Dlg(DialogKind.CAT_ABOUT))
    )

    // 每个分类落地页里的入口行（统一命名参数，避免位置错位）
    val categoryRows: Map<DialogKind, List<EntryRow>> = mapOf(
        DialogKind.CAT_PERSONAL to listOf(
            EntryRow(s("个人资料"), s("头像、昵称、身高体重目标"), Icons.Filled.Person, SettingsIconBlue,
                EntryDest.Page(PageRoute.PROFILE))
        ),
        // 「隐私与安全」从个人与安全移入关于轻记：隐私说明、清数据属于 App 信息，不属于个人资料。
        // V2.8：删掉「关于轻记」指向自身的重复行；分类卡点开即关于内容，
        // 里面只保留「隐私与安全」作为子菜单。
        DialogKind.CAT_ABOUT to listOf(
            EntryRow(s("隐私与安全"), s("隐私说明、清除记录、恢复出厂"), Icons.Filled.Shield, SettingsIconGreen,
                EntryDest.Dlg(DialogKind.PRIVACY))
        ),
        DialogKind.CAT_HEALTH to listOf(
            // 2026-12-20 入口整理：每日目标热量/营养素分配/运动消耗补偿/饮水目标
            // 四行合并成一行路标，全部在「目标与热量」统一页改，设置里不再各改一半。
            // 旧词搜索关键词在 searchIndex 里保留，搜「热量」等照样直达。
            EntryRow(s("目标与热量"), s("目标体重、热量、饮水与补偿"), Icons.Filled.LocalFireDepartment, SettingsIconOrange,
                EntryDest.Page(PageRoute.GOAL_CALORIE)),
            EntryRow(s("饮食偏好与忌口"), s("过敏原、忌口、菜系、烹饪时长"), Icons.Filled.DinnerDining, SettingsIconCoral,
                EntryDest.Page(PageRoute.FOOD_PREF)),
            EntryRow(s("健康数据中心"), s("授权、同步与数据来源"), Icons.Filled.MonitorHeart, SettingsIconGreen,
                EntryDest.Page(PageRoute.HEALTH_DATA)),
            // 生理周期主页在我的 → 健康组；这里留路标行，旧入口（工具页）挪走后
            // 在设置里也找得到，搜索「生理周期/经期/月经」直达同一页。
            EntryRow(s("生理周期"), s("经期记录、预测与周期分析，只存本机"), Icons.Filled.CalendarMonth, SettingsIconPink,
                EntryDest.Page(PageRoute.CYCLE))
        ),
        DialogKind.CAT_GENERAL to listOf(
            EntryRow(s("识别偏好"), s("自动识别餐次、估算口径、AI 语言"), Icons.Filled.DocumentScanner, SettingsIconPurple,
                EntryDest.Dlg(DialogKind.RECOGNITION)),
            EntryRow(s("通知与提醒"), s("称重 / 断食 / 热量 / 饮水提醒"), Icons.Filled.Notifications, SettingsIconPurple,
                EntryDest.Dlg(DialogKind.REMINDERS)),
            EntryRow(s("语音"), s("手机原生识别与播报，免 Key"), Icons.Filled.Mic, SettingsIconGreen,
                EntryDest.Dlg(DialogKind.VOICE)),
            EntryRow(s("界面语言"), "简体中文 / English", Icons.Filled.Language, SettingsIconBlue,
                EntryDest.Dlg(DialogKind.UI_LANG)),
            EntryRow(s("记录时区"), s("决定「今天」从几点开始算"), Icons.Filled.Schedule, SettingsIconCyanSafe,
                EntryDest.Dlg(DialogKind.TIMEZONE)),
            EntryRow(s("单位"), s("重量、每周开始"), Icons.Filled.MonitorWeight, SettingsIconGreen,
                EntryDest.Dlg(DialogKind.UNIT_LIST))
        ),
        DialogKind.CAT_DISPLAY to listOf(
            EntryRow(s("桌面小组件"), s("外观、预览与添加"), Icons.Filled.Widgets, SettingsIconGreen,
                EntryDest.Page(PageRoute.WIDGET)),
            EntryRow(s("主题与外观"), s("主题色、深浅、背景、字体"), Icons.Filled.Palette, SettingsIconPurple,
                EntryDest.Dlg(DialogKind.CAT_THEME)),
            EntryRow(s("首页布局"), s("卡片、快捷按钮与小结"), Icons.Filled.ViewQuilt, SettingsIconBlue,
                EntryDest.Dlg(DialogKind.CAT_HOME_LAYOUT)),
            EntryRow(s("导航设置"), s("悬浮底栏、底部 Tab、左右滑动"), Icons.Filled.Explore, SettingsIconGreen,
                EntryDest.Dlg(DialogKind.CAT_NAVIGATION)),
            EntryRow(s("动效与性能"), s("页面切换、进度条动效、刷新率"), Icons.Filled.Bolt, SettingsIconOrange,
                EntryDest.Dlg(DialogKind.CAT_MOTION))
        ),
        DialogKind.CAT_AI_DATA to listOf(
            EntryRow(s("AI 服务配置"), s("服务商、模型与 Key"), Icons.Filled.SmartToy, SettingsIconCyanSafe,
                EntryDest.Page(PageRoute.AI_CONFIG)),
            EntryRow(s("数据导入与导出"), s("备份 / 恢复 / 换机迁移 / 缓存"), Icons.Filled.ImportExport, SettingsIconBlue,
                EntryDest.Page(PageRoute.BACKUP)),
            EntryRow(s("缓存管理"), s("清理临时图片，不影响记录照片"), Icons.Filled.CleaningServices, SettingsIconRed,
                EntryDest.Dlg(DialogKind.CACHE)),
            EntryRow(s("份量校准"), s("按你修正过的份量校准"), Icons.Filled.MonitorWeight, SettingsIconGreen,
                EntryDest.Dlg(DialogKind.PORTION_CALIBRATION)),
            EntryRow(s("诊断包"), s("导出日志定位崩溃，不含 Key"), Icons.Filled.Shield, SettingsIconPurple,
                EntryDest.Dlg(DialogKind.DIAGNOSTIC))
        )
    )

    // 搜索索引：包含一级分类、二级入口、以及二级页里的具体设置项
    val searchIndex = buildList {
        categories.forEach { c ->
            add(SettingIndexItem(c.kind.name, c.title, listOf(c.title), c.title, "",
                EntryDest.Dlg(c.kind)))
        }
        fun addRows(kind: DialogKind, category: String, sub: String = "") {
            categoryRows[kind].orEmpty().forEach { row ->
                add(SettingIndexItem(row.title + kind.name, row.title, listOf(row.title, row.subtitle),
                    category, sub, row.dest))
            }
        }
        addRows(DialogKind.CAT_PERSONAL, s("个人与安全"))
        addRows(DialogKind.CAT_HEALTH, s("饮食与健康"))
        add(SettingIndexItem("cycle_alias", s("生理周期"),
            listOf("经期", "月经", "周期", "工具", s("生理周期")),
            s("饮食与健康"), s("生理周期"), EntryDest.Page(PageRoute.CYCLE)))
        // 目标与热量统一页：旧入口名全部保留为搜索词，搜到直达同一页
        listOf(
            s("每日目标热量") to listOf("热量", "自定义热量", "预算", "千卡"),
            s("营养素分配") to listOf("营养素", "蛋白", "碳水", "脂肪", "比例"),
            s("运动消耗补偿") to listOf("补偿", "运动消耗", "加回额度"),
            s("饮水目标") to listOf("饮水", "喝水", "水杯"),
            s("目标体重") to listOf("目标", "计划时长", "目标时长", "活动量", "减脂", "增肌")
        ).forEach { (title, kw) ->
            add(SettingIndexItem("goal_calorie_$title", title, kw + title,
                s("饮食与健康"), s("目标与热量"), EntryDest.Page(PageRoute.GOAL_CALORIE)))
        }
        addRows(DialogKind.CAT_GENERAL, s("通用设置"))
        addRows(DialogKind.CAT_DISPLAY, s("显示与交互"))
        addRows(DialogKind.CAT_AI_DATA, s("AI 与数据"))
        // 「关于轻记」与「隐私与安全」都从 categoryRows 取，搜索入口与分类落地页保持一致。
        // 分类卡本身已在上方 categories.forEach 注册，这里只补行级入口。
        addRows(DialogKind.CAT_ABOUT, s("关于轻记"))
        // 引导设置：设置页只留一个入口，四项在引导列表页里，都可搜到。
        add(SettingIndexItem("guide_settings", s("引导设置"), listOf("新手", "引导"), s("引导设置"), "",
            EntryDest.Dlg(DialogKind.GUIDE_LIST)))
        add(SettingIndexItem("guide_first", s("首次引导重看"), listOf("新手", "引导", "三步"), s("引导设置"), "",
            EntryDest.Dlg(DialogKind.GUIDE)))
        add(SettingIndexItem("guide_api", s("API 填写引导"), listOf("api", "key", "密钥", "填写"), s("引导设置"), "",
            EntryDest.Page(PageRoute.AI_CONFIG)))
        add(SettingIndexItem("guide_health", s("健康同步说明"), listOf("同步", "手表", "下拉"), s("引导设置"), "",
            EntryDest.Dlg(DialogKind.GUIDE_HEALTH)))
        add(SettingIndexItem("guide_record", s("记录方式"), listOf("拍照", "语音", "文字", "食物库"), s("引导设置"), "",
            EntryDest.Dlg(DialogKind.GUIDE_RECORD)))
        // 单位：一个入口进列表页，重量/每周开始两项都可搜到。
        add(SettingIndexItem("voice_settings", s("语音"), listOf("语音", "识别", "播报", "朗读", "tts", "原生"),
            s("通用设置"), "", EntryDest.Dlg(DialogKind.VOICE)))
        add(SettingIndexItem("unit_settings", s("单位"), listOf("单位", "重量", "公斤", "斤", "磅", "每周开始", "周一", "周日"),
            s("通用设置"), s("单位"), EntryDest.Dlg(DialogKind.UNIT_LIST)))
        add(SettingIndexItem("unit_weight", s("重量"), listOf("公斤", "kg", "斤", "磅", "lb", "体重单位"),
            s("通用设置"), s("单位"), EntryDest.Dlg(DialogKind.UNIT)))
        add(SettingIndexItem("unit_week_start", s("每周开始"), listOf("周一", "周日", "星期", "周起始"),
            s("通用设置"), s("单位"), EntryDest.Dlg(DialogKind.WEEK_START)))
        // 二级页里的具体设置项，直接定位到所在二级分类弹层
        val themeItems = listOf(s("主题色") to listOf("主色", "颜色", "配色"), s("深浅模式") to listOf("夜间", "深色", "浅色", "跟随系统"),
            s("应用图标") to listOf("桌面图标", "icon"), s("自定义字体") to listOf("字体", "ttf", "otf"),
            s("字体大小") to listOf("字号", "大字", "字体", "系统字体"), s("水杯气泡量") to listOf("气泡", "水杯"),
            s("自定义背景") to listOf("背景", "壁纸", "蒙版", "夜间", "纯黑", "oled", "OLED", "卡片透明度"))
        themeItems.forEach { (t, kw) ->
            // 自定义背景是单独页，搜索直达该页，不落主题页再找入口。
            val dest = if (t == s("自定义背景")) DialogKind.CUSTOM_BACKGROUND else DialogKind.CAT_THEME
            add(SettingIndexItem("theme_$t", s(t), kw + t + s(t), s("显示与交互"), s("主题与外观"),
                EntryDest.Dlg(dest)))
        }
        val homeItems = listOf(s("AI 分析按钮") to listOf("ai", "分析"), s("饮水卡") to listOf("喝水", "水杯"),
            s("悬浮快捷按钮") to listOf("悬浮", "快捷"),
            s("本周小结") to listOf("每周小结", "小结"),
            s("每餐营养素比例") to listOf(s("营养素"), "蛋白", s("碳水"), s("脂肪")))
        homeItems.forEach { (t, kw) -> add(SettingIndexItem("home_$t", s(t), kw + t + s(t), s("显示与交互"), s("首页布局"),
            EntryDest.Dlg(DialogKind.CAT_HOME_LAYOUT))) }
        // 快捷按钮显示是单独页，搜索直达该页，不落首页布局页再找入口。
        add(SettingIndexItem("home_quick_actions", s("快捷按钮显示"),
            listOf("快捷", "喝水", "记录喝水", "记体重", "记录体重", "食物库", "拍照", "AI 管家", "语音", "文字", "扫码", "打卡", "睡眠", "有氧", "训练", "心情", s("快捷按钮显示")),
            s("显示与交互"), s("首页布局"), EntryDest.Dlg(DialogKind.QUICK_ACTIONS)))
        val navItems = listOf(s("悬浮底栏") to listOf("dock", "底栏"), s("底部导航") to listOf("tab", "底部"),
            s("左右滑动切换页面") to listOf("滑动", "手势", "翻页"))
        navItems.forEach { (t, kw) -> add(SettingIndexItem("nav_$t", s(t), kw + t + s(t), s("显示与交互"), s("导航设置"),
            EntryDest.Dlg(DialogKind.CAT_NAVIGATION))) }
        val motionItems = listOf(s("页面切换动画") to listOf("转场", "动画"), s("进度条动效") to listOf("进度条", "动效"),
            s("实时刷新率") to listOf("fps", "帧率", "调试"))
        motionItems.forEach { (t, kw) -> add(SettingIndexItem("motion_$t", s(t), kw + t + s(t), s("显示与交互"), s("动效与性能"),
            EntryDest.Dlg(DialogKind.CAT_MOTION))) }
        // 进度条特效已独立成页，搜索直达选择页，不再落到动效页里找三列网格。
        add(SettingIndexItem("motion_progress_style", s("进度条特效"),
            listOf("进度条", "特效", "彗星拖尾", "液体波浪", "分段刻度", "流光能量"),
            s("显示与交互"), s("动效与性能"), EntryDest.Dlg(DialogKind.PROGRESS_STYLE)))
    }

    val q = query.trim()
    val searchResults = if (q.isBlank()) emptyList() else searchIndex.filter { item ->
        item.searchable && (listOf(item.title) + item.keywords + listOf(item.category, item.subCategory))
            .any { it.contains(q, ignoreCase = true) }
    }

    // ============================================================
    // 页面主体
    // ============================================================
    // 二级设置打开时不组合主页，避免底层仍参与渲染/交互
    if (dialog == null) {
    Column(modifier = modifier.fillMaxSize().background(SettingsPageBg)) {
        // 标题栏
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(40.dp).clip(CircleShape).background(com.qingji.app.ui.theme.SurfaceFloating).clickableNoRipple { onBack() },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = s("返回"),
                    tint = TextPrimary, modifier = Modifier.size(22.dp))
            }
            Text(s("设置"), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
        }

        // 搜索框常驻
        SettingsSearchBox(query = query, onQueryChange = { query = it })

        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(listScroll).padding(horizontal = 12.dp)
        ) {
            if (q.isNotBlank()) {
                // ---- 搜索结果 ----
                GroupTitle("${s("搜索结果")}（${searchResults.size}）")
                if (searchResults.isEmpty()) {
                    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center) {
                        Text(s("没有找到相关设置"), fontSize = 13.sp, color = TextSecondary)
                    }
                } else {
                    SettingsCard {
                        searchResults.forEachIndexed { index, item ->
                            Row(
                                modifier = Modifier.fillMaxWidth().heightIn(min = 58.dp)
                                    .clickableNoRipple { go(item.dest) }.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = TextPrimary)
                                    val where = if (item.subCategory.isNotBlank())
                                        "${item.category} · ${item.subCategory}" else item.category
                                    Text(where, fontSize = 12.sp, color = TextSecondary)
                                }
                                Text("›", fontSize = 20.sp, color = TextSecondary.copy(alpha = 0.6f))
                            }
                            if (index < searchResults.lastIndex) RowDivider()
                        }
                    }
                }
                Spacer(Modifier.height(28.dp))
            } else {
                // ---- 引导设置：只留一个入口，四项收进引导列表页，不挤占设置页 ----
                Spacer(Modifier.height(10.dp))
                SettingsCard {
                    SettingIconRow(s("引导设置"), Icons.Filled.Explore, SettingsIconPink) {
                        dialog = DialogKind.GUIDE_LIST
                    }
                }
                // ---- 6 个一级分类卡片：点击就地展开，不再弹 bottom sheet ----
                GroupTitle(s("设置分类"))
                categories.forEach { cat ->
                    Spacer(Modifier.height(10.dp))
                    val expanded = cat.kind in expandedCategories
                    SettingsCard {
                        Column(
                            modifier = Modifier.animateContentSize(tween(200))
                        ) {
                            SettingIconRow(
                                title = cat.title, icon = cat.icon, iconColor = cat.color,
                                onClick = {
                                    if (cat.direct != null) go(cat.direct)
                                    else expandedCategories = if (expanded) expandedCategories - cat.kind
                                    else expandedCategories + cat.kind
                                }
                            )
                            // 直达卡不显示展开箭头下的子项
                            if (expanded && cat.direct == null) {
                                val rows = categoryRows[cat.kind].orEmpty()
                                com.qingji.app.ui.components.SectionCard(contentPadding = 0.dp) {
                                    rows.forEachIndexed { index, row ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                                .clickableNoRipple { go(row.dest) }
                                                .padding(horizontal = 14.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            if (row.icon != null) SettingIconBadge(row.icon, row.iconColor)
                                            Column(modifier = Modifier.weight(1f).padding(start = if (row.icon != null) 12.dp else 0.dp)) {
                                                Text(row.title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = TextPrimary)
                                                if (row.subtitle.isNotBlank()) {
                                                    Spacer(Modifier.height(2.dp))
                                                    Text(row.subtitle, fontSize = 12.sp, color = TextSecondary)
                                                }
                                            }
                                            Text("›", fontSize = 18.sp, color = TextSecondary.copy(alpha = 0.6f))
                                        }
                                        if (index < rows.lastIndex) RowDivider()
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(28.dp))
            }
        }
    }
    }

    // ============================================================
    // 弹层：分类落地页 + 具体设置页
    // ============================================================
    if (dialog != null) {
        when (val d = dialog!!) {
            // 一级分类已改为页面内就地展开（见上方分类卡），不再走 SettingsDetailSheet。
            DialogKind.CAT_PERSONAL, DialogKind.CAT_HEALTH, DialogKind.CAT_GENERAL,
            DialogKind.CAT_DISPLAY, DialogKind.CAT_AI_DATA -> {
                expandedCategories = expandedCategories + d
                dialog = null
            }

            DialogKind.CAT_ABOUT -> AboutScreen(onBack = { dialog = null }, useSheet = false,
                onOpenPrivacy = { dialog = DialogKind.PRIVACY })

            // ---------- 显示与交互 · 4 个二级分类 ----------
            DialogKind.CAT_THEME -> ThemeSettingsPage(
                settings = settings,
                onSetTheme = { vm.setTheme(it) },
                onSetThemeColor = { vm.setThemeColor(it) },
                onSetBubbles = { vm.setWaterBubbles(it) },
                onSetFont = { vm.setCustomFontPath(it) },
                onSetFontScaleLevel = { vm.setFontScaleLevel(it) },
                onOpenBackground = { dialog = DialogKind.CUSTOM_BACKGROUND },
                onOpenIcon = { dialog = DialogKind.ICON },
                onBack = { dialog = null },
                useSheet = false // 改为页面内全屏，不再底部弹窗
            )

            DialogKind.CUSTOM_BACKGROUND ->
                com.qingji.app.ui.screen.settings.CustomBackgroundPage(
                    settings = settings,
                    onSetBackground = { dark, file -> vm.setBackgroundFile(dark, file) },
                    onSetBackgroundMask = { dark, pct -> vm.setBackgroundMask(dark, pct) },
                    onSetBackgroundCard = { dark, pct -> vm.setBackgroundCard(dark, pct) },
                    onSetBackgroundGlass = { vm.setBackgroundGlass(it) },
                    onBack = { dialog = DialogKind.CAT_THEME }
                )

            DialogKind.CAT_HOME_LAYOUT -> ToggleDetailPage(
                title = s("首页布局"),
                subtitle = s("选首页显示哪些模块"),
                items = listOf(
                    ToggleItem(s("AI 分析按钮"), "", settings.showAiAnalysis) { vm.setShowAiAnalysis(it) },
                    ToggleItem(s("饮水卡"), "", settings.showWaterCard) { vm.setShowWaterCard(it) },
                    ToggleItem(s("悬浮快捷按钮"), "", settings.showQuickButtons) { vm.setShowQuickButtons(it) },
                    ToggleItem(s("本周小结"), s("进展页近 7 天一句话小结"), settings.showWeeklySummary) { vm.setShowWeeklySummary(it) },
                    ToggleItem(s("每餐营养素比例"), s("餐次卡底部比例条"), settings.showMealMacro) { vm.setShowMealMacro(it) }
                ),
                topExtra = {
                    // 快捷按钮入口放本页最上方：点进单独页逐颗勾选，
                    // 不把十三个开关挤进首页布局页。
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickableNoRipple { dialog = DialogKind.QUICK_ACTIONS }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(s("快捷按钮显示"), fontSize = 14.sp, color = TextPrimary)
                            val shownNames = listOf(
                                com.qingji.app.data.prefs.QuickActionIds.WATER to s("记录喝水"),
                                com.qingji.app.data.prefs.QuickActionIds.FOOD_LIBRARY to s("食物库"),
                                com.qingji.app.data.prefs.QuickActionIds.PHOTO to s("拍照识别"),
                                com.qingji.app.data.prefs.QuickActionIds.AI_CHAT to s("AI 管家"),
                                com.qingji.app.data.prefs.QuickActionIds.VOICE to s("语音输入"),
                                com.qingji.app.data.prefs.QuickActionIds.TEXT to s("文字录入"),
                                com.qingji.app.data.prefs.QuickActionIds.BARCODE to s("扫条形码"),
                                com.qingji.app.data.prefs.QuickActionIds.CHECKIN to s("每日打卡"),
                                com.qingji.app.data.prefs.QuickActionIds.SLEEP to s("睡眠记录"),
                                com.qingji.app.data.prefs.QuickActionIds.AEROBIC to s("记录有氧"),
                                com.qingji.app.data.prefs.QuickActionIds.TRAINING to s("开始训练"),
                                com.qingji.app.data.prefs.QuickActionIds.WEIGHT to s("记录体重"),
                                com.qingji.app.data.prefs.QuickActionIds.MOOD to s("记录心情")
                            ).filter { it.first in settings.quickActionVisibleIds }.map { it.second }
                            Text(
                                if (shownNames.isEmpty()) s("一颗都没显示")
                                else s("右下角显示") + "：" + shownNames.joinToString("、"),
                                fontSize = 12.sp, color = TextSecondary
                            )
                        }
                        Text("›", fontSize = 20.sp, color = TextSecondary.copy(alpha = 0.6f))
                    }
                },
                // QJ-HOME-UX-V2：首页显示模式，复用现有「首页布局」页的 extra 槽，
                // 不新增设置入口或独立页面。
                extra = {
                    com.qingji.app.ui.screen.home.HomeDisplayMode.values().forEach { mode ->
                        val selected = com.qingji.app.ui.screen.home.HomeDisplayMode
                            .fromKey(settings.homeDisplayMode) == mode
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickableNoRipple { vm.setHomeDisplayMode(mode.key) }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    s(mode.label),
                                    fontSize = 14.sp,
                                    color = if (selected) QingJiGreenDark else TextPrimary,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                )
                                Text(s(mode.description), fontSize = 12.sp, color = TextSecondary)
                            }
                            if (selected) Text("✓", fontSize = 17.sp, color = QingJiGreenDark)
                        }
                    }
                },
                onBack = { dialog = null }, useSheet = false // 改为页面内全屏，不再底部弹窗
            )

            // 快捷按钮显示单独页：记一笔全部记录逐个勾选，默认三颗（AI 管家是首页主角区入口，可在此加回）；
            // 首页/进展/日记三页共用同一列、一起生效。
            DialogKind.QUICK_ACTIONS -> ToggleDetailPage(
                title = s("快捷按钮显示"),
                subtitle = s("选右下角显示哪几颗，三页一起生效"),
                items = listOf(
                    ToggleItem(s("记录喝水"), "",
                        com.qingji.app.data.prefs.QuickActionIds.WATER in settings.quickActionVisibleIds) {
                        vm.setQuickActionVisible(com.qingji.app.data.prefs.QuickActionIds.WATER, it)
                    },
                    ToggleItem(s("食物库"), "",
                        com.qingji.app.data.prefs.QuickActionIds.FOOD_LIBRARY in settings.quickActionVisibleIds) {
                        vm.setQuickActionVisible(com.qingji.app.data.prefs.QuickActionIds.FOOD_LIBRARY, it)
                    },
                    ToggleItem(s("拍照识别"), "",
                        com.qingji.app.data.prefs.QuickActionIds.PHOTO in settings.quickActionVisibleIds) {
                        vm.setQuickActionVisible(com.qingji.app.data.prefs.QuickActionIds.PHOTO, it)
                    },
                    ToggleItem(s("AI 管家"), "",
                        com.qingji.app.data.prefs.QuickActionIds.AI_CHAT in settings.quickActionVisibleIds) {
                        vm.setQuickActionVisible(com.qingji.app.data.prefs.QuickActionIds.AI_CHAT, it)
                    },
                    ToggleItem(s("语音输入"), "",
                        com.qingji.app.data.prefs.QuickActionIds.VOICE in settings.quickActionVisibleIds) {
                        vm.setQuickActionVisible(com.qingji.app.data.prefs.QuickActionIds.VOICE, it)
                    },
                    ToggleItem(s("文字录入"), "",
                        com.qingji.app.data.prefs.QuickActionIds.TEXT in settings.quickActionVisibleIds) {
                        vm.setQuickActionVisible(com.qingji.app.data.prefs.QuickActionIds.TEXT, it)
                    },
                    ToggleItem(s("扫条形码"), "",
                        com.qingji.app.data.prefs.QuickActionIds.BARCODE in settings.quickActionVisibleIds) {
                        vm.setQuickActionVisible(com.qingji.app.data.prefs.QuickActionIds.BARCODE, it)
                    },
                    ToggleItem(s("每日打卡"), "",
                        com.qingji.app.data.prefs.QuickActionIds.CHECKIN in settings.quickActionVisibleIds) {
                        vm.setQuickActionVisible(com.qingji.app.data.prefs.QuickActionIds.CHECKIN, it)
                    },
                    ToggleItem(s("睡眠记录"), "",
                        com.qingji.app.data.prefs.QuickActionIds.SLEEP in settings.quickActionVisibleIds) {
                        vm.setQuickActionVisible(com.qingji.app.data.prefs.QuickActionIds.SLEEP, it)
                    },
                    ToggleItem(s("记录有氧"), "",
                        com.qingji.app.data.prefs.QuickActionIds.AEROBIC in settings.quickActionVisibleIds) {
                        vm.setQuickActionVisible(com.qingji.app.data.prefs.QuickActionIds.AEROBIC, it)
                    },
                    ToggleItem(s("开始训练"), "",
                        com.qingji.app.data.prefs.QuickActionIds.TRAINING in settings.quickActionVisibleIds) {
                        vm.setQuickActionVisible(com.qingji.app.data.prefs.QuickActionIds.TRAINING, it)
                    },
                    ToggleItem(s("记录体重"), "",
                        com.qingji.app.data.prefs.QuickActionIds.WEIGHT in settings.quickActionVisibleIds) {
                        vm.setQuickActionVisible(com.qingji.app.data.prefs.QuickActionIds.WEIGHT, it)
                    },
                    ToggleItem(s("记录心情"), "",
                        com.qingji.app.data.prefs.QuickActionIds.MOOD in settings.quickActionVisibleIds) {
                        vm.setQuickActionVisible(com.qingji.app.data.prefs.QuickActionIds.MOOD, it)
                    }
                ),
                onBack = { dialog = DialogKind.CAT_HOME_LAYOUT }, useSheet = false
            )

            DialogKind.CAT_NAVIGATION -> ToggleDetailPage(
                title = s("导航设置"),
                subtitle = s("底栏与页面切换方式"),
                items = listOf(
                    ToggleItem(s("悬浮底栏"), s("关掉切回经典通栏底栏"), settings.floatingBottomBar) { vm.setFloatingBottomBar(it) },
                    ToggleItem(s("显示进展 Tab"), s("体重曲线、围度、饮水、运动"), settings.showProgressTab) { vm.setTabVisible("progress", it) },
                    ToggleItem(s("显示日记 Tab"), s("写日记与打卡记录"), settings.showDiaryTab) { vm.setTabVisible("diary", it) },
                    ToggleItem(s("显示我的 Tab"), s("个人资料、成就、设置入口"), settings.showMineTab) { vm.setTabVisible("mine", it) },
                    ToggleItem(s("左右滑动切换页面"), s("在首页等主页面左右滑动切换"), settings.swipeNavigate) { vm.setSwipeNavigate(it) }
                ),
                onBack = { dialog = null }, useSheet = false // 改为页面内全屏，不再底部弹窗
            )

            DialogKind.CAT_MOTION -> ToggleDetailPage(
                title = s("动效与性能"),
                subtitle = s("页面与进度条动效分开控制"),
                items = listOf(
                    ToggleItem(s("页面切换动画"), s("关掉只留淡入淡出，老机器更稳"), settings.pageTransition) { vm.setPageTransition(it) },
                    ToggleItem(s("进度条动效"), s("关掉可以省一点点电"), settings.progressAnimation) { vm.setProgressAnimation(it) },
                    ToggleItem(s("水杯动效"), s("关掉水杯波浪/气泡/按压动画"), settings.waterCupAnimation) { vm.setWaterCupAnimation(it) }
                ),
                extra = {
                    // 水杯样式选择：一行两选项，预览与首页同款（同宽高比/水蓝/气泡/动效设置），梯形默认
                    // 乐观选中：点完先本地变选中态再落盘，不等 DataStore 回流整页重组，
                    // 否则点完停顿很久才变（2026-12-19 真机反馈）。落盘值追上后清掉乐观值。
                    var optimisticCupStyle by remember {
                        mutableStateOf<com.qingji.app.ui.components.WaterCupStyle?>(null)
                    }
                    LaunchedEffect(settings.waterCupStyle) {
                        if (optimisticCupStyle?.key == settings.waterCupStyle) {
                            optimisticCupStyle = null
                        }
                    }
                    val currentCupStyle = optimisticCupStyle
                        ?: com.qingji.app.ui.components.WaterCupStyle.fromKey(settings.waterCupStyle)
                    DetailGroupTitle(s("水杯样式"))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
                        com.qingji.app.ui.components.WaterCupStyle.entries.forEach { style ->
                            val selected = currentCupStyle == style
                            Column(
                                modifier = Modifier.weight(1f)
                                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                                    .background(if (selected) QingJiGreenDark.copy(alpha = 0.10f) else Color.Transparent)
                                    .clickableNoRipple {
                                        optimisticCupStyle = style
                                        vm.setWaterCupStyle(style)
                                    }
                                    .padding(vertical = 6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                // 与首页 WaterCup 同参数：70×216 同宽高比等比缩小，
                                // 固定水蓝语义色（不跟主题绿），气泡跟随设置、动效只跑选中那只（未选中静态，切换不抢帧），
                                // 避免小预览压扁、无气泡、配色不同而与首页不是一个杯子。
                                com.qingji.app.ui.components.WaterCup(
                                    ratio = 0.65f, bubbleLevel = settings.waterBubbles,
                                    modifier = Modifier.size(width = 42.dp, height = 130.dp),
                                    fillColor = com.qingji.app.ui.theme.MultiColor.WaterFill,
                                    surfaceColor = com.qingji.app.ui.theme.MultiColor.WaterSurface,
                                    outlineColor = com.qingji.app.ui.theme.MultiColor.WaterOutline,
                                    bubbleTint = com.qingji.app.ui.theme.MultiColor.WaterSurface.copy(alpha = 0.9f),
                                    animationEnabled = settings.waterCupAnimation && selected, style = style
                                )
                                Text(
                                    (if (selected) "✓ " else "") + s(style.label),
                                    fontSize = 13.sp,
                                    color = if (selected) QingJiGreenDark else TextPrimary,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    // 进度条特效独立成页：动效页只留一行入口（当前样式 + 固定进度小预览），
                    // 点进去逐行选择，不再十一种挤三列、填充长度反复扫。
                    DetailGroupTitle(s("进度条特效"))
                    com.qingji.app.ui.components.SectionCard(contentPadding = 0.dp) {
                        val currentStyle = com.qingji.app.ui.components.ProgressBarStyle
                            .fromKey(settings.progressBarStyle)
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .clickableNoRipple { dialog = DialogKind.PROGRESS_STYLE }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(s(currentStyle.label), fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium, color = TextPrimary)
                                Spacer(Modifier.height(8.dp))
                                com.qingji.app.ui.components.StyledProgressBar(
                                    progress = com.qingji.app.ui.components.PROGRESS_STYLE_PREVIEW_PROGRESS,
                                    modifier = Modifier.fillMaxWidth(),
                                    barHeight = 8.dp,
                                    style = currentStyle,
                                    animationEnabled = settings.progressAnimation,
                                    previewGoalReached = currentStyle ==
                                        com.qingji.app.ui.components.ProgressBarStyle.GOAL_PARTICLE
                                )
                            }
                            Spacer(Modifier.size(12.dp))
                            Text("›", fontSize = 20.sp, color = TextSecondary.copy(alpha = 0.6f))
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    DetailGroupTitle(s("开发调试"))
                    com.qingji.app.ui.components.SectionCard(contentPadding = 0.dp) {
                        com.qingji.app.ui.screen.settings.SwitchRow(
                            title = s("实时刷新率"),
                            subtitle = s("首页右上角显示实测 FPS"),
                            checked = settings.showRefreshRate
                        ) { vm.setShowRefreshRate(it) }
                    }
                },
                onBack = { dialog = null }, useSheet = false // 改为页面内全屏，不再底部弹窗
            )

            // 进度条特效独立选择页：逐行整宽预览，固定进度不反复增长消失。
            DialogKind.PROGRESS_STYLE -> {
                Column(
                    modifier = Modifier.fillMaxSize().background(ScreenBackground)
                        .padding(horizontal = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.size(40.dp).clip(CircleShape)
                                .clickableNoRipple { dialog = DialogKind.CAT_MOTION },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = s("返回"),
                                tint = TextPrimary, modifier = Modifier.size(22.dp))
                        }
                        Text(s("进度条特效"), fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    }
                    Text(
                        s("关掉「进度条动效」后全部静态"),
                        fontSize = 12.sp, color = TextSecondary,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                    Column(
                        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    ) {
                        SettingsCard {
                            com.qingji.app.ui.components.ProgressBarStylePicker(
                                current = com.qingji.app.ui.components.ProgressBarStyle
                                    .fromKey(settings.progressBarStyle),
                                onSelect = { style -> vm.setProgressBarStyle(style) },
                                animationEnabled = settings.progressAnimation
                            )
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                }
            }

            // ---------- 具体设置弹层 ----------
            DialogKind.DIAGNOSTIC -> ToggleDetailPage(
                title = s("诊断包"), subtitle = s("日志、版本、设备，不含 Key"),
                items = emptyList(),
                extra = {
                    Text(s("出问题时导出诊断包发回来，能看到错误日志和最近崩溃记录；不含 API Key 和你的记录内容。"),
                        fontSize = 13.sp, color = TextSecondary)
                    Row(modifier = Modifier.fillMaxWidth().clickableNoRipple {
                        com.qingji.app.util.AppErrorLog.export(context)
                    }.padding(vertical = 12.dp)) {
                        Text(s("导出到下载目录"), fontSize = 14.sp, color = QingJiGreenDark)
                    }
                },
                onBack = { dialog = null }, useSheet = false
            )

            DialogKind.VOICE -> ToggleDetailPage(
                title = s("语音"), subtitle = s("手机原生免 Key，云端保留"),
                items = listOf(
                    ToggleItem(s("停顿自动发送"), s("AI 管家识别完直接发送"), settings.voiceAutoSend) {
                        vm.setVoiceAutoSend(it)
                    }
                ),
                extra = {
                    DetailGroupTitle(s("语音识别"))
                    val nativeAvailable = android.speech.SpeechRecognizer.isRecognitionAvailable(context)
                    Text(
                        if (nativeAvailable) s("手机原生识别可用，免 Key") else s("这台手机没有系统语音服务，将自动改云端转写"),
                        fontSize = 12.sp, color = TextSecondary
                    )
                    listOf(
                        "native" to s("手机原生（免 Key，实时预览）"),
                        "cloud" to s("云端 AI 转写（耗额度）")
                    ).forEach { (key, label) ->
                        val selected = settings.voiceEngine == key
                        Row(modifier = Modifier.fillMaxWidth().clickableNoRipple { vm.setVoiceEngine(key) }
                            .padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(label, fontSize = 14.sp,
                                color = if (selected) QingJiGreenDark else TextPrimary, modifier = Modifier.weight(1f))
                            if (selected) Text("✓", fontSize = 16.sp, color = com.qingji.app.ui.theme.QingJiGreen)
                        }
                    }
                    DetailGroupTitle(s("语音播报（手机原生 TTS）"))
                    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(s("语速") + " ${settings.ttsRate}%", fontSize = 14.sp, color = TextPrimary,
                            modifier = Modifier.weight(1f))
                        Text("−", fontSize = 20.sp, color = TextPrimary,
                            modifier = Modifier.clickableNoRipple { vm.setTtsRate(settings.ttsRate - 10) }
                                .padding(horizontal = 14.dp))
                        Text("+", fontSize = 20.sp, color = TextPrimary,
                            modifier = Modifier.clickableNoRipple { vm.setTtsRate(settings.ttsRate + 10) }
                                .padding(horizontal = 14.dp))
                    }
                    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(s("音调") + " ${settings.ttsPitch}%", fontSize = 14.sp, color = TextPrimary,
                            modifier = Modifier.weight(1f))
                        Text("−", fontSize = 20.sp, color = TextPrimary,
                            modifier = Modifier.clickableNoRipple { vm.setTtsPitch(settings.ttsPitch - 10) }
                                .padding(horizontal = 14.dp))
                        Text("+", fontSize = 20.sp, color = TextPrimary,
                            modifier = Modifier.clickableNoRipple { vm.setTtsPitch(settings.ttsPitch + 10) }
                                .padding(horizontal = 14.dp))
                    }
                    Row(modifier = Modifier.fillMaxWidth().clickableNoRipple {
                        com.qingji.app.ui.components.NativeTts.speak(
                            context, "你好，我是轻记的语音播报", settings.ttsRate, settings.ttsPitch)
                    }.padding(vertical = 10.dp)) {
                        Text(s("试听"), fontSize = 14.sp, color = QingJiGreenDark)
                    }
                    Row(modifier = Modifier.fillMaxWidth().clickableNoRipple {
                        com.qingji.app.ui.components.NativeTts.openSystemSettings(context)
                    }.padding(vertical = 10.dp)) {
                        Text(s("系统 TTS 设置"), fontSize = 14.sp, color = TextPrimary)
                    }
                },
                onBack = { dialog = null }, useSheet = false
            )

            DialogKind.RECOGNITION -> ToggleDetailPage(
                title = s("识别偏好"), subtitle = "",
                items = listOf(
                    ToggleItem(s("自动识别餐次"), "", settings.autoMeal) { vm.setAutoMeal(it) },
                    ToggleItem(s("估算偏保守"), "", settings.conservativeEstimate) { vm.setConservativeEstimate(it) },
                    ToggleItem(
                        s("饮料和汤自动计入饮水"),
                        s("按含水量自动记一笔饮水"),
                        settings.drinkWaterAuto
                    ) { vm.setDrinkWaterAuto(it) }
                ),
                extra = {
                    DetailGroupTitle(s("AI 识别语言"))
                    listOf(OptionItem("zh", s("简体中文")), OptionItem("auto", s("跟随输入"))).forEach { option ->
                        val selected = option.key == settings.aiLanguage
                        Row(modifier = Modifier.fillMaxWidth().clickableNoRipple { vm.setAiLanguage(option.key) }
                            .padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(option.label, fontSize = 14.sp,
                                color = if (selected) QingJiGreenDark else TextPrimary, modifier = Modifier.weight(1f))
                            if (selected) Text("✓", fontSize = 16.sp, color = com.qingji.app.ui.theme.QingJiGreen)
                        }
                    }
                },
                onBack = { dialog = null }, useSheet = false // 改为页面内全屏，不再底部弹窗
            )




            DialogKind.TIMEZONE -> OptionDetailPage(
                title = s("记录时区"), subtitle = s("决定「今天」从几点开始算"),
                options = timezoneOptions().map { OptionItem(it.first, s(it.second)) },
                selectedKey = settings.timeZone, onPick = { vm.setTimezone(it); dialog = null },
                onBack = { dialog = null }, useSheet = false // 改为页面内全屏，不再底部弹窗
            )

            DialogKind.REMINDERS -> ReminderPage(
                settings = settings, allDisabled = settings.allNotificationsDisabled,
                onSetAllDisabled = { vm.setAllNotificationsDisabled(it) },
                onSetWeighReminder = { weekday, hour, minute -> vm.setWeighWeekday(weekday, hour, minute) },
                onSetFastingSwitch = { on -> if (on) enableReminderWithPermission { vm.setFastingReminder(true) } else vm.setFastingReminder(false) },
                onSetFastingTime = { hour, minute -> vm.setFastingReminder(settings.fastingReminder, hour, minute, showToast = false) },
                onSetFastingOngoing = { on -> if (on) enableReminderWithPermission { vm.setFastingOngoingNotification(true) } else vm.setFastingOngoingNotification(false) },
                onSetKcalSwitch = { on -> if (on) enableReminderWithPermission { vm.setKcalReminder(true) } else vm.setKcalReminder(false) },
                onSetKcalTime = { hour, minute -> vm.setKcalReminder(settings.kcalReminder, hour, minute, showToast = false) },
                onSetWaterSwitch = { on -> if (on) enableReminderWithPermission { vm.setWaterReminder(true) } else vm.setWaterReminder(false) },
                onSetWaterTime = { hour, minute -> vm.setWaterReminder(settings.waterReminder, hour, minute, showToast = false) },
                onBack = { dialog = null }, useSheet = false // 改为页面内全屏，不再底部弹窗
            )

            DialogKind.UI_LANG -> OptionDetailPage(
                title = s("界面语言"), subtitle = s("切换后立即生效，未翻译的条目仍显示中文"),
                options = listOf(OptionItem("zh", "简体中文", s("界面默认中文，核心页可切英文")),
                    OptionItem("en", "English", s("Core screens in English; the rest stays Chinese"))),
                selectedKey = settings.uiLanguage, onPick = { vm.setUiLanguage(it); dialog = null },
                onBack = { dialog = null }, useSheet = false // 改为页面内全屏，不再底部弹窗
            )

            DialogKind.UNIT_LIST -> {
                // 单位列表页：重量/每周开始归到一列，右侧显示当前值。
                Column(
                    modifier = Modifier.fillMaxSize().background(ScreenBackground)
                        .padding(horizontal = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.size(40.dp).clip(CircleShape)
                                .clickableNoRipple { dialog = null },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = s("返回"),
                                tint = TextPrimary, modifier = Modifier.size(22.dp))
                        }
                        Text(s("单位"), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    }
                    Spacer(Modifier.height(10.dp))
                    SettingsCard {
                        SettingIconRow(
                            s("重量") + " · " + s(when (settings.unit) {
                                "jin" -> "斤"; "lb" -> "磅"; else -> "公斤"
                            }),
                            Icons.Filled.MonitorWeight, SettingsIconGreen
                        ) { dialog = DialogKind.UNIT }
                        RowDivider()
                        SettingIconRow(
                            s("每周开始") + " · " + s(if (settings.weekStartDay == 7) "周日" else "周一"),
                            Icons.Filled.Schedule, SettingsIconBlue
                        ) { dialog = DialogKind.WEEK_START }
                    }
                }
            }

            DialogKind.UNIT -> OptionDetailPage(
                title = s("重量"), subtitle = s("只改显示，数据仍存公斤"),
                options = listOf(
                    OptionItem("kg", s("公斤（kg）")),
                    OptionItem("jin", s("斤（500g）")),
                    OptionItem("lb", s("磅（lb）"))
                ),
                selectedKey = settings.unit, onPick = { vm.setUnit(it); dialog = DialogKind.UNIT_LIST },
                onBack = { dialog = DialogKind.UNIT_LIST }, useSheet = false
            )

            DialogKind.WEEK_START -> OptionDetailPage(
                title = s("每周开始"), subtitle = s("周条、月历与周统计的起始日"),
                options = listOf(
                    OptionItem("1", s("周一")),
                    OptionItem("7", s("周日"))
                ),
                selectedKey = settings.weekStartDay.toString(),
                onPick = { vm.setWeekStartDay(it.toIntOrNull() ?: 1); dialog = DialogKind.UNIT_LIST },
                onBack = { dialog = DialogKind.UNIT_LIST }, useSheet = false
            )


            DialogKind.PRIVACY -> PrivacyPage(
                onClearRecords = { vm.clearRecords() }, onFactoryReset = { vm.factoryReset() },
                onBack = { dialog = null }, useSheet = false,
                privacyVm = privacyVm,
                onInspectAiData = { vm.inspectAiData() },
                onClearAiData = { vm.clearAiData() }
            )

            DialogKind.ICON -> com.qingji.app.ui.screen.settings.AppIconSettingsPage(
                currentVariant = settings.iconVariant, onSelect = { vm.setIconVariant(it) },
                onBack = { dialog = null }, useSheet = false // 改为页面内全屏，不再底部弹窗
            )

            DialogKind.CACHE -> InfoDetailPage(
                title = s("清空缓存"),
                body = s("当前占用 ") + backup.sizeText(cacheSize) +
                    s("，只删临时图片，记录照片不受影响"),
                actionText = s("清理缓存"),
                onAction = { backup.clearCache(); cacheSize = backup.cacheSize()
                    Toast.makeText(context, com.qingji.app.ui.i18n.sNow("已清理"), Toast.LENGTH_SHORT).show() },
                onBack = { dialog = null }, useSheet = false // 改为页面内全屏，不再底部弹窗
            )

            DialogKind.PORTION_CALIBRATION -> {
                // 份量校准：本地样本聚合展示 + 清空。只存本机，不进备份包。
                val summaries = com.qingji.app.domain.PortionCalibration.summaries(
                    settings.portionCalibration,
                    com.qingji.app.domain.AppClock.today().toEpochDay()
                )
                var confirmClear by remember { mutableStateOf(false) }
                Column(
                    modifier = Modifier.fillMaxSize().background(ScreenBackground)
                        .padding(horizontal = 12.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.size(40.dp).clip(CircleShape)
                                .clickableNoRipple { dialog = null },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = s("返回"),
                                tint = TextPrimary, modifier = Modifier.size(22.dp))
                        }
                        Text(s("份量校准"), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = s("改过两次的菜，下次按你的份量校准"),
                        fontSize = 13.sp, color = TextSecondary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = s("数据只存本机，不上传、不进备份包"),
                        fontSize = 11.sp, color = TextSecondary
                    )
                    Spacer(Modifier.height(14.dp))
                    if (summaries.isEmpty()) {
                        Text(s("还没有数据，改两次同类菜后开始"),
                            fontSize = 13.sp, color = TextSecondary)
                    } else {
                        SettingsCard {
                            summaries.forEachIndexed { index, summary ->
                                if (index > 0) RowDivider()
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(summary.displayName, fontSize = 15.sp, color = TextPrimary)
                                        Text(
                                            text = s("样本 ") + summary.sampleCount + s(" 条 · 典型修正为 AI 估算的 ") +
                                                (summary.typicalRatio * 100).toInt() + "%",
                                            fontSize = 12.sp, color = TextSecondary
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        if (confirmClear) {
                            Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = s("确认清空全部校准数据"),
                                    fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                                    color = com.qingji.app.ui.theme.DangerRed,
                                    modifier = Modifier.clickableNoRipple {
                                        vm.clearPortionCalibration(); confirmClear = false
                                    }.padding(vertical = 8.dp)
                                )
                                Text(
                                    text = s("取消"), fontSize = 14.sp, color = TextSecondary,
                                    modifier = Modifier.clickableNoRipple { confirmClear = false }
                                        .padding(vertical = 8.dp)
                                )
                            }
                        } else {
                            Text(
                                text = s("清空校准数据"),
                                fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                                color = com.qingji.app.ui.theme.DangerRed,
                                modifier = Modifier.clickableNoRipple { confirmClear = true }
                                    .padding(vertical = 8.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(28.dp))
                }
            }

            DialogKind.GUIDE_LIST -> {
                // 引导列表页：四项引导归到一列，设置页只留「引导设置」入口。
                Column(
                    modifier = Modifier.fillMaxSize().background(ScreenBackground)
                        .padding(horizontal = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.size(40.dp).clip(CircleShape)
                                .clickableNoRipple { dialog = null },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = s("返回"),
                                tint = TextPrimary, modifier = Modifier.size(22.dp))
                        }
                        Text(s("引导设置"), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    }
                    Spacer(Modifier.height(10.dp))
                    SettingsCard {
                        SettingIconRow(s("首次引导重看"), Icons.Filled.Explore, SettingsIconPink) {
                            dialog = DialogKind.GUIDE
                        }
                        RowDivider()
                        SettingIconRow(s("API 填写引导"), Icons.Filled.SmartToy, SettingsIconCyanSafe) {
                            // 重置已看标记，配置页打开即重现三步填写引导。
                            scope.launch {
                                com.qingji.app.data.prefs.SettingsStore.set(
                                    context,
                                    com.qingji.app.data.prefs.SettingsKeys.AI_CONFIG_GUIDE_SEEN,
                                    false
                                )
                                onOpenAiConfig()
                            }
                        }
                        RowDivider()
                        SettingIconRow(s("健康同步说明"), Icons.Filled.MonitorHeart, SettingsIconGreen) {
                            dialog = DialogKind.GUIDE_HEALTH
                        }
                        RowDivider()
                        SettingIconRow(s("记录方式"), Icons.Filled.Restaurant, SettingsIconOrange) {
                            dialog = DialogKind.GUIDE_RECORD
                        }
                    }
                }
            }

            DialogKind.GUIDE -> {
                // 设置重看：只展示，不改首次引导状态。
                var guideStep by remember { mutableStateOf(0) }
                Column(
                    modifier = Modifier.fillMaxSize().background(ScreenBackground)
                        .padding(horizontal = 16.dp, vertical = 24.dp)
                ) {
                    Text(s("三步引导"), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                    Spacer(Modifier.height(16.dp))
                    com.qingji.app.ui.components.Guide3StepCard(
                        step = guideStep,
                        onStepChange = { guideStep = it },
                        onSkip = { dialog = DialogKind.GUIDE_LIST },
                        onFinish = { dialog = DialogKind.GUIDE_LIST }
                    )
                }
            }

            DialogKind.GUIDE_HEALTH -> InfoDetailPage(
                title = s("健康同步说明"),
                body = s("打开 App 会自动同步一次健康数据，首页下拉也能手动同步，同步完底部会提示。数据来自 Health Connect，可来自手表、手机或其他健康 App，不一定是手表。还没授权时，先去健康数据中心授权并选择要同步的数据。"),
                actionText = s("去健康数据中心"),
                onAction = { dialog = null; onOpenHealthData() },
                onBack = { dialog = DialogKind.GUIDE_LIST }, useSheet = false
            )

            DialogKind.GUIDE_RECORD -> InfoDetailPage(
                title = s("记录方式"),
                body = s("四种记法：拍照识别、打字描述、语音说一句、食物库选现成的。AI 只生成候选卡，你确认后才写入记录；没确认的不计入统计。"),
                onBack = { dialog = DialogKind.GUIDE_LIST }, useSheet = false
            )

            else -> Unit
        }
    }
}

/** 显示与交互分类图标色（青色，深浅自适应由背景透明度处理）。 */
private val SettingsIconCyanSafe = Color(0xFF3FB6C4)

/** epoch 毫秒 → HH:mm（保留给可能的二级页复用）。 */
private fun formatMillis(millis: Long): String =
    java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(millis))
