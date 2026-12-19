package com.qingji.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.TextSecondary

/**
 * 无系统语音时自动改 AI 转写的判定与提示行（2026-12-20）。
 *
 * 以前 AI 管家输入框上方、语音记录页大按钮下各飘一行「使用 AI 转写 →」
 * 让用户自己选，位置像浮在页面上。现在入口去掉：点语音先走系统识别，
 * 只有这台手机没有系统语音服务、或已注册的系统服务全部失败时，才自动
 * 改走 AI 转写录音；切换时提示一句会消耗 AI 调用额度，用户点
 * 「以后不再提示」后（SettingsKeys.AI_TRANSCRIBE_FALLBACK_HINT_DISMISSED）
 * 之后自动切换不再提示。系统语音可用时永远不自动走 AI、不耗额度。
 */
object AiTranscribeFallbackRules {

    /** 系统服务不存在，或全部候选服务都失败，才自动改 AI 转写。 */
    fun shouldAutoTranscribe(systemAvailable: Boolean, allServicesFailed: Boolean): Boolean =
        !systemAvailable || allServicesFailed

    /** 提示行只在用户没选过「以后不再提示」时出现。 */
    fun shouldShowHint(hintDismissedForever: Boolean): Boolean = !hintDismissedForever
}

/** 自动切换时的一行提示：说明已改 AI 转写 + 可点「以后不再提示」。 */
@Composable
fun AiTranscribeFallbackHint(
    onDismissForever: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(modifier = modifier) {
        Text(
            text = s("这台手机没有系统语音，已改用 AI 转写，会消耗 AI 调用额度"),
            fontSize = 11.sp,
            color = TextSecondary,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = s("以后不再提示"),
            fontSize = 11.sp,
            color = QingJiGreenDark,
            modifier = Modifier
                .clickable { onDismissForever() }
                .padding(start = 12.dp)
        )
    }
}
