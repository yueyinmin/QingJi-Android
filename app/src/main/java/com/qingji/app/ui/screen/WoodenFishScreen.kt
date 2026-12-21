package com.qingji.app.ui.screen

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 电子木鱼（v1.5.5，工具页入口）：黑底白剪影版，mulin 2026-12-20 定版。
 * 敲一下功德加一：今日/总计数存本机 DataStore（不进备份），
 * 闷声音三模态合成（空心木腔共鸣 295/758/1369Hz，每敲微随机），
 * 轻震动走系统触感反馈，不新增 VIBRATE 权限。
 */
private val Context.woodenFishDataStore: DataStore<Preferences> by
    preferencesDataStore(name = "qingji_wooden_fish")

private data class WoodenFishState(
    val total: Long = 0,
    val today: Long = 0,
    val sound: Boolean = true
)

private val KEY_TOTAL = longPreferencesKey("total")
private val KEY_TODAY = longPreferencesKey("today")
private val KEY_DATE = stringPreferencesKey("date")
private val KEY_SOUND = booleanPreferencesKey("sound")

@Composable
fun WoodenFishScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val todayStr = remember { LocalDate.now().toString() }
    val state by remember(context) {
        context.woodenFishDataStore.data
            .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
            .map { prefs ->
                WoodenFishState(
                    total = prefs[KEY_TOTAL] ?: 0L,
                    today = if (prefs[KEY_DATE] == todayStr) prefs[KEY_TODAY] ?: 0L else 0L,
                    sound = prefs[KEY_SOUND] ?: true
                )
            }
    }.collectAsState(initial = WoodenFishState())

    var hitCount by remember { mutableLongStateOf(0L) }
    val plusIds = remember { mutableStateListOf<Long>() }
    var showReset by remember { mutableStateOf(false) }
    val wobble = remember { Animatable(1f) }
    LaunchedEffect(hitCount) {
        if (hitCount == 0L) return@LaunchedEffect
        wobble.snapTo(0.965f)
        wobble.animateTo(1.012f, tween(110))
        wobble.animateTo(1f, tween(110))
    }

    fun hit() {
        hitCount++
        val id = hitCount
        plusIds.add(id)
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        if (state.sound) scope.launch { playKnock() }
        scope.launch {
            context.woodenFishDataStore.edit { prefs ->
                val today = if (prefs[KEY_DATE] == todayStr) prefs[KEY_TODAY] ?: 0L else 0L
                prefs[KEY_DATE] = todayStr
                prefs[KEY_TODAY] = today + 1
                prefs[KEY_TOTAL] = (prefs[KEY_TOTAL] ?: 0L) + 1
            }
            delay(950)
            plusIds.remove(id)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .statusBarsPadding()
            .padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = Color.White
                )
            }
        }
        Spacer(Modifier.height(48.dp))
        Text(
            "今日功德：${state.today}",
            color = Color.White,
            fontSize = 38.sp,
            fontWeight = FontWeight.Normal
        )
        Spacer(Modifier.height(10.dp))
        Text("总功德：${state.total}", color = Color(0xFFA8A8A8), fontSize = 19.sp)

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth(0.8f)
                    .aspectRatio(360f / 250f)
                    .graphicsLayer {
                        scaleX = wobble.value
                        scaleY = wobble.value
                    }
                    .semantics {
                        role = Role.Button
                        contentDescription = "敲木鱼，功德加一"
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { hit() }
            ) {
                val sx = size.width / 360f
                val sy = size.height / 250f
                fun p(x: Float, y: Float) = Offset(x * sx, y * sy)
                // 白色侧面剪影（自画路径，同定版 HTML）：左小鱼头凸起、
                // 右圆浑鱼身，一条斜开口缝左端圆点收尾、右端切出鱼身。
                val fish = Path().apply {
                    moveTo(52f * sx, 132f * sy)
                    cubicTo(66f * sx, 124f * sy, 78f * sx, 114f * sy, 90f * sx, 96f * sy)
                    cubicTo(114f * sx, 52f * sy, 160f * sx, 26f * sy, 214f * sx, 23f * sy)
                    cubicTo(272f * sx, 20f * sy, 324f * sx, 56f * sy, 338f * sx, 104f * sy)
                    cubicTo(346f * sx, 138f * sy, 338f * sx, 176f * sy, 310f * sx, 200f * sy)
                    cubicTo(276f * sx, 228f * sy, 212f * sx, 232f * sy, 158f * sx, 219f * sy)
                    cubicTo(120f * sx, 210f * sy, 94f * sx, 197f * sy, 76f * sx, 189f * sy)
                    cubicTo(60f * sx, 183f * sy, 42f * sx, 188f * sy, 37f * sx, 177f * sy)
                    cubicTo(33f * sx, 168f * sy, 38f * sx, 160f * sy, 47f * sx, 156f * sy)
                    cubicTo(34f * sx, 150f * sy, 33f * sx, 137f * sy, 45f * sx, 134f * sy)
                    cubicTo(47f * sx, 133f * sy, 50f * sx, 133f * sy, 52f * sx, 132f * sy)
                    close()
                }
                drawPath(fish, Color.White)
                drawLine(
                    color = Color.Black,
                    start = p(148f, 150f),
                    end = p(344f, 104f),
                    strokeWidth = 9f * sx,
                    cap = StrokeCap.Round
                )
                drawCircle(color = Color.Black, radius = 16f * sx, center = p(146f, 151f))
            }
            plusIds.forEach { id ->
                key(id) { PlusOne() }
            }
        }

        Text(
            "敲电子木鱼，修赛博功德，拜机械佛祖",
            color = Color.White,
            fontSize = 16.sp
        )
        Row(
            modifier = Modifier.padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            TextButton(onClick = {
                scope.launch {
                    context.woodenFishDataStore.edit { it[KEY_SOUND] = !state.sound }
                }
            }) {
                Text(if (state.sound) "声音：开" else "声音：关", color = Color(0xFF888888))
            }
            TextButton(onClick = { showReset = true }) {
                Text("清零", color = Color(0xFF888888))
            }
        }
    }

    if (showReset) {
        AlertDialog(
            containerColor = com.qingji.app.ui.theme.SurfaceDialog,
            onDismissRequest = { showReset = false },
            title = { Text("功德清零？") },
            confirmButton = {
                TextButton(onClick = {
                    showReset = false
                    scope.launch {
                        context.woodenFishDataStore.edit { prefs ->
                            prefs[KEY_TOTAL] = 0L
                            prefs[KEY_TODAY] = 0L
                            prefs[KEY_DATE] = todayStr
                        }
                    }
                }) { Text("清零") }
            },
            dismissButton = {
                TextButton(onClick = { showReset = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun PlusOne() {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(900)) }
    val t = progress.value
    Text(
        "功德 +1",
        color = Color.White.copy(alpha = if (t < 0.18f) t / 0.18f else 1f - (t - 0.18f) / 0.82f),
        fontSize = 24.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.offset(y = (10 - 74 * t).dp)
    )
}

/**
 * 闷木鱼声合成：空心木腔多模态共振，主频 295Hz、泛音 2.57/4.64 倍，
 * 高频模态衰减远快于基音；频率基本固定（起音 30ms 微沉，不做鼓式滑音），
 * 每敲频率 ±1.5%、力度 ±8% 随机，没有两声完全一样。
 */
private suspend fun playKnock() = withContext(Dispatchers.Default) {
    runCatching {
        val sampleRate = 44100
        val durationSec = 0.35
        val count = (sampleRate * durationSec).toInt()
        val detune = 1.0 + (Random.nextDouble() * 2 - 1) * 0.015
        val force = 1.0 + (Random.nextDouble() * 2 - 1) * 0.08
        val modes = listOf(
            Triple(295.0, 0.55, 0.30),
            Triple(758.0, 0.16, 0.12),
            Triple(1369.0, 0.05, 0.05)
        )
        val pcm = ShortArray(count)
        var lowpassState = 0.0
        val alpha = 0.42 // 一阶低通约 1800Hz 量级，压掉高频泛音
        for (i in 0 until count) {
            val t = i.toDouble() / sampleRate
            var sample = 0.0
            modes.forEachIndexed { index, (freq, gain, decay) ->
                val f = if (index == 0 && t < 0.03) {
                    (306.0 + (freq - 306.0) * (t / 0.03)) * detune
                } else {
                    freq * detune
                }
                sample += gain * force * sin(2 * PI * f * t) * exp(-t / (decay / 3.0))
            }
            // 槌头接触噪声：极短 12ms，只留接触感不出脆哒声
            if (t < 0.012) {
                sample += 0.08 * (Random.nextDouble() * 2 - 1) * (1 - t / 0.012)
            }
            lowpassState += alpha * (sample - lowpassState)
            pcm[i] = (lowpassState * 0.9 * Short.MAX_VALUE)
                .toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(pcm.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        track.write(pcm, 0, pcm.size)
        track.play()
        delay(400)
        track.stop()
        track.release()
    }
}
