package com.nightcall.dispatch

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Prefs(context).log("부팅/업데이트 감지 → 감시 서비스 시작 (${intent.action?.substringAfterLast('.')})")
        MonitorService.startIfEnabled(context)
    }
}
