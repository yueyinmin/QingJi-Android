package com.qingji.app.ui.components

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.ByteArrayOutputStream
import kotlin.math.sqrt

/** PCM16 → WAV 封装（16kHz 单声道，各服务商转写都收）。 */
object WavEncoder {
    fun encode(pcm: ByteArray, sampleRate: Int = 16000): ByteArray {
        val out = ByteArrayOutputStream(44 + pcm.size)
        fun ascii(s: String) = out.write(s.toByteArray(Charsets.US_ASCII))
        fun intLE(v: Int) { for (i in 0..3) out.write((v shr (8 * i)) and 0xFF) }
        fun shortLE(v: Int) { for (i in 0..1) out.write((v shr (8 * i)) and 0xFF) }
        ascii("RIFF"); intLE(36 + pcm.size); ascii("WAVE")
        ascii("fmt "); intLE(16); shortLE(1); shortLE(1)
        intLE(sampleRate); intLE(sampleRate * 2); shortLE(2); shortLE(16)
        ascii("data"); intLE(pcm.size); out.write(pcm)
        return out.toByteArray()
    }
}

/**
 * 应用内录音（给 AI 服务商转写用）：点开始、再点结束；开口后停顿约 1.8 秒
 * 自动结束，最长 60 秒。录音只在内存里，停录后交给转写，不落盘。
 * 调用前必须已拿到 RECORD_AUDIO 权限。
 */
class ProviderVoiceRecorder(
    private val onAutoStop: (ByteArray) -> Unit,
    private val onError: (String) -> Unit,
    private val onLevel: (Float) -> Unit = {}
) {
    @Volatile private var recording = false
    private var thread: Thread? = null
    private var record: AudioRecord? = null
    private val pcm = ByteArrayOutputStream()

    val isRecording: Boolean get() = recording

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (recording) return true
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) { onError("这台手机录音不可用，可以直接手打"); return false }
        val rec = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf, SAMPLE_RATE)
            )
        } catch (e: Exception) {
            onError("录音启动失败：${e.message ?: "未知错误"}"); return false
        }
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release(); onError("录音启动失败，检查麦克风权限"); return false
        }
        record = rec
        synchronized(pcm) { pcm.reset() }
        recording = true
        try {
            rec.startRecording()
        } catch (e: Exception) {
            recording = false; record = null
            runCatching { rec.release() }
            onError("录音启动失败：${e.message ?: "未知错误"}")
            return false
        }
        thread = Thread { loop(rec) }.apply { isDaemon = true; start() }
        return true
    }

    private fun loop(rec: AudioRecord) {
        val buf = ByteArray(3200) // 100ms
        var heardSpeech = false
        var silenceMs = 0L
        var totalMs = 0L
        while (recording) {
            val n = try { rec.read(buf, 0, buf.size) } catch (_: Exception) { -1 }
            if (n < 0) {
                if (recording) fail(rec)
                return
            }
            if (n == 0) continue
            synchronized(pcm) { pcm.write(buf, 0, n) }
            totalMs += 100
            // RMS 粗判有没有开口：阈值低一点，轻声说话也算。
            var sum = 0.0; var count = 0
            var i = 0
            while (i + 1 < n) {
                val v = (buf[i].toInt() and 0xFF) or (buf[i + 1].toInt() shl 8)
                sum += v.toDouble() * v; count++; i += 2
            }
            val rms = if (count > 0) sqrt(sum / count) else 0.0
            onLevel(VoiceLevelRules.fromPcmRms(rms))
            if (rms > 350) { heardSpeech = true; silenceMs = 0 } else if (heardSpeech) {
                silenceMs += 100
                if (silenceMs >= 1800) { finish(auto = true); return }
            }
            if (totalMs >= 60_000) { finish(auto = true); return }
        }
    }

    private fun fail(rec: AudioRecord) {
        recording = false
        if (record === rec) record = null
        runCatching { rec.stop() }
        runCatching { rec.release() }
        onError("录音中断了，检查麦克风后重试，也可以直接手打")
    }

    /** 手动结束，返回 WAV；没在录返回 null。 */
    fun stop(): ByteArray? {
        if (!recording) return null
        return finish(auto = false)
    }

    private fun finish(auto: Boolean): ByteArray {
        recording = false
        val rec = record; record = null
        runCatching { rec?.stop() }
        runCatching { rec?.release() }
        val wav = synchronized(pcm) { WavEncoder.encode(pcm.toByteArray(), SAMPLE_RATE) }
        if (auto) onAutoStop(wav)
        return wav
    }

    fun destroy() {
        recording = false
        val rec = record; record = null
        runCatching { rec?.stop() }
        runCatching { rec?.release() }
        thread?.interrupt()
    }

    companion object { const val SAMPLE_RATE = 16000 }
}
