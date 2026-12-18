package kr.smartdialer.core

import kr.smartdialer.core.recording.AutoRecordingPolicy
import kr.smartdialer.core.recording.AutoRecordingScope
import kotlin.test.*
import org.junit.Test

class AutoRecordingPolicyTest {
    @Test fun masterOffAlwaysDisablesAutomaticRecording() {
        AutoRecordingScope.entries.forEach { scope ->
            assertFalse(AutoRecordingPolicy.shouldRecord(false, scope, listOf("01012345678"), "01012345678"))
        }
    }
    @Test fun allModeAllowsKnownValidNumbersWithoutASelection() {
        assertTrue(AutoRecordingPolicy.shouldRecord(true, AutoRecordingScope.ALL, emptyList(), "010-1234-5678"))
        assertTrue(AutoRecordingPolicy.shouldRecord(true, AutoRecordingScope.ALL, emptyList(), "+12025550127"))
        assertFalse(AutoRecordingPolicy.shouldRecord(true, AutoRecordingScope.ALL, emptyList(), null))
        assertFalse(AutoRecordingPolicy.shouldRecord(true, AutoRecordingScope.ALL, emptyList(), "01012345678,9"))
        assertFalse(AutoRecordingPolicy.shouldRecord(true, AutoRecordingScope.ALL, emptyList(), "*123#"))
    }
    @Test fun selectedModeIsEmptyUntilTheUserChoosesAndMatchesInternationalForm() {
        assertFalse(AutoRecordingPolicy.shouldRecord(true, AutoRecordingScope.SELECTED, emptyList(), "01012345678"))
        assertTrue(AutoRecordingPolicy.shouldRecord(true, AutoRecordingScope.SELECTED, listOf("010-1234-5678"), "+821012345678"))
        assertTrue(AutoRecordingPolicy.shouldRecord(true, AutoRecordingScope.SELECTED, listOf("+821012345678"), "01012345678"))
    }
    @Test fun neverMatchesOnlyNameSuffixOrAnotherCountry() {
        val selected = listOf("01012345678")
        listOf("12345678", "+101012345678", "01012345679", "01012345678,9").forEach {
            assertFalse(AutoRecordingPolicy.shouldRecord(true, AutoRecordingScope.SELECTED, selected, it))
        }
    }
}
