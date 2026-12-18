package kr.smartdialer.core

import kotlin.test.*
import kotlinx.coroutines.test.runTest
import kr.smartdialer.core.library.*
import kr.smartdialer.core.model.*
import kr.smartdialer.core.ports.AudioSource

class RecordingDeletionTest {
    private val row = Recording("r", null, "content://test/audio", "voice.m4a", "a".repeat(64), 100L, "audio/mp4", 1000L, importedAtMs = 1)
    private class Store : RecordingRemovalStore {
        var present = true
        var reject = false
        var entered = false
        override suspend fun remove(row: Recording, removeFile: suspend () -> Outcome<Unit>): Outcome<Unit> {
            entered = true
            if(reject) return failure(ErrorCode.BUSY, "Running job")
            present = false
            val result = removeFile()
            if(result is Outcome.Err) present = true
            return result
        }
    }
    @Test fun matchingAudioDeletesOnlyConfirmedUriAfterDatabaseChecks() = runTest {
        val store = Store(); val removed = mutableListOf<String>()
        val source = object : AudioSource { override suspend fun inspect(uri: String) = Outcome.Ok(AudioAsset(uri, row.originalName, row.sha256, row.sizeBytes, row.mimeType, row.durationMs)) }
        val service = RecordingDeletion(source, store) { uri -> assertTrue(store.entered); removed += uri; Outcome.Ok(Unit) }
        assertIs<Outcome.Ok<Unit>>(service.remove(row, true))
        assertEquals(listOf(row.uri), removed); assertFalse(store.present)
    }
    @Test fun changedHashKeepsBothAudioAndMetadata() = runTest {
        val store = Store()
        val source = object : AudioSource { override suspend fun inspect(uri: String) = Outcome.Ok(AudioAsset(uri, "changed", "b".repeat(64), 100, "audio/mp4", 1000)) }
        val service = RecordingDeletion(source, store) { error("Changed file must not be deleted") }
        assertEquals(ErrorCode.SOURCE_CHANGED, assertIs<Outcome.Err>(service.remove(row, true)).problem.code)
        assertFalse(store.entered); assertTrue(store.present)
    }
    @Test fun unreadableSourceKeepsMetadata() = runTest {
        val store = Store()
        val source = object : AudioSource { override suspend fun inspect(uri: String) = failure(ErrorCode.PERMISSION_REQUIRED, "Denied") }
        val service = RecordingDeletion(source, store) { error("Denied file must not be deleted") }
        assertIs<Outcome.Err>(service.remove(row, true)); assertTrue(store.present); assertFalse(store.entered)
    }
    @Test fun alreadyMissingFileStillAllowsRemovingStaleListEntry() = runTest {
        val store = Store()
        val source = object : AudioSource { override suspend fun inspect(uri: String) = failure(ErrorCode.NOT_FOUND, "Missing") }
        val service = RecordingDeletion(source, store) { error("Missing file needs no deletion") }
        assertIs<Outcome.Ok<Unit>>(service.remove(row, true)); assertFalse(store.present)
    }
    @Test fun listOnlyRemovalNeverReadsOrDeletesOriginal() = runTest {
        val store = Store()
        val source = object : AudioSource { override suspend fun inspect(uri: String): Outcome<AudioAsset> = error("Keep original untouched") }
        val service = RecordingDeletion(source, store) { error("Keep original untouched") }
        assertIs<Outcome.Ok<Unit>>(service.remove(row, false)); assertFalse(store.present)
    }
    @Test fun fileDeletionFailureRollsBackMetadataRemoval() = runTest {
        val store = Store()
        val source = object : AudioSource { override suspend fun inspect(uri: String) = Outcome.Ok(AudioAsset(uri, "voice", row.sha256, 100, "audio/mp4", 1000)) }
        val service = RecordingDeletion(source, store) { failure(ErrorCode.PERMISSION_REQUIRED, "Read-only document") }
        assertIs<Outcome.Err>(service.remove(row, true)); assertTrue(store.present)
    }
    @Test fun databaseRejectionNeverCallsFileDeletion() = runTest {
        val store = Store().apply { reject = true }
        val source = object : AudioSource { override suspend fun inspect(uri: String) = Outcome.Ok(AudioAsset(uri, "voice", row.sha256, 100, "audio/mp4", 1000)) }
        val service = RecordingDeletion(source, store) { error("DB precondition failed") }
        assertEquals(ErrorCode.BUSY, assertIs<Outcome.Err>(service.remove(row, true)).problem.code); assertTrue(store.present)
    }
}
