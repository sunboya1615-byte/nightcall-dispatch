package com.nightcall.dispatch

import android.graphics.Rect

/** 접근성 트리 노드 추상화 (실제: AccessibilityNodeInfo, 테스트: 가짜 노드) */
interface UiNode {
    val text: String?
    val desc: String?
    val className: String?
    val viewId: String?
    val isClickable: Boolean
    val isEnabled: Boolean
    val isVisible: Boolean
    val bounds: Rect
    val parent: UiNode?
    val children: List<UiNode>
}

/**
 * 브라우저(크롬/삼성인터넷) 화면에서 출동 버튼·확인 버튼 찾기.
 * clicker.js 와 같은 규칙: 정확히 일치 or 앞뒤에 기호만 붙은 경우, '취소' 포함은 제외.
 */
object NodeMatcher {
    private val LETTER = Regex("[가-힣A-Za-z0-9]")
    val CLOSED_PHRASES = listOf("마감되었습니다", "(마감됨)", "모집이마감", "종료되었습니다")

    data class Hit(val node: UiNode, val text: String, val clickTarget: UiNode, val exact: Boolean, val inWeb: Boolean)

    fun norm(s: String?) = s?.replace(Regex("\\s+"), "") ?: ""

    fun label(n: UiNode): String = norm(n.text).ifEmpty { norm(n.desc) }

    fun textMatches(t: String, wanted: List<String>, excludes: List<String>): String? {
        if (t.isEmpty() || t.length > 40) return null
        for (w in wanted.map { norm(it) }.filter { it.isNotEmpty() }) {
            val exact = t == w
            if (!exact) {
                if (!t.contains(w) || t.length > w.length + 8) continue
                if (LETTER.containsMatchIn(t.replace(w, ""))) continue
            }
            if (excludes.any { e -> e.isNotEmpty() && t.contains(e) && !w.contains(e) }) continue
            return w
        }
        return null
    }

    fun isWebView(n: UiNode) = n.className == "android.webkit.WebView"
    private fun isEditable(n: UiNode) = n.className?.contains("EditText") == true

    fun walk(n: UiNode, depth: Int = 0, inWeb: Boolean = false, f: (UiNode, Boolean) -> Unit) {
        if (depth > 60) return
        val web = inWeb || isWebView(n)
        f(n, web)
        for (c in n.children) walk(c, depth + 1, web, f)
    }

    /** 누를 대상: 자신이 clickable 이면 자신, 아니면 가까운 clickable 조상 (글자가 크게 늘지 않는 범위) */
    fun clickTarget(n: UiNode, wanted: String): UiNode {
        var cur: UiNode? = n
        var i = 0
        while (cur != null && i < 6) {
            if (cur.isClickable) return cur
            if (isWebView(cur)) break
            cur = cur.parent; i++
        }
        return n
    }

    /** 출동 버튼: 웹 페이지(WebView) 안에서만 찾음 (주소창/탭 제목 제외) */
    fun findMain(roots: List<UiNode>, targets: List<String>, excludes: List<String> = listOf("취소")): Hit? {
        var best: Hit? = null
        var bestScore = Int.MIN_VALUE
        for (r in roots) walk(r) { n, inWeb ->
            if (!inWeb || isWebView(n) || isEditable(n)) return@walk  // 화면 밖(스크롤 필요) 버튼도 포함
            val t = label(n)
            val w = textMatches(t, targets, excludes) ?: return@walk
            val target = clickTarget(n, w)
            val exact = t == w
            val area = target.bounds.width().toLong() * target.bounds.height()
            val score = (if (exact) 1_000_000 else 0) + (if (target.isClickable) 500_000 else 0) +
                (if (n.isVisible) 2_000_000 else 0) - area.coerceAtMost(499_999).toInt()
            if (score > bestScore) { bestScore = score; best = Hit(n, t, target, exact, true) }
        }
        return best
    }

    /**
     * 확인 버튼: (1) 웹 밖 = 브라우저의 confirm() 팝업 버튼 → 바로 인정
     *           (2) 웹 안 = 클릭 전에는 없던 '확인' 이 새로 생긴 경우만 (페이지 팝업)
     */
    fun findConfirm(roots: List<UiNode>, confirmTexts: List<String>, before: Set<String>): Hit? {
        var found: Hit? = null
        for (r in roots) walk(r) { n, inWeb ->
            if (found != null || !n.isVisible || isEditable(n) || isWebView(n)) return@walk
            val t = label(n)
            val w = confirmTexts.map { norm(it) }.firstOrNull { it.isNotEmpty() && it == t } ?: return@walk
            if (inWeb && key(n) in before) return@walk
            found = Hit(n, t, clickTarget(n, w), true, inWeb)
        }
        return found
    }

    /** 클릭 전 '확인' 계열 노드 목록 (나중에 새로 생긴 팝업 구분용) */
    fun confirmKeys(roots: List<UiNode>, confirmTexts: List<String>): Set<String> {
        val set = HashSet<String>()
        val wanted = confirmTexts.map { norm(it) }.filter { it.isNotEmpty() }
        for (r in roots) walk(r) { n, inWeb -> if (inWeb && label(n) in wanted) set += key(n) }
        return set
    }

    fun key(n: UiNode) = label(n) + "@" + n.bounds.toShortString()

    /** 페이지 글자 요약 (마감 판정/기록용) */
    fun pageText(roots: List<UiNode>): String {
        val sb = StringBuilder()
        for (r in roots) walk(r) { n, inWeb ->
            if (inWeb && !isWebView(n)) { val t = n.text ?: n.desc; if (!t.isNullOrBlank()) sb.append(t.trim()).append(' ') }
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    fun isClosed(page: String): Boolean { val f = norm(page); return CLOSED_PHRASES.any { f.contains(norm(it)) } }

    fun hasWebContent(roots: List<UiNode>): Boolean {
        var any = false
        for (r in roots) walk(r) { n, inWeb -> if (inWeb && !isWebView(n) && !(n.text ?: n.desc).isNullOrBlank()) any = true }
        return any
    }
}
