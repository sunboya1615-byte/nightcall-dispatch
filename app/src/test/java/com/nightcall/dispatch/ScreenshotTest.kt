package com.nightcall.dispatch

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 화면 디자인 확인용 스크린샷 (build/screens 폴더). 기기 없이 레이아웃 렌더링 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w411dp-h891dp-xxhdpi")
class ScreenshotTest {
    private fun shot(a: Activity, name: String, heightPx: Int? = null) {
        val root = a.window.decorView
        // 갤럭시 상태바(110px)·하단 버튼(144px) 흉내
        ((a.findViewById<View>(android.R.id.content) as android.view.ViewGroup).getChildAt(0)).dispatchApplyWindowInsets(
            android.view.WindowInsets.Builder()
                .setInsets(android.view.WindowInsets.Type.statusBars(), android.graphics.Insets.of(0, 110, 0, 0))
                .setInsets(android.view.WindowInsets.Type.navigationBars(), android.graphics.Insets.of(0, 0, 0, 144)).build())
        val w = 1233
        val h = heightPx ?: 2673
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        val dir = File("build/screens").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** 스크롤 내용 전체 길이로 찍기 */
    private fun fullShot(a: Activity, name: String) {
        shot(a, name)
        val sv = findScroll(a.window.decorView) ?: return
        val inner = sv.getChildAt(0)
        val extra = (inner.height - sv.height).coerceAtLeast(0)
        if (extra > 0) shot(a, name + "_full", 2673 + extra)
    }

    private fun findScroll(v: View): android.widget.ScrollView? {
        if (v is android.widget.ScrollView) return v
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) findScroll(v.getChildAt(i))?.let { return it }
        return null
    }

    private fun clickTab(a: Activity, label: String) {
        fun find(v: View): View? {
            if (v is android.widget.TextView && v.text.toString() == label) return v.parent as View
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i))?.let { return it }
            return null
        }
        find(a.window.decorView)!!.performClick()
    }

    @Test fun mainScreens() {
        val p = Prefs(ApplicationProvider.getApplicationContext())
        p.lastResult = "✅ 출동하기 버튼 클릭 완료 (터치, 1회 시도)\n12/17 19:30 · 2.1초"
        p.clickDelayMin = 2f; p.clickDelayMax = 4f
        p.log("[SMS] 출동 문자 감지 (발신 0261232188) → https://nc.skons.co.kr/r/Glk9CtkGhm")
        p.log("버튼 발견 <button> '출동하기' (1840ms) → 2.7초 후 누름")
        p.log("✅ 출동하기 버튼 클릭 완료 (터치, 1회 시도) (4.6초)")
        p.log("알람 울림 (항상)")
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        fullShot(a, "1_home")
        clickTab(a, "설정"); fullShot(a, "2_settings")
        clickTab(a, "기록"); shot(a, "3_log")
    }

    @Test fun dispatchScreen() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val i = DispatchActivity.intent(app, MainActivity.TEST_URL, true)
        val a = Robolectric.buildActivity(DispatchActivity::class.java, i).setup().get()
        // 결과 화면 상태 재현
        AlarmPlayer.listener?.invoke(true)
        fun find(v: View, cond: (android.widget.TextView) -> Boolean): android.widget.TextView? {
            if (v is android.widget.TextView && cond(v)) return v
            if (v is android.view.ViewGroup) for (k in 0 until v.childCount) find(v.getChildAt(k), cond)?.let { return it }
            return null
        }
        find(a.window.decorView) { it.text.startsWith("출동 페이지 여는") }?.text =
            "[테스트] ✅ 출동하기 버튼 클릭 완료 (터치, 1회 시도) (2.4초)\n화면 내용: 출동 확정 · 테스트 (나) 출동 확정"
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        shot(a, "4_dispatch")
    }

    @Test fun browserModeAndNight() {
        val p = Prefs(ApplicationProvider.getApplicationContext())
        p.openMode = 1
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        fullShot(a, "5_home_browser")
        clickTab(a, "설정"); shot(a, "6_settings_browser")
        val n = Robolectric.buildActivity(NightModeActivity::class.java).setup().get()
        org.robolectric.shadows.ShadowLooper.idleMainLooper(1, java.util.concurrent.TimeUnit.SECONDS)
        shot(n, "7_night")
    }

    @Test fun setupGuide() {
        val a = Robolectric.buildActivity(SetupActivity::class.java).setup().get()
        fullShot(a, "8_guide")
    }
}
