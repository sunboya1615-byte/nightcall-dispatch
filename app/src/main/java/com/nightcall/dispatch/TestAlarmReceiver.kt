package com.nightcall.dispatch

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock

/**
 * "N초 후 시험" — 앱 안 타이머는 화면이 꺼지면(CPU 절전) 멈추므로
 * 문자 수신처럼 폰을 깨우는 시스템 알람으로 실행한다.
 */
class TestAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Prefs(context).log("시험 알람 도착 → 출동 실행 (${DispatchLauncher.deviceState(context)})")
        DispatchLauncher.launch(context, intent.getStringExtra("url") ?: MainActivity.TEST_URL, test = true)
    }

    companion object {
        fun schedule(ctx: Context, delaySec: Int, url: String = MainActivity.TEST_URL): Boolean {
            val am = ctx.getSystemService(AlarmManager::class.java)
            val pi = PendingIntent.getBroadcast(
                ctx, 7, Intent(ctx, TestAlarmReceiver::class.java).putExtra("url", url),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val at = SystemClock.elapsedRealtime() + delaySec * 1000L
            val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
            return exact
        }
    }
}
