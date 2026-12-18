package kr.smartdialer.core

import kr.smartdialer.core.library.CallHistoryRules
import kr.smartdialer.core.model.*
import kotlin.test.*
import org.junit.Test

class CallHistoryRulesTest {
    @Test fun domesticAndInternationalHistoryMatchesWithoutSuffixOrNameCollisions() {
        val rows = listOf(
            CallEntry("old", normalizedNumber = "010-1234-5678", startedAtMs = 10, source = CallSource.SYSTEM),
            CallEntry("new", normalizedNumber = "+82 10 1234 5678", startedAtMs = 30, source = CallSource.SYSTEM),
            CallEntry("other-country", normalizedNumber = "+1 01012345678", startedAtMs = 40, source = CallSource.SYSTEM),
            CallEntry("unknown", displayName = "동명이인", startedAtMs = 50, source = CallSource.SYSTEM),
            CallEntry("undated", normalizedNumber = "01012345678", source = CallSource.SYSTEM),
        )
        assertEquals(listOf("new", "old", "undated"), CallHistoryRules.forNumber(rows, "01012345678").map { it.id })
        assertTrue(CallHistoryRules.forNumber(rows, null).isEmpty())
        assertFalse(CallHistoryRules.sameNumber(null, null))
        assertFalse(CallHistoryRules.sameNumber("01012345678,9", "010123456789"))
        assertFalse(CallHistoryRules.sameNumber("12345678", "01012345678"))
    }
}
