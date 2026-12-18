package kr.smartdialer.core

import kr.smartdialer.core.ai.*
import kotlin.test.*

class LocalSummaryOutputTest {
    private val full="[한 줄 요약]\n- 방문 일정을 협의했다.\n[대화 내용]\n- 금요일 방문과 오만 원 비용을 안내했다."
    @Test fun observedExaoneResponseIsNotAcceptedWithAMissingSection() {
        val observed="</think></think>\n[한 줄 요약]\n- 금요일 방문 및 비용 오만원 확인"
        assertNull(LocalSummaryOutput.formatted(observed))
        assertEquals("- 금요일 방문 및 비용 오만원 확인",LocalSummaryOutput.section(observed,0))
        assertNull(LocalSummaryOutput.section(observed,1))
    }
    @Test fun knownMarkersAndHeadingsNormalizeWithoutChangingContent() {
        assertEquals(full,LocalSummaryOutput.formatted("</think></think>\n"+full))
        assertEquals(full,LocalSummaryOutput.formatted("<think>internal text</think>\n"+full))
        assertEquals(full,LocalSummaryOutput.formatted(full.replace("[한 줄 요약]","**[한 줄 요약]**").replace("[대화 내용]","### 대화 내용")))
    }
    @Test fun incompleteThoughtOrInternalPayloadIsNeverPresentedAsSummary() {
        assertNull(LocalSummaryOutput.formatted("<think>not finished\n"+full))
        assertNull(LocalSummaryOutput.section("{\"summary\":\"internal\"}",0))
        assertNull(LocalSummaryOutput.section("[\"internal\"]",1))
        assertNull(LocalSummaryOutput.formatted(full+"\n</think>"))
        assertNull(LocalSummaryOutput.section("- ",0))
    }
    @Test fun fallbackRequiresRealContentInBothSections() {
        val combined=LocalSummaryOutput.assemble(listOf("- 방문 일정 협의", "- 금요일 방문, 비용 오만 원.\n- 주소는 문자로 전달."))
        assertTrue(SummaryFormatting.valid(SummaryPrompts.CONVERSATION_FORMAT,combined))
        assertTrue(combined.contains("오만 원"))
        assertFailsWith<IllegalArgumentException> { LocalSummaryOutput.assemble(listOf("- 방문 일정 협의","")) }
    }
    @Test fun nativeFailureCodesHaveActionableMessages() {
        assertTrue(LocalSummaryOutput.reason("LOCAL_AI_MODEL_LOAD_FAILED").contains("로딩"))
        assertTrue(LocalSummaryOutput.reason("LOCAL_AI_OUTPUT_TRUNCATED").contains("길이"))
        assertTrue(LocalSummaryOutput.reason("LOCAL_SUMMARY_FORMAT").contains("항목"))
    }
}
