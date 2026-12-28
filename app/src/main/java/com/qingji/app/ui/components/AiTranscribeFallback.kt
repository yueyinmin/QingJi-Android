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
 * 无系统语音时自动改 AI 转写的判定与提示行（2026-12-20）。
 *
 * 以前 AI 管家输入框上方、语音记录页大按钮下各飘一行「使用 AI 转写 →」
 * 让用户自己选，位置像浮在页面上。现在入口去掉：点语音先走系统识别，
 * 只有这台手机没有系统语音服务、或已注册的系统服务全部失败时，才自动
 * 改走 AI 转写录音；切换时弹独立弹窗提示会消耗 AI 调用额度，用户点
 * 「不再提示」后（SettingsKeys.AI_TRANSCRIBE_FALLBACK_HINT_DISMISSED）
 * 之后自动切换不再提示。系统语音可用时永远不自动走 AI、不耗额度。
 */
object AiTranscribeFallbackRules {

    /** 系统服务不存在，或全部候选服务都失败，才自动改 AI 转写。 */
    fun shouldAutoTranscribe(systemAvailable: Boolean, allServicesFailed: Boolean): Boolean =
        !systemAvailable || allServicesFailed

    /**
     * 带服务商转写路线的判定：当前服务商无转写接口
     * （SpeechRoute.NONE，如 MiniMax/Kimi）时绝不回退云端——
     * 录了也转不了，直接提示手打/换服务商，不白等。路线未知
     * （没配置）同样不回退，配置问题在转写入口另有提示。
     */
    fun shouldAutoTranscribe(
        systemAvailable: Boolean,
        allServicesFailed: Boolean,
        speechRoute: com.qingji.app.data.local.entity.SpeechRoute?
    ): Boolean = speechRoute != null &&
        speechRoute != com.qingji.app.data.local.entity.SpeechRoute.NONE &&
        shouldAutoTranscribe(systemAvailable, allServicesFailed)

    /** 提示行只在用户没选过「以后不再提示」时出现。 */
    fun shouldShowHint(hintDismissedForever: Boolean): Boolean = !hintDismissedForever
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
                text = s("改用 AI 转写"),
                fontSize = 18.sp,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                color = com.qingji.app.ui.theme.TextPrimary
            )
        },
        text = {
            Text(
                text = s("这台手机没有系统语音，已改用 AI 转写，会消耗 AI 调用额度"),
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
