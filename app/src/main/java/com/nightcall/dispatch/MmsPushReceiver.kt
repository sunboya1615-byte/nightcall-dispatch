package com.nightcall.dispatch

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * MMS 도착 알림(WAP Push). 이 시점엔 아직 내용이 다운로드 전이라서
 * 기본 문자앱이 내려받아 저장할 때까지 잠깐 동안 MMS 저장소를 반복 확인한다.
 */
class MmsPushReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val app = context.applicationContext
        Thread {
            try {
                val start = System.currentTimeMillis()
                while (System.currentTimeMillis() - start < 8_500) {
                    Thread.sleep(700)
                    if (MessageScanner.scanRecent(app, "MMS(푸시)") > 0) break
                }
            } catch (e: Exception) {
                Prefs(app).log("MMS 확인 오류: ${e.message}")
            } finally {
                pending.finish()
            }
        }.start()
        // 다운로드가 오래 걸리는 경우는 상주 서비스(MonitorService)의 감시가 이어서 처리
        MonitorService.startIfEnabled(app)
    }
}
