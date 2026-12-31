package com.qingji.app.ui.screen

import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.BuildConfig
import com.qingji.app.R
import com.qingji.app.ui.components.AppBottomSheet
import com.qingji.app.ui.components.ExportLogButton
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.components.GroupDivider
import com.qingji.app.ui.components.IconTone
import com.qingji.app.ui.components.IconTones
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.DividerColor
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.Dimens
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.pressable

/**
 * ============================================================
 * 关于我们（V2 工单重做，2026-11-15）
 * ------------------------------------------------------------
 * 对外签名保持 AboutScreen(onBack, useSheet = ...)，设置页
 * SettingsScreen.DialogKind.ABOUT 的调用方式一个字没改。
 *
 * 版式 A 版品牌卡（2026-12-21 mulin 选 A）：大叶子圆光晕品牌卡 /
 * 绿竖条分组标题 / 行图标去方块底只留线形符号 / 全部入口保留。
 *
 * 三个真实入口：
 *   数据与算法口径 → 本文件内的独立详情（五项口径原文迁移，不改数值）
 *   开源许可       → OpenSourceLicensesContent（可展开）
 *   源代码         → 浏览器打开仓库
 * 没有对应页面或数据的入口一律不加，不用 Toast / 空白页假装功能。
 * ============================================================
 */
private const val GITHUB_REPO_URL = "https://github.com/yueyinmin/QingJi-Android"
private const val GITHUB_PROFILE_URL = "https://github.com/yueyinmin"
private const val GITHUB_HANDLE = "@yueyinmin"
// 维护者定版下载页（2026-12-31 定）：只发已确认定版，不随测试包变，以后更新也走这个。
private const val STABLE_DOWNLOAD_URL =
    "https://qingji-article-download.app.workbuddy.host/?sharecode=FAN3INMFZI"

/** 关于页内部的页面，详情页用本地状态切换，不新增 NavHost 路由、不动导航栈。 */
private enum class AboutPage { MAIN, VERSION, CHANGELOG, CALIBER, LICENSES, CAPABILITY }

@Composable
fun AboutScreen(onBack: () -> Unit, useSheet: Boolean = false, onOpenPrivacy: () -> Unit = {}) {
    val context = LocalContext.current
    var page by remember { mutableStateOf(AboutPage.MAIN) }

    val title = when (page) {
        AboutPage.MAIN -> s("关于我们")
        AboutPage.VERSION -> s("版本信息")
        AboutPage.CHANGELOG -> s("更新记录")
        AboutPage.CALIBER -> s("数据与算法口径")
        AboutPage.LICENSES -> s("开源许可")
        AboutPage.CAPABILITY -> s("AI 能力说明")
    }
    // 详情页的返回只回主页面；主页面的返回才真正退出（整页或弹层）。
    val goBack: () -> Unit =
        if (page == AboutPage.MAIN) onBack else { { page = AboutPage.MAIN } }

    // 内容只写一遍：整页和底部弹层共用，避免两份代码以后改走样。
    // body 里不套 verticalScroll —— 滚动容器由外面统一管理（见下面 useSheet 分支）。
    val body: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {
        // 整页模式有 PageTopBar 的返回箭头；弹层模式的标题栏没有返回按钮，
        // 所以详情页自己在内容顶部补一行「返回关于我们」，保证可返回。
        if (useSheet && page != AboutPage.MAIN) {
            SheetBackRow { page = AboutPage.MAIN }
        }
        when (page) {
            AboutPage.MAIN -> AboutMainContent(onOpen = { page = it }, onOpenPrivacy = onOpenPrivacy)
            AboutPage.VERSION -> VersionContent()
            AboutPage.CHANGELOG -> ChangeLogContent()
            AboutPage.CALIBER -> CaliberContent()
            AboutPage.CAPABILITY -> CapabilityContent()
            AboutPage.LICENSES -> OpenSourceLicensesContent(
                onOpenUrl = { openUrl(context, it) }
            )
        }
    }

    if (useSheet) {
        // 这里不用 SettingsDetailSheet：它内部的 rememberScrollState 没有 key，
        // 从主页面点进详情时会沿用已经滚到一半的位置，导致详情页顶部的
        // 「返回关于我们」和声明卡被滚出可视区（模拟器实测踩到）。
        // 换成同一套 AppBottomSheet 骨架 + 自己带 key 的 ScrollState：
        // page 一变就换一个从 0 开始的滚动状态，详情页永远从顶部开始。
        AppBottomSheet(
            title = title,
            skipPartiallyExpanded = true,
            onDismiss = goBack
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .qingJiVerticalScrollWithEdgeFade(remember(page) { ScrollState(0) })
            ) {
                body()
            }
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(ScreenBackground)
        ) {
            PageTopBar(title = title, onBack = goBack)
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .qingJiVerticalScrollWithEdgeFade()
                    .padding(horizontal = Dimens.ScreenPadding)
            ) {
                body()
            }
        }
    }
}

// ------------------------------------------------------------
// 主页面
// ------------------------------------------------------------
@Composable
private fun AboutMainContent(onOpen: (AboutPage) -> Unit, onOpenPrivacy: () -> Unit = {}) {
    val context = LocalContext.current

    Spacer(Modifier.height(20.dp))

    // ---------- 品牌区 A 版：大叶子圆光晕 + 名称版本一张品牌卡 ----------
    SectionCard {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(132.dp)
                    .clip(CircleShape)
                    .background(QingJiGreenLight.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_foreground),
                    contentDescription = null,
                    modifier = Modifier.size(108.dp)
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = s("轻记"),
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
            Spacer(Modifier.height(4.dp))
            Text(
                // 真实版本号 + 构建号，直接读 BuildConfig，不写死
                text = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                fontSize = 13.sp,
                color = TextSecondary
            )
            Spacer(Modifier.height(10.dp))
            // 只陈述事实：当前装的是哪个版本，不宣称已是最新。
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(com.qingji.app.ui.theme.Dimens.CornerSmall))
                    .background(QingJiGreenLight)
                    .padding(horizontal = 14.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = s("当前版本"),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = QingJiGreenDark
                )
            }
        }
    }

    Spacer(Modifier.height(24.dp))

    // ---------- 版本与更新（v1.4.2：原独立「版本信息」入口并入这里） ----------
    AboutGroupHeader(s("版本与更新"))
    var updateTrigger by remember { mutableStateOf(0) }
    val updateStore = remember { com.qingji.app.data.update.AppUpdateStore(context) }
    var autoCheck by remember { mutableStateOf(updateStore.autoCheck) }
    AboutMenuCard(
        listOf(
            AboutMenuItem(s("检查更新"), s("有新版弹窗下载，校验后系统确认安装"), Icons.Filled.Info, IconTones.Green, onClick = { updateTrigger += 1 }),
            AboutMenuItem(
                s("自动检查更新"),
                if (autoCheck) s("已开启 · 每天最多查一次") else s("已关闭 · 只手动检查"),
                Icons.Filled.Info, IconTones.Gray,
                onClick = {
                    autoCheck = !autoCheck
                    updateStore.autoCheck = autoCheck
                }
            ),
            AboutMenuItem(s("版本信息"), s("版本号、构建号、技术信息"), Icons.Filled.Info, IconTones.Gray, onClick = { onOpen(AboutPage.VERSION) }),
            AboutMenuItem(s("更新记录"), null, Icons.Outlined.History, IconTones.Blue, onClick = { onOpen(AboutPage.CHANGELOG) }),
            AboutMenuItem(s("定版下载"), s("正式定版稳定通道，浏览器打开"), Icons.Outlined.Download, IconTones.Green, onClick = { openUrl(context, STABLE_DOWNLOAD_URL) })
        )
    )
    com.qingji.app.ui.components.AppUpdateManualHost(
        trigger = updateTrigger,
        onConsumed = { updateTrigger = 0 }
    )

    Spacer(Modifier.height(20.dp))

    // ---------- V2.8：隐私与安全作为「关于轻记」的子菜单 ----------
    AboutGroupHeader(s("隐私与安全"))
    AboutMenuCard(
        listOf(
            AboutMenuItem(s("隐私与安全"), s("隐私说明、清除记录、恢复出厂"), Icons.Filled.Shield, IconTones.Green, onClick = onOpenPrivacy)
        )
    )

    Spacer(Modifier.height(20.dp))

    // ---------- AI 能力说明 ----------
    AboutGroupHeader(s("智能能力说明"))
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(imageVector = Icons.Filled.SmartToy, contentDescription = null, tint = IconTones.Purple.icon, modifier = Modifier.size(22.dp))
            Spacer(Modifier.size(12.dp))
            Text(
                text = s("AI 能力说明"),
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = s("本应用的 AI 食物识别能力由用户配置的 AI 服务商提供。") +
                s("拍摄的图片直接发送给用户选择的服务商，轻记不经手、不留存副本。"),
            fontSize = 13.sp,
            color = TextSecondary,
            lineHeight = 20.sp
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = s("不配置 AI 服务也可以使用食物库和手动记录功能。"),
            fontSize = 13.sp,
            color = TextSecondary,
            lineHeight = 20.sp
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .pressable { onOpen(AboutPage.CAPABILITY) }
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = s("查看能力说明详情"),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = QingJiGreenDark
            )
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = QingJiGreenDark,
                modifier = Modifier.size(18.dp)
            )
        }
    }

    Spacer(Modifier.height(20.dp))

    // ---------- 故障排查：所有报错都能导出日志回传 ----------
    AboutGroupHeader(s("故障排查"))
    SectionCard {
        Text(
            text = s("遇到报错时导出日志（即诊断包）发给开发者，能更快定位问题。日志已脱敏，不含 API Key。"),
            fontSize = 13.sp,
            color = TextSecondary,
            lineHeight = 20.sp
        )
        ExportLogButton()
    }

    Spacer(Modifier.height(20.dp))

    // ---------- 项目与声明 ----------
    AboutGroupHeader(s("项目与声明"))
    AboutMenuCard(
        listOf(
            AboutMenuItem(s("数据与算法口径"), null, Icons.Outlined.Calculate, IconTones.Teal, onClick = { onOpen(AboutPage.CALIBER) }),
            AboutMenuItem(s("开源许可"), null, Icons.Filled.Description, IconTones.Purple, onClick = { onOpen(AboutPage.LICENSES) }),
            AboutMenuItem(s("源代码"), null, Icons.Filled.Code, IconTones.Blue, onClick = { openUrl(context, GITHUB_REPO_URL) })
        )
    )

    Spacer(Modifier.height(20.dp))

    // ---------- 维护者 ----------
    AboutGroupHeader(s("维护者"))
    AboutMenuCard(
        listOf(
            AboutMenuItem(
                title = GITHUB_HANDLE,
                subtitle = s("轻记的维护者"),
                icon = Icons.Filled.Person,
                tone = IconTones.Pink,
                onClick = { openUrl(context, GITHUB_PROFILE_URL) }
            )
        )
    )

    Spacer(Modifier.height(22.dp))

    // ---------- 底部隐私声明（沿用原有文案） ----------
    Text(
        text = s("轻记没有账号、没有服务器，数据只存在你自己的手机里。\nAI 能力用你自己填的 Key，直连你选的服务商，我们既不中转也不收集。"),
        fontSize = 12.sp,
        color = TextSecondary,
        lineHeight = 17.sp,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth()
    )

    Spacer(Modifier.height(28.dp))
}

private data class AboutMenuItem(
    val title: String,
    val subtitle: String? = null,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val tone: IconTone,
    val onClick: () -> Unit
)

/** A 版分组标题：绿竖条 + 深色粗字，花壁纸上也辨得清。 */
@Composable
private fun AboutGroupHeader(text: String) {
    Row(
        modifier = Modifier.padding(start = 2.dp, top = 14.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(16.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(QingJiGreenDark)
        )
        Spacer(Modifier.size(8.dp))
        Text(
            text = s(text),
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = TextPrimary
        )
    }
}

/** A 版菜单卡：行图标去彩色方块底，只留线形符号，入口与文案不变。 */
@Composable
private fun AboutMenuCard(items: List<AboutMenuItem>) {
    SectionCard(contentPadding = 0.dp) {
        items.forEachIndexed { index, item ->
            if (index > 0) GroupDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 60.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .pressable { item.onClick() }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = item.icon,
                    contentDescription = null,
                    tint = item.tone.icon,
                    modifier = Modifier.size(22.dp)
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 14.dp)
                ) {
                    Text(
                        text = s(item.title),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    if (!item.subtitle.isNullOrBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(text = s(item.subtitle), fontSize = 12.sp, color = TextSecondary)
                    }
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = TextSecondary.copy(alpha = 0.55f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/** 弹层模式详情页顶部的返回行。整页模式用 PageTopBar，不需要它。 */
@Composable
private fun SheetBackRow(onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { onBack() }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = null,
            tint = QingJiGreenDark,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.size(8.dp))
        Text(s("返回关于我们"), fontSize = 14.sp, color = QingJiGreenDark)
    }
    Spacer(Modifier.height(8.dp))
}

// ------------------------------------------------------------
// 详情页：版本信息（原设置主页「版本信息」独立弹层并入这里）
// 品牌图标/应用名/版本号已在主页面顶部集中展示，这里只放技术信息。
// ------------------------------------------------------------
@Composable
private fun VersionContent() {
    Spacer(Modifier.height(12.dp))
    SectionCard {
        CaliberRow(title = s("版本号"), body = "v${BuildConfig.VERSION_NAME}（versionCode ${BuildConfig.VERSION_CODE}）")
        CaliberRow(title = s("系统要求"), body = s("最低支持 Android 8.0，目标 Android 15"))
        CaliberRow(title = s("本地存储"), body = s("Room 本地数据库 + DataStore 偏好设置，数据只存在你的手机里"))
        CaliberRow(title = s("AI 能力"), body = s("OpenAI 兼容协议，由你配置的 Key 直连服务商，轻记不经手不留存"))
        CaliberRow(title = s("桌面小组件"), body = "Jetpack Glance 1.1.1")
    }
    Spacer(Modifier.height(8.dp))
    Text(
        text = s("轻记没有服务器、没有账号。更新检查只读 GitHub 公开版本清单，不上传你的数据；") +
            s("下载的安装包会校验签名与哈希，再由系统安装器确认安装。自动检查可在关于页关闭。"),
        fontSize = 12.sp,
        color = TextSecondary,
        lineHeight = 17.sp,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)
    )
}

// ------------------------------------------------------------
// 详情页：更新记录（唯一数据源 AppChangeLog，原 VERSION 弹层内一并迁来）
// ------------------------------------------------------------
@Composable
private fun ChangeLogContent() {
    Spacer(Modifier.height(12.dp))
    com.qingji.app.domain.AppChangeLog.releases.forEach { release ->
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "v${release.versionName}",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = QingJiGreenDark
                )
                Spacer(Modifier.weight(1f))
                Text(text = release.date, fontSize = 12.sp, color = TextSecondary)
            }
            Spacer(Modifier.height(8.dp))
            release.items.forEach { item ->
                Text(
                    text = "· $item",
                    fontSize = 12.sp,
                    color = TextPrimary,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(vertical = 2.dp)
                )
            }
        }
        Spacer(Modifier.height(10.dp))
    }
}

// ------------------------------------------------------------
// 详情页：AI 能力说明（摘要在主页面，详情在这里；文案与真实链路一致）
// ------------------------------------------------------------
@Composable
private fun CapabilityContent() {
    Spacer(Modifier.height(12.dp))
    SectionCard {
        CaliberRow(
            title = s("AI 从哪来"),
            body = s("轻记没有自己的 AI 服务器。识别和管家对话都用你自己填的 Key，") +
                s("直连你选的服务商；不填 Key，食物库、手动记录、训练和日记照常能用。")
        )
        CaliberRow(
            title = s("会发什么"),
            body = s("你主动发起识别或对话时，照片、文字、语音转写，以及回答问题需要的") +
                s("相关健康记录摘要，会直接发给你的服务商。轻记不经手、不留副本，") +
                s("服务商怎么处理以它的条款为准。")
        )
        CaliberRow(
            title = s("AI 不能直接改你的记录"),
            body = s("AI 只生成候选卡或提案，你点确认后才写入本地；不确认就不记。") +
                s("长期记忆也一样，先提议、你确认了才存。")
        )
        CaliberRow(
            title = s("识别结果要自己核对"),
            body = s("照片识别是估算：食堂、外食没秤，克数和热量都可能偏。") +
                s("保存前看一眼，份量和数字都能改，改完再确认。")
        )
        CaliberRow(
            title = s("费用"),
            body = s("调用消耗的是你自己账号的额度，轻记不卖额度、不代扣费。") +
                s("语音默认使用 AI 转写，会消耗 AI 调用额度；没有 API Key 时会先提示去填写，也可以手动输入。")
        )
    }
    Spacer(Modifier.height(20.dp))
}

// ------------------------------------------------------------
// 详情页 1：数据与算法口径（只改文案不改算法；数值逐项对过代码真实口径：
// NutritionCalculator 预算/下限/目标时长、AiResultRules 校验容差、
// SettingsStore 补偿默认与五档、food_catalog 主表条数与审核分布）
// ------------------------------------------------------------
@Composable
private fun CaliberContent() {
    // 食物库条数动态取本机标准库（food_catalog 主表），换预置库自动跟上，
    // 不再写死条数。初值/读取失败时用随包核对值：2026-12-18 核对
    // assets/database/food_catalog.db 主表 1249 条（2026-12-26 去重后），
    // 其中 audit_status=0（估算未核对）1099 条、已核对 150 条。
    val context = LocalContext.current
    var foodTotal by remember { mutableStateOf(1249) }
    var foodUnchecked by remember { mutableStateOf(1099) }
    LaunchedEffect(Unit) {
        runCatching {
            val dao = com.qingji.app.data.local.FoodCatalogDatabase.get(context).catalogDao()
            dao.count() to dao.countUnchecked()
        }.onSuccess { (total, unchecked) ->
            if (total > 0) {
                foodTotal = total
                foodUnchecked = unchecked.coerceIn(0, total)
            }
        }.onFailure {
            // 离开页面导致的协程取消不是故障，不记日志
            if (it is kotlinx.coroutines.CancellationException) throw it
            com.qingji.app.util.AppErrorLog.record(
                "数据与算法口径", "食物库条数读取失败，显示随包核对值", it
            )
        }
    }
    Spacer(Modifier.height(12.dp))
    SectionCard {
        CaliberRow(
            title = s("热量预算"),
            body = s("Mifflin-St Jeor 基础代谢（BMR）× 活动系数得到每日总消耗（TDEE）：") +
                s("减脂按 TDEE−500 千卡、增肌按 TDEE+300 千卡、保持按 TDEE；") +
                s("也可以在目标与热量页按每周目标速度定预算（减脂每周减 0.1~1.0kg、增肌每周增 0.1~0.5kg，每天增减 = 速度×7700÷7），没设速度就按上面的固定缺口，老用户不会被自动改；") +
                s("预算不低于安全下限 max(BMR×1.1，女 1200 / 男 1500 千卡）。") +
                s("选「按目标时长」时，按（目标体重−当前体重）×7700 千卡÷计划天数反推每日预算；") +
                s("计划太激进时减重钳到安全下限、增重盈余最多 +1000 千卡，并提示实际可达速度，不硬承诺达成日期。") +
                s("自适应消耗开启且记录够时（近 28 天有效饮食记录至少 21 天、称重至少 4 次且跨 14 天、最近一周称过；") +
                s("无记录日不算 0、未确认的识别候选不计、只记一餐的日子不算有效日），") +
                s("会用平均摄入和体重趋势反推真实消耗校准 TDEE，慢慢挪、偏离公式不超过四分之一；") +
                s("记录不够先按公式，目标与热量页会写清依据。自定义热量优先于自适应。")
        )
        CaliberRow(
            title = s("AI 识别校验"),
            body = s("识别结果按 4-9-4（蛋白 / 碳水 4 千卡、脂肪 9 千卡）与营养素总重复核：") +
                s("热量与反推值相差超过较大值的 30% 且超过 20 千卡，或三大营养素总重超过食物重量 5% 且多出 1 克以上，") +
                s("就判定不自洽、不能保存；每次手动编辑都会重新校验，系统不会擅自改你的数字。")
        )
        CaliberRow(
            title = s("运动补偿"),
            body = s("默认开启：运动消耗按 50% 加回当天饮食额度，可在设置里选 0% / 25% / 50% / 75% / 100%，0% 即关闭。") +
                s("设备和算法普遍高估消耗，全额加回容易越练越多吃。") +
                s("自适应消耗已生效时补偿自动停用：反推的消耗已含真实运动，再加回是重复计算，比例保留、关自适应后恢复。")
        )
        CaliberRow(
            title = s("食物库"),
            body = s("内置食物库共 ") + foodTotal +
                s(" 条（随包预置，条数按本机标准库实时统计），每条带来源编号与审核状态：其中 ") +
                (foodTotal - foodUnchecked) + s(" 条已核对、") + foodUnchecked +
                s(" 条为估算未核对；") +
                s("纤维 / 钠 / 糖 / 钙未收录就不显示，不编造数值。")
        )
        CaliberRow(
            title = s("免责"),
            body = s("全部为估算值，供自我参考，不构成营养或医学建议。")
        )
    }
    Spacer(Modifier.height(20.dp))
}

@Composable
private fun CaliberRow(title: String, body: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
    ) {
        Text(text = s(title), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = QingJiGreenDark)
        Spacer(Modifier.height(4.dp))
        Text(text = s(body), fontSize = 13.sp, color = TextSecondary, lineHeight = 19.sp)
    }
}

// ------------------------------------------------------------
// 详情页 2：开源许可
// ------------------------------------------------------------
private data class LicenseItem(
    val key: String,
    val name: String,
    val author: String,
    val license: String,
    val note: String,
    val url: String
)

/**
 * 清单按 app/build.gradle.kts 里实际的 implementation(...) 逐项核对，
 * 只列 APK 运行时依赖；testImplementation / debugImplementation / ksp /
 * 编译插件一律不算。Kotlin / Coroutines / Compose 等由 BOM 或传递依赖引入，
 * note 里写清楚来源，不把开发期依赖冒充成运行依赖。
 */
private val RUNTIME_LICENSES = listOf(
    LicenseItem("kotlin", "Kotlin", "JetBrains", "Apache-2.0",
        "语言与标准库，随 Kotlin Gradle 插件进入 APK。",
        "https://kotlinlang.org/docs/license.html"),
    LicenseItem("androidx", "AndroidX / Jetpack Compose", "Google / AOSP", "Apache-2.0",
        "core-ktx、lifecycle、activity-compose、Compose BOM（ui / material3 / icons）。",
        "https://developer.android.com/jetpack/androidx/licenses"),
    LicenseItem("navigation", "Navigation Compose", "Google / AOSP", "Apache-2.0",
        "implementation(libs.androidx.navigation.compose)。",
        "https://developer.android.com/jetpack/androidx/releases/navigation"),
    LicenseItem("room", "Room", "Google / AOSP", "Apache-2.0",
        "room-runtime + room-ktx；ksp 注解处理器只在编译期使用，不进 APK。",
        "https://developer.android.com/jetpack/androidx/releases/room"),
    LicenseItem("datastore", "DataStore", "Google / AOSP", "Apache-2.0",
        "implementation(libs.androidx.datastore.preferences)。",
        "https://developer.android.com/jetpack/androidx/releases/datastore"),
    LicenseItem("glance", "Glance", "Google / AOSP", "Apache-2.0",
        "glance-appwidget + glance-material3，桌面小组件运行时。",
        "https://developer.android.com/jetpack/androidx/releases/glance"),
    LicenseItem("coroutines", "Kotlin Coroutines", "JetBrains", "Apache-2.0",
        "kotlinx-coroutines-android，与 AndroidX 也是传递依赖。",
        "https://github.com/Kotlin/kotlinx.coroutines/blob/master/LICENSE.txt"),
    LicenseItem("coil", "Coil", "Coil Contributors", "Apache-2.0",
        "coil-compose + coil-svg（V2 新增，用于本地动作插画 SVG 解码）。",
        "https://github.com/coil-kt/coil/blob/main/LICENSE.txt"),
    LicenseItem("okhttp", "OkHttp", "Square, Inc.", "Apache-2.0",
        "implementation(libs.okhttp)，AI 服务商直连用的 HTTP 客户端。",
        "https://github.com/square/okhttp/blob/master/LICENSE.txt"),
    LicenseItem("zxing", "ZXing", "ZXing Authors", "Apache-2.0",
        "implementation(libs.zxing.core)，条形码识别。",
        "https://github.com/zxing/zxing/blob/master/LICENSE"),
    LicenseItem("zcool-kuaile", "站酷快乐体 ZCOOL KuaiLe", "The ZCOOL KuaiLe Project Authors", "OFL-1.1",
        "手写感标题字体，界面常用字子集随包分发；版权与许可全文见随包 assets/licenses/OFL-zcool-kuaile.txt。",
        "https://github.com/googlefonts/zcool-kuaile")
)

private val MEDIA_LICENSE = LicenseItem(
    key = "workout-guide",
    name = "Workout Guide 动作插画",
    author = "Bryl Lim（上游素材 Everkinetic）",
    license = "CC BY-SA 4.0",
    note = "117 个动作各 3 帧、共 351 张 512×512 透明底 SVG，来自 github.com/bryllim/workout-guide，" +
        "按 1→2→3→2 连续播放。上游 manifest 逐帧注明来源：其中 76 个动作的第一帧改编自 " +
        "Everkinetic（经栅格化、单色化、矢量描摹后由 Bryl Lim 收录），其余帧各有自己的归属，" +
        "不能把 Everkinetic 署名套用到所有帧；均为 CC BY-SA 4.0。" +
        "轻记只在运行时用 ColorFilter 着色以适配深浅主题，随包 SVG 源文件一个字节未改。" +
        "逐动作、逐帧的作者/来源/许可/修改记录见仓库 docs/exercise-library/metadata/asset_licenses.csv，" +
        "旧版 38 条 attribution 仍保留在 assets/workout-guide/ATTRIBUTION.json（随 APK 打包）。",
    url = "https://github.com/bryllim/workout-guide"
)

/**
 * 开源许可内容：可独立复用（也供以后别的入口调用）。
 * 每行点一下展开版权说明和官方链接，再点收起。
 */
@Composable
fun OpenSourceLicensesContent(onOpenUrl: (String) -> Unit = {}) {
    var expandedKey by remember { mutableStateOf<String?>(null) }

    Spacer(Modifier.height(12.dp))
    SectionCard {
        Text(
            text = s("关于轻记自身源码"),
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = QingJiGreenDark
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = s("轻记项目源码目前暂未单独声明开源许可证。") +
                s("公开仓库不等于自动授予复制、修改或再分发权限。") +
                s("第三方依赖和动作插画按照各自许可证使用。"),
            fontSize = 13.sp,
            color = TextSecondary,
            lineHeight = 20.sp
        )
    }

    Spacer(Modifier.height(18.dp))
    AboutGroupHeader(s("运行依赖"))
    SectionCard(contentPadding = 0.dp) {
        RUNTIME_LICENSES.forEachIndexed { index, item ->
            if (index > 0) LicenseDivider()
            LicenseRow(
                item = item,
                expanded = expandedKey == item.key,
                onToggle = { expandedKey = if (expandedKey == item.key) null else item.key },
                onOpenUrl = onOpenUrl
            )
        }
    }

    Spacer(Modifier.height(18.dp))
    AboutGroupHeader(s("动作插画素材"))
    SectionCard(contentPadding = 0.dp) {
        LicenseRow(
            item = MEDIA_LICENSE,
            expanded = expandedKey == MEDIA_LICENSE.key,
            onToggle = {
                expandedKey = if (expandedKey == MEDIA_LICENSE.key) null else MEDIA_LICENSE.key
            },
            onOpenUrl = onOpenUrl
        )
    }
    Spacer(Modifier.height(8.dp))
    Text(
        text = "CC BY-SA 4.0：https://creativecommons.org/licenses/by-sa/4.0/",
        fontSize = 12.sp,
        color = TextSecondary,
        modifier = Modifier
            .padding(start = 4.dp)
            .clickable { onOpenUrl("https://creativecommons.org/licenses/by-sa/4.0/") }
    )
    Spacer(Modifier.height(24.dp))
}

@Composable
private fun LicenseDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(DividerColor)
    )
}

@Composable
private fun LicenseRow(
    item: LicenseItem,
    expanded: Boolean,
    onToggle: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggle() }
            .padding(horizontal = 18.dp, vertical = 15.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(item.name, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = TextPrimary)
                Spacer(Modifier.height(3.dp))
                Text(item.license, fontSize = 12.sp, color = QingJiGreenDark)
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = TextSecondary.copy(alpha = 0.55f),
                modifier = Modifier.size(20.dp)
            )
        }
        if (expanded) {
            Spacer(Modifier.height(10.dp))
            Text(s("作者 / 维护组织：") + (item.author), fontSize = 12.sp, color = TextSecondary)
            Spacer(Modifier.height(6.dp))
            Text(item.note, fontSize = 12.sp, color = TextSecondary, lineHeight = 18.sp)
            Spacer(Modifier.height(8.dp))
            Text(
                text = item.url,
                fontSize = 12.sp,
                color = QingJiGreenDark,
                modifier = Modifier.clickable { onOpenUrl(item.url) }
            )
        }
    }
}

/** 打开外部链接；没装浏览器就静默失败，不让「关于」页崩。 */
private fun openUrl(context: android.content.Context, url: String) {
    try {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (e: Exception) {
        // 没有浏览器 / 被系统限制：什么都不做
    }
}
