package com.nightcall.dispatch

import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import android.provider.Telephony
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * 실제 기지국이 보내는 형식의 SMS PDU 를 만들어 SmsReceiver 에 넣고
 * → 출동 화면(DispatchActivity) 실행 + 전체화면 알림까지 확인
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ReceiverFlowTest {
    private lateinit var app: Application

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("nightcall", 0).edit().clear().commit()
    }

    /** GSM SMS-DELIVER PDU (UCS2, 한글) */
    private fun pdu(from: String, body: String): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        out.write(0x00) // SMSC 정보 없음
        out.write(0x04) // SMS-DELIVER
        out.write(from.length)
        out.write(0x81) // 국내 번호
        val d = if (from.length % 2 == 1) from + "F" else from
        for (i in d.indices step 2) out.write(((d[i + 1].digitToIntOrNull(16) ?: 15) shl 4) or d[i].digitToInt(16))
        out.write(0x00) // PID
        out.write(0x08) // UCS2
        out.write(byteArrayOf(0x62, 0x21, 0x71, 0x30, 0x03, 0x00, 0x00).let { it }) // 2026-12-17 03:30
        val ud = body.toByteArray(Charsets.UTF_16BE)
        out.write(ud.size)
        out.write(ud)
        return out.toByteArray()
    }

    private fun smsIntent(from: String, body: String) = Intent(Telephony.Sms.Intents.SMS_RECEIVED_ACTION).apply {
        putExtra("pdus", arrayOf<Any>(pdu(from, body)))
        putExtra("format", "3gpp")
    }

    @Test fun `출동 요청 SMS 수신 시 출동 화면 실행`() {
        SmsReceiver().onReceive(app, smsIntent("0261232188", "출동 요청: https://nc.skons.co.kr/r/Glk9CtkGhm"))
        val started = shadowOf(app).nextStartedActivity
        assertNotNull("출동 화면이 실행되어야 함", started)
        assertEquals(DispatchActivity::class.java.name, started.component!!.className)
        assertEquals("https://nc.skons.co.kr/r/Glk9CtkGhm", started.getStringExtra(DispatchActivity.EXTRA_URL))
        // 전체화면 알림도 같이 떠야 함 (잠금화면 대비)
        val nm = shadowOf(app.getSystemService(NotificationManager::class.java))
        val n = nm.getNotification(Notifier.ID_DISPATCH)
        assertNotNull(n)
        assertNotNull(n.fullScreenIntent)
        assertTrue(Prefs(app).logs().any { it.contains("출동 문자 감지") })
    }

    @Test fun `같은 링크가 SMS와 MMS 감시로 두번 와도 한번만 실행`() {
        SmsReceiver().onReceive(app, smsIntent("0261232188", "출동 요청: https://nc.skons.co.kr/r/Dup1"))
        assertNotNull(shadowOf(app).nextStartedActivity)
        val again = DispatchLauncher.handleMessage(app, "0261232188", "출동 요청: https://nc.skons.co.kr/r/Dup1", "MMS")
        assertEquals(false, again)
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test fun `관계없는 문자는 무시`() {
        SmsReceiver().onReceive(app, smsIntent("0261232188", "[Web발신] 주소 : 강원 내용 : 확인요청"))
        SmsReceiver().onReceive(app, smsIntent("01012345678", "출동 요청: https://evil.example.com/r/x"))
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test fun `자동 출동 꺼두면 실행 안함`() {
        Prefs(app).enabled = false
        SmsReceiver().onReceive(app, smsIntent("0261232188", "출동 요청: https://nc.skons.co.kr/r/Off1"))
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test fun `번호가 바뀌어도 실행`() {
        SmsReceiver().onReceive(app, smsIntent("0215880000", "출동 요청: https://nc.skons.co.kr/r/NewNum"))
        assertEquals("https://nc.skons.co.kr/r/NewNum", shadowOf(app).nextStartedActivity.getStringExtra(DispatchActivity.EXTRA_URL))
    }

    @Test fun `화면꺼짐 시험은 폰을 깨우는 시스템 알람으로 예약되고 울리면 출동 화면 실행`() {
        TestAlarmReceiver.schedule(app, 15)
        val am = shadowOf(app.getSystemService(AlarmManager::class.java))
        val alarm = am.nextScheduledAlarm!!
        assertNotNull("알람이 예약되어야 함", alarm)
        assertEquals("CPU 를 깨우는 알람이어야 함", AlarmManager.ELAPSED_REALTIME_WAKEUP, alarm.type)
        // 알람이 울린 상황 재현
        val fired = shadowOf(alarm.operation).savedIntent
        TestAlarmReceiver().onReceive(app, fired)
        val started = shadowOf(app).nextStartedActivity
        assertEquals(DispatchActivity::class.java.name, started.component!!.className)
        assertEquals(MainActivity.TEST_URL, started.getStringExtra(DispatchActivity.EXTRA_URL))
        assertTrue(Prefs(app).logs().any { it.contains("시험 알람 도착") })
    }

    @Test fun `누르는 시간 설정 저장`() {
        val p = Prefs(app)
        p.clickDelayMin = 1.5f; p.clickDelayMax = 3f
        assertEquals(1.5f, Prefs(app).clickDelayMin)
        assertEquals(3f, Prefs(app).clickDelayMax)
    }
}
