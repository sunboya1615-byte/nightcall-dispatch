package com.nightcall.dispatch

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder

/**
 * 상주 감시 서비스: 문자 저장소 변경(ContentObserver)을 감시해서
 * SMS 수신 방송으로 못 잡는 MMS(장문/그림문자) 출동 요청까지 잡는다.
 */
class MonitorService : Service() {
    private lateinit var thread: HandlerThread
    private lateinit var handler: Handler
    private val scanRunnable = Runnable { MessageScanner.scanRecent(this, "감시") }

    private val observer by lazy {
        object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                // 저장 중에 여러번 호출되므로 살짝 모았다가 검사 + MMS 본문 저장 지연 대비 재검사
                handler.removeCallbacks(scanRunnable)
                handler.postDelayed(scanRunnable, 400)
                handler.postDelayed({ MessageScanner.scanRecent(this@MonitorService, "감시") }, 3000)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        thread = HandlerThread("nc-monitor").also { it.start() }
        handler = Handler(thread.looper)
        val n = Notifier.builder(this, Notifier.CH_SERVICE)
            .setContentTitle("출동 문자 감시 중")
            .setContentText("'${Prefs(this).keyword}' 문자가 오면 자동으로 출동 페이지를 엽니다")
            .setContentIntent(Notifier.mainIntent(this))
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(Notifier.ID_SERVICE, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(Notifier.ID_SERVICE, n)
        }
        if (MessageScanner.canRead(this)) {
            contentResolver.registerContentObserver(Uri.parse("content://mms-sms/"), true, observer)
            contentResolver.registerContentObserver(Uri.parse("content://mms/"), true, observer)
            contentResolver.registerContentObserver(Uri.parse("content://sms/"), true, observer)
        }
        Updater.checkInBackgroundIfDue(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        try { contentResolver.unregisterContentObserver(observer) } catch (_: Exception) {}
        thread.quitSafely()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        fun startIfEnabled(ctx: Context) {
            val p = Prefs(ctx)
            if (!p.enabled || !p.serviceEnabled) return
            try {
                ctx.startForegroundService(Intent(ctx, MonitorService::class.java))
            } catch (e: Exception) {
                p.log("감시 서비스 시작 실패: ${e.javaClass.simpleName} ${e.message}")
            }
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, MonitorService::class.java))
        }
    }
}
