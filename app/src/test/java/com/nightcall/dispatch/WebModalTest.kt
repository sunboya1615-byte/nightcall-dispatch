package com.nightcall.dispatch

import android.app.Application
import android.graphics.Rect
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

/**
 * 출동하기를 누르면 '페이지 안' 팝업(예/네)이 뜨는 여러 형태 — 실제 출동에서 '예'를 못 누른 문제 재현/검증
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class WebModalTest {
    private lateinit var app: Application
    private var clock = 0L

    /**
     * @param yesText 팝업의 확인 버튼 글자
     * @param popupDelayMs 출동하기를 누른 뒤 팝업이 뜨기까지
     * @param preRendered 팝업이 처음부터 (보이는 상태로) 페이지에 들어 있음 (투명하게 숨겨둔 팝업)
     * @param removeMainOnPress 누르면 출동하기 버튼이 바로 사라짐
     */
    inner class ModalPage(
        val yesText: String = "예",
        val popupDelayMs: Long = 300,
        val preRendered: Boolean = false,
        val removeMainOnPress: Boolean = false,
    ) : BrowserDriver {
        val web = Chrome.webView(FakeNode(text = "2인1조 출동 — 0/2명"))
        val btn = FakeNode(text = "출동하기", className = "android.widget.Button", isClickable = true, bounds = Rect(40, 900, 1040, 1040))
        val no = FakeNode(text = "아니오", className = "android.widget.Button", isClickable = true, bounds = Rect(100, 1300, 500, 1400))
        val yes = FakeNode(text = yesText, className = "android.widget.Button", isClickable = true, bounds = Rect(580, 1300, 980, 1400))
        val modal = FakeNode(bounds = Rect(60, 1000, 1020, 1450)).add(FakeNode(text = "출동하시겠습니까?"), no, yes)
        var pressedAt = -1L
        var confirmed = false
        var cancelled = false
        init { web.add(btn); if (preRendered) web.add(modal) }

        override fun roots(pkg: String): List<UiNode> {
            if (pressedAt >= 0 && !preRendered && !confirmed && !cancelled && clock >= pressedAt + popupDelayMs && modal !in web.kids) web.add(modal)
            return listOf(Chrome.window(web))
        }
        override fun tap(r: Rect, done: (Boolean) -> Unit) { press(r); done(true) }
        override fun click(n: UiNode): Boolean { press(n.bounds); return true }
        override fun showOnScreen(n: UiNode) {}
        private fun press(r: Rect) {
            val open = modal in web.kids && (pressedAt >= 0)
            if (open && yes.bounds.contains(r.centerX(), r.centerY())) {
                confirmed = true; web.remove(modal); web.remove(btn); web.add(FakeNode(text = "출동이 확정되었습니다.")); return
            }
            if (open && no.bounds.contains(r.centerX(), r.centerY())) { cancelled = true; web.remove(modal); return }
            if (pressedAt < 0 && btn.bounds.contains(r.centerX(), r.centerY())) {
                pressedAt = clock
                if (removeMainOnPress) web.remove(btn)
            }
        }
    }

    private fun advance(ms: Long) {
        var left = ms
        while (left > 0) { val step = minOf(left, 50L); ShadowLooper.idleMainLooper(step, TimeUnit.MILLISECONDS); clock += step; left -= step }
    }

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("nightcall", 0).edit().clear().commit()
        Prefs(app).openMode = 1
        Prefs(app).alarmMode = AlarmPlayer.MODE_OFF
        Prefs(app).clickDelayMin = 1f; Prefs(app).clickDelayMax = 1f
        shadowOf(app.packageManager).installPackage(android.content.pm.PackageInfo().apply { packageName = BrowserDispatch.CHROME })
        clock = 0
    }

    @After fun tearDown() { BrowserDispatch.driverOverride = null; AlarmPlayer.stop(app) }

    private fun run(page: ModalPage, ms: Long = 15_000) {
        BrowserDispatch.driverOverride = page
        DispatchLauncher.launch(app, "https://nc.skons.co.kr/r/M${System.nanoTime()}", test = false)
        advance(ms)
    }

    private fun result() = Prefs(app).lastResult + "\n" + Prefs(app).logs().joinToString("\n")

    @Test fun pageModalYes() {
        val p = ModalPage(); run(p)
        assertTrue(result(), p.confirmed); assertFalse(p.cancelled)
        assertTrue(result(), Prefs(app).lastResult.contains("✅"))
    }

    @Test fun pageModalNeLongLabel() {
        val p = ModalPage(yesText = "네, 출동합니다"); run(p)
        assertTrue(result(), p.confirmed)
    }

    @Test fun preRenderedHiddenModal() {
        val p = ModalPage(preRendered = true); run(p)
        assertTrue(result(), p.confirmed); assertFalse(p.cancelled)
    }

    @Test fun slowPopupAfterButtonDisappears() {
        val p = ModalPage(popupDelayMs = 2500, removeMainOnPress = true); run(p)
        assertTrue(result(), p.confirmed)
    }

    @Test fun secondDispatchButtonInPopup() {
        val p = ModalPage(yesText = "출동하기"); run(p)
        assertTrue(result(), p.confirmed)
    }

    @Test fun fastEnough() {
        val p = ModalPage(); run(p, 3_000)
        // 버튼 바로 있음 + 1초 대기 + 팝업 0.3초 → 3초 안에 확인까지 끝
        assertTrue(result(), p.confirmed)
        assertTrue(p.pressedAt in 1000..1700)
    }

    @Test fun confirmWordMatching() {
        val w = listOf("확인", "예", "네")
        assertEquals("예", NodeMatcher.confirmMatch("예", w))
        assertEquals("네", NodeMatcher.confirmMatch("네, 출동합니다", w))
        assertEquals("확인", NodeMatcher.confirmMatch("[ 확인 ]", w))
        assertNull(NodeMatcher.confirmMatch("예약", w))
        assertNull(NodeMatcher.confirmMatch("네이버", w))
        assertNull(NodeMatcher.confirmMatch("아니오", w))
        assertNull(NodeMatcher.confirmMatch("확인 취소", w))
        assertNull(NodeMatcher.confirmMatch("확인하셨으면 아래 버튼을 눌러 출동해 주세요", w))
    }
}
