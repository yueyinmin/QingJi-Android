package com.qingji.app.ui.screen.health

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qingji.app.healthconnect.HealthConnectAvailability
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.components.PrimaryButton
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.viewmodel.HealthDataCenterViewModel

@Composable
fun HealthDataCenterScreen(
    onBack: () -> Unit,
    vm: HealthDataCenterViewModel = viewModel()
) {
    val availability by vm.availability.collectAsState()
    val granted by vm.grantedTypes.collectAsState()
    val logs by vm.recentLogs.collectAsState()
    val sources by vm.sources.collectAsState()
    val syncing by vm.syncing.collectAsState()

    val permissionLauncher = rememberLauncherForActivityResult(contract = vm.repoRequestContract()) { vm.refresh() }
    LaunchedEffect(Unit) { vm.refresh() }

    Column(Modifier.fillMaxSize().background(PageBackground)) {
        PageTopBar(title = "健康数据中心", onBack = onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            SectionCard {
                Text("连接状态", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Spacer(Modifier.height(6.dp))
                Text(vm.statusText, fontSize = 13.sp, color = QingJiGreenDark)
                Spacer(Modifier.height(10.dp))
                PrimaryButton(
                    text = if (syncing) "同步中…" else "立即同步",
                    enabled = availability == HealthConnectAvailability.AVAILABLE && !syncing,
                    onClick = { vm.syncNow() }
                )
            }
            Spacer(Modifier.height(12.dp))
            SectionCard {
                Text("数据来源", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Spacer(Modifier.height(6.dp))
                if (sources.isEmpty()) {
                    Text("尚未读取到外部来源。只有真实授权并同步后才显示。", fontSize = 12.sp, color = TextSecondary)
                } else sources.forEach {
                    Text(it, fontSize = 12.sp, color = TextPrimary)
                }
            }
            Spacer(Modifier.height(12.dp))
            SectionCard {
                Text("数据类型与授权", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Spacer(Modifier.height(6.dp))
                vm.dataTypes.forEach { type ->
                    val isGranted = type in granted
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Text(type, fontSize = 12.sp, color = TextPrimary, modifier = Modifier.weight(1f))
                        Text(if (isGranted) "已授权" else "未授权", fontSize = 12.sp, color = TextSecondary)
                    }
                }
                Spacer(Modifier.height(8.dp))
                PrimaryButton(
                    text = "管理授权",
                    enabled = availability == HealthConnectAvailability.AVAILABLE,
                    onClick = {
                        val types = vm.dataTypes.filterNot { it in granted }
                        val permissions = types.flatMap { vm.permissionsFor(it, true) }.toSet()
                        if (permissions.isNotEmpty()) permissionLauncher.launch(permissions)
                    }
                )
            }
            Spacer(Modifier.height(12.dp))
            SectionCard {
                Text("同步历史", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Spacer(Modifier.height(6.dp))
                if (logs.isEmpty()) Text("暂无同步记录", fontSize = 12.sp, color = TextSecondary)
                else logs.take(10).forEach { log ->
                    Text("${log.recordType} · 读取 ${log.readCount} · 失败 ${log.failedCount}", fontSize = 11.sp, color = TextSecondary)
                    if (log.error.isNotBlank()) Text(log.error, fontSize = 11.sp, color = TextSecondary)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
