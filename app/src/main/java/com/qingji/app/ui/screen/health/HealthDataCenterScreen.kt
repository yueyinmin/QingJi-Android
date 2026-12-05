package com.qingji.app.ui.screen.health

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.viewmodel.HealthDataCenterViewModel

@Composable
fun HealthDataCenterScreen(
    onBack: () -> Unit,
    onOpenDeviceBinding: () -> Unit = {},
    vm: HealthDataCenterViewModel = viewModel()
) {
    val availability by vm.availability.collectAsState()
    val syncing by vm.syncing.collectAsState()
    val lastSync by vm.lastSync.collectAsState()
    val message by vm.message.collectAsState()
    val activeKcal by vm.activeKcal.collectAsState()
    val readItems by vm.readItems.collectAsState()
    val writeFlags by vm.writeFlags.collectAsState()
    val importedSessions by vm.importedSessions.collectAsState()

    val permissionLauncher = rememberLauncherForActivityResult(contract = vm.requestContract()) { vm.refresh() }
    LaunchedEffect(Unit) { vm.refresh() }

    Column(Modifier.fillMaxSize().background(PageBackground)) {
        PageTopBar(
            title = "Health Connect",
            onBack = onBack,
            actionText = "管理",
            onAction = { permissionLauncher.launch(vm.allPermissions()) }
        )
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            SectionCard(contentPadding = 14.dp) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, tint = QingJiGreenDark)
                    Spacer(Modifier.padding(horizontal = 6.dp))
                    Text(
                        text = if (lastSync.isBlank()) "尚未同步" else "上次同步 $lastSync",
                        fontSize = 13.sp, color = TextPrimary, modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = if (syncing) "同步中…" else "立即同步",
                        fontSize = 13.sp, color = QingJiGreenDark,
                        modifier = Modifier.clickable(enabled = !syncing) { vm.syncNow() }
                    )
                }
                if (message.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(message, fontSize = 11.sp, color = TextSecondary)
                }
            }
            Spacer(Modifier.height(12.dp))

            SectionCard(contentPadding = 14.dp) {
                Text("今日计入消耗", fontSize = 13.sp, color = TextSecondary)
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(activeKcal.toInt().toString(), fontSize = 34.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                    Spacer(Modifier.padding(horizontal = 4.dp))
                    Text("千卡", fontSize = 13.sp, color = TextSecondary)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "读取活动能量与步数，按项目折算消耗；避免与手工设置的活动水平系数重复计算。",
                    fontSize = 11.sp, color = TextSecondary
                )
            }
            Spacer(Modifier.height(12.dp))

            SectionCard(contentPadding = 14.dp) {
                Text("从健康读到的数据", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Spacer(Modifier.height(8.dp))
                readItems.forEach { item ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(item.label, fontSize = 13.sp, color = TextPrimary, modifier = Modifier.weight(1f))
                        Text(item.status, fontSize = 11.sp, color = if (item.granted) QingJiGreenDark else TextSecondary)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))

            SectionCard(contentPadding = 14.dp) {
                Text("手表等其它来源的运动", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Spacer(Modifier.height(6.dp))
                Text(
                    "手表等其它来源的运动。有数量的运动请到首页记录。本次从运动库导入 $importedSessions 条会话。",
                    fontSize = 11.sp, color = TextSecondary
                )
            }
            Spacer(Modifier.height(12.dp))

            SectionCard(contentPadding = 14.dp) {
                Text("写回健康", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Spacer(Modifier.height(8.dp))
                vm.writeItems.forEach { item ->
                    val enabled = writeFlags[item.key] ?: false
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(item.label, fontSize = 13.sp, color = TextPrimary)
                            Text(item.desc, fontSize = 10.sp, color = TextSecondary)
                        }
                        Switch(
                            checked = enabled,
                            onCheckedChange = { vm.toggleWrite(item.key) },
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
                "数据来自 Apple 健康，轻记不会把它用在了广告。",
                fontSize = 10.sp, color = TextSecondary,
                modifier = Modifier.fillMaxWidth().clickable { onOpenDeviceBinding() }.padding(8.dp)
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}
