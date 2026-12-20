package com.qingji.app.ui.components

import android.content.Context
import android.content.Intent
import android.speech.tts.TextToSpeech
import java.util.Locale

/** 手机原生 TTS（免 Key、系统引擎）：AI 回答朗读与设置试听共用。 */
object NativeTts {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: Triple<String, Int, Int>? = null

    fun speak(context: Context, text: String, ratePct: Int = 100, pitchPct: Int = 100) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val app = context.applicationContext
        if (tts == null) {
            pending = Triple(clean, ratePct, pitchPct)
            tts = TextToSpeech(app) { status ->
                ready = status == TextToSpeech.SUCCESS
                if (ready) {
                    tts?.language = Locale.CHINESE
                    pending?.let { (t, r, p) -> speakNow(t, r, p) }
                    pending = null
                }
            }
        } else if (ready) speakNow(clean, ratePct, pitchPct)
        else pending = Triple(clean, ratePct, pitchPct)
    }

    private fun speakNow(text: String, ratePct: Int, pitchPct: Int) {
        tts?.setSpeechRate(ratePct.coerceIn(50, 200) / 100f)
        tts?.setPitch(pitchPct.coerceIn(50, 200) / 100f)
        tts?.speak(text.take(2000), TextToSpeech.QUEUE_FLUSH, null, "qingji-tts")
    }

    fun stop() { runCatching { tts?.stop() } }

    fun openSystemSettings(context: Context): Boolean = runCatching {
        context.startActivity(
            Intent("com.android.settings.TTS_SETTINGS")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        true
    }.getOrDefault(false)
}
