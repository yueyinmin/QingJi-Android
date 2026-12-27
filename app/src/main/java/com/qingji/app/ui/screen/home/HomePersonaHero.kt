package com.qingji.app.ui.screen.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.data.prefs.PersonaPrefs
import com.qingji.app.domain.ai.persona.PersonaRegistry
import com.qingji.app.domain.ai.persona.PersonaSnapshot
import com.qingji.app.domain.ai.persona.displayName
import com.qingji.app.ui.i18n.LocalUiLang
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.i18n.sNow
import com.qingji.app.ui.i18n.UiLang
import com.qingji.app.domain.AppClock
import com.qingji.app.domain.ai.persona.PersonaDefinition
import com.qingji.app.ui.screen.aichat.PersonaAvatar
import com.qingji.app.ui.screen.aichat.PersonaHeader
import com.qingji.app.ui.theme.OutlineVariantColor
import com.qingji.app.ui.theme.SurfaceFloating
import com.qingji.app.ui.theme.QingJiChevronDown
import androidx.compose.ui.graphics.graphicsLayer
import com.qingji.app.ui.theme.OnBackgroundTextPrimary
import com.qingji.app.ui.theme.OnBackgroundTextShadow
import com.qingji.app.ui.theme.personaHeaderSharedElement
import com.qingji.app.ui.theme.pressable
import com.qingji.app.ui.viewmodel.HomeUiState
import kotlin.math.roundToInt

/**
 * 差异化 A 版（分支实验，2026-12-21 mulin 定）：平时首页是数据版
 * （周条/三卡/记录），顶部手柄下拉才拉出人格主角层（截图形态：
 * 头像胶囊与 AI 页同一 PersonaHeader + 一句真实数据的话），
 * 上滑/点手柄收起，点主角层进 AI 管家。
 * 一句话只用本地真实记录拼，不调 AI、不编数据；首页不挂口号行。
 */

/**
 * 当前默认人格（含自定义人物），手柄与主角层共用一份解析。
 * 首页人格首帧解析：prefs 未落定（null）时用进程内缓存种子，
 * 缓存也没有才回退默认大肥鱼。纯函数便于回归测试钉住
 * 「转场首帧不换人」。
 */
fun homePersonaFrom(prefs: com.qingji.app.data.prefs.PersonaPrefsState?): PersonaDefinition =
    (prefs ?: PersonaPrefs.lastKnown())?.resolveDefaultPersona()
        ?: PersonaRegistry.default

@Composable
fun rememberHomePersona(): PersonaDefinition {
    val context = LocalContext.current
    // 初值给缓存种子而不是 null：返回首页时本组件重新组合，
    // 若首帧回退默认大肥鱼，共享 morph 中途 DataStore 落定再
    // 跳回所选人格，头像抽动换人（2026-12-25 mulin 录屏）。
    val prefs by remember(context) { PersonaPrefs.observe(context) }
        .collectAsState(initial = PersonaPrefs.lastKnown())
    return homePersonaFrom(prefs)
}

/** 人格层展开高度（dp）：PersonaHeader + 一句话，HomeScreen 跟手换算共用。 */
const val HOME_PERSONA_LAYER_HEIGHT_DP = 168

/**
 * 大字档头像等比变大、一句话与胶囊也变高，人格层同步长高：
 * 大字约 194dp、特大约 219dp，头像增量和两行一句话都放得下，
 * 不被下方同步提示/周条盖住。增量封顶到特大档 130%。
 */
fun homePersonaLayerHeightDp(fontScale: Float): Float =
    HOME_PERSONA_LAYER_HEIGHT_DP +
        ((fontScale - 1f).coerceIn(0f, 0.3f) * 170f)

/** 下拉跟手进度：deltaPx 向下为正，夹在 0..1，带一点阻尼感由调用方乘系数。 */
fun personaPullFraction(current: Float, deltaPx: Float, layerPx: Float): Float =
    if (layerPx <= 0f) current else (current + deltaPx / layerPx).coerceIn(0f, 1f)

/** 松手落点：速度优先，其次过半展开；已展开时上滑过半收起。 */
fun personaPullSettleExpanded(fraction: Float, velocityY: Float): Boolean = when {
    velocityY > 600f -> true
    velocityY < -600f -> false
    else -> fraction >= 0.45f
}

/**
 * 二段下拉同步的武装门（2026-12-27 mulin：下拉一次只出头像，
 * 再下拉才同步）。同一次长下拉里头像层拉满后，剩余位移不能
 * 直接累积同步进度，否则松手就误同步。武装只发生在一次手势
 * 结束（松手/点手柄展开）且头像层已完全展开之后；收起即解除。
 */
fun healthPullArmedAfterGesture(personaFraction: Float): Boolean =
    personaFraction >= 0.99f

/** 只有已武装（头像先单独展开过一次）才累积二段同步进度。 */
fun shouldAccumulateHealthPull(armed: Boolean, personaFraction: Float, enabled: Boolean): Boolean =
    armed && enabled && personaFraction >= 0.99f

/** 手柄胶囊随展开进度消失：进度过七成先淡完，不和大头像胶囊重名叠影。 */
fun personaHandleAlpha(fraction: Float): Float =
    (1f - fraction.coerceIn(0f, 1f) * 1.4f).coerceIn(0f, 1f)

/**
 * 顶部可读性蒙版高度（dp）：收起时盖住日期/周条，展开时随人格层
 * 同步长高，羽化段始终落在周条下方的卡片区，不横切人格层。
 */
fun personaScrimHeightDp(fraction: Float, fontScale: Float = 1f): Float =
    340f + homePersonaLayerHeightDp(fontScale) * fraction.coerceIn(0f, 1f)

/**
 * 蒙版羽化曲线：相对强度（乘采样给的 alpha）随纵向位置的停靠点。
 * 顶部日期/一句话/周条区保持接近原强度保 WCAG 对比度，
 * 下段平滑降到 0 融进壁纸，不再是纯黑/纯白矩形硬边
 * （2026-12-21 mulin：人格层后面黑色遮罩与壁纸割裂）。
 */
val PERSONA_SCRIM_STOPS: List<Pair<Float, Float>> = listOf(
    0f to 1f,
    0.68f to 0.92f,
    0.86f to 0.5f,
    1f to 0f
)

/**
 * 顶部手柄：小头像 + 名字胶囊，平时只占顶部一行做发现性提示。
 * 点按切换展开/收起，竖向拖动跟手拉人格层（HomeScreen 持有进度）。
 * 展开进度驱动胶囊上移、淡出、缩小并收高（2026-12-21 mulin：下拉后
 * 上面胶囊应消失），收起反向长回来；展开过半不再可点，避免点到隐形钮。
 */
@Composable
fun HomePersonaPullHandle(
    expanded: Boolean,
    onToggle: () -> Unit,
    onDrag: (Float) -> Unit,
    onDragEnd: (Float) -> Unit,
    modifier: Modifier = Modifier,
    fraction: Float = if (expanded) 1f else 0f
) {
    val persona = rememberHomePersona()
    val f = fraction.coerceIn(0f, 1f)
    Row(
        modifier = modifier
            .height((44f * (1f - f)).dp)
            .graphicsLayer {
                alpha = personaHandleAlpha(f)
                translationY = -36.dp.toPx() * f
                val s = 1f - 0.18f * f
                scaleX = s
                scaleY = s
            }
            .clip(RoundedCornerShape(999.dp))
            .background(SurfaceFloating)
            .border(1.dp, OutlineVariantColor, RoundedCornerShape(999.dp))
            .pointerInput(expanded) {
                detectVerticalDragGestures(
                    onDragEnd = { onDragEnd(0f) },
                    onDragCancel = { onDragEnd(0f) }
                ) { change, dragAmount ->
                    change.consume()
                    onDrag(dragAmount)
                }
            }
            .pressable(enabled = f < 0.5f, cornerRadius = 999.dp) { onToggle() }
            .semantics {
                contentDescription = if (f >= 0.5f) "" else sNow("下拉找管家")
            }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PersonaAvatar(
            imageKey = persona.imageKey,
            imagePath = persona.imagePath,
            modifier = Modifier.size(26.dp).clip(CircleShape)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = persona.displayName(LocalUiLang.current),
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = OnBackgroundTextPrimary,
            maxLines = 1
        )
        Spacer(Modifier.width(2.dp))
        QingJiChevronDown(
            tint = OnBackgroundTextPrimary,
            modifier = Modifier.size(14.dp)
                .graphicsLayer { rotationZ = if (expanded) 180f else 0f }
        )
    }
}
@Composable
fun HomePersonaHero(
    state: HomeUiState,
    isToday: Boolean,
    onOpenAiChat: () -> Unit,
    modifier: Modifier = Modifier
) {
    val persona = rememberHomePersona()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .pressable(cornerRadius = 24.dp, scaleOnPress = false) { onOpenAiChat() }
            .padding(vertical = 0.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 与 AI 页完全同一组件：标准档 92dp、大字档等比放大头像居中，
        // 白胶囊压下半部只显姓名，
        // 不再自绘 84dp 头像 + 绿胶囊在下方（2026-12-21 mulin 截图要求一致）。
        PersonaHeader(
            persona = PersonaSnapshot(
                personaId = persona.id,
                name = persona.displayName(LocalUiLang.current),
                label = persona.label,
                imageKey = persona.imageKey,
                imagePath = persona.imagePath
            ),
            onClick = onOpenAiChat,
            // 与 AI 页同一 key：点头像进 AI 页时头像胶囊 morph 过去，不再硬切
            modifier = Modifier.personaHeaderSharedElement()
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = s(homePersonaLine(state, isToday)),
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = OnBackgroundTextPrimary,
            style = androidx.compose.ui.text.TextStyle(
                shadow = androidx.compose.ui.graphics.Shadow(
                    color = OnBackgroundTextShadow,
                    offset = androidx.compose.ui.geometry.Offset(0f, 1f),
                    blurRadius = 8f
                )
            ),
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
    }
}

/**
 * 管家一句话：时段问候（仅今天）+ 只报真实记录，没记就直说没记，不编。
 * 问候原在首页顶部「Hi,晚上好~」常驻，2026-12-26 mulin 嫌怪，
 * 改由下拉人格层承接，平时首页保持干净数据页。
 */
fun homePersonaLine(
    state: HomeUiState,
    isToday: Boolean,
    hour: Int = AppClock.now().hour
): String {
    val day = if (isToday) sNow("今天") else sNow("这天")
    val greeting = if (isToday) {
        sNow(homeGreetingKey(hour)) + if (UiLang.current == "en") ", " else "，"
    } else ""
    return greeting + when {
        state.logs.isEmpty() && state.waterMl <= 0 ->
            if (isToday) sNow("还没吃呢，今天想吃点啥？") else sNow("这天还没有记录")
        state.logs.isEmpty() ->
            day + sNow(" 还没记吃的，水喝了 ") + "${state.waterMl}ml"
        else ->
            day + sNow(" 已记 ") + state.logs.size + sNow(" 条 · 吃了 ") +
                state.totalKcal.roundToInt() + sNow(" 千卡 · 水 ") + "${state.waterMl}ml"
    }
}
