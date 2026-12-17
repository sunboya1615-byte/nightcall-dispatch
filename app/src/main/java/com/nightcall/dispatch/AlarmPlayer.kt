package com.nightcall.dispatch

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator

/**
 * 출동 결과 알람. 일반 알림음은 무음/진동/방해금지 모드에서 안 울리므로
 * '알람' 볼륨 채널(USAGE_ALARM)로 직접 반복 재생 + 진동. 끄기 전까지(또는 설정 시간) 울림.
 */
object AlarmPlayer {
    const val MODE_OFF = 0
    const val MODE_SUCCESS = 1
    const val MODE_ALWAYS = 2

    private var player: MediaPlayer? = null
    private var savedVolume = -1
    private val ui = Handler(Looper.getMainLooper())
    private val stopRunnable = Runnable { stopInternal() }
    var listener: ((Boolean) -> Unit)? = null

    val isRinging: Boolean get() = player != null

    fun shouldRing(mode: Int, ok: Boolean) = when (mode) {
        MODE_ALWAYS -> true
        MODE_SUCCESS -> ok
        else -> false
    }

    fun defaultSound(): Uri =
        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

    fun soundUri(ctx: Context): Uri = Prefs(ctx).alarmSound.takeIf { it.isNotEmpty() }?.let { Uri.parse(it) } ?: defaultSound()

    fun soundName(ctx: Context): String = try {
        RingtoneManager.getRingtone(ctx, soundUri(ctx))?.getTitle(ctx) ?: "기본 알람음"
    } catch (_: Exception) { "기본 알람음" }

    fun start(ctx: Context, durationSec: Int = Prefs(ctx).alarmDurationSec) {
        val app = ctx.applicationContext
        stopInternal()
        val prefs = Prefs(app)
        val am = app.getSystemService(AudioManager::class.java)
        if (prefs.alarmMaxVolume) {
            try {
                savedVolume = am.getStreamVolume(AudioManager.STREAM_ALARM)
                am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
            } catch (_: Exception) { savedVolume = -1 }
        }
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        player = try {
            MediaPlayer().apply {
                setAudioAttributes(attrs)
                try { setDataSource(app, soundUri(app)) } catch (e: Exception) { setDataSource(app, defaultSound()) }
                isLooping = true
                prepare()
                start()
            }
        } catch (e: Exception) {
            prefs.log("알람음 재생 실패: ${e.message}")
            null
        }
        try {
            app.getSystemService(Vibrator::class.java)
                .vibrate(VibrationEffect.createWaveform(longArrayOf(0, 800, 400, 800, 400), 0), attrs)
        } catch (_: Exception) {}
        if (player == null) player = MediaPlayer() // 소리가 실패해도 진동/끄기 버튼은 동작하도록 상태 유지
        showStopNotification(app)
        if (durationSec > 0) ui.postDelayed(stopRunnable, durationSec * 1000L)
        listener?.invoke(true)
    }

    fun stop(ctx: Context) {
        stopInternal()
        ctx.getSystemService(NotificationManager::class.java).cancel(Notifier.ID_ALARM)
    }

    private var appCtx: Context? = null

    private fun stopInternal() {
        ui.removeCallbacks(stopRunnable)
        val p = player ?: return
        player = null
        try { p.stop() } catch (_: Exception) {}
        try { p.release() } catch (_: Exception) {}
        appCtx?.let { c ->
            try { c.getSystemService(Vibrator::class.java).cancel() } catch (_: Exception) {}
            if (savedVolume >= 0) try {
                c.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, savedVolume, 0)
            } catch (_: Exception) {}
            c.getSystemService(NotificationManager::class.java).cancel(Notifier.ID_ALARM)
        }
        savedVolume = -1
        listener?.invoke(false)
    }

    private fun showStopNotification(app: Context) {
        appCtx = app
        val stop = PendingIntent.getBroadcast(
            app, 9, Intent(app, StopAlarmReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = Notifier.builder(app, Notifier.CH_ALARM)
            .setContentTitle("🔔 출동 알람")
            .setContentText("눌러서 알람 끄기")
            .setCategory(android.app.Notification.CATEGORY_ALARM)
            .setOngoing(true)
            .setContentIntent(stop)
            .setDeleteIntent(stop)
            .addAction(android.app.Notification.Action.Builder(null, "알람 끄기", stop).build())
            .build()
        app.getSystemService(NotificationManager::class.java).notify(Notifier.ID_ALARM, n)
    }
}

class StopAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = AlarmPlayer.stop(context)
}
