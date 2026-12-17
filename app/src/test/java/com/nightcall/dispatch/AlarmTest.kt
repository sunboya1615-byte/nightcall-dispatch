package com.nightcall.dispatch

import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import android.media.AudioManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AlarmTest {
    private lateinit var app: Application
    private lateinit var am: AudioManager

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("nightcall", 0).edit().clear().commit()
        am = app.getSystemService(AudioManager::class.java)
        am.setStreamVolume(AudioManager.STREAM_ALARM, 2, 0)
    }

    @Test fun `울림 조건`() {
        assertTrue(AlarmPlayer.shouldRing(AlarmPlayer.MODE_ALWAYS, true))
        assertTrue(AlarmPlayer.shouldRing(AlarmPlayer.MODE_ALWAYS, false))
        assertTrue(AlarmPlayer.shouldRing(AlarmPlayer.MODE_SUCCESS, true))
        assertFalse(AlarmPlayer.shouldRing(AlarmPlayer.MODE_SUCCESS, false))
        assertFalse(AlarmPlayer.shouldRing(AlarmPlayer.MODE_OFF, true))
        assertEquals("기본값은 항상 울림", AlarmPlayer.MODE_ALWAYS, Prefs(app).alarmMode)
    }

    @Test fun `알람 볼륨 최대로 올렸다가 끄면 원래대로`() {
        AlarmPlayer.start(app, durationSec = 0)
        assertTrue(AlarmPlayer.isRinging)
        assertEquals(am.getStreamMaxVolume(AudioManager.STREAM_ALARM), am.getStreamVolume(AudioManager.STREAM_ALARM))
        val nm = shadowOf(app.getSystemService(NotificationManager::class.java))
        assertNotNull("알람 끄기 알림", nm.getNotification(Notifier.ID_ALARM))
        // 알림의 '알람 끄기' 버튼
        StopAlarmReceiver().onReceive(app, Intent())
        assertFalse(AlarmPlayer.isRinging)
        assertEquals(2, am.getStreamVolume(AudioManager.STREAM_ALARM))
        assertNull(nm.getNotification(Notifier.ID_ALARM))
    }

    @Test fun `설정한 시간이 지나면 자동으로 꺼짐`() {
        AlarmPlayer.start(app, durationSec = 30)
        ShadowLooper.idleMainLooper(29, java.util.concurrent.TimeUnit.SECONDS)
        assertTrue(AlarmPlayer.isRinging)
        ShadowLooper.idleMainLooper(2, java.util.concurrent.TimeUnit.SECONDS)
        assertFalse(AlarmPlayer.isRinging)
    }

    @Test fun `볼륨 최대 옵션 끄면 볼륨 그대로`() {
        Prefs(app).alarmMaxVolume = false
        AlarmPlayer.start(app, durationSec = 0)
        assertEquals(2, am.getStreamVolume(AudioManager.STREAM_ALARM))
        AlarmPlayer.stop(app)
    }
}
