package com.nightcall.dispatch

import android.app.Application
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class NightModeTest {
    private lateinit var app: Application

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("nightcall", 0).edit().clear().commit()
        NightModeActivity.canWriteOverride = true
        Settings.System.putInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 180)
        Settings.System.putInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, 1)
    }

    @Test fun `야간모드 - 화면 유지, 최저 밝기, 끝내면 원래 밝기`() {
        val c = Robolectric.buildActivity(NightModeActivity::class.java).setup()
        val a = c.get()
        assertTrue("화면 켜짐 유지", a.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0)
        assertEquals(NightModeActivity.MIN_WINDOW_BRIGHTNESS, a.window.attributes.screenBrightness)
        assertEquals(1, Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS))
        assertEquals(0, Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE))
        assertTrue(Prefs(app).nightActive)
        a.finish(); c.pause().stop().destroy()
        assertFalse(Prefs(app).nightActive)
        assertEquals(180, Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS))
        assertEquals(1, Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE))
    }

    @Test fun `출동 처리 후 15초 뒤 야간모드 화면으로 복귀`() {
        Prefs(app).nightActive = true
        NightModeActivity.returnLater(app)
        ShadowLooper.idleMainLooper(14, TimeUnit.SECONDS)
        assertEquals(null, shadowOf(app).peekNextStartedActivity())
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS)
        assertEquals(NightModeActivity::class.java.name, shadowOf(app).nextStartedActivity.component?.className)
    }

    @Test fun `야간모드 꺼져 있으면 복귀 안 함`() {
        NightModeActivity.returnLater(app)
        ShadowLooper.idleMainLooper(20, TimeUnit.SECONDS)
        assertEquals(null, shadowOf(app).peekNextStartedActivity())
    }
}
