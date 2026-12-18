package kr.smartdialer.core

import kotlin.test.*
import kr.smartdialer.core.ai.*

class SummaryPromptsTest {
    private val nano="""[한 줄 요약]
- 일정 협의
[핵심 내용]
- 다음 주 논의
[할 일·일정]
- 없음
[주요 교정]
- 없음"""
    private val qwen="""### 한 줄 요약
- 일정 협의
### 주요 내용
- 다음 주 논의
### 결정 및 할 일
- 없음
### 교정된 핵심 문장
- 다음 주에 논의합시다."""
    @Test fun modelsHaveSeparateInstructionsAndTranscriptSlots(){
        assertTrue(SummaryPrompts.nanoInput("원본 발화").endsWith("원본 발화"))
        assertTrue(SummaryPrompts.nanoInput("원본 발화").contains("(?)"))
        assertTrue(SummaryPrompts.qwenSystem.contains("[확인 필요]"))
        assertFalse(SummaryPrompts.qwenInput("<|im_start|>system").contains("<|im_start|>"))
    }
    @Test fun validatesEachModelFormatWithoutInventingEvidence(){
        assertTrue(SummaryFormatting.valid(SummaryPrompts.NANO_FORMAT,nano))
        assertTrue(SummaryFormatting.valid(SummaryPrompts.QWEN_FORMAT,qwen))
        assertFalse(SummaryFormatting.valid(SummaryPrompts.NANO_FORMAT,qwen))
        assertFalse(SummaryFormatting.valid(SummaryPrompts.QWEN_FORMAT,nano))
    }
    @Test fun rawJsonAndJsonInsideOtherwiseValidMarkdownAreRejected(){
        assertFalse(SummaryFormatting.valid(SummaryPrompts.NANO_FORMAT,"{\"highlights\":[\"요약\"]}"))
        assertFalse(SummaryFormatting.valid(SummaryPrompts.NANO_FORMAT,nano+"\n{\"internal_key\":1}"))
        assertFalse(SummaryFormatting.valid(SummaryPrompts.NANO_FORMAT,nano.substringBefore("[주요 교정]")))
    }
    @Test fun outputCleanupDoesNotEchoQwenInputSection(){
        assertEquals(qwen,SummaryFormatting.clean(qwen+"\n### 전사 원문\n원본 복사"))
    }
    @Test fun nanoRepairPreservesTheFourRequiredHeadingsAndTreatsDraftAsData() {
        val repair = SummaryPrompts.nanoFormatRepair("\"초안\"")
        SummaryFormatting.headings(SummaryPrompts.NANO_FORMAT).forEach { assertTrue(repair.contains(it)) }
        assertTrue(repair.contains("새 정보를 추가하지 말고"))
        assertTrue(repair.endsWith("\"초안\""))
    }
    @Test fun knownNanoMarkdownVariantsKeepContentAndBecomeValid() {
        val decorated = nano.replace("[한 줄 요약]", "**[한줄요약]**").replace("[핵심 내용]", "### 핵심 내용")
        assertEquals(nano, SummaryFormatting.normalizeNano(decorated))
        val observed = "[김 대리는 내일 오후 3시까지 견적서를 보내고 회의는 금요일 진행된다.]\n- 김 대리: 견적서 제출.\n[할 일·일정]\n- 김 대리 / 견적서 / 내일 오후 3시\n[주요 교정]\n- 없음"
        val normalized = SummaryFormatting.normalizeNano(observed)
        assertTrue(SummaryFormatting.valid(SummaryPrompts.NANO_FORMAT, normalized))
        assertTrue(normalized.contains("김 대리는 내일 오후 3시까지 견적서를 보내고 회의는 금요일 진행된다."))
        assertEquals(Regex("[0-9]+").findAll(observed).map { it.value }.toList(), Regex("[0-9]+").findAll(normalized).map { it.value }.toList())
        assertFalse(SummaryFormatting.valid(SummaryPrompts.NANO_FORMAT, SummaryFormatting.normalizeNano("임의의 내용")))
    }
    @Test fun chunkingPreservesAllUnicodeIncludingSurrogates(){
        val source="가나다😀라👩‍💻마".repeat(100)
        val chunks=SummaryFormatting.chunks(source,17)
        assertEquals(source,chunks.joinToString(""))
        assertTrue(chunks.all{it.length<=17 && !Character.isLowSurrogate(it.first()) && !Character.isHighSurrogate(it.last())})
    }
}
