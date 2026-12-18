package com.nightcall.dispatch

import android.graphics.Insets
import android.view.View
import android.view.WindowInsets
import android.widget.LinearLayout
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 갤럭시 상태바(상단)·하단 버튼과 겹치지 않게 여백이 들어가는지 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class InsetsTest {
    private fun galaxyInsets(ime: Int = 0) = WindowInsets.Builder()
        .setInsets(WindowInsets.Type.statusBars(), Insets.of(0, 110, 0, 0))
        .setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, 144))
        .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, ime))
        .build()

    @Test fun `여백 = 원래 여백 + 상태바 + 하단바`() {
        val v = LinearLayout(ApplicationProvider.getApplicationContext()).apply { setPadding(5, 6, 7, 8) }
        Ui(v.context).fitSystemBars(v)
        v.dispatchApplyWindowInsets(galaxyInsets())
        assertEquals(6 + 110, v.paddingTop)
        assertEquals(8 + 144, v.paddingBottom)
        assertEquals(5, v.paddingLeft)
        // 다시 적용돼도 누적되지 않음
        v.dispatchApplyWindowInsets(galaxyInsets())
        assertEquals(116, v.paddingTop)
    }

    @Test fun `키보드가 올라오면 키보드 높이만큼`() {
        val v = LinearLayout(ApplicationProvider.getApplicationContext())
        Ui(v.context).fitSystemBars(v)
        v.dispatchApplyWindowInsets(galaxyInsets(ime = 900))
        assertEquals(900, v.paddingBottom)
    }

    @Test fun `메인 화면과 출동 화면 둘 다 적용`() {
        for (a in listOf(
            Robolectric.buildActivity(MainActivity::class.java).setup().get(),
            Robolectric.buildActivity(DispatchActivity::class.java,
                DispatchActivity.intent(ApplicationProvider.getApplicationContext(), MainActivity.TEST_URL, true)).setup().get(),
        )) {
            val root = (a.findViewById<View>(android.R.id.content) as android.view.ViewGroup).getChildAt(0)
            root.dispatchApplyWindowInsets(galaxyInsets())
            assertEquals(a.javaClass.simpleName, 110, root.paddingTop)
            assertEquals(a.javaClass.simpleName, 144, root.paddingBottom)
        }
    }
}
