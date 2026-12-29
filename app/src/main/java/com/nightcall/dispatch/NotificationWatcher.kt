package com.nightcall.dispatch

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * 문자앱 알림으로 출동 문자 감지.
 * RCS(채팅+) 메시지는 SMS 수신 방송/문자 저장소로 안 들어와서 이 방법으로만 잡힌다.
 * 문자앱 알림만 읽고, 내용은 출동 문자 판별에만 씀.
 * + Teams 알림: 관제팀의 'ARS 발송' 글 → ARS 콜 예보 (TeamsForecast)
 */
class NotificationWatcher : NotificationListenerService() {

    override fun onListenerConnected() {
        Prefs(this).log("알림 감지 연결됨 (RCS/채팅+ 문자 대비)")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        if (sbn.packageName == TeamsForecast.TEAMS_PKG) {
            val n = sbn.notification ?: return
            if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
            TeamsForecast.onTeamsNotification(this, n.extras ?: return, sbn.postTime)
            return
        }
        if (sbn.packageName !in MESSAGE_APPS) return
        // 긴(잘리지 않은) 글부터 검사, 하나 실행되면 끝
        val msgs = extract(sbn.notification?.extras ?: return).sortedByDescending { it.second.length }
        for ((sender, body) in msgs) {
            if (DispatchLauncher.handleMessage(this, sender, body, "알림")) break
        }
    }

    companion object {
        val MESSAGE_APPS = setOf(
            "com.samsung.android.messaging",       // 삼성 메시지
            "com.google.android.apps.messaging",   // 구글 메시지
            "com.android.mms",
            "com.android.messaging",
            "com.skt.prod.dialer",                 // T전화
            "com.lge.message",
        )

        /** 알림에서 (보낸사람, 본문) 목록 추출. 대화형(MessagingStyle)이면 마지막 몇 개 메시지 */
        fun extract(ex: Bundle): List<Pair<String?, String>> {
            val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()
            val out = ArrayList<Pair<String?, String>>()
            @Suppress("DEPRECATION")
            val arr = ex.getParcelableArray(Notification.EXTRA_MESSAGES)
            if (arr != null) {
                for (p in arr.takeLast(5)) {
                    val b = p as? Bundle ?: continue
                    val text = b.getCharSequence("text")?.toString() ?: continue
                    val sender = b.getCharSequence("sender")?.toString() ?: title
                    out += sender to text
                }
            }
            val big = ex.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            val text = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            val lines = ex.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.joinToString("\n")
            for (t in listOf(big, text, lines)) if (!t.isNullOrBlank() && out.none { it.second == t }) out += title to t
            return out
        }

        fun isEnabled(ctx: Context): Boolean {
            val flat = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners") ?: return false
            val me = ComponentName(ctx, NotificationWatcher::class.java)
            return flat.split(':').any { it == me.flattenToString() || it == me.flattenToShortString() }
        }
    }
}
