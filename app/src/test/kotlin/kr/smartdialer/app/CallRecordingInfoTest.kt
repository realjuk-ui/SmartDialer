package kr.smartdialer.app

import kr.smartdialer.core.model.*
import kotlin.test.*
import org.junit.Test

class CallRecordingInfoTest {
    private fun row(id: String, call: String?, state: RecordingState = RecordingState.READY) = Recording(
        id, call, "content://test/$id", "$id.m4a", "hash-$id", 100, "audio/mp4", 1000, state = state, importedAtMs = 1000)

    @Test fun recordingsStayWithTheirExactCallAndTrashedRowsAreExcluded() {
        val index = CallRecordingInfo.index(listOf(
            LinkedRecording(row("a", "call-1"), RecordingFilePresence.PRESENT),
            LinkedRecording(row("b", "call-2"), RecordingFilePresence.MISSING),
            LinkedRecording(row("unlinked", null), RecordingFilePresence.PRESENT),
            LinkedRecording(row("deleted", "call-3", RecordingState.TRASHED), RecordingFilePresence.PRESENT)))
        assertEquals(setOf("call-1", "call-2"), index.keys)
        assertEquals("녹음 있음 · 1개", index.getValue("call-1").label)
        assertEquals("녹음 파일 없음", index.getValue("call-2").label)
        assertEquals("녹음 없음", CallRecordingInfo.NONE.label)
    }
    @Test fun inaccessibleAndEmptyFilesAreNotReportedAsAvailable() {
        assertEquals("녹음 권한 확인", CallRecordingInfo(listOf(LinkedRecording(row("a", "call"), RecordingFilePresence.DENIED))).label)
        assertEquals("녹음 파일 확인 필요", CallRecordingInfo(listOf(LinkedRecording(row("b", "call"), RecordingFilePresence.EMPTY))).label)
        assertEquals(0, CallRecordingInfo(listOf(LinkedRecording(row("c", "call"), RecordingFilePresence.UNKNOWN))).presentCount)
    }
    @Test fun targetListMergesDomesticAndInternationalDuplicatesAndRejectsInvalidEntries() {
        val rows = RecordingTargets.normalize(listOf(RecordingTarget("010-1234-5678", "처음"),
            RecordingTarget("+821012345678", "선택한 이름"), RecordingTarget("01012345678,9"), RecordingTarget("*123#")))
        assertEquals(1, rows.size)
        assertEquals("선택한 이름", rows.single().name)
    }
}
