package com.nightcall.dispatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ClickTimingTest {
    @Test fun `즉시`() = assertEquals(0L, ClickTiming.pickDelayMs(0f, 0f))

    @Test fun `고정 대기`() {
        assertEquals(1500L, ClickTiming.pickDelayMs(1.5f, 1.5f))
        assertEquals(5000L, ClickTiming.pickDelayMs(5f, 5f))
    }

    @Test fun `무작위 범위 안`() {
        val r = Random(42)
        repeat(500) {
            val d = ClickTiming.pickDelayMs(2f, 4f, r)
            assertTrue("$d", d in 2000L..4000L)
        }
    }

    @Test fun `잘못된 값 보정`() {
        assertEquals(3000L, ClickTiming.pickDelayMs(3f, 1f))   // 최대<최소 → 최소로
        assertEquals(0L, ClickTiming.pickDelayMs(-5f, -1f))
        assertEquals(60000L, ClickTiming.pickDelayMs(999f, 999f))
    }

    @Test fun `입력 파싱`() {
        assertEquals(1.5f, ClickTiming.parseSec(" 1.5 "))
        assertEquals(1.5f, ClickTiming.parseSec("1,5"))
        assertEquals(0f, ClickTiming.parseSec("0"))
        assertNull(ClickTiming.parseSec("abc"))
        assertNull(ClickTiming.parseSec("-1"))
        assertNull(ClickTiming.parseSec("61"))
    }

    @Test fun `표시 문구`() {
        assertEquals("즉시", ClickTiming.label(0f, 0f))
        assertEquals("1초 후", ClickTiming.label(1f, 1f))
        assertEquals("2~4초 사이 무작위", ClickTiming.label(2f, 4f))
        assertEquals("1.5초 후", ClickTiming.label(1.5f, 1.5f))
    }
}
