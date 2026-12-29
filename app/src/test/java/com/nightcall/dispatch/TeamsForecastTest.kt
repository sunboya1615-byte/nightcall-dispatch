package com.nightcall.dispatch

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.Person
import android.os.Process
import android.service.notification.StatusBarNotification
import android.speech.tts.TextToSpeech
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowTextToSpeech
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Teams 방의 'ARS 발송' 글 → ARS 콜 예보 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TeamsForecastTest {
    private lateinit var app: Application
    private val words = listOf("ARS 발송", "ARS Call", "ARS 콜", "ARS 진행")
    private val room = "[지역]테스트팀/관제소통방"

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("nightcall", 0).edit().clear().commit()
        Notifier.ensureChannels(app)
        ShadowTextToSpeech.addLanguageAvailability(Locale.KOREAN)
    }

    @After fun tearDown() { ForecastAlarm.stop(app); ShadowTextToSpeech.reset() }

    /** Teams 그룹 채팅 알림 (MessagingStyle, 대화 제목 = 방 이름) */
    private fun teams(text: String, title: String = room, time: Long = System.currentTimeMillis()): Notification {
        val me = Person.Builder().setName("나").build()
        val sender = Person.Builder().setName("관제팀4").build()
        return Notification.Builder(app, Notifier.CH_RESULT).setSmallIcon(android.R.drawable.ic_dialog_info)
            .setStyle(Notification.MessagingStyle(me).setConversationTitle(title).setGroupConversation(true)
                .addMessage("참고하세요", time - 60_000, sender)
                .addMessage(text, time, sender))
            .build()
    }

    private fun post(n: Notification, pkg: String = TeamsForecast.TEAMS_PKG) {
        val svc = Robolectric.setupService(NotificationWatcher::class.java)
        svc.onNotificationPosted(StatusBarNotification(pkg, pkg, 1, "t", 0, 0, 0, n, Process.myUserHandle(), System.currentTimeMillis()))
    }

    private fun logs() = Prefs(app).logs().joinToString("\n")

    @Test fun realMessagesAreForecasts() {
        assertTrue(TeamsForecast.isForecast("고객문의 1건으로 ARS Call\n발송하도록 하겠습니다.", words))
        assertTrue(TeamsForecast.isForecast("ARS 발송하겠습니다.\n현장 확인 및 민원인 연락 요청 드립니다", words))
        assertTrue(TeamsForecast.isForecast("ars콜 진행하겠습니다", words))
        assertFalse(TeamsForecast.isForecast("현장 40분 소요예정이며 포터블 지참하여 이동하겠습니다.", words))
        assertFalse(TeamsForecast.isForecast("참고하세요", words))
        assertFalse(TeamsForecast.isForecast("ARS 발송 취소합니다", words))
    }

    @Test fun roomFilter() {
        assertTrue(TeamsForecast.roomMatches(listOf(room), "관제소통방"))
        assertTrue(TeamsForecast.roomMatches(listOf("관제팀4", room), "관제 소통방"))
        assertFalse(TeamsForecast.roomMatches(listOf("다른 팀 잡담방"), "관제소통방"))
        assertTrue(TeamsForecast.roomMatches(listOf("아무 방"), ""))
    }

    @Test fun teamsNotificationFiresForecastOnce() {
        Prefs(app).forecastRoom = "관제소통방"
        post(teams("ARS 발송하겠습니다.\n현장 확인 및 민원인 연락 요청 드립니다"))
        assertTrue(logs(), logs().contains("ARS 콜 예보 감지"))
        assertTrue(ForecastAlarm.isPlaying)
        val nm = shadowOf(app.getSystemService(NotificationManager::class.java))
        assertNotNull(nm.getNotification(Notifier.ID_FORECAST))
        // 답글·인용으로 같은 글이 또 떠도 3분 안에는 다시 안 울림
        val before = Prefs(app).lastForecastAt
        post(teams("고객문의 1건으로 ARS Call 발송하도록 하겠습니다."))
        assertEquals(before, Prefs(app).lastForecastAt)
    }

    @Test fun speaksForecastVoiceOnAlarmVolume() {
        ForecastAlarm.start(app)
        val tts = ShadowTextToSpeech.getLastTextToSpeechInstance()
        val sh = shadowOf(tts)
        sh.onInitListener.onInit(TextToSpeech.SUCCESS)
        ShadowLooper.idleMainLooper(3, TimeUnit.SECONDS) // 딩동댕(재생 실패 시 1.5초 대기) → 음성
        assertEquals(ForecastAlarm.SPEECH, sh.lastSpokenText)
    }

    @Test fun otherRoomIsIgnoredButLogged() {
        Prefs(app).forecastRoom = "관제소통방"
        post(teams("ARS 발송하겠습니다", title = "다른 팀 잡담방"))
        assertFalse(ForecastAlarm.isPlaying)
        assertTrue(logs(), logs().contains("다른 방이라 무시"))
    }

    @Test fun oldMessageIsIgnored() {
        post(teams("ARS 발송하겠습니다", time = System.currentTimeMillis() - 10 * 60_000))
        assertFalse(ForecastAlarm.isPlaying)
    }

    @Test fun skippedWhenSmsAlreadyHandled() {
        Prefs(app).lastDispatchAt = System.currentTimeMillis() - 20_000
        post(teams("ARS 발송하겠습니다"))
        assertFalse(ForecastAlarm.isPlaying)
        assertTrue(logs(), logs().contains("예보 생략"))
    }

    @Test fun offWhenDisabled() {
        Prefs(app).forecastEnabled = false
        post(teams("ARS 발송하겠습니다"))
        assertFalse(ForecastAlarm.isPlaying)
        Prefs(app).forecastEnabled = true; Prefs(app).enabled = false
        post(teams("ARS 발송하겠습니다"))
        assertFalse(ForecastAlarm.isPlaying)
    }

    @Test fun smsDispatchStopsForecastVoice() {
        post(teams("ARS 발송하겠습니다"))
        assertTrue(ForecastAlarm.isPlaying)
        assertTrue(DispatchLauncher.handleMessage(app, "0261232188", "출동 요청: https://nc.skons.co.kr/r/AbC123", "SMS"))
        assertFalse(ForecastAlarm.isPlaying)
        assertTrue(Prefs(app).lastDispatchAt > 0)
    }

    @Test fun teamsLinksAreNotTreatedAsDispatchSms() {
        // Teams 글에 출동 링크가 있어도 버튼은 누르지 않음 (문자 링크로만 출동)
        post(teams("출동 요청: https://nc.skons.co.kr/r/Zz9"))
        assertEquals(0L, Prefs(app).lastDispatchAt)
    }
}
