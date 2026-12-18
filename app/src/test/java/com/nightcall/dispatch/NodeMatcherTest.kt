package com.nightcall.dispatch

import android.graphics.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class NodeMatcherTest {
    private val targets = listOf("출동하기")
    private val confirms = listOf("확인", "예", "네")

    @Test fun `페이지의 출동하기 버튼을 찾고 주소창 글자는 무시`() {
        val btn = FakeNode(text = "출동하기", className = "android.widget.Button", isClickable = true, bounds = Rect(40, 900, 1040, 1040))
        val root = Chrome.window(Chrome.webView(
            FakeNode(text = "아래 출동하기 버튼을 눌러주세요"),
            FakeNode(text = "출동하기 안내", isClickable = true),
            btn,
        ), url = "출동하기")
        val hit = NodeMatcher.findMain(listOf(root), targets)!!
        assertSame(btn, hit.clickTarget)
    }

    @Test fun `글자는 자식 노드, 누르는 건 부모 div`() {
        val label = FakeNode(text = "출동 하기", bounds = Rect(400, 950, 680, 1000))
        val div = FakeNode(isClickable = true, bounds = Rect(40, 900, 1040, 1040)).add(label)
        val hit = NodeMatcher.findMain(listOf(Chrome.window(Chrome.webView(div))), targets)!!
        assertSame(div, hit.clickTarget)
    }

    @Test fun `비활성 버튼은 enabled false 로 보고`() {
        val btn = FakeNode(text = "출동하기", isClickable = true, isEnabled = false)
        assertFalse(NodeMatcher.findMain(listOf(Chrome.window(Chrome.webView(btn))), targets)!!.clickTarget.isEnabled)
    }

    @Test fun `스크린샷 같은 마감 페이지 - 누를 것 없음 + 마감 판정`() {
        val root = Chrome.window(Chrome.webView(
            FakeNode(text = "후보 등록"), FakeNode(text = "출동자 모집이 마감되었습니다."),
            FakeNode(text = "마감 12/17 19:35 (마감됨)"), FakeNode(text = "출동 명단"),
            FakeNode(isClickable = true).add(FakeNode(text = "***"), FakeNode(text = "출동 확정")),
            FakeNode(text = "화면이 갱신되지 않거나 버튼이 반응하지 않으면 새로고침 해 주세요", isClickable = true),
        ))
        assertNull(NodeMatcher.findMain(listOf(root), targets))
        assertTrue(NodeMatcher.isClosed(NodeMatcher.pageText(listOf(root))))
    }

    @Test fun `출동 취소 버튼은 누르지 않음`() {
        val root = Chrome.window(Chrome.webView(FakeNode(text = "출동 취소", isClickable = true)))
        assertNull(NodeMatcher.findMain(listOf(root), targets))
    }

    @Test fun `브라우저 confirm 팝업(웹 밖 버튼)은 바로 확인`() {
        val dialog = FakeNode(className = "android.widget.FrameLayout").add(
            FakeNode(text = "출동하시겠습니까?", className = "android.widget.TextView"),
            FakeNode(text = "취소", className = "android.widget.Button", isClickable = true),
            FakeNode(text = "확인", className = "android.widget.Button", isClickable = true, bounds = Rect(600, 1300, 900, 1400)),
        )
        val hit = NodeMatcher.findConfirm(listOf(Chrome.window(Chrome.webView()), dialog), confirms, emptySet())!!
        assertEquals("확인", hit.text)
        assertFalse(hit.inWeb)
    }

    @Test fun `페이지 안 확인은 클릭 후 새로 생긴 것만`() {
        val oldOk = FakeNode(text = "확인", isClickable = true, bounds = Rect(0, 2000, 200, 2100))
        val web = Chrome.webView(oldOk)
        val before = NodeMatcher.confirmKeys(listOf(Chrome.window(web)), confirms)
        assertNull("원래 있던 확인은 무시", NodeMatcher.findConfirm(listOf(Chrome.window(web)), confirms, before))
        val modalOk = FakeNode(text = "확인", isClickable = true, bounds = Rect(500, 1200, 900, 1300))
        web.add(FakeNode(isClickable = false).add(FakeNode(text = "출동을 신청하시겠습니까?"), modalOk))
        val hit = NodeMatcher.findConfirm(listOf(Chrome.window(web)), confirms, before)!!
        assertSame(modalOk, hit.clickTarget)
    }

    @Test fun `웹 내용 유무`() {
        assertFalse(NodeMatcher.hasWebContent(listOf(Chrome.window(Chrome.webView()))))
        assertTrue(NodeMatcher.hasWebContent(listOf(Chrome.window(Chrome.webView(FakeNode(text = "출동 요청"))))))
    }
}
