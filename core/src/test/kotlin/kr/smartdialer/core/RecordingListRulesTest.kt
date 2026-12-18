package kr.smartdialer.core

import kotlin.test.*
import kr.smartdialer.core.library.*
import kr.smartdialer.core.model.*

class RecordingListRulesTest {
    private fun recording(id: String, name: String, imported: Long, call: String? = null, duration: Long? = null, bytes: Long = 1) =
        Recording(id, call, "content://test/$id", name, "hash-$id", bytes, "audio/mp4", duration, importedAtMs = imported)
    private val calls = mapOf("call" to CallEntry("call", displayName = "김민서", normalizedNumber = "+821012345678", startedAtMs = 100, source = CallSource.SYSTEM))
    private val rows = listOf(recording("a", "나 회의.m4a", 1, "call", 500), recording("b", "가 메모.m4a", 30, duration = 100, bytes = 20), recording("c", "다 음성.m4a", 20))
    private fun ids(sort: RecordingSort, query: String = "") = RecordingListRules.select(rows, calls, query, sort).map { it.id }

    @Test fun timeUsesCallStartAndFallsBackToImportTime() {
        assertEquals(listOf("a", "b", "c"), ids(RecordingSort.NEWEST))
        assertEquals(listOf("c", "b", "a"), ids(RecordingSort.OLDEST))
        assertEquals(20L, RecordingListRules.time(rows.last(), calls))
    }
    @Test fun searchMatchesFilenameContactInitialsAndFormattedPhoneNumber() {
        assertEquals(listOf("b"), ids(RecordingSort.NEWEST, "메모"))
        assertEquals(listOf("a"), ids(RecordingSort.NEWEST, "ㄱㅁㅅ"))
        assertEquals(listOf("a"), ids(RecordingSort.NEWEST, "+82 (10) 1234-5678"))
        assertTrue(ids(RecordingSort.NEWEST, "없는파일").isEmpty())
        assertEquals(3, ids(RecordingSort.NEWEST, "  ").size)
    }
    @Test fun sortsNamesLengthsAndSizesWithoutMovingUnknownDurationFirst() {
        assertEquals(listOf("b", "a", "c"), ids(RecordingSort.NAME_ASC))
        assertEquals(listOf("c", "a", "b"), ids(RecordingSort.NAME_DESC))
        assertEquals(listOf("a", "b", "c"), ids(RecordingSort.LONGEST))
        assertEquals(listOf("b", "a", "c"), ids(RecordingSort.LARGEST))
    }
    @Test fun equalSortValuesHaveStableOrderIndependentOfStorageOrder() {
        val tied = listOf(recording("z", "같은이름", 10), recording("a", "같은이름", 10))
        RecordingSort.entries.forEach { sort ->
            assertEquals(listOf("a", "z"), RecordingListRules.select(tied, emptyMap(), "", sort).map { it.id })
        }
    }
}
