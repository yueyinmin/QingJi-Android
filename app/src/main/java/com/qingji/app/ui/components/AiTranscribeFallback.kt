package com.qingji.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.pressable
import androidx.compose.ui.draw.clip
import com.qingji.app.ui.theme.TextSecondary

/**
 * 语音默认只用 AI 转写（2026-12-29 mulin 定：系统语音完全没办法用）。
 * 点语音先查配置闸门：没 API Key 或服务商无转写接口时不录音、不白等，
 * 直接明示下一步；可转写才录音。耗额度提示可选择以后不再提示。
 */
enum class VoiceTranscribeGate {
    READY,
    NO_API_KEY,
    AI_DISABLED,
    NO_TRANSCRIPTION_ROUTE
}

object AiTranscribeFallbackRules {

    fun gate(
        hasConfig: Boolean,
        enabled: Boolean,
        hasApiKey: Boolean,
        speechRoute: com.qingji.app.data.local.entity.SpeechRoute?
    ): VoiceTranscribeGate = when {
        !hasConfig || !hasApiKey -> VoiceTranscribeGate.NO_API_KEY
        !enabled -> VoiceTranscribeGate.AI_DISABLED
        speechRoute == null ||
            speechRoute == com.qingji.app.data.local.entity.SpeechRoute.NONE ->
            VoiceTranscribeGate.NO_TRANSCRIPTION_ROUTE
        else -> VoiceTranscribeGate.READY
    }

    /** 兼容旧调用：现在默认 AI 转写，不再看系统语音是否可用。 */
    fun shouldAutoTranscribe(systemAvailable: Boolean, allServicesFailed: Boolean): Boolean = true

    fun shouldAutoTranscribe(
        systemAvailable: Boolean,
        allServicesFailed: Boolean,
        speechRoute: com.qingji.app.data.local.entity.SpeechRoute?
    ): Boolean = speechRoute != null &&
        speechRoute != com.qingji.app.data.local.entity.SpeechRoute.NONE

    /** 提示行只在用户没选过「以后不再提示」时出现。 */
    fun shouldShowHint(hintDismissedForever: Boolean): Boolean = !hintDismissedForever

    fun gateMessageKey(gate: VoiceTranscribeGate): String = when (gate) {
        VoiceTranscribeGate.NO_API_KEY ->
            "还没有 API Key，语音用不了。去 设置 → AI 服务配置 填一个 API Key，或直接手动输入"
        VoiceTranscribeGate.AI_DISABLED ->
            "AI 功能已关闭，语音用不了。去 设置 → AI 服务配置 打开开关，或直接手动输入"
        VoiceTranscribeGate.NO_TRANSCRIPTION_ROUTE ->
            "当前 AI 服务商没有语音转写接口。请直接手动输入，或去 设置 → AI 服务配置 换一个支持转写的服务商"
        VoiceTranscribeGate.READY -> ""
    }
}

/**
 * 自动切换时的独立弹窗（2026-12-20 mulin 定）：不再是输入框上方一行小字。
 * 「确定」只关这一次，下次自动切换还提示；「不再提示」落本机设置，
 * 之后自动切换直接录音不弹窗。弹窗不拦录音，关掉后照常说话。
 */
@Composable
fun AiTranscribeFallbackDialog(
    onConfirm: () -> Unit,
    onDismissForever: () -> Unit
) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onConfirm,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
        containerColor = com.qingji.app.ui.theme.SurfaceDialog,
        title = {
            Text(
                text = s("语音使用 AI 转写"),
                fontSize = 18.sp,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                color = com.qingji.app.ui.theme.TextPrimary
            )
        },
        text = {
            Text(
                text = s("语音默认使用 AI 转写，会消耗 AI 调用额度"),
                fontSize = 14.sp,
                color = TextSecondary
            )
        },
        confirmButton = {
            Box(
                modifier = Modifier
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(999.dp))
                    .background(com.qingji.app.ui.theme.QingJiGreen)
                    .pressable { onConfirm() }
                    .padding(horizontal = 22.dp, vertical = 9.dp),
                contentAlignment = androidx.compose.ui.Alignment.Center
            ) {
                Text(
                    text = s("确定"),
                    fontSize = 14.sp,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                    color = com.qingji.app.ui.theme.TextOnPrimary
                )
            }
        },
        dismissButton = {
            Box(
                modifier = Modifier
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(999.dp))
                    .pressable { onDismissForever() }
                    .padding(horizontal = 16.dp, vertical = 9.dp),
                contentAlignment = androidx.compose.ui.Alignment.Center
            ) {
                Text(text = s("不再提示"), fontSize = 14.sp, color = TextSecondary)
            }
        }
    )
}
