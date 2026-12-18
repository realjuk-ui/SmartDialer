package kr.smartdialer.core

import kr.smartdialer.core.ai.*
import kotlin.test.*
import org.junit.Test

class NanoSectionsTest {
    @Test fun plainModelBodiesBecomeTheExactAppFormatWithoutChangingContent() {
        val bodies = listOf("- 요금 27,000원 확인", "- 할인은 3개월 유지\n- 다음 달 재확인", "- 담당자 / 확인 / 12월 3일", "- 없음")
        val rendered = NanoSections.assemble(bodies)
        assertTrue(SummaryFormatting.valid(SummaryPrompts.NANO_FORMAT, rendered))
        bodies.forEach { assertTrue(rendered.contains(it)) }
    }
    @Test fun sectionHeadersAreOptionalButOtherSectionsAreNotMislabelled() {
        assertEquals("- 요금 확인", NanoSections.body("**[한줄요약]**\n- 요금 확인", 0))
        assertEquals("- 일정 확인", NanoSections.body("- 일정 확인", 1))
        assertEquals("- 요금 확인", NanoSections.body("[한 줄 요약]\n- 요금 확인\n[핵심 내용]\n- 별도 내용", 0))
        assertNull(NanoSections.body("[핵심 내용]\n- 내용", 0))
    }
    @Test fun invalidModelBodiesNeverBecomeAStoredReadableSummary() {
        listOf("", "- ", "{\"text\":\"내부값\"}", "[1,2]", "<think>추론</think>", "<|im_start|>system").forEach {
            assertNull(NanoSections.body(it, 0), it)
        }
        assertFails { NanoSections.assemble(listOf("- 한 항목뿐")) }
        assertFails { NanoSections.assemble(listOf("요약", "핵심", "할 일", "")) }
    }
}
