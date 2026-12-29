package com.qingji.app.ui.screen.health

import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Sync
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.components.PrimaryButton
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.viewmodel.HealthDataCenterViewModel
import com.qingji.app.ui.viewmodel.HealthSyncNotice
import com.qingji.app.healthconnect.HealthConnectAvailability
import com.qingji.app.ui.viewmodel.HealthSyncState
import com.qingji.app.ui.viewmodel.canLaunchHealthPermissionRequest
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.i18n.sNow

/**
 * QJ-HEALTH-PLATFORM-V3 · 健康数据中心。
 *
 * 三条底线：
 * 1. 所有数值来自真实读取结果，没有数据就写「暂无」，不摆假数据；
 * 2. 同步状态分 7 态显示，未授权和没数据是两件不同的事；
 * 3. 授权按功能分组申请，不一上来要 16 种权限。
 */
@Composable
fun HealthDataCenterScreen(
    onBack: () -> Unit,
    onOpenDeviceBinding: () -> Unit = {},
    vm: HealthDataCenterViewModel = viewModel()
) {
    val context = LocalContext.current
    val availability by vm.availability.collectAsState()
    val syncState by vm.syncState.collectAsState()
    val lastSync by vm.lastSync.collectAsState()
    val message by vm.message.collectAsState()
    val metrics by vm.metrics.collectAsState()
    val week by vm.week.collectAsState()
    val sources by vm.sources.collectAsState()
    val sourceStats by vm.sourceStats.collectAsState()
    val writeFlags by vm.writeFlags.collectAsState()
    val recordCount by vm.recordCount.collectAsState()
    val backfillDays by vm.backfillDays.collectAsState()
    val historyProgress by vm.historyProgress.collectAsState()
    val grantedTypes by vm.grantedTypes.collectAsState()
    val backgroundGranted by vm.backgroundGranted.collectAsState()
    val backgroundAvailable by vm.backgroundAvailable.collectAsState()
    val notice by vm.notice.collectAsState()
    val today by vm.today.collectAsState()

    val permissionLauncher = rememberLauncherForActivityResult(contract = vm.requestContract()) { vm.onPermissionResult() }
    LaunchedEffect(Unit) { vm.refresh(); vm.autoSyncOnEnter() }

    Column(Modifier.fillMaxSize().background(ScreenBackground)) {
        PageTopBar(
            title = s("健康数据"),
            onBack = onBack,
            actionText = s("授权"),
            onAction = {
                val permissions = vm.permissionsForGroups()
                if (canLaunchHealthPermissionRequest(
                        availability == HealthConnectAvailability.AVAILABLE, permissions
                    )
                ) {
                    runCatching { permissionLauncher.launch(permissions) }
                        .onFailure { vm.onPermissionLaunchFailed() }
                } else {
                    vm.onPermissionRequestSkipped(permissions)
                }
            }
        )
        Column(
            Modifier
                .fillMaxSize()
                .qingJiVerticalScrollWithEdgeFade()
                .padding(16.dp)
        ) {
            // ---- 连接与同步状态 ----
            SectionCard(contentPadding = 14.dp) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(vm.statusText(), fontSize = 13.sp, color = TextPrimary, modifier = Modifier.weight(1f))
                    Text(
                        text = syncStateLabel(syncState),
                        fontSize = 11.sp,
                        color = if (syncState == HealthSyncState.SUCCESS) QingJiGreenDark else TextSecondary
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    if (lastSync.isBlank()) s("尚未同步") else s("上次同步 ") + (lastSync),
                    fontSize = 11.sp, color = TextSecondary
                )
                if (message.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(message, fontSize = 11.sp, color = TextSecondary)
                }
                if (historyProgress.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(historyProgress, fontSize = 11.sp, color = QingJiGreenDark)
                }
                Spacer(Modifier.height(12.dp))
                // 明显的主按钮：用户反馈找不到同步入口；进入本页也会自动同步一次。
                PrimaryButton(
                    text = if (syncState == HealthSyncState.SYNCING) s("同步中…") else s("同步健康数据"),
                    onClick = { vm.syncNow() },
                    enabled = syncState != HealthSyncState.SYNCING,
                    icon = Icons.Filled.Sync
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = s("回填 ") + (backfillDays) + s(" 天"),
                        fontSize = 13.sp, color = QingJiGreenDark,
                        modifier = Modifier.clickable(enabled = syncState != HealthSyncState.SYNCING) {
                            // 回填超过 30 天先申请历史权限，授权回来自动接着回填。
                            val historyPerms = vm.backfillPermissionsNeeded()
                            if (canLaunchHealthPermissionRequest(
                                    availability == HealthConnectAvailability.AVAILABLE, historyPerms
                                )
                            ) {
                                vm.markPendingBackfill()
                                runCatching { permissionLauncher.launch(historyPerms) }
                                    .onFailure { vm.onPermissionLaunchFailed(); vm.backfill() }
                            } else {
                                vm.backfill()
                            }
                        }
                    )
                    Text(
                        text = s("系统设置"),
                        fontSize = 13.sp, color = TextSecondary,
                        modifier = Modifier.clickable {
                            vm.settingsIntent()?.let { runCatching { context.startActivity(it) } }
                        }
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    vm.rangeOptions.forEach { days ->
                        RangeChip(
                            text = "" + (days) + s(" 天"),
                            selected = days == backfillDays,
                            onClick = { vm.setBackfillDays(days) }
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))

            // ---- 同步提醒：区分未授权 / 无来源 / 来源未更新，不拿今日 0 步糊弄 ----
            if (notice != HealthSyncNotice.NONE) {
                SectionCard(contentPadding = 14.dp) {
                    Text(
                        s(when (notice) {
                            HealthSyncNotice.NO_PERMISSION -> "还没授权读取健康数据"
                            HealthSyncNotice.NO_SOURCE -> "还没有外部来源写入数据"
                            HealthSyncNotice.SOURCE_STALE -> "今日还没有新数据"
                            else -> "Health Connect 当前不可用"
                        }),
                        fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        s(when (notice) {
                            HealthSyncNotice.NO_PERMISSION ->
                                "点右上角「授权」勾选要读取的类型，再点「同步健康数据」。"
                            HealthSyncNotice.NO_SOURCE ->
                                "三星健康 / 小米运动健康怎么同步？在三星健康 / 小米运动健康里开启与 Health Connect 的共享，" +
                                    "再打开手表或健康 App 同步一次，回来点「同步健康数据」。"
                            HealthSyncNotice.SOURCE_STALE ->
                                "数据可能还没同步到 Health Connect，请打开手表/健康App同步后再回来点「同步健康数据」。"
                            else -> "请先在系统设置里启用或更新 Health Connect，再回来同步。"
                        }),
                        fontSize = 13.sp, color = TextSecondary
                    )
                    if (notice == HealthSyncNotice.NO_SOURCE || notice == HealthSyncNotice.SOURCE_STALE) {
                        Spacer(Modifier.height(8.dp))
                        // 各品牌把数据写进 Health Connect 的开关位置；没有入口的品牌如实说明，不编路径。
                        listOf(
                            "三星健康：设置 → Health Connect → 应用权限 → 三星健康，勾选步数等类型（国行版可能没有此入口）",
                            "小米运动健康：我的 → 第三方数据 → Health Connect → 连接并允许写入（先开云同步）",
                            "Zepp（华米）：我的 → 第三方账号绑定 → Health Connect → 允许全部",
                            "OPPO / 真我 / 一加（OPPO 健康）：我的或设置里开启 Health Connect 同步（国行新版才有入口，没有先升级 App）",
                            "荣耀运动健康 / vivo 健康：我的 → 设置或数据共享里找 Health Connect；没有入口说明暂不支持写入",
                            "华为运动健康：暂无官方 Health Connect 通道；无 GMS 或鸿蒙 NEXT 设备上 Health Connect 本身不可用，数据进不来"
                        ).forEach { line ->
                            Text(s(line), fontSize = 11.sp, color = TextSecondary,
                                modifier = Modifier.padding(vertical = 2.dp))
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(s("开关开好后，先打开对应 App 让手表同步一次，再回这里点「同步健康数据」。"),
                            fontSize = 11.sp, color = TextSecondary)
                    }
                }
                Spacer(Modifier.height(12.dp))
            }

            // ---- 今日概览 ----
            SectionCard(contentPadding = 14.dp) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(s("今日概览"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary,
                        modifier = Modifier.weight(1f))
                    Text(s("共 ") + (recordCount) + s(" 条记录"), fontSize = 11.sp, color = TextSecondary)
                }
                Spacer(Modifier.height(8.dp))
                if (today?.hasAny != true) {
                    Text(s("今日暂无数据，同步到新数据后这里会显示步数、距离等。"), fontSize = 11.sp, color = TextSecondary)
                    Spacer(Modifier.height(4.dp))
                }
                // 暂无项保留展示（告诉用户这项没数据），三列紧凑排版不占满屏
                metrics.chunked(com.qingji.app.ui.components.adaptiveColumns(normal = 3, large = 3, huge = 2)).forEach { rowItems ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowItems.forEach { item ->
                            val empty = item.value == s("暂无") || !item.granted
                            Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                                Text(s(item.label), fontSize = 11.sp, color = TextSecondary, maxLines = 1)
                                Text(
                                    item.value,
                                    fontSize = if (empty) 12.sp else 15.sp,
                                    fontWeight = if (empty) FontWeight.Normal else FontWeight.SemiBold,
                                    color = if (empty) TextSecondary else TextPrimary,
                                    maxLines = 1
                                )
                                if (item.source.isNotBlank()) {
                                    Text(shortSource(item.source), fontSize = 9.sp, color = TextSecondary, maxLines = 1)
                                }
                            }
                        }
                        repeat(com.qingji.app.ui.components.adaptiveColumns(normal = 3, large = 3, huge = 2) - rowItems.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))

            // ---- 最近 7 天步数 ----
            if (week.any { it.steps > 0 }) {
                SectionCard(contentPadding = 14.dp) {
                    Text(s("最近 7 天步数"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    Spacer(Modifier.height(10.dp))
                    val maxSteps = (week.maxOfOrNull { it.steps } ?: 1L).coerceAtLeast(1L)
                    Row(
                        Modifier.fillMaxWidth().height(126.dp),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        week.forEach { agg ->
                            Column(
                                Modifier.weight(1f),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Bottom
                            ) {
                                Text(
                                    if (agg.steps > 0) "%,d".format(agg.steps) else "0",
                                    fontSize = 9.sp, color = TextPrimary,
                                    fontWeight = FontWeight.SemiBold, maxLines = 1
                                )
                                Spacer(Modifier.height(2.dp))
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height((4 + (agg.steps.toFloat() / maxSteps) * 56).dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(QingJiGreenDark)
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(vm.weekLabel(agg).takeLast(5), fontSize = 9.sp, color = TextSecondary, maxLines = 1)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }

            // ---- 授权状态 ----
            SectionCard(contentPadding = 14.dp) {
                Text(s("授权状态"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Spacer(Modifier.height(8.dp))
                vm.groupStatus().forEach { (name, all, any) ->
                    // 未全授的组整行可点，只补申请这一组（如只补睡眠），
                    // 不必在全量授权页里逐项勾选。
                    Row(
                        Modifier.fillMaxWidth()
                            .then(
                                if (all) Modifier else Modifier.clickable {
                                    val permissions = vm.permissionsForGroup(name)
                                    if (canLaunchHealthPermissionRequest(
                                            availability == HealthConnectAvailability.AVAILABLE, permissions
                                        )
                                    ) {
                                        runCatching { permissionLauncher.launch(permissions) }
                                            .onFailure { vm.onPermissionLaunchFailed() }
                                    } else {
                                        vm.onPermissionRequestSkipped(permissions)
                                    }
                                }
                            )
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(s(name), fontSize = 13.sp, color = TextPrimary, modifier = Modifier.weight(1f))
                        Text(
                            text = when {
                                all -> s("已授权 ") + (groupCount(name)) + s(" 项")
                                any -> s("部分授权") + s(" · 点按授权")
                                else -> s("未授权") + s(" · 点按授权")
                            },
                            fontSize = 11.sp,
                            color = if (all) QingJiGreenDark else QingJiGreenDark
                        )
                    }
                }
                // 后台读取：单独一项授权，周期同步在后台能读的前提。
                // 未授时点按只申请这一项；已授/不支持如实说明，不假装能跑。
                Row(
                    Modifier.fillMaxWidth()
                        .then(
                            if (backgroundGranted || !backgroundAvailable) Modifier
                            else Modifier.clickable {
                                val permissions = vm.backgroundPermissionsNeeded()
                                if (canLaunchHealthPermissionRequest(
                                        availability == HealthConnectAvailability.AVAILABLE,
                                        permissions
                                    )
                                ) {
                                    runCatching { permissionLauncher.launch(permissions) }
                                        .onFailure { vm.onPermissionLaunchFailed() }
                                } else {
                                    vm.onPermissionRequestSkipped(permissions)
                                }
                            }
                        )
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(s("后台读取"), fontSize = 13.sp, color = TextPrimary)
                        Text(
                            s("授权后周期同步能在后台读；不授权只能回到轻记时同步。撤销请到系统 Health Connect 设置逐项关闭。"),
                            fontSize = 10.sp, color = TextSecondary
                        )
                    }
                    Text(
                        text = when {
                            backgroundGranted -> s("已授权")
                            !backgroundAvailable -> s("设备不支持")
                            else -> s("未授权") + s(" · 点按授权")
                        },
                        fontSize = 11.sp, color = QingJiGreenDark
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    s("已授权 ") + (grantedTypes.size) + s(" 项读取权限。轻记只申请这里列出的类型，不碰其它健康数据。"),
                    fontSize = 10.sp, color = TextSecondary
                )
                Spacer(Modifier.height(14.dp))
                Text(s("数据来源"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Spacer(Modifier.height(6.dp))
                // 本机记录：不需要任何授权，同一天的数据优先用它。
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(s("轻记本机记录"), fontSize = 12.sp, color = TextPrimary)
                        Text(s("饮食、体重、训练、饮水由你在轻记里确认后写入"), fontSize = 10.sp, color = TextSecondary)
                    }
                    Text(s("可写"), fontSize = 10.sp, color = QingJiGreenDark)
                }
                if (sourceStats.isEmpty() && sources.isEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(s("还没有任何外部来源写入过数据。"), fontSize = 11.sp, color = TextSecondary)
                } else {
                    sourceStats.forEach { stat ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text(shortSource(stat.sourcePackage), fontSize = 12.sp, color = TextPrimary)
                                Text(
                                    "" + (stat.recordCount) + s(" 条 · 最后写入 ") + (vm.sourceTime(stat.lastImportedAt)),
                                    fontSize = 10.sp,
                                    color = TextSecondary
                                )
                                val types = stat.recordTypes.split(",")
                                    .map { it.trim() }
                                    .filter { it.isNotBlank() }
                                    .map { vm.typeLabel(it) }
                                if (types.isNotEmpty()) {
                                    Text(types.joinToString("、"), fontSize = 10.sp, color = TextSecondary)
                                }
                            }
                            Text(s("只读"), fontSize = 10.sp, color = TextSecondary)
                        }
                    }
                    // 老数据兜底：聚合查询拿不到时仍然把已知来源列出来，不显示成「没有来源」。
                    if (sourceStats.isEmpty()) {
                        sources.forEach { pkg ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                                Text(shortSource(pkg), fontSize = 12.sp, color = TextPrimary, modifier = Modifier.weight(1f))
                                Text(s("只读"), fontSize = 10.sp, color = TextSecondary)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))

            // ---- 写回健康（全页只此一卡） ----
            SectionCard(contentPadding = 14.dp) {
                Text(s("写回健康"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Spacer(Modifier.height(4.dp))
                Text(s("默认关闭。开启后轻记会把对应记录写进 Health Connect。"), fontSize = 10.sp, color = TextSecondary)
                Spacer(Modifier.height(8.dp))
                vm.writeItems.forEach { item ->
                    val enabled = writeFlags[item.key] ?: false
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(s(item.label), fontSize = 13.sp, color = TextPrimary)
                            Text(s(item.desc), fontSize = 10.sp, color = TextSecondary)
                        }
                        Switch(
                            checked = enabled,
                            onCheckedChange = { enabling ->
                                vm.toggleWrite(item.key)
                                // 写权限按需申请：只在开这个开关时申请这一项的写权限
                                if (enabling) {
                                    val perms = vm.writePermissionsFor(item.key)
                                    if (canLaunchHealthPermissionRequest(
                                            availability == HealthConnectAvailability.AVAILABLE, perms
                                        )
                                    ) {
                                        runCatching { permissionLauncher.launch(perms) }
                                            .onFailure { vm.onPermissionLaunchFailed() }
                                    } else if (perms.isNotEmpty()) {
                                        vm.onPermissionRequestSkipped(perms)
                                    }
                                }
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = CardWhite,
                                checkedTrackColor = QingJiGreenDark,
                                uncheckedTrackColor = QingJiGreenLight
                            )
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))

            Text(
                s("外部来源只读，多来源不相加（取主导来源防重复计数）。此页数据仅存本机。"),
                fontSize = 10.sp, color = TextSecondary,
                modifier = Modifier.fillMaxWidth().clickable { onOpenDeviceBinding() }.padding(8.dp)
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun RangeChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) QingJiGreenDark else CardWhite)
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 5.dp)
    ) {
        Text(text, fontSize = 11.sp, color = if (selected) CardWhite else TextSecondary)
    }
}

/** 分组里有几项类型（用于「已授权 N 项」）。 */
private fun groupCount(name: String): Int =
    com.qingji.app.healthconnect.HealthConnectDataTypes.READ_GROUPS[name]?.size ?: 0

private fun syncStateLabel(state: HealthSyncState): String = when (state) {
    HealthSyncState.IDLE -> sNow("未同步")
    HealthSyncState.SYNCING -> sNow("同步中")
    HealthSyncState.SUCCESS -> sNow("同步成功")
    HealthSyncState.PARTIAL -> sNow("部分成功")
    HealthSyncState.FAILED -> sNow("同步失败")
    HealthSyncState.UNAVAILABLE -> sNow("健康服务不可用")
    HealthSyncState.NO_PERMISSION -> sNow("未授权")
}

/** 包名太长，只留最后两段，例如 com.oplus.healthservice → oplus.healthservice。 */
private fun shortSource(pkg: String): String {
    val parts = pkg.split(".")
    return if (parts.size <= 2) pkg else parts.takeLast(2).joinToString(".")
}

