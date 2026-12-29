package com.nightcall.dispatch

import android.app.Application
import android.graphics.Rect
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/** 크롬 화면에서 출동하기 버튼 '찾기' 가 어려운 경우 (실제 출동에서 61초 동안 못 찾은 문제) */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class BrowserFindTest {
    private lateinit var app: Application

    /** 버튼 하나 있는 페이지. hiddenForever = 스크롤해도 화면 밖(보이지 않음)으로 나옴 */
    inner class OnePage(val button: FakeNode?, val hiddenForever: Boolean = false) : BrowserDriver {
        val web = Chrome.webView(FakeNode(text = "SK 야간 출동 시스템"), FakeNode(text = "2인1조 출동 — 0/2명"))
        var taps = 0; var clicks = 0; var pressed = false
        init { button?.let { web.add(it) } }
        override fun roots(pkg: String): List<UiNode> = listOf(Chrome.window(web))
        override fun tap(r: Rect, done: (Boolean) -> Unit) {
            taps++
            val b = button
            if (b != null && b.isVisible && b.bounds.contains(r.centerX(), r.centerY())) press()
            done(true)
        }
        override fun click(n: UiNode): Boolean { clicks++; if (n === button || n === button?.parent) press(); return true }
        override fun showOnScreen(n: UiNode) { if (!hiddenForever) (n as? FakeNode)?.isVisible = true }
        private fun press() { pressed = true; button?.let { web.remove(it) }; web.add(FakeNode(text = "응답을 접수했습니다.")) }
    }

    private fun advance(ms: Long) {
        var left = ms
        while (left > 0) { val step = minOf(left, 50L); ShadowLooper.idleMainLooper(step, TimeUnit.MILLISECONDS); left -= step }
    }

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("nightcall", 0).edit().clear().commit()
        Prefs(app).openMode = 1
        Prefs(app).alarmMode = AlarmPlayer.MODE_OFF
        Prefs(app).clickDelayMin = 1f; Prefs(app).clickDelayMax = 1f
        shadowOf(app.packageManager).installPackage(android.content.pm.PackageInfo().apply { packageName = BrowserDispatch.CHROME })
    }

    @After fun tearDown() { BrowserDispatch.driverOverride = null; AlarmPlayer.stop(app) }

    private fun go(page: OnePage, ms: Long = 12_000) {
        BrowserDispatch.driverOverride = page
        DispatchLauncher.launch(app, "https://nc.skons.co.kr/r/F${System.nanoTime()}", test = false)
        shadowOf(app).nextStartedActivity // 크롬
        advance(ms)
    }

    private fun logs() = Prefs(app).logs().joinToString("\n")

    @Test fun buttonWithExtraWords() {
        val b = FakeNode(text = "출동하기 (20:47 마감)", className = "android.widget.Button", isClickable = true, bounds = Rect(40, 900, 1040, 1040))
        val p = OnePage(b); go(p)
        assertTrue(logs(), p.pressed)
        assertTrue(Prefs(app).lastResult, Prefs(app).lastResult.contains("✅"))
    }

    @Test fun hiddenButtonUsesClickAction() {
        val b = FakeNode(text = "출동하기", className = "android.widget.Button", isClickable = true, isVisible = false, bounds = Rect(40, 3000, 1040, 3140))
        val p = OnePage(b, hiddenForever = true); go(p)
        assertTrue(logs(), p.pressed)
        assertEquals(0, p.taps)
        assertTrue(logs(), logs().contains("화면 밖 버튼 클릭 동작"))
    }

    @Test fun notFoundFallsBackToAppScreenWithDiagnostics() {
        val other = FakeNode(text = "출동 신청", className = "android.widget.Button", isClickable = true)
        val p = OnePage(other); go(p, 8_000)
        val next = shadowOf(app).nextStartedActivity
        assertEquals(DispatchActivity::class.java.name, next?.component?.className)
        assertTrue(logs(), logs().contains("앱 화면으로 다시 시도"))
        assertTrue(logs(), logs().contains("'출동신청'(Button,눌림)"))
    }

    /** ARS 전화 수신 화면이 버튼을 덮은 상태: 터치는 전화 화면에 닿고, 클릭 동작만 먹힘 */
    inner class CallCovering(private val page: OnePage) : BrowserDriver by page {
        override fun coveredBy(pkg: String, r: Rect) = "전화"
        override fun tap(r: Rect, done: (Boolean) -> Unit) { page.taps++; done(true) }
    }

    @Test fun incomingCallScreenUsesClickAction() {
        val b = FakeNode(text = "출동하기", className = "android.widget.Button", isClickable = true, bounds = Rect(40, 900, 1040, 1040))
        val p = OnePage(b)
        BrowserDispatch.driverOverride = CallCovering(p)
        DispatchLauncher.launch(app, "https://nc.skons.co.kr/r/C${System.nanoTime()}", test = false)
        advance(10_000)
        assertTrue(logs(), p.pressed)
        assertEquals(0, p.taps)
        assertTrue(logs(), logs().contains("'전화' 화면이 가려서 클릭 동작으로 누름"))
    }

    /** 크롬이 전체 화면 전화 수신 화면 뒤로 가려짐 (창 목록에 크롬 없음) */
    inner class HiddenBehindCall(private val page: OnePage, private val hideAfterMs: Long) : BrowserDriver by page {
        val t0 = android.os.SystemClock.elapsedRealtime()
        override fun roots(pkg: String) =
            if (android.os.SystemClock.elapsedRealtime() - t0 < hideAfterMs) page.roots(pkg) else emptyList()
    }

    private fun ringing(on: Boolean) {
        app.getSystemService(android.media.AudioManager::class.java).mode =
            if (on) android.media.AudioManager.MODE_RINGTONE else android.media.AudioManager.MODE_NORMAL
    }

    @Test fun callFirstChromeBehindCallScreenGoesToAppQuickly() {
        ringing(true)
        try {
            BrowserDispatch.driverOverride = HiddenBehindCall(OnePage(null), hideAfterMs = 0)
            DispatchLauncher.handleMessage(app, "0261232188", "출동 요청 https://nc.skons.co.kr/r/H${System.nanoTime()}", "SMS")
            shadowOf(app).nextStartedActivity // 크롬
            advance(3_500)
            assertEquals(DispatchActivity::class.java.name, shadowOf(app).nextStartedActivity?.component?.className)
            assertTrue(logs(), logs().contains("전화 수신 화면에 가려"))
            assertTrue(logs(), logs().contains("전화:전화 수신"))
        } finally { ringing(false) }
    }

    @Test fun callArrivesMidwayHidesChromeThenAppContinues() {
        val b = FakeNode(text = "출동하기", className = "android.widget.Button", isClickable = true, isEnabled = false)
        BrowserDispatch.driverOverride = HiddenBehindCall(OnePage(b), hideAfterMs = 1_500)
        DispatchLauncher.launch(app, "https://nc.skons.co.kr/r/M${System.nanoTime()}", test = false)
        shadowOf(app).nextStartedActivity
        advance(1_600)
        ringing(true)
        try {
            advance(2_000)
            assertEquals(DispatchActivity::class.java.name, shadowOf(app).nextStartedActivity?.component?.className)
            assertTrue(logs(), logs().contains("앱 화면으로 이어서 처리"))
        } finally { ringing(false) }
    }

    @Test fun slowChromeStartIsNotMistakenForCall() {
        // 전화 없음 + 크롬이 늦게 뜸(5초) → 기다렸다가 크롬에서 그대로 누름
        val b = FakeNode(text = "출동하기", className = "android.widget.Button", isClickable = true)
        val p = OnePage(b)
        BrowserDispatch.driverOverride = object : BrowserDriver by p {
            val t0 = android.os.SystemClock.elapsedRealtime()
            override fun roots(pkg: String) = if (android.os.SystemClock.elapsedRealtime() - t0 < 5_000) emptyList() else p.roots(pkg)
        }
        DispatchLauncher.launch(app, "https://nc.skons.co.kr/r/S${System.nanoTime()}", test = false)
        shadowOf(app).nextStartedActivity
        advance(12_000)
        assertTrue(logs(), p.pressed)
        assertTrue(logs(), !logs().contains("앱 화면으로 이어서"))
    }

    @Test fun instructionTextIsNotAButton() {
        val roots = listOf(Chrome.window(Chrome.webView(
            FakeNode(text = "출동하기 버튼을 누르면 접수됩니다", isClickable = false),
            FakeNode(text = "출동하기 안내", className = "android.widget.Button", isClickable = true),
            FakeNode(text = "출동 철회", className = "android.widget.Button", isClickable = true),
        )))
        assertNull(NodeMatcher.findMain(roots, listOf("출동하기")))
    }

    @Test fun exactButtonBeatsLooseOne() {
        val exact = FakeNode(text = "출동하기", className = "android.widget.Button", isClickable = true, bounds = Rect(0, 1000, 500, 1100))
        val roots = listOf(Chrome.window(Chrome.webView(
            FakeNode(text = "출동하기 2인1조 출동 마감 20:47", className = "android.view.View", isClickable = true, bounds = Rect(0, 200, 1080, 1200)),
            exact,
        )))
        assertTrue(NodeMatcher.findMain(roots, listOf("출동하기"))!!.clickTarget === exact)
    }
}
