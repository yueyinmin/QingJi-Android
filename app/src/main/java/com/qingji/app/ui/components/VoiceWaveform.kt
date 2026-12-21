package com.qingji.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.DangerRed
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import kotlin.math.sqrt

/** 输入胶囊 morph 的录音阶段；Idle 时仍是普通输入框。 */
enum class VoiceCapsulePhase { Idle, Opening, Listening, Transcribing }

object VoiceLevelRules {
    /** SpeechRecognizer.onRmsChanged 的 dB 值归一到 0..1（常见约 -2..10）。 */
    fun fromRmsDb(rmsDb: Float): Float = ((rmsDb + 2f) / 12f).coerceIn(0f, 1f)

    /** AudioRecord PCM16 RMS 归一到 0..1；开方压缩让轻声也看得见。 */
    fun fromPcmRms(rms: Double): Float =
        sqrt((rms / 7000.0).coerceIn(0.0, 1.0)).toFloat()

    fun formatElapsed(seconds: Long): String {
        val safe = seconds.coerceAtLeast(0)
        return "%d:%02d".format(safe / 60, safe % 60)
    }
}

/**
 * 第三版「输入胶囊 morph 成录音胶囊」共用内容：状态+计时、真实音量
 * 波形、红色停止键。波形只吃真实电平历史（系统 onRmsChanged /
 * AudioRecord RMS），没收到电平时保持低平，不画假波形。
 */
@Composable
fun VoiceRecordingCapsuleContent(
    phase: VoiceCapsulePhase,
    level: Float,
    elapsedSeconds: Long,
    onStop: () -> Unit,
    modifier: Modifier = Modifier
) {
    val history = remember { mutableStateListOf<Float>().apply { repeat(28) { add(0f) } } }
    LaunchedEffect(level, phase) {
        if (phase == VoiceCapsulePhase.Listening) {
            history.removeAt(0)
            history.add(level.coerceIn(0f, 1f))
        } else if (phase == VoiceCapsulePhase.Idle) {
            for (i in history.indices) history[i] = 0f
        }
    }
    val dotColor by animateColorAsState(
        targetValue = if (phase == VoiceCapsulePhase.Listening) DangerRed else TextSecondary,
        animationSpec = tween(180),
        label = "voice-dot"
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(dotColor))
            Spacer(Modifier.width(7.dp))
            Text(
                text = when (phase) {
                    VoiceCapsulePhase.Opening -> s("正在打开语音识别…")
                    VoiceCapsulePhase.Transcribing -> s("转写中…")
                    else -> s("正在录音")
                },
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = TextPrimary
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = VoiceLevelRules.formatElapsed(elapsedSeconds),
                fontSize = 13.sp,
                color = TextSecondary
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth().height(38.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f).height(38.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                history.forEach { value ->
                    val barHeight by animateDpAsState(
                        targetValue = (6f + 30f * value).dp,
                        animationSpec = tween(90),
                        label = "voice-wave-bar"
                    )
                    Box(
                        Modifier
                            .weight(1f)
                            .height(barHeight)
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                if (phase == VoiceCapsulePhase.Listening) QingJiGreen
                                else TextSecondary.copy(alpha = 0.35f)
                            )
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            if (phase != VoiceCapsulePhase.Transcribing) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(DangerRed)
                        .clickable { onStop() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Stop,
                        contentDescription = s("停止录音"),
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}
