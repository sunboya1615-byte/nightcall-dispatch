package com.nightcall.dispatch

import android.app.Application
import android.content.Intent
import android.graphics.Rect
import android.provider.Browser
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * 크롬 화면을 흉내 낸 가짜 드라이버로 브라우저 모드 전체 흐름 검증:
 * 문자 → 크롬 열기 → 버튼 늦게 나타남 → (대기시간) → 터치 → confirm 팝업 확인 → 성공 → 알람/기록
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class BrowserDispatchTest {
    private lateinit var app: Application

    /** 가짜 크롬 페이지 */
    inner class FakeChrome(
        val buttonAfterMs: Long = 1000,
        val withConfirmDialog: Boolean = true,
        val ignoreTaps: Boolean = false,
        val closed: Boolean = false,
    ) : BrowserDriver {
        val t0 = System.currentTimeMillis()
        val web = Chrome.webView(FakeNode(text = "2인1조 출동 — 0/2명"))
        val btn = FakeNode(text = "출동하기", className = "android.widget.Button", isClickable = true, bounds = Rect(40, 900, 1040, 1040))
        var dialog: FakeNode? = null
        var taps = 0; var clicks = 0; var confirmed = false
        val log = ArrayList<String>()
        private var shown = false
        init { if (closed) web.add(FakeNode(text = "출동자 모집이 마감되었습니다."), FakeNode(text = "출동 확정")) }

        private fun now() = ShadowLooper.getShadowMainLooper().let { System.currentTimeMillis() }
        override fun roots(pkg: String): List<UiNode> {
            if (!closed && !shown && clock >= buttonAfterMs) { web.add(btn); shown = true }
            return listOfNotNull(Chrome.window(web), dialog)
        }
        override fun tap(r: Rect, done: (Boolean) -> Unit) { taps++; press(r); done(true) }
        override fun click(n: UiNode): Boolean { clicks++; press(n.bounds); return true }
        var scrolled = 0
        override fun showOnScreen(n: UiNode) { scrolled++; (n as? FakeNode)?.let { it.isVisible = true; it.bounds = Rect(40, 900, 1040, 1040) } }
        private fun press(r: Rect) {
            val d = dialog
            if (d != null) {
                val ok = d.kids.first { it.text == "확인" }
                if (ok.bounds.contains(r.centerX(), r.centerY())) { confirmed = true; dialog = null; web.remove(btn); web.add(FakeNode(text = "출동 확정")); log += "confirm" }
                return
            }
            if (ignoreTaps) return
            if (shown && btn.bounds.contains(r.centerX(), r.centerY()) && web.kids.contains(btn)) {
                log += "press@$clock"
                if (withConfirmDialog) dialog = FakeNode(className = "android.widget.FrameLayout").add(
                    FakeNode(text = "출동하시겠습니까?"),
                    FakeNode(text = "취소", className = "android.widget.Button", isClickable = true, bounds = Rect(200, 1300, 500, 1400)),
                    FakeNode(text = "확인", className = "android.widget.Button", isClickable = true, bounds = Rect(600, 1300, 900, 1400)),
                ) else { web.remove(btn); confirmed = true }
            }
        }
    }

    private var clock = 0L
    private fun advance(ms: Long) {
        var left = ms
        while (left > 0) { val step = minOf(left, 50L); ShadowLooper.idleMainLooper(step, TimeUnit.MILLISECONDS); clock += step; left -= step }
    }

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("nightcall", 0).edit().clear().commit()
        Prefs(app).openMode = 1
        Prefs(app).alarmMode = AlarmPlayer.MODE_OFF
        shadowOf(app.packageManager).installPackage(android.content.pm.PackageInfo().apply { packageName = BrowserDispatch.CHROME })
        clock = 0
    }

    @After fun tearDown() { BrowserDispatch.driverOverride = null; AlarmPlayer.stop(app) }

    private fun lastLog() = Prefs(app).logs().joinToString("\n")

    @Test fun `문자 수신부터 크롬에서 출동 확정까지`() {
        val chrome = FakeChrome(buttonAfterMs = 1500)
        BrowserDispatch.driverOverride = chrome
        assertTrue(DispatchLauncher.handleMessage(app, "0261232188", "출동 요청: https://nc.skons.co.kr/r/AbC123", "SMS"))
        val opened = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, opened.action)
        assertEquals(BrowserDispatch.CHROME, opened.`package`)
        assertEquals("https://nc.skons.co.kr/r/AbC123", opened.dataString)
        assertEquals(app.packageName, opened.getStringExtra(Browser.EXTRA_APPLICATION_ID))
        advance(10_000)
        assertTrue(chrome.confirmed)
        assertEquals(1, chrome.log.count { it.startsWith("press") })
        assertFalse(BrowserDispatch.active)
        assertTrue(lastLog(), Prefs(app).lastResult.contains("✅") && Prefs(app).lastResult.contains("크롬"))
    }

    @Test fun `누르는 시간 3초 설정이 브라우저 모드에도 적용`() {
        Prefs(app).clickDelayMin = 3f; Prefs(app).clickDelayMax = 3f
        val chrome = FakeChrome(buttonAfterMs = 1000, withConfirmDialog = false)
        BrowserDispatch.driverOverride = chrome
        DispatchLauncher.launch(app, "https://nc.skons.co.kr/r/T", test = false)
        advance(12_000)
        val pressAt = chrome.log.first { it.startsWith("press") }.substringAfter("@").toLong()
        assertTrue("버튼 등장 1초 + 대기 3초 이후에 눌러야 함: $pressAt", pressAt in 4000..4700)
        assertTrue(Prefs(app).lastResult.contains("✅"))
    }

    @Test fun `터치가 안 먹히면 클릭 동작으로 재시도`() {
        val chrome = FakeChrome(buttonAfterMs = 0, withConfirmDialog = false, ignoreTaps = true)
        BrowserDispatch.driverOverride = ClickOnly(chrome)
        DispatchLauncher.launch(app, "https://nc.skons.co.kr/r/R", test = false)
        advance(10_000)
        assertTrue(chrome.confirmed)
        assertEquals(1, chrome.taps); assertEquals(1, chrome.clicks)
        assertTrue(Prefs(app).lastResult.contains("2회 시도"))
    }

    @Test fun `화면 밖 버튼은 스크롤해서 보이게 한 뒤 누름`() {
        val chrome = FakeChrome(buttonAfterMs = 0, withConfirmDialog = false)
        chrome.btn.isVisible = false; chrome.btn.bounds = Rect(40, 3000, 1040, 3140)
        BrowserDispatch.driverOverride = chrome
        DispatchLauncher.launch(app, "https://nc.skons.co.kr/r/S", test = false)
        advance(8_000)
        assertTrue(chrome.scrolled >= 1)
        assertTrue(chrome.confirmed)
        assertEquals(1, chrome.taps)
    }

    @Test fun `마감 페이지면 아무것도 안 누르고 마감 보고`() {
        val chrome = FakeChrome(closed = true)
        BrowserDispatch.driverOverride = chrome
        DispatchLauncher.launch(app, "https://nc.skons.co.kr/r/C", test = false)
        advance(8_000)
        assertEquals(0, chrome.taps + chrome.clicks)
        assertTrue(Prefs(app).lastResult, Prefs(app).lastResult.contains("마감"))
    }

    @Test fun `알람 설정되어 있으면 성공 시 울림`() {
        Prefs(app).alarmMode = AlarmPlayer.MODE_SUCCESS
        BrowserDispatch.driverOverride = FakeChrome(buttonAfterMs = 0)
        DispatchLauncher.launch(app, "https://nc.skons.co.kr/r/A", test = false)
        advance(8_000)
        assertTrue(AlarmPlayer.isRinging)
    }

    @Test fun `잠겨 있으면 앱 화면으로 처리`() {
        BrowserDispatch.driverOverride = FakeChrome()
        shadowOf(app.getSystemService(android.app.KeyguardManager::class.java)).setKeyguardLocked(true)
        DispatchLauncher.launch(app, "https://nc.skons.co.kr/r/L", test = false)
        val started = shadowOf(app).nextStartedActivity
        assertEquals(DispatchActivity::class.java.name, started.component?.className)
        assertTrue(lastLog().contains("화면이 잠겨 있음"))
    }

    @Test fun `접근성 꺼져 있으면 앱 화면으로 처리`() {
        DispatchLauncher.launch(app, "https://nc.skons.co.kr/r/X", test = false)
        assertEquals(DispatchActivity::class.java.name, shadowOf(app).nextStartedActivity.component?.className)
        assertTrue(lastLog().contains("접근성 권한 꺼짐"))
    }

    @Test fun `브라우저 시험은 폰 안의 테스트 서버 주소로 열림`() {
        BrowserDispatch.driverOverride = FakeChrome()
        DispatchLauncher.launch(app, MainActivity.TEST_URL, test = true)
        val opened = shadowOf(app).nextStartedActivity
        assertTrue(opened.dataString, opened.dataString!!.startsWith("http://127.0.0.1:"))
        // 실제로 접속되는지
        val html = java.net.URL(opened.dataString).readText()
        assertTrue(html.contains("출동하기"))
        LocalTestServer.stop()
    }

    @Test fun `페이지를 못 읽으면 앱 화면으로 다시 시도`() {
        BrowserDispatch.driverOverride = BlankDriver()
        Prefs(app).timeoutSec = 10
        DispatchLauncher.launch(app, "https://nc.skons.co.kr/r/F", test = false)
        shadowOf(app).nextStartedActivity // 크롬
        advance(11_000)
        assertEquals(DispatchActivity::class.java.name, shadowOf(app).nextStartedActivity?.component?.className)
    }

    /** 터치는 무시하고 클릭 동작만 먹히는 페이지 */
    inner class ClickOnly(private val chrome: FakeChrome) : BrowserDriver by chrome {
        override fun click(n: UiNode): Boolean { chrome.clicks++; chrome.web.remove(chrome.btn); chrome.confirmed = true; return true }
    }

    /** 페이지 내용을 전혀 못 읽는 경우 */
    class BlankDriver : BrowserDriver {
        override fun roots(pkg: String) = emptyList<UiNode>()
        override fun tap(r: Rect, done: (Boolean) -> Unit) = done(false)
        override fun click(n: UiNode) = false
        override fun showOnScreen(n: UiNode) {}
    }
}
