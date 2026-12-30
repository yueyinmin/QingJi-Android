package com.qingji.app

import android.content.Intent
import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import com.qingji.app.data.prefs.QingJiSettings
import com.qingji.app.data.prefs.SettingsKeys
import com.qingji.app.domain.AppFontScale
import com.qingji.app.data.prefs.SettingsStore
import com.qingji.app.data.prefs.UpdateNoticeStore
import com.qingji.app.domain.AppClock
import com.qingji.app.ui.components.UpdateNoticeDialog
import com.qingji.app.ui.navigation.QingJiAppRoot
import com.qingji.app.ui.theme.QingJiTheme
import com.qingji.app.ui.viewmodel.DiaryPrivacyViewModel
import com.qingji.app.widget.WidgetRefresher

/**
 * 全 App 唯一的 Activity。
 * 界面全部用 Compose 画，这里只做五件事：
 * 1. 铺满屏幕
 * 2. 订阅设置里的「浅色/深色/跟随系统」，把模式交给主题
 * 3. 把设置里的「记录时区」交给 AppClock（否则时区设置不生效）
 * 4. 读桌面小组件带过来的跳转目标（点小组件按钮直达对应记录页）
 * 5. 每次打开 App 主动刷新一次小组件（国产 ROM 会杀后台，兜底用）
 */
class MainActivity : FragmentActivity() {

    /** 日记隐私锁：Activity 作用域唯一持有解锁态；进程重建即新实例 → 锁定。 */
    private val diaryPrivacyVm: DiaryPrivacyViewModel by viewModels()

    /**
     * 小组件要我们跳到哪一页。
     * 为什么还要一个 requestId：用户可能连着点两次同一个按钮，
     * 目标字符串一样，界面会以为「没变化」而不跳。加个自增号就能每次都跳。
     */
    private var pendingTarget by mutableStateOf<String?>(null)
    private var requestId by mutableStateOf(0L)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // App 一打开就刷新小组件，弥补系统周期刷新被省电策略拖慢的问题
        WidgetRefresher.refresh(applicationContext)

        readTarget(intent)

        setContent {
            val context = LocalContext.current
            val settingsFlow = remember { SettingsStore.observe(context) }
            // initial 用 null 区分「还没读到 DataStore」和「读到了但没落档」：
            // 字体落档只在读到真实设置后才写，不然冷启动会拿默认值把用户选的档覆盖掉。
            val loadedSettings by settingsFlow.collectAsState(initial = null)
            val settings = loadedSettings ?: QingJiSettings()

            // 时区设置要落到全局时钟上，页面里的「今天」才会跟着变
            SideEffect { AppClock.setZone(settings.timeZone) }

            // 字体大小四档（2026-12-19 mulin 定：分四档，不受系统字体影响）：
            // 根部把 LocalDensity.fontScale 固定成用户选的档位，整棵 UI（含弹窗、
            // 大字版自适应布局读的 fontScale）都按这一档，系统字体再调也不影响轻记。
            // 还没落档的老用户按当前系统字号就近落一档并存下来，升级不突然变字号；
            // 存下之后固定。density（dp 换算）不动，只换 fontScale。
            val systemDensity = LocalDensity.current
            val fontScaleLevel = AppFontScale.fromStored(settings.fontScaleLevel)
                ?: AppFontScale.nearest(systemDensity.fontScale)
            LaunchedEffect(loadedSettings) {
                val loaded = loadedSettings
                if (loaded != null && loaded.fontScaleLevel == null) {
                    SettingsStore.set(
                        context, SettingsKeys.FONT_SCALE_LEVEL,
                        AppFontScale.nearest(systemDensity.fontScale).storedValue
                    )
                }
            }
            CompositionLocalProvider(
                LocalDensity provides Density(systemDensity.density, fontScaleLevel.scale)
            ) {
            QingJiTheme(
                themeMode = settings.themeMode,
                accentKey = settings.themeColor
            ) {
                // 自定义背景层铺在所有内容之下：浅/深各一张图 + 蒙版，
                // 深浅切换交叉淡入。页面全屏底已改 ScreenBackground，
                // 设了图时透明，这层才透得出来；没设图时就是页面底色。
                val bgDark = when (settings.themeMode.lowercase()) {
                    "dark" -> true
                    "light" -> false
                    else -> androidx.compose.foundation.isSystemInDarkTheme()
                }
                androidx.compose.foundation.layout.Box(
                    modifier = androidx.compose.ui.Modifier.fillMaxSize()
                ) {
                    com.qingji.app.ui.components.CustomBackgroundLayer(settings, bgDark)
                    androidx.compose.foundation.layout.Box(
                        modifier = androidx.compose.ui.Modifier.fillMaxSize()
                    ) {
                // 系统栏图标深浅：设了自定义壁纸时跟壁纸条带亮度走
                // （暗壁纸浅图标、亮壁纸深图标，采样见 CustomBackgroundLayer），
                // 没设壁纸回主题口径（夜间纯黑浅图标）。原先只按主题定，
                // 浅色主题配暗壁纸时深色图标压暗图看不清（2026-12-21 mulin）。
                // 导航栏：悬浮底栏悬在导航区上方、条带背后是壁纸，同口径；
                // 经典底栏的 Surface 通栏盖住导航区，背后是主题功能层，
                // 保持主题口径，不然浅图标会压在浅色底栏面上看不见。
                // 木鱼页黑底在自己 DisposableEffect 里强制浅图标、离页恢复，
                // 这里 key 不变时不重跑，不会跟它打架。
                val statusDarkIcons = com.qingji.app.ui.theme.BackgroundContrast.darkIconsFor(
                    com.qingji.app.ui.theme.QingJiThemeState.backgroundStatusBarDarkText, bgDark
                )
                val navDarkIcons = if (settings.floatingBottomBar) {
                    com.qingji.app.ui.theme.BackgroundContrast.darkIconsFor(
                        com.qingji.app.ui.theme.QingJiThemeState.backgroundNavBarDarkText, bgDark
                    )
                } else {
                    !bgDark
                }
                LaunchedEffect(statusDarkIcons, navDarkIcons) {
                    val controller = androidx.core.view.WindowInsetsControllerCompat(window, window.decorView)
                    controller.isAppearanceLightStatusBars = statusDarkIcons
                    controller.isAppearanceLightNavigationBars = navDarkIcons
                }

                // Debug-only 主题画廊：正式版 BuildConfig.DEBUG=false，用户看不到任何入口。
                // Debug 包复现：adb shell am start -n com.qingji.app/.MainActivity --ez theme_gallery true
                if (com.qingji.app.BuildConfig.DEBUG &&
                    intent.getBooleanExtra("theme_gallery", false)
                ) {
                    com.qingji.app.ui.debug.ThemeGalleryScreen(onClose = { finish() })
                    return@QingJiTheme
                }

                // 正式版 v1.1：冷启动开屏动画（三叶聚拢）。
                // rememberSaveable 记住「播过了」，旋转 / 重组 / 进程内重建都不会重播；
                // 只有真正冷启动（进程被杀后重新打开）才播一次。
                var splashDone by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
                // 启动门禁：DataStore 首发未到（null）时只占位，绝不拿默认
                // onboardingDone=false 分流到首次引导，避免冷启动偶然闪现引导。
                if (loadedSettings == null) {
                    androidx.compose.foundation.layout.Box(
                        modifier = androidx.compose.ui.Modifier.fillMaxSize()
                    )
                    return@QingJiTheme
                }
                if (!splashDone) {
                    com.qingji.app.ui.components.QingJiSplash(
                        onAnimationFinished = { splashDone = true }
                    )
                    return@QingJiTheme
                }
                // v3.5.0：界面语言放进 CompositionLocal，核心页的 s() 据此取文案；
                // 切语言只写 DataStore，这里跟着重组，不需要重启 Activity
                com.qingji.app.ui.i18n.UiLang.current = settings.uiLanguage
                androidx.compose.runtime.CompositionLocalProvider(
                    com.qingji.app.ui.i18n.LocalUiLang provides settings.uiLanguage,
                    // TASK-05：这里是全 App 唯一的设置订阅点，页面统一从这里读。
                    com.qingji.app.ui.LocalAppSettings provides settings
                ) {
                    QingJiAppRoot(
                        startTarget = pendingTarget,
                        startTargetRequestId = requestId,
                        // v3.2.3：跳完就把目标清掉。以前它一直挂在 Activity 上，
                        // 只要界面因换主题/转屏重新组合一次，就会被重新消费一遍，
                        // 表现成「明明点了首页，最后又跑到别的页」。
                        onTargetConsumed = { pendingTarget = null },
                        diaryPrivacyVm = diaryPrivacyVm
                    )

                    // ---------- 版本更新提示（升级后第一次打开只弹一次） ----------
                    // 放在开屏动画之后、主界面之上：全新安装不弹，覆盖安装升级才弹。
                    // 只有点「我知道了」才写已读，中途被杀掉下次进来还会再弹。
                    //
                    // 引导流程没走完就不弹：全新安装的用户第一眼该是引导页，
                    // 不是一屏更新日志 —— 两件事叠在一起，弹窗还盖住引导页的「下一步」。
                    // v1.4.8：恢复发布版自动弹更新说明。1.4.6/1.4.7 曾因「关弹窗退回桌面」
                    // 用 BuildConfig.DEBUG 把发布版整个禁掉兜底；真正的闪退根因
                    // （自定义 pressable 按钮在 Dialog 里点击）已在 UpdateNoticeDialog
                    // 换成原生 TextButton 时修掉，这次移除门控、保留 TextButton。
                    // 崩溃仍会由 QingJiApp 的 crash logger 落盘，便于回传定位。
                    if (settings.onboardingDone) {
                        com.qingji.app.ui.components.CrashRescueDialog()
                        val updateStore = remember { UpdateNoticeStore(context) }
                        var pendingUpdates by remember {
                            mutableStateOf(updateStore.pendingReleases(BuildConfig.VERSION_CODE))
                        }
                        if (pendingUpdates.isNotEmpty()) {
                            UpdateNoticeDialog(
                                releases = pendingUpdates,
                                onDismiss = {
                                    updateStore.markSeen(BuildConfig.VERSION_CODE)
                                    pendingUpdates = emptyList()
                                }
                            )
                        } else {
                            // 应用内更新自动检查：每天最多一次，有新版才弹窗；
                            // 升级说明没看完时不叠弹窗，先看完说明下次再查。
                            com.qingji.app.ui.components.AppUpdateAutoHost()
                        }
                    }
                }
                    }
                }
            }
            }
        }
    }

    /** App 已经在前台时又点了小组件：系统走这里，不会重建 Activity。 */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readTarget(intent)
    }

    /**
     * 断食常驻计时：只在 App 进前台时同步一次。
     * 不在 Application.onCreate 里做，是因为 Android 12+ 不允许后台启动前台服务，
     * 在这儿调用系统一定会放行。
     */
    override fun onStart() {
        super.onStart()
        diaryPrivacyVm.onForeground() // 日记隐私锁：回前台恢复会话
        try {
            com.qingji.app.notify.FastingService.sync(this)
        } catch (e: Exception) {
            // 通知挂不上不影响任何功能，静默即可
        }
    }

    override fun onStop() {
        diaryPrivacyVm.onEnterBackground() // 进后台立即遮蔽敏感内容
        super.onStop()
    }

    private fun readTarget(intent: Intent?) {
        // 识别完成/失败通知直达任务页（冷启动 onCreate 与热启动 onNewIntent 同入口）
        val recognitionRoute = com.qingji.app.notify.RecognitionNotificationTarget.routeFor(
            intent?.getStringExtra(
                com.qingji.app.notify.RecognitionNotificationTarget.EXTRA_TASK_ID
            )
        )
        if (recognitionRoute != null) {
            pendingTarget = recognitionRoute
            requestId += 1
            intent?.removeExtra(
                com.qingji.app.notify.RecognitionNotificationTarget.EXTRA_TASK_ID
            )
            return
        }
        val target = intent?.getStringExtra(WidgetRefresher.EXTRA_TARGET)
        if (!target.isNullOrBlank()) {
            pendingTarget = target
            requestId += 1
            // 用完就清掉，免得以后转屏重建时又跳一次
            intent?.removeExtra(WidgetRefresher.EXTRA_TARGET)
        }
    }
}
