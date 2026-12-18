package com.nightcall.dispatch

import android.graphics.Rect

/** 테스트용 가짜 접근성 노드 */
class FakeNode(
    override var text: String? = null,
    override val className: String? = "android.view.View",
    override var isClickable: Boolean = false,
    override var isEnabled: Boolean = true,
    override var isVisible: Boolean = true,
    override var bounds: Rect = Rect(0, 0, 100, 50),
    override val desc: String? = null,
    override val viewId: String? = null,
) : UiNode {
    override var parent: UiNode? = null
    val kids = ArrayList<FakeNode>()
    override val children: List<UiNode> get() = kids
    fun add(vararg c: FakeNode): FakeNode { c.forEach { it.parent = this; kids += it }; return this }
    fun remove(c: FakeNode) { kids.remove(c) }
}

object Chrome {
    /** 크롬 화면 구조: 주소창(EditText) + 툴바 + WebView(페이지) */
    fun window(web: FakeNode, url: String = "nc.skons.co.kr/r/Glk9CtkGhm"): FakeNode =
        FakeNode(className = "android.widget.FrameLayout", bounds = Rect(0, 0, 1080, 2340)).add(
            FakeNode(className = "android.view.ViewGroup", bounds = Rect(0, 0, 1080, 150)).add(
                FakeNode(text = url, className = "android.widget.EditText", isClickable = true, bounds = Rect(150, 20, 900, 130)),
                FakeNode(desc = "탭 전환", className = "android.widget.ImageButton", isClickable = true, bounds = Rect(920, 20, 1060, 130)),
            ),
            web,
        )

    fun webView(vararg content: FakeNode) =
        FakeNode(text = "출동 시스템", className = "android.webkit.WebView", bounds = Rect(0, 150, 1080, 2340)).add(*content)
}
