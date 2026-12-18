package com.nightcall.dispatch

/**
 * 문자 본문에서 출동 링크를 뽑아내는 순수 로직 (안드로이드 의존성 없음 → 단위테스트 가능).
 */
object MessageParser {

    data class Rules(
        val keyword: String = "출동 요청",
        val urlPrefix: String = "https://nc.skons.co.kr",
        /** 비어있으면 모든 번호 허용. 쉼표로 여러개 */
        val senderFilter: String = "",
    )

    private val URL_RE = Regex("""https?://[^\s<>"'`]+""", RegexOption.IGNORE_CASE)
    // 링크 중간에 줄바꿈/공백이 끼어 들어온 경우 이어붙이기 (예: ".../r\n/Glk9CtkGhm")
    private val BROKEN_URL_RE = Regex("""(https?://\S+?)\s+(/\S+)""", RegexOption.IGNORE_CASE)
    private val TRAILING = charArrayOf('.', ',', ';', ':', '!', '?', ')', ']', '}', '>', '\'', '"', '）', '」', '』', '…')

    fun normalize(s: String): String = s.replace(Regex("\\s+"), "")

    fun digits(s: String?): String = s?.filter { it.isDigit() } ?: ""

    fun senderAllowed(sender: String?, filter: String): Boolean {
        val wanted = filter.split(',', ' ', ';').map { digits(it) }.filter { it.isNotEmpty() }
        if (wanted.isEmpty()) return true
        var d = digits(sender)
        if (d.startsWith("82")) d = "0" + d.substring(2) // +82-2-... → 02-...
        return wanted.any { w -> d == w || d.endsWith(w) || w.endsWith(d) && d.length >= 8 }
    }

    /** 조건에 맞으면 출동 링크, 아니면 null */
    fun extractDispatchUrl(body: String?, sender: String?, rules: Rules): String? {
        if (body.isNullOrBlank()) return null
        if (!senderAllowed(sender, rules.senderFilter)) return null
        val kw = normalize(rules.keyword)
        if (kw.isNotEmpty() && !normalize(body).contains(kw)) return null
        return findUrl(body, rules.urlPrefix)
    }

    fun findUrl(body: String, prefix: String): String? {
        val candidates = sequenceOf(body, BROKEN_URL_RE.replace(body) { m ->
            // 접두사로 시작하는 링크만 이어붙임
            if (matchesPrefix(m.groupValues[1], prefix)) m.groupValues[1] + m.groupValues[2] else m.value
        })
        var best: String? = null
        for (text in candidates) {
            for (m in URL_RE.findAll(text)) {
                // 알림 미리보기처럼 '…' / '...' 로 잘린 링크는 버림 (잘못된 주소로 열리는 것 방지)
                if (m.value.contains('…') || m.value.endsWith("...") || text.getOrNull(m.range.last + 1) == '…') continue
                val url = m.value.trimEnd(*TRAILING)
                if (matchesPrefix(url, prefix) && (best == null || url.length > best.length)) best = url
            }
        }
        return best
    }

    /** "https://nc.skons.co.kr" 접두사 + 반드시 경로/끝이 이어져야 함 (nc.skons.co.kr.evil.com 차단) */
    fun matchesPrefix(url: String, prefix: String): Boolean {
        val p = prefix.trim().trimEnd('/')
        if (p.isEmpty()) return true
        if (!url.startsWith(p, ignoreCase = true)) return false
        if (url.length == p.length) return true
        val next = url[p.length]
        return next == '/' || next == '?' || next == '#'
    }
}
