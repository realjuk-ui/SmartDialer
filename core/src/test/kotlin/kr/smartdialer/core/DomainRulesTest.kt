package kr.smartdialer.core

import kotlin.test.*
import kr.smartdialer.core.ai.AiPolicy
import kr.smartdialer.core.calling.*
import kr.smartdialer.core.model.*
import kr.smartdialer.core.ports.*
import kr.smartdialer.core.search.KoreanSearch
import java.text.Normalizer

class DomainRulesTest {
    @Test fun koreanKeypadMatchesPrd() {
        assertEquals("408", KoreanSearch.t9("김민수"))
        assertEquals("846", KoreanSearch.t9("홍길동"))
        assertEquals("8899", KoreanSearch.t9("삼성전자"))
        assertEquals("846", KoreanSearch.t9(Normalizer.normalize("홍길동", Normalizer.Form.NFD)))
        assertEquals("440", KoreanSearch.t9("ㄲㅋㅁ"))
        assertEquals("11", KoreanSearch.t9("까가", mapOf('ㄱ' to '1')))
    }
    @Test fun mixedAndInitialSearch() {
        val row = ContactSearchRow("contact", "김민수", listOf("010-1234-5678"))
        assertNotNull(KoreanSearch.rank(row, "김ㅁㅅ"))
        assertNotNull(KoreanSearch.rank(row, "ㄱㅁㅅ"))
        assertNotNull(KoreanSearch.rank(row, "\u1100\u1106\u1109"))
        assertEquals(0, KoreanSearch.rank(row, "408"))
        assertNotNull(KoreanSearch.rank(row, "0101234"))
        assertNull(KoreanSearch.rank(row, ""))
        assertNull(KoreanSearch.rank(row, "홍길동"))
        assertEquals(0, KoreanSearch.rank(row, "108", mapOf('ㄱ' to '1')))
    }
    @Test fun specialDialActionsAndTwoDigitSpeedDial() {
        assertEquals(Outcome.Ok(LongPressAction.InsertPlus), SpeedDialPolicy.longPress("", '0'))
        assertEquals(Outcome.Ok(LongPressAction.Voicemail), SpeedDialPolicy.longPress("", '1'))
        assertEquals(Outcome.Ok(LongPressAction.SpeedDial(20)), SpeedDialPolicy.longPress("2", '0'))
        assertIs<Outcome.Err>(SpeedDialPolicy.longPress("0", '2'))
        assertIs<Outcome.Err>(SpeedDialPolicy.longPress("22", '2'))
    }
    @Test fun dialStringValidationPreservesServiceCodes() {
        assertTrue(KoreanSearch.validDialString("*123#"))
        assertTrue(KoreanSearch.validDialString("+821012345678"))
        assertFalse(KoreanSearch.validDialString("010+1234"))
        assertFalse(KoreanSearch.validDialString("+"))
        assertFalse(KoreanSearch.validDialString("tel:112"))
    }
    private val idle = RuntimeState(true, 0, true, true, true, false, false)
    @Test fun aiNeverStartsOnUnknownCallsOrDuringCalls() {
        assertEquals("CALL_STATE_UNKNOWN", AiPolicy.blocked(JobKind.TRANSCRIBE, idle.copy(callsKnown = false), false))
        assertEquals("CALL_IN_PROGRESS", AiPolicy.blocked(JobKind.TRANSCRIBE, idle.copy(callCount = 1), false))
        assertEquals("THERMAL_LIMIT", AiPolicy.blocked(JobKind.TRANSCRIBE, idle.copy(thermalSevere = true), false))
    }
    @Test fun nanoRequiresForegroundAndBulkRequiresCharging() {
        assertEquals("FOREGROUND_REQUIRED", AiPolicy.blocked(JobKind.SUMMARIZE, idle.copy(screenOn = false), false))
        assertEquals("FOREGROUND_REQUIRED", AiPolicy.blocked(JobKind.CORRECT, idle.copy(foreground = false), false))
        assertEquals("WAITING_FOR_CHARGER", AiPolicy.blocked(JobKind.TRANSCRIBE, idle.copy(charging = false), true))
        assertNull(AiPolicy.blocked(JobKind.TRANSCRIBE, idle.copy(foreground = false), false))
    }
    @Test fun engineFallbackRequiresLanguageAndFileInput() {
        val ready = Capability(Availability.READY, "available")
        val caps = listOf(
            SpeechCapability(SpeechEngine.MLKIT_BASIC, ready, setOf("ko-KR"), true),
            SpeechCapability(SpeechEngine.MLKIT_ADVANCED, ready, setOf("en-US"), true),
            SpeechCapability(SpeechEngine.GOOGLE_ON_DEVICE, ready, setOf("ko-KR"), false))
        assertEquals(listOf(SpeechEngine.MLKIT_BASIC), AiPolicy.speechOrder(caps, "ko-KR"))
    }
    @Test fun timingMustBeEvidenceBasedAndSummaryMustCiteOriginalSegments() {
        assertFalse(AiPolicy.validTranscript(TranscriptResult(SpeechEngine.MLKIT_BASIC, "1", "ko-KR",
            listOf(TranscriptSegment(0, "내용", 100, 10)))))
        val transcript = TranscriptResult(SpeechEngine.MLKIT_BASIC, "1", "ko-KR", listOf(TranscriptSegment(0, "회의는 내일 진행합니다")))
        val point = SummaryPoint("회의 예정", listOf(Evidence(0, "회의")))
        val summary = SummaryResult("Gemini Nano", "1", listOf(point, point, point), emptyList(), emptyList())
        assertTrue(AiPolicy.validSummary(summary, transcript))
        assertFalse(AiPolicy.validSummary(summary.copy(highlights = listOf(point.copy(evidence = listOf(Evidence(0, "없는 금액"))), point, point)), transcript))
    }
}
