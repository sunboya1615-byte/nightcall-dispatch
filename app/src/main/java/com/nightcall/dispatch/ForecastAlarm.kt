package com.nightcall.dispatch

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * ARS 콜 예보 알람: 딩동댕 → "ARS 콜 예보입니다. 곧 출동 문자가 옵니다." 를 [REPEAT]번.
 * 알람 볼륨(USAGE_ALARM)으로 재생 → 무음/진동/방해금지 모드에서도 들림.
 * 한국어 음성(TTS)을 못 쓰는 폰이면 딩동댕만 반복.
 */
object ForecastAlarm {
    const val SPEECH = "ARS 콜 예보입니다. 곧 출동 문자가 옵니다."
    const val REPEAT = 3

    private val ui = Handler(Looper.getMainLooper())
    private var app: Context? = null
    private var player: MediaPlayer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var round = 0
    private var savedVolume = -1
    private var session = 0
    @Volatile var isPlaying = false
        private set

    private val attrs: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    fun start(ctx: Context) {
        stop(ctx)
        val a = ctx.applicationContext
        app = a
        isPlaying = true
        round = 0
        val id = ++session
        val prefs = Prefs(a)
        if (prefs.alarmMaxVolume) {
            try {
                val am = a.getSystemService(AudioManager::class.java)
                savedVolume = am.getStreamVolume(AudioManager.STREAM_ALARM)
                am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
            } catch (_: Exception) { savedVolume = -1 }
        }
        try {
            a.getSystemService(Vibrator::class.java).vibrate(VibrationEffect.createWaveform(longArrayOf(0, 300, 150, 300, 150, 600), -1), attrs)
        } catch (_: Exception) {}
        ttsReady = false
        tts = try {
            TextToSpeech(a) { status ->
                if (id != session) return@TextToSpeech
                val t = tts
                ttsReady = status == TextToSpeech.SUCCESS && t != null && run {
                    t.setAudioAttributes(attrs)
                    val r = t.setLanguage(Locale.KOREAN)
                    r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
                }
                if (!ttsReady) prefs.log("예보 음성(TTS) 사용 불가 → 알림음만 울림")
                t?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) { ui.post { if (id == session) next(id) } }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) { ui.post { if (id == session) next(id) } }
                })
            }
        } catch (e: Exception) { null }
        chime(id) { speak(id) }
        // 안전장치: 무슨 일이 있어도 30초 뒤에는 끝
        ui.postDelayed({ if (id == session) stop(a) }, 30_000)
    }

    /** 딩동댕 한 번 → 끝나면 then */
    private fun chime(id: Int, then: () -> Unit) {
        val a = app ?: return
        try { player?.release() } catch (_: Exception) {}
        player = try {
            MediaPlayer().apply {
                setAudioAttributes(attrs)
                val fd = a.resources.openRawResourceFd(R.raw.forecast_chime)
                setDataSource(fd.fileDescriptor, fd.startOffset, fd.length); fd.close()
                setOnCompletionListener { ui.post { if (id == session) then() } }
                prepare(); start()
            }
        } catch (e: Exception) { ui.postDelayed({ if (id == session) then() }, 1500); null }
    }

    private fun speak(id: Int) {
        val t = tts
        if (ttsReady && t != null) {
            t.speak(SPEECH, TextToSpeech.QUEUE_FLUSH, Bundle(), "forecast$round")
        } else if (t != null && !ttsReady && round == 0) {
            // 음성 엔진 준비가 늦으면 잠깐 기다렸다가 한 번 더
            ui.postDelayed({ if (id == session) { if (ttsReady) speak(id) else next(id) } }, 1200)
        } else next(id)
    }

    private fun next(id: Int) {
        round++
        if (round >= REPEAT) { chime(id) { app?.let { stop(it) } }; return }
        chime(id) { speak(id) }
    }

    fun stop(ctx: Context) {
        session++
        ui.removeCallbacksAndMessages(null)
        try { player?.stop() } catch (_: Exception) {}
        try { player?.release() } catch (_: Exception) {}
        player = null
        try { tts?.stop(); tts?.shutdown() } catch (_: Exception) {}
        tts = null
        if (savedVolume >= 0) try {
            ctx.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, savedVolume, 0)
        } catch (_: Exception) {}
        savedVolume = -1
        if (isPlaying) try { ctx.getSystemService(Vibrator::class.java).cancel() } catch (_: Exception) {}
        isPlaying = false
    }

    /** 예보 알림 지우기 */
    fun clearNotification(ctx: Context) = ctx.getSystemService(NotificationManager::class.java).cancel(Notifier.ID_FORECAST)
}
