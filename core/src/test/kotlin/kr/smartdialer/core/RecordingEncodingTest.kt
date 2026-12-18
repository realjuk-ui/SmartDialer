package kr.smartdialer.core

import kr.smartdialer.core.recording.RecordingEncoding
import kotlin.test.*
import org.junit.Test

class RecordingEncodingTest {
    @Test fun oldAndUnknownPreferencesKeepTheExistingRecordingEncoding() {
        assertEquals(RecordingEncoding.STANDARD, RecordingEncoding.saved(null))
        assertEquals(RecordingEncoding.STANDARD, RecordingEncoding.saved("unknown"))
        assertEquals(44100, RecordingEncoding.saved(null).sampleRate)
        assertEquals(128000, RecordingEncoding.saved(null).bitRate)
    }
    @Test fun eachSavedSelectionResolvesWithoutAmbiguousIds() {
        assertEquals(RecordingEncoding.entries.size, RecordingEncoding.entries.map { it.id }.distinct().size)
        RecordingEncoding.entries.forEach { assertEquals(it, RecordingEncoding.saved(it.id)) }
    }
}
