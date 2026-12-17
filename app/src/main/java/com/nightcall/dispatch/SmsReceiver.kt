package com.nightcall.dispatch

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony

/** 일반 문자(SMS/장문 분할 SMS) 수신 */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val msgs = try { Telephony.Sms.Intents.getMessagesFromIntent(intent) } catch (e: Exception) { null } ?: return
        // 분할 수신된 문자를 발신번호별로 합치기
        val bySender = LinkedHashMap<String, StringBuilder>()
        for (m in msgs) {
            val from = m.displayOriginatingAddress ?: m.originatingAddress ?: ""
            bySender.getOrPut(from) { StringBuilder() }.append(m.displayMessageBody ?: m.messageBody ?: "")
        }
        for ((from, body) in bySender) {
            DispatchLauncher.handleMessage(context, from, body.toString(), "SMS")
        }
    }
}
