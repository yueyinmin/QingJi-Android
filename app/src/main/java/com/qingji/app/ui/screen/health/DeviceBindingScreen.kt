package com.qingji.app.ui.screen.health

import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.i18n.s

@Composable
fun DeviceBindingScreen(onBack: () -> Unit, bound: Boolean = true) {
    Column(Modifier.fillMaxSize().background(ScreenBackground)) {
        PageTopBar(title = s("设备绑定"), onBack = onBack)
        Column(Modifier.fillMaxSize().qingJiVerticalScrollWithEdgeFade().padding(16.dp)) {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Icon(
                        Icons.Filled.Favorite, contentDescription = null, tint = QingJiGreenDark,
                        modifier = Modifier.size(36.dp).clip(CircleShape).background(QingJiGreenLight).padding(8.dp)
                    )
                    Spacer(Modifier.padding(horizontal = 10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Health Connect", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                        Text(if (bound) s("已绑定") else s("未绑定"), fontSize = 12.sp, color = TextSecondary)
                    }
                    Switch(
                        checked = bound,
                        onCheckedChange = {},
                        enabled = false,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = CardWhite,
                            checkedTrackColor = QingJiGreenDark,
                            uncheckedTrackColor = QingJiGreenLight
                        )
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            SectionCard {
                Text(s("数据说明"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Spacer(Modifier.height(10.dp))
                InfoLine(s("体重 / 身高"), s("从 Health Connect 读取最新体重和身高，用于 BMI 计算"))
                InfoLine(s("活动消耗"), s("读取活动消耗热量，替代手动设置的活动水平系数"))
                InfoLine(s("步数"), s("读取每日步数（含手表等设备写入 Health Connect 的数据）"))
                Spacer(Modifier.height(12.dp))
                Text(
                    s("绑定后，活动水平将自动调整为「久坐」，自定义活动系数一并清除；运动消耗由 Health Connect 的实际数据提供，避免与活动水平系数重复计算。"),
                    fontSize = 12.sp, color = QingJiGreenDark,
                    modifier = Modifier.background(QingJiGreenLight, androidx.compose.foundation.shape.RoundedCornerShape(10.dp)).padding(10.dp)
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun InfoLine(title: String, desc: String) {
    Row {
        Icon(Icons.Filled.Favorite, contentDescription = null, tint = QingJiGreenDark, modifier = Modifier.size(14.dp))
        Spacer(Modifier.padding(horizontal = 4.dp))
        Column {
            Text(s(title), fontSize = 13.sp, color = TextPrimary)
            Text(desc, fontSize = 12.sp, color = TextSecondary)
        }
    }
    Spacer(Modifier.height(12.dp))
}
