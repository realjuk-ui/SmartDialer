package kr.smartdialer.core

import kotlin.test.*
import kr.smartdialer.core.ai.*

class ConversationSummaryTest {
    @Test fun conversationOutputAndLegacySummariesStayDistinct() {
        val current="[한 줄 요약]\n- 수리 방문 협의\n[대화 내용]\n- 금요일 방문, 비용 오만 원 안내"
        assertTrue(SummaryFormatting.valid(SummaryPrompts.CONVERSATION_FORMAT,current))
        assertFalse(SummaryFormatting.valid(SummaryPrompts.NANO_FORMAT,current))
        assertFalse(SummaryFormatting.valid(SummaryPrompts.CONVERSATION_FORMAT,"[한 줄 요약]\n- 금요일\n[대화 내용]\n"))
        assertFalse(SummaryFormatting.valid(SummaryPrompts.CONVERSATION_FORMAT,current+"\n{\"hidden\":1}"))
        val prompt=SummaryPrompts.conversation("확인되지 않은 숫자 12345")
        assertTrue(prompt.endsWith("확인되지 않은 숫자 12345"))
        assertTrue(prompt.contains("화자를 추측하지"))
        assertTrue(prompt.contains("임의로 고치지"))
    }
    @Test fun adapterRetainsEveryLongCallChunkAndRejectsInternalPayloads() {
        val input=("한국어 대화 내용 😀\n".repeat(1000))+"통화의 마지막 확인"
        val chunks=SummaryFormatting.chunks(input,900)
        assertEquals(input,chunks.joinToString(""))
        assertTrue(chunks.last().endsWith("통화의 마지막 확인"))
        assertTrue(SummaryFormatting.valid(SummaryPrompts.ADAPTER_FORMAT,"- 금요일 수리 방문, 비용 오만 원을 안내했다."))
        assertFalse(SummaryFormatting.valid(SummaryPrompts.ADAPTER_FORMAT,"{\"summary\":\"숨겨진 결과\"}"))
    }
}
