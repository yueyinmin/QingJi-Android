package com.qingji.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.SurfaceDialog
import com.qingji.app.ui.theme.TextOnPrimary
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.Warning
import com.qingji.app.ui.theme.WarningContainer
import com.qingji.app.ui.theme.pressable

/**
 * 使用满 7 天后的一次性 GitHub Star 引导（判定在 GitHubStarPromptRules）。
 * 只负责长相：主按钮直达仓库，稍后 / 不再提醒由 Root 落本机状态。
 * 点遮罩或返回按「稍后提醒」处理，不逼用户当场表态。
 */
@Composable
fun GitHubStarPromptDialog(
    onOpenRepo: () -> Unit,
    onLater: () -> Unit,
    onNever: () -> Unit
) {
    Dialog(onDismissRequest = onLater) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(SurfaceDialog)
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(WarningContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Star,
                    contentDescription = s("给轻记一个 Star"),
                    tint = Warning,
                    modifier = Modifier.size(40.dp)
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = s("已经用轻记一周啦"),
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = s("轻记是免费开源的，没有广告也不卖会员。如果它对你有帮助，去 GitHub 给个 Star，就是对开发者很大的鼓励。"),
                fontSize = 14.sp,
                color = TextSecondary,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(20.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(999.dp))
                    .background(QingJiGreen)
                    .pressable { onOpenRepo() }
                    .padding(vertical = 13.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = s("去 GitHub 给个 Star"),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = TextOnPrimary
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                Text(
                    text = s("稍后提醒"),
                    fontSize = 14.sp,
                    color = TextSecondary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .pressable { onLater() }
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                )
                Text(
                    text = s("不再提醒"),
                    fontSize = 14.sp,
                    color = TextSecondary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .pressable { onNever() }
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }
        }
    }
}
