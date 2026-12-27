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
        if (depth > 150) return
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

    /** 느슨한 일치에서 빼는 말 (버튼처럼 눌리더라도 출동하기 버튼이 아님) */
    private val LOOSE_EXCLUDES = listOf("취소", "철회", "불가", "안내", "방법", "설명", "눌러", "누르", "버튼", "클릭", "터치")

    /** 눌리는 노드(버튼/링크)인지 — 느슨한 일치는 이런 노드에만 허용 */
    private fun looksPressable(n: UiNode) = n.isClickable || n.className?.contains("Button") == true

    /**
     * 출동 버튼: 웹 페이지(WebView) 안에서만 찾음 (주소창/탭 제목 제외)
     * 1) 정확히 일치 / 앞뒤 기호만  2) 버튼·링크 노드면 "출동하기 (20:47까지)" 처럼 글이 더 붙어도 인정 (점수 낮게)
     */
    fun findMain(roots: List<UiNode>, targets: List<String>, excludes: List<String> = listOf("취소")): Hit? {
        var best: Hit? = null
        var bestScore = Int.MIN_VALUE
        for (r in roots) walk(r) { n, inWeb ->
            if (!inWeb || isWebView(n) || isEditable(n)) return@walk  // 화면 밖(스크롤 필요) 버튼도 포함
            val t = label(n)
            var loose = false
            val w = textMatches(t, targets, excludes) ?: run {
                if (t.isEmpty() || t.length > 50 || !looksPressable(n)) return@run null
                if (LOOSE_EXCLUDES.any { t.contains(it) }) return@run null
                targets.map { norm(it) }.firstOrNull { it.isNotEmpty() && t.contains(it) && t.length <= it.length + 30 }
                    ?.also { loose = true }
            } ?: return@walk
            val target = clickTarget(n, w)
            val exact = t == w
            val area = target.bounds.width().toLong() * target.bounds.height()
            val score = (if (exact) 1_000_000 else 0) + (if (target.isClickable) 500_000 else 0) +
                (if (n.isVisible) 2_000_000 else 0) - (if (loose) 900_000 else 0) - area.coerceAtMost(499_999).toInt()
            if (score > bestScore) { bestScore = score; best = Hit(n, t, target, exact, true) }
        }
        return best
    }

    /** 진단용: 페이지 안에서 '출동'/확인 글자가 들어간 노드들 (못 찾았을 때 기록에 남김) */
    fun describeCandidates(roots: List<UiNode>, words: List<String>, max: Int = 8): String {
        val out = ArrayList<String>()
        val keys = words.map { norm(it) }.filter { it.isNotEmpty() } + "출동"
        for (r in roots) walk(r) { n, inWeb ->
            if (out.size >= max || !inWeb || isWebView(n)) return@walk
            val t = label(n)
            if (t.isEmpty() || keys.none { t.contains(it) }) return@walk
            val flags = buildString {
                append(n.className?.substringAfterLast('.') ?: "?")
                if (n.isClickable) append(",눌림")
                if (!n.isEnabled) append(",비활성")
                if (!n.isVisible) append(",화면밖")
            }
            out += "'${t.take(30)}'($flags)"
        }
        return if (out.isEmpty()) "없음" else out.joinToString(" / ")
    }

    private val CONFIRM_EXCLUDES = listOf("취소", "아니", "닫기")

    /**
     * 확인 버튼 글자 판정: 정확히 일치 / 앞뒤에 기호만 / "예, 출동합니다" 처럼 단어 뒤에 띄어쓰기·쉼표 후 짧은 말.
     * "예약", "네이버" 처럼 단어에 글자가 바로 붙은 건 제외. 취소/아니오/닫기 포함도 제외.
     */
    fun confirmMatch(raw: String?, words: List<String>): String? {
        val t = norm(raw)
        if (t.isEmpty() || t.length > 16) return null
        if (CONFIRM_EXCLUDES.any { t.contains(it) }) return null
        for (w in words.map { norm(it) }.filter { it.isNotEmpty() }) {
            if (t == w) return w
            if (t.length <= w.length + 8 && t.contains(w) && !LETTER.containsMatchIn(t.replace(w, ""))) return w
            val r = raw!!.trim()
            if (r.startsWith(w) && r.length > w.length && !LETTER.matches(r.substring(w.length, w.length + 1)) && t.length <= 12) return w
        }
        return null
    }

    /**
     * 확인 버튼: (1) 웹 밖 = 브라우저의 confirm() 팝업 버튼 → 바로 인정
     *           (2) 웹 안 = 클릭 전에는 (보이는 상태로) 없던 '확인/예/네' 가 새로 생긴 경우 (페이지 팝업)
     *           (3) 웹 안 = 팝업 안에 새로 생긴 '출동하기' 같은 2차 버튼 (mainTexts)
     *           allowBefore = true 면 클릭 전부터 있던 '확인/예/네' 도 인정 (미리 숨겨둔 팝업 대비)
     */
    fun findConfirm(roots: List<UiNode>, confirmTexts: List<String>, before: Set<String>,
                    mainTexts: List<String> = emptyList(), allowBefore: Boolean = false): Hit? {
        var found: Hit? = null
        var foundScore = Int.MIN_VALUE
        for (r in roots) walk(r) { n, inWeb ->
            if (!n.isVisible || isEditable(n) || isWebView(n)) return@walk
            val raw = n.text?.takeIf { it.isNotBlank() } ?: n.desc
            val isNew = !inWeb || key(n) !in before
            var w = confirmMatch(raw, confirmTexts)
            var score = 0
            if (w != null) {
                if (!isNew && !allowBefore) w = null
                else score = (if (!inWeb) 4 else 0) + (if (isNew) 2 else 0) + (if (label(n) == norm(w)) 1 else 0)
            }
            if (w == null && inWeb && isNew && mainTexts.isNotEmpty()) {
                w = textMatches(label(n), mainTexts, listOf("취소"))
                score = 0
            }
            if (w == null) return@walk
            if (score > foundScore) { foundScore = score; found = Hit(n, label(n), clickTarget(n, w), label(n) == norm(w), inWeb) }
        }
        return found
    }

    /** 클릭 전에 '보이던' 확인·출동 계열 노드 목록 (나중에 새로 생긴 팝업 구분용) */
    fun confirmKeys(roots: List<UiNode>, confirmTexts: List<String>, mainTexts: List<String> = emptyList()): Set<String> {
        val set = HashSet<String>()
        for (r in roots) walk(r) { n, inWeb ->
            if (!inWeb || !n.isVisible || isWebView(n)) return@walk
            val raw = n.text?.takeIf { it.isNotBlank() } ?: n.desc
            if (confirmMatch(raw, confirmTexts) != null || textMatches(label(n), mainTexts, listOf("취소")) != null) set += key(n)
        }
        return set
    }

    /** 눌렀더니 새로 나타난 성공 문구 (클릭 전 페이지에 없던 것만) */
    val SUCCESS_PHRASES = listOf("확정되었습니다", "완료되었습니다", "접수되었습니다", "신청되었습니다", "등록되었습니다")
    fun newSuccess(before: String, now: String): Boolean {
        val b = norm(before); val n = norm(now)
        return SUCCESS_PHRASES.any { n.contains(it) && !b.contains(it) }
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
