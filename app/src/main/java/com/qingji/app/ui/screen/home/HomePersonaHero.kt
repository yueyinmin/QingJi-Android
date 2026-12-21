package com.qingji.app.ui.screen.home

import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.data.prefs.PersonaPrefs
import com.qingji.app.domain.ai.persona.PersonaRegistry
import com.qingji.app.domain.ai.persona.PersonaSnapshot
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.screen.aichat.PersonaHeader
import com.qingji.app.ui.theme.OnBackgroundTextPrimary
import com.qingji.app.ui.theme.OnBackgroundTextShadow
import com.qingji.app.ui.theme.pressable
import com.qingji.app.ui.viewmodel.HomeUiState
import kotlin.math.roundToInt

/**
 * 差异化 A 版（分支实验，2026-12-21 首页重排第一版）：人格管家做首页主角。
 * 头像与 AI 页同一 PersonaHeader（大小/位置/胶囊压下半部一致）+ 一句真实数据的话；
 * 日期无底色小字在左上角（HomeScreen 顶部行），
 * 周条保留原形态在主角区下方，连续天数进今日剩余卡。
 * 一句话只用本地真实记录拼，不调 AI、不编数据；点整块进 AI 管家，
 * 所以悬浮快捷默认不再重复放 AI 一颗。首页不挂口号行。
 */
@Composable
fun HomePersonaHero(
    state: HomeUiState,
    isToday: Boolean,
    onOpenAiChat: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val prefs by remember(context) { PersonaPrefs.observe(context) }
        .collectAsState(initial = null)
    val persona = prefs?.let { p ->
        p.customs.firstOrNull { it.id == p.defaultPersonaId }
            ?: PersonaRegistry.byId(p.defaultPersonaId)
    } ?: PersonaRegistry.default

    Column(
        modifier = modifier
            .fillMaxWidth()
            .pressable { onOpenAiChat() }
            .padding(vertical = 0.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 与 AI 页完全同一组件：92dp 头像居中、白胶囊压下半部只显姓名，
        // 不再自绘 84dp 头像 + 绿胶囊在下方（2026-12-21 mulin 截图要求一致）。
        PersonaHeader(
            persona = PersonaSnapshot(
                personaId = persona.id,
                name = persona.name,
                label = persona.label,
                imageKey = persona.imageKey,
                imagePath = persona.imagePath
            ),
            onClick = onOpenAiChat
        )
        Spacer(Modifier.height(2.dp))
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

/** 管家一句话：只报真实记录，没记就直说没记，不编。 */
fun homePersonaLine(state: HomeUiState, isToday: Boolean): String {
    val day = if (isToday) "今天" else "这天"
    return when {
        state.logs.isEmpty() && state.waterMl <= 0 ->
            if (isToday) "还没吃呢，今天想吃点啥？" else "这天还没有记录"
        state.logs.isEmpty() ->
            "$day 还没记吃的，水喝了 ${state.waterMl}ml"
        else ->
            "$day 已记 ${state.logs.size} 条 · 吃了 ${state.totalKcal.roundToInt()} 千卡 · 水 ${state.waterMl}ml"
    }
}
