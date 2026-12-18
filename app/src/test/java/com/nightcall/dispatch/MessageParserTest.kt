package com.nightcall.dispatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageParserTest {
    private val rules = MessageParser.Rules()

    @Test fun `스크린샷과 같은 출동 요청 문자`() {
        assertEquals(
            "https://nc.skons.co.kr/r/Glk9CtkGhm",
            MessageParser.extractDispatchUrl("출동 요청: https://nc.skons.co.kr/r/Glk9CtkGhm", "02-6123-2188", rules)
        )
    }

    @Test fun `Web발신 머리말과 주소 내용이 같이 온 MMS`() {
        val body = "[Web발신]\n주소 : 강원 ○○군 ○○면 ○○리 1-1\n내용 : 종말주 중계기 스파크 발생에 따른 확인요청\n출동 요청: https://nc.skons.co.kr/r/Glk9CtkGhm"
        assertEquals("https://nc.skons.co.kr/r/Glk9CtkGhm", MessageParser.extractDispatchUrl(body, "0261232188", rules))
    }

    @Test fun `발신번호가 바뀌어도 동작`() {
        for (n in listOf("02-6123-2188", "1588-0000", "+82-2-555-1234", "010-1111-2222", null)) {
            assertEquals("https://nc.skons.co.kr/r/X1", MessageParser.extractDispatchUrl("출동 요청: https://nc.skons.co.kr/r/X1", n, rules))
        }
    }

    @Test fun `띄어쓰기 없는 출동요청도 인식`() {
        assertEquals("https://nc.skons.co.kr/r/A", MessageParser.extractDispatchUrl("출동요청:https://nc.skons.co.kr/r/A", "x", rules))
    }

    @Test fun `출동 요청 문구가 없으면 무시`() {
        assertNull(MessageParser.extractDispatchUrl("[Web발신]\n주소 : 강원\n내용 : 확인요청", "0261232188", rules))
        assertNull(MessageParser.extractDispatchUrl("공지: https://nc.skons.co.kr/r/A", "0261232188", rules))
    }

    @Test fun `다른 도메인 링크는 무시 (피싱 차단)`() {
        assertNull(MessageParser.extractDispatchUrl("출동 요청: https://nc.skons.co.kr.evil.com/r/x", "1", rules))
        assertNull(MessageParser.extractDispatchUrl("출동 요청: https://evil.com/?u=https://nc.skons.co.kr", "1", rules))
        assertNull(MessageParser.extractDispatchUrl("출동 요청: http://nc.skons.co.kr/r/x", "1", rules))
        assertNull(MessageParser.extractDispatchUrl("출동 요청: https://xnc.skons.co.kr/r/x", "1", rules))
    }

    @Test fun `문장부호 꼬리 제거`() {
        assertEquals("https://nc.skons.co.kr/r/Q9", MessageParser.extractDispatchUrl("출동 요청: https://nc.skons.co.kr/r/Q9.", "1", rules))
        assertEquals("https://nc.skons.co.kr/r/Q9", MessageParser.extractDispatchUrl("출동 요청(https://nc.skons.co.kr/r/Q9)", "1", rules))
    }

    @Test fun `링크 중간 줄바꿈 이어붙이기`() {
        assertEquals("https://nc.skons.co.kr/r/Glk9CtkGhm", MessageParser.extractDispatchUrl("출동 요청: https://nc.skons.co.kr/r\n/Glk9CtkGhm", "1", rules))
    }

    @Test fun `대소문자 무관 도메인`() {
        assertEquals("HTTPS://NC.SKONS.CO.KR/r/Z", MessageParser.extractDispatchUrl("출동 요청: HTTPS://NC.SKONS.CO.KR/r/Z", "1", rules))
    }

    @Test fun `발신번호 제한 옵션`() {
        val r = rules.copy(senderFilter = "02-6123-2188, 15880000")
        assertTrue(MessageParser.senderAllowed("0261232188", r.senderFilter))
        assertTrue(MessageParser.senderAllowed("+82261232188", r.senderFilter))
        assertTrue(MessageParser.senderAllowed("1588-0000", r.senderFilter))
        assertFalse(MessageParser.senderAllowed("01099998888", r.senderFilter))
        assertNull(MessageParser.extractDispatchUrl("출동 요청: https://nc.skons.co.kr/r/A", "01099998888", r))
    }

    @Test fun `빈 문자`() {
        assertNull(MessageParser.extractDispatchUrl(null, "1", rules))
        assertNull(MessageParser.extractDispatchUrl("   ", "1", rules))
    }

    @Test fun `알림 미리보기처럼 잘린 링크는 무시`() {
        assertNull(MessageParser.extractDispatchUrl("출동 요청: https://nc.skons.co.kr/r/…", "1", rules))
        assertNull(MessageParser.extractDispatchUrl("출동 요청: https://nc.skons.co.kr/r/nV4k…", "1", rules))
        assertNull(MessageParser.extractDispatchUrl("출동 요청: https://nc.skons.co.kr/r/nV4k...", "1", rules))
        assertEquals("https://nc.skons.co.kr/r/nV4kfRMctZ", MessageParser.extractDispatchUrl("출동 요청: https://nc.skons.co.kr/r/nV4kfRMctZ", "1", rules))
    }
}
