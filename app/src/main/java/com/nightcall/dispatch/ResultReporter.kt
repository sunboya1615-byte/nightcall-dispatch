package com.nightcall.dispatch

import android.content.Context
import android.os.VibrationEffect
import android.os.Vibrator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 출동 결과 공통 처리: 기록 + 알림 + 마지막 결과 + 알람/진동 + 야간모드 복귀 */
object ResultReporter {
    /** @return 화면에 보여줄 한 줄 */
    fun report(ctx: Context, ok: Boolean, msg: String, snippet: String?, test: Boolean, elapsedMs: Long, via: String): String {
        val app = ctx.applicationContext
        val prefs = Prefs(app)
        val secs = "%.1f".format(elapsedMs / 1000.0)
        val head = (if (test) "[테스트] " else "") + (if (ok) "✅ " else "⚠️ ") + msg
        prefs.log("$head [$via] (${secs}초) | 페이지: ${snippet?.take(200) ?: "-"}")
        Notifier.result(app, head, "소요 ${secs}초 · $via\n${snippet?.take(300) ?: ""}")
        prefs.lastResult = "$head\n${SimpleDateFormat("MM/dd HH:mm", Locale.KOREA).format(Date())} · ${secs}초 · $via"
        if (AlarmPlayer.shouldRing(prefs.alarmMode, ok)) {
            prefs.log("알람 울림 (${listOf("안 울림", "성공 시", "항상")[prefs.alarmMode.coerceIn(0, 2)]})")
            AlarmPlayer.start(app)
        } else try {
            app.getSystemService(Vibrator::class.java)
                .vibrate(VibrationEffect.createWaveform(if (ok) longArrayOf(0, 300, 150, 300) else longArrayOf(0, 900), -1))
        } catch (_: Exception) {}
        NightModeActivity.returnLater(app)
        return "$head (${secs}초)"
    }
}
