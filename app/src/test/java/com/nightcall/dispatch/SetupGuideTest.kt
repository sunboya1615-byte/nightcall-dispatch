package com.nightcall.dispatch

import android.Manifest
import android.app.Application
import android.content.Intent
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SetupGuideTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val prefs = Prefs(app)

    @Test fun 첫_실행이면_가이드가_자동으로_열림() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val next = shadowOf(a).nextStartedActivity
        assertNotNull(next)
        assertEquals(SetupActivity::class.java.name, next.component?.className)
    }

    @Test fun 가이드를_완료하면_다시_안_열림() {
        val g = Robolectric.buildActivity(SetupActivity::class.java).setup().get()
        g.onBackPressed()
        assertTrue(g.isFinishing)
        assertFalse(SetupActivity.shouldShow(prefs))
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val next = shadowOf(a).nextStartedActivity
        assertTrue(next == null || next.component?.className != SetupActivity::class.java.name)
    }

    @Test fun 접근성은_항상_가이드에_있고_브라우저모드면_필수() {
        val s0 = SetupActivity.steps(app, prefs).first { it.title.startsWith("접근성") }
        assertEquals(SetupActivity.Level.RECOMMENDED, s0.level)
        assertEquals(false, s0.ok)
        prefs.openMode = 1
        val s1 = SetupActivity.steps(app, prefs).first { it.title.startsWith("접근성") }
        assertEquals(SetupActivity.Level.REQUIRED, s1.level)
    }

    @Test fun 허용하면_완료로_바뀜() {
        fun sms() = SetupActivity.steps(app, prefs).first { it.title == "문자 권한" }.ok
        assertEquals(false, sms())
        shadowOf(app).grantPermissions(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS)
        assertEquals(true, sms())
    }

    @Test fun 순서와_버튼_동작() {
        val g = Robolectric.buildActivity(SetupActivity::class.java).setup().get()
        val steps = SetupActivity.steps(g, prefs)
        val titles = steps.map { it.title }
        assertEquals(listOf("문자 권한", "문자 알림 읽기", "접근성 — 크롬에서 버튼 누르기"), titles.take(3))
        assertEquals("자동 출동 켜고 시험", titles.last())
        steps.first { it.title.startsWith("접근성") }.action!!.invoke()
        assertEquals(Settings.ACTION_ACCESSIBILITY_SETTINGS, shadowOf(g).nextStartedActivity.action)
        steps.first { it.title == "문자 알림 읽기" }.action!!.invoke()
        assertEquals(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS, shadowOf(g).nextStartedActivity.action)
        // 선택/안내 단계는 자동 확인 안 함
        assertNull(steps.last().ok)
    }
}
