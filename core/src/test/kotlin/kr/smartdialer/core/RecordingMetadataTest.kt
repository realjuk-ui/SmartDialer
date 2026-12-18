package kr.smartdialer.core

import kr.smartdialer.core.model.*
import kr.smartdialer.core.ports.ContactSearchRow
import kr.smartdialer.core.recording.RecordingFileRules as Rules
import kr.smartdialer.core.recording.RecordingMetadata
import org.junit.Assert.*
import org.junit.Test

class RecordingMetadataTest {
    private fun contact(name: String = "김민수", numbers: List<String> = listOf("01012345678"), key: String = "one") =
        ContactSearchRow(key, name, numbers)

    @Test fun lateContactRegistrationReclassifiesSavedRestoredRecordingWithoutFilenameMetadata() {
        val detection = Rules.detect("이전 앱 파일.mp3", Rules.presets())
        val linked = CallEntry("restored", normalizedNumber = "+821012345678", startedAtMs = 1000,
            source = CallSource.RESTORED, displayName = null)
        val metadata = RecordingMetadata.resolve(detection, linked)
        assertTrue(metadata.confirmed)
        assertEquals("01012345678", metadata.number)
        assertEquals("ETC", Rules.plan("이전 앱 파일.mp3", metadata.number, metadata.timeMs, emptyList()).folder)
        val current = Rules.plan("이전 앱 파일.mp3", metadata.number, metadata.timeMs, listOf("새 연락처"))
        assertEquals("새 연락처_01012345678", current.folder)
        assertTrue(current.filename.startsWith("새 연락처_01012345678_"))
    }
    @Test fun exactNameWithOneDistinctNumberCanResolveNameOnlyFile() {
        val detection = Rules.detect("김민수 2025-04-04 16-14-41.m4a", Rules.presets())
        val result = RecordingMetadata.resolve(detection, null, listOf(contact(numbers = listOf("010-1234-5678", "+821012345678"))))
        assertTrue(result.confirmed)
        assertEquals("01012345678", result.number)
    }
    @Test fun nameAmbiguityMultipleNumbersAndPartialMatchesNeedReview() {
        val detection = Rules.detect("김민수 2025-04-04 16-14-41.m4a", Rules.presets())
        val ambiguous = listOf(
            listOf(contact(), contact(key = "two", numbers = listOf("01098765432"))),
            listOf(contact(numbers = listOf("01012345678", "01098765432"))),
            listOf(contact(name = "김민수 회사")), emptyList())
        ambiguous.forEach { assertFalse(RecordingMetadata.resolve(detection, null, it).confirmed) }
    }
    @Test fun conflictingSavedAndFilenameNumbersNeedReviewButEquivalentCountryCodesDoNot() {
        val detection = Rules.detect("01012345678_20261130_143025.m4a", Rules.presets())
        val linked = CallEntry("saved", normalizedNumber = "01098765432", startedAtMs = 1000, source = CallSource.SYSTEM)
        assertFalse(RecordingMetadata.resolve(detection, linked).confirmed)
        assertTrue(RecordingMetadata.resolve(detection, linked.copy(normalizedNumber = "+82-10-1234-5678")).confirmed)
    }
    @Test fun koreanServiceNumbersDoNotAcquireAFalseLeadingZero() {
        assertEquals("114", Rules.normalizeNumber("+82114"))
        assertEquals("15881234", Rules.normalizeNumber("+8215881234"))
        assertEquals("01012345678", Rules.normalizeNumber("+8201012345678"))
        assertNull(Rules.normalizeNumber("+12125551234"))
    }
}
