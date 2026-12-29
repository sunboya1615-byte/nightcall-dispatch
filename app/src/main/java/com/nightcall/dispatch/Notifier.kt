package com.nightcall.dispatch

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build

object Notifier {
    const val CH_DISPATCH = "dispatch"
    const val CH_RESULT = "result"
    const val CH_SERVICE = "service"
    const val CH_UPDATE = "update"
    const val CH_ALARM = "alarm_ctl"
    const val CH_FORECAST = "forecast"

    const val ID_SERVICE = 1
    const val ID_DISPATCH = 2
    const val ID_RESULT = 3
    const val ID_UPDATE = 4
    const val ID_ALARM = 6
    const val ID_FORECAST = 7

    fun ensureChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val alarm = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        nm.createNotificationChannel(NotificationChannel(CH_DISPATCH, "출동 요청 실행", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "출동 문자 감지 시 화면을 켜고 출동 페이지를 엽니다"
            enableVibration(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        })
        nm.createNotificationChannel(NotificationChannel(CH_RESULT, "출동 결과", NotificationManager.IMPORTANCE_HIGH).apply {
            enableVibration(true)
            setSound(alarm, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build())
        })
        nm.createNotificationChannel(NotificationChannel(CH_SERVICE, "문자 감시 중", NotificationManager.IMPORTANCE_MIN))
        nm.createNotificationChannel(NotificationChannel(CH_UPDATE, "앱 업데이트", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_FORECAST, "ARS 콜 예보 (Teams)", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null) // 소리는 예보 알람이 직접 냄
        })
        // 알람 소리는 AlarmPlayer 가 직접 재생 → 이 채널은 '끄기' 버튼용 (무음)
        nm.createNotificationChannel(NotificationChannel(CH_ALARM, "출동 알람 끄기", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null); enableVibration(false)
        })
    }

    fun builder(ctx: Context, channel: String): Notification.Builder {
        ensureChannels(ctx)
        return Notification.Builder(ctx, channel).setSmallIcon(android.R.drawable.ic_dialog_info)
    }

    fun mainIntent(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    fun result(ctx: Context, title: String, text: String) {
        val n = builder(ctx, CH_RESULT)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(mainIntent(ctx))
            .setAutoCancel(true)
            .build()
        ctx.getSystemService(NotificationManager::class.java).notify(ID_RESULT, n)
    }

    fun canNotify(ctx: Context): Boolean =
        ctx.getSystemService(NotificationManager::class.java).areNotificationsEnabled()

    fun canFullScreen(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 34 || ctx.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
}
