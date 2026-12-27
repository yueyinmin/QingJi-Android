package com.qingji.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.OutlineVariantColor
import com.qingji.app.ui.theme.SurfaceFloating
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.pressable

/**
 * 小胶囊按钮统一形态（2026-12-22 mulin：回到今天被头像挡、按钮有点丑）。
 * 2026-12-27 mulin：复盘/回到今天等同类胶囊按轻断食胶囊配色——
 * 功能层底色（SurfaceFloating，与居中哈基米人格胶囊同 token：
 * 卡片透明度再低也有 88% 下限，不会透成灰蓝）+ 深灰字
 * （TextSecondary，与轻断食未开始态同 token，不带主题蓝/绿）+
 * 极浅细描边（字色 10%；卡内 flatInCard 保留轻断食 22%）。以前默认
 * 主题深色字，蓝主题下蓝底蓝字、与轻断食并排不是一套。
 * 语义色场景（轻断食三态）可传 backgroundColor/contentColor 覆盖，
 * 形状、描边公式、投影、字重仍同源，不再各写一份。
 *
 * flatInCard = 已经躺在卡片里的胶囊（首页轻断食状态条）：卡面本身就是
 * 底，再叠功能层的投影 + 中性描边 + 近实心底色会像一块灰色遮罩贴纸。
 * 这种场景去掉投影、描边改同色系淡描边，底色由调用方给半透明语义色调，
 * 让卡面/壁纸透出来；悬浮在页面上的胶囊（回到今天/复盘）保持原样。
 */
@Composable
fun QingJiCapsuleButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    backgroundColor: Color = SurfaceFloating,
    contentColor: Color = TextSecondary,
    fontSize: TextUnit = 12.sp,
    flatInCard: Boolean = false
) {
    val shape = RoundedCornerShape(999.dp)
    Row(
        modifier = modifier
            .heightIn(min = 32.dp)
            .then(if (flatInCard) Modifier else Modifier.shadow(elevation = 2.dp, shape = shape))
            .clip(shape)
            .background(backgroundColor)
            // 描边：悬浮胶囊与人格胶囊同 OutlineVariantColor 极浅边；卡内保留字色 22%
            .border(1.dp, if (flatInCard) contentColor.copy(alpha = 0.22f) else OutlineVariantColor, shape)
            .pressable(cornerRadius = 999.dp) { onClick() }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text,
            fontSize = fontSize,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
            maxLines = 1,
            softWrap = false
        )
    }
}


/**
 * 全站次级描边按钮统一形态（2026-12-27 mulin：训练计划/补记等按钮没改）。
 * 根因：各页直用 Material OutlinedButton，默认主题 primary 描边+蓝字+
 * 透明底，蓝主题下就是一圈蓝框，与卡片/胶囊不是一套。此前几批只改了
 * QingJiCapsuleButton 与手写胶囊，漏了 OutlinedButton 与 PageTopBar。
 * 本组件收口全部 OutlinedButton：卡片底 + 深灰字 + 极浅描边；
 * 危险操作在内容里显式传 DangerRed 字色，仍保留红字。
 */
@Composable
fun QingJiOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit
) {
    androidx.compose.material3.OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = RoundedCornerShape(999.dp),
        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
            containerColor = CardWhite,
            contentColor = TextSecondary,
            disabledContainerColor = CardWhite,
            disabledContentColor = TextSecondary.copy(alpha = 0.5f)
        ),
        border = androidx.compose.foundation.BorderStroke(1.dp, OutlineVariantColor),
        content = content
    )
}
