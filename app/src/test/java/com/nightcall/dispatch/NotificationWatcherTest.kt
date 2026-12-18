package com.nightcall.dispatch

import android.app.Application
import android.app.Notification
import android.app.Person
import android.os.Process
import android.service.notification.StatusBarNotification
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** RCS(채팅+) 출동 문자: 삼성 메시지 알림에서 감지 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class NotificationWatcherTest {
    private lateinit var app: Application

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("nightcall", 0).edit().clear().commit()
        Notifier.ensureChannels(app)
    }

    private fun sbn(pkg: String, n: Notification) =
        StatusBarNotification(pkg, pkg, 1, "t", 0, 0, 0, n, Process.myUserHandle(), System.currentTimeMillis())

    /** 스크린샷과 같은 상황: 연락처 '정연수'가 채팅+로 보낸 출동 요청 */
    private fun samsungChat(text: String): Notification {
        val me = Person.Builder().setName("나").build()
        val friend = Person.Builder().setName("정연수").build()
        return Notification.Builder(app, Notifier.CH_RESULT).setSmallIcon(android.R.drawable.ic_dialog_info)
            .setStyle(Notification.MessagingStyle(me).addMessage(text, System.currentTimeMillis(), friend))
            .setContentTitle("정연수").setContentText(text).build()
    }

    @Test fun `채팅+ 출동 요청 알림 → 출동 화면 실행`() {
        val svc = Robolectric.setupService(NotificationWatcher::class.java)
        svc.onNotificationPosted(sbn("com.samsung.android.messaging", samsungChat("출동 요청: https://nc.skons.co.kr/r/nV4kfRMctZ")))
        val started = shadowOf(app).nextStartedActivity
        assertEquals(DispatchActivity::class.java.name, started.component?.className)
        assertEquals("https://nc.skons.co.kr/r/nV4kfRMctZ", started.getStringExtra(DispatchActivity.EXTRA_URL))
        assertTrue(Prefs(app).logs().any { it.contains("[알림] 출동 문자 감지") && it.contains("정연수") })
    }

    @Test fun `일반 알림 모양(큰 글씨)도 감지, 같은 링크 두 번은 한 번만`() {
        val svc = Robolectric.setupService(NotificationWatcher::class.java)
        val n = Notification.Builder(app, Notifier.CH_RESULT).setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("02-6123-2188").setContentText("출동 요청: https://nc.skons.co.kr/r/…")
            .setStyle(Notification.BigTextStyle().bigText("출동 요청: https://nc.skons.co.kr/r/Big123")).build()
        svc.onNotificationPosted(sbn("com.samsung.android.messaging", n))
        svc.onNotificationPosted(sbn("com.samsung.android.messaging", n))
        assertEquals("https://nc.skons.co.kr/r/Big123", shadowOf(app).nextStartedActivity.getStringExtra(DispatchActivity.EXTRA_URL))
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test fun `SMS 로도 오고 알림으로도 와도 한 번만 실행`() {
        DispatchLauncher.handleMessage(app, "0261232188", "출동 요청: https://nc.skons.co.kr/r/Same1", "SMS")
        shadowOf(app).nextStartedActivity
        Robolectric.setupService(NotificationWatcher::class.java)
            .onNotificationPosted(sbn("com.samsung.android.messaging", samsungChat("출동 요청: https://nc.skons.co.kr/r/Same1")))
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test fun `문자앱이 아닌 앱 알림은 무시`() {
        Robolectric.setupService(NotificationWatcher::class.java)
            .onNotificationPosted(sbn("com.kakao.talk", samsungChat("출동 요청: https://nc.skons.co.kr/r/Kakao")))
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test fun `관련 없는 문자 알림은 무시`() {
        Robolectric.setupService(NotificationWatcher::class.java)
            .onNotificationPosted(sbn("com.samsung.android.messaging", samsungChat("오늘 저녁 뭐 먹어?")))
        assertNull(shadowOf(app).nextStartedActivity)
    }
}
