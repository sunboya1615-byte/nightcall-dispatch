package com.nightcall.dispatch

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.app.KeyguardManager
import android.os.PowerManager
import android.provider.Settings

object DispatchLauncher {

    /** 문자 하나를 검사해서 조건이 맞으면 출동 페이지 실행. 실행했으면 true */
    fun handleMessage(ctx: Context, sender: String?, body: String?, source: String): Boolean {
        val prefs = Prefs(ctx)
        if (!prefs.enabled) return false
        val url = MessageParser.extractDispatchUrl(body, sender, prefs.rules()) ?: return false
        if (!prefs.markProcessed(url)) return false // 이미 처리한 링크 (SMS/MMS 감시 중복 방지)
        prefs.log("[$source] 출동 문자 감지 (발신 ${sender ?: "?"}) → $url | ${deviceState(ctx)}")
        prefs.lastDispatchAt = System.currentTimeMillis()
        ForecastAlarm.stop(ctx) // 예보 음성이 울리는 중이면 끄고 출동 처리
        launch(ctx, url, test = false)
        return true
    }

    /** 전화가 울리는 중이면 "전화 수신", 통화 중이면 "통화", 아니면 null (권한 필요 없음) */
    fun callState(ctx: Context): String? = try {
        when (ctx.getSystemService(android.media.AudioManager::class.java).mode) {
            android.media.AudioManager.MODE_RINGTONE -> "전화 수신"
            android.media.AudioManager.MODE_IN_CALL, android.media.AudioManager.MODE_IN_COMMUNICATION -> "통화"
            else -> null
        }
    } catch (_: Exception) { null }

    /** 진단용: 화면/잠금/권한 상태 한 줄 */
    fun deviceState(ctx: Context): String {
        val pm = ctx.getSystemService(PowerManager::class.java)
        val km = ctx.getSystemService(KeyguardManager::class.java)
        fun yn(b: Boolean) = if (b) "O" else "X"
        return "화면켜짐${yn(pm.isInteractive)} 잠금${yn(km.isKeyguardLocked)} 절전모드${yn(pm.isDeviceIdleMode)} " +
            "위에표시${yn(Settings.canDrawOverlays(ctx))} 전체화면알림${yn(Notifier.canFullScreen(ctx))} " +
            "배터리예외${yn(pm.isIgnoringBatteryOptimizations(ctx.packageName))} 알림읽기${yn(NotificationWatcher.isEnabled(ctx))} 접근성${yn(BrowserA11yService.isEnabled(ctx))} " +
            "모드:${if (Prefs(ctx).openMode == 1) "브라우저" else "앱"}${if (Prefs(ctx).nightActive) "+야간" else ""}" +
            " 전화:${callState(ctx) ?: "없음"}"
    }

    fun launch(ctx: Context, url: String, test: Boolean) {
        val app = ctx.applicationContext
        val p = Prefs(app)
        if (p.openMode == 1) {
            wake(app)
            val why = BrowserDispatch.unavailableReason(app)
            if (why == null) { BrowserDispatch.start(app, url, test); return }
            p.log("브라우저 모드 사용 불가 ($why) → 앱 화면으로 처리")
        }
        launchInApp(app, url, test)
    }

    private fun wake(app: Context) {
        try {
            val pm = app.getSystemService(PowerManager::class.java)
            @Suppress("DEPRECATION")
            pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE, "nightcall:wake").acquire(15_000)
            pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nightcall:browser").acquire(120_000)
        } catch (_: Exception) {}
    }

    /** 앱 자체 출동 화면 (잠금화면 위에서도 동작) */
    fun launchInApp(ctx: Context, url: String, test: Boolean) {
        val app = ctx.applicationContext
        // 화면 깨우기
        try {
            val pm = app.getSystemService(PowerManager::class.java)
            @Suppress("DEPRECATION")
            val wl = pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE,
                "nightcall:dispatch"
            )
            wl.acquire(15_000)
            // 화면 켜기가 막힌 기기에서도 페이지 로딩 동안 CPU 가 잠들지 않게
            pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nightcall:launch").acquire(30_000)
        } catch (e: Exception) { /* ignore */ }

        val intent = DispatchActivity.intent(app, url, test)

        // 1) 바로 실행 시도 ("다른 앱 위에 표시" 권한이 있으면 백그라운드에서도 열림)
        try {
            app.startActivity(intent)
        } catch (e: Exception) {
            Prefs(app).log("화면 직접 실행 실패: ${e.message}")
        }

        // 2) 전체화면 알림 (화면 꺼짐/잠금 상태에서 확실히 띄우기 + 직접 실행이 막혔을 때 대비)
        val pi = PendingIntent.getActivity(app, 1, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = Notifier.builder(app, Notifier.CH_DISPATCH)
            .setContentTitle(if (test) "[테스트] 출동 페이지 실행" else "출동 요청 감지 — 출동 페이지 여는 중")
            .setContentText(url)
            .setCategory(android.app.Notification.CATEGORY_ALARM)
            .setFullScreenIntent(pi, true)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        app.getSystemService(NotificationManager::class.java).notify(Notifier.ID_DISPATCH, n)
    }
}
