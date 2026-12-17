package com.nightcall.dispatch

import kotlin.random.Random

/** 버튼을 누르기 전 대기시간 계산 (순수 로직 → 단위테스트) */
object ClickTiming {
    /** 최소~최대 초 사이 무작위(같으면 고정). 잘못된 값은 0~60초로 보정 */
    fun pickDelayMs(minSec: Float, maxSec: Float, rnd: Random = Random.Default): Long {
        val lo = minSec.coerceIn(0f, 60f)
        val hi = maxSec.coerceIn(0f, 60f).coerceAtLeast(lo)
        val ms = if (hi - lo < 0.001f) lo * 1000 else (lo + rnd.nextFloat() * (hi - lo)) * 1000
        return ms.toLong()
    }

    /** "1.5" "1,5" " 2 " → 초. 실패 시 null */
    fun parseSec(s: String): Float? = s.trim().replace(',', '.').toFloatOrNull()?.takeIf { it >= 0f && it <= 60f }

    fun label(minSec: Float, maxSec: Float): String = when {
        maxSec <= 0f -> "즉시"
        maxSec - minSec < 0.001f -> "${fmt(minSec)}초 후"
        else -> "${fmt(minSec)}~${fmt(maxSec)}초 사이 무작위"
    }

    private fun fmt(f: Float) = if (f % 1f == 0f) f.toInt().toString() else "%.1f".format(f)
}
