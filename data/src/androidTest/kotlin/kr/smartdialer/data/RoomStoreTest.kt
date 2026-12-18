package kr.smartdialer.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.*
import kotlin.test.*
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kr.smartdialer.core.importing.*
import kr.smartdialer.core.model.*
import kr.smartdialer.core.model.Job
import kr.smartdialer.core.ports.IdGenerator
import kr.smartdialer.data.db.DialerDatabase
import kr.smartdialer.data.store.*
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class RoomStoreTest {
    private lateinit var db: DialerDatabase
    private val ids = IdGenerator { UUID.randomUUID().toString() }
    private lateinit var imports: RoomImportStore
    private lateinit var jobs: RoomAiStore
    @Before fun open() {
        // In-memory SQLite is test-only; production always uses SQLCipher.
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), DialerDatabase::class.java).build()
        imports = RoomImportStore(db, ids); jobs = RoomAiStore(db, ids)
    }
    @After fun close() { db.close() }
    @Test fun systemCallSyncUpdatesOnlyChangesAndKeepsRecordingIdentity() = runBlocking<Unit> {
        val store = RoomLibraryStore(db)
        val live = CallEntry("live", normalizedNumber = "01012345678", startedAtMs = 1000,
            source = CallSource.SYSTEM, emergency = false)
        store.saveCall(live)
        store.saveRecording(Recording("recording", "live", "content://test/audio", "call.m4a", "hash", 100,
            "audio/mp4", durationMs = 5000, importedAtMs = 1000))
        val confirmed = live.copy(id = "system:1", systemCallId = 1, durationMs = 5000, emergency = null)
        val other = confirmed.copy(id = "system:2", systemCallId = 2, startedAtMs = 2000)
        store.syncSystemCalls(listOf(confirmed, other))
        val linked = assertNotNull(store.call("live"))
        assertEquals(1L, linked.systemCallId)
        assertEquals(false, linked.emergency)
        assertEquals("live", store.recording("recording")?.callId)
        val unchanged = assertNotNull(store.call("system:2"))

        val added = other.copy(id = "system:3", systemCallId = 3, startedAtMs = 3000)
        store.syncSystemCalls(listOf(confirmed.copy(durationMs = 6000), other, added))
        val updated = assertNotNull(store.call("live"))
        assertEquals(6000L, updated.durationMs)
        assertEquals(linked.revision + 1, updated.revision)
        assertEquals(unchanged, store.call("system:2"))
        assertEquals(added, store.call("system:3"))

        store.syncSystemCalls(listOf(confirmed.copy(durationMs = 6000)))
        assertEquals(updated, store.call("live"))
        assertEquals(3, store.calls().size)
    }
    @Test fun speedDialPersistsUpdatesAndDeletes() = runBlocking<Unit> {
        val store = RoomSpeedDialStore(db)
        assertIs<Outcome.Ok<Unit>>(store.save(SpeedDial(12, null, "01012345678", true)))
        assertEquals("01012345678", store.list().single().normalizedNumber)
        assertIs<Outcome.Ok<Unit>>(store.save(SpeedDial(12, null, "021234567", false)))
        assertEquals("021234567", store.list().single().normalizedNumber)
        assertIs<Outcome.Err>(store.save(SpeedDial(13, null, "bad number", true)))
        assertIs<Outcome.Ok<Unit>>(store.remove(12))
        assertTrue(store.list().isEmpty())
    }
    private fun row() = ApprovedImport(ImportPreview(AudioAsset("content://test/audio", "audio.m4a",
        "a".repeat(64), 100, "audio/mp4", 1000), ImportHints(), emptyList()))
    private suspend fun add(batch: String): ImportReceipt = assertIs<Outcome.Ok<ImportReceipt>>(imports.commit(batch, listOf(row()), 100)).value

    @Test fun manualEngineSelectionIsDurableAndCannotRetargetActiveJob() = runBlocking<Unit> {
        val id = add("selection").recordingIds.single(); val hash = "a".repeat(64)
        val job = assertIs<Outcome.Ok<Job>>(jobs.enqueueTranscription(id, hash, SpeechEngine.MLKIT_BASIC, 100)).value
        assertEquals(SpeechEngine.MLKIT_BASIC, RoomAiStore(db, ids).requestedEngine(job.id))
        assertEquals(job.id, assertIs<Outcome.Ok<Job>>(jobs.enqueueTranscription(id, hash, SpeechEngine.MLKIT_BASIC, 101)).value.id)
        assertIs<Outcome.Err>(jobs.enqueueTranscription(id, hash, SpeechEngine.WHISPER_SMALL, 102))
        assertEquals(SpeechEngine.MLKIT_BASIC, jobs.requestedEngine(job.id))
        assertTrue(jobs.cancel(job.id))
        val replacement = assertIs<Outcome.Ok<Job>>(jobs.enqueueTranscription(id, hash, SpeechEngine.WHISPER_SMALL, 103)).value
        assertNotEquals(job.id, replacement.id); assertNull(jobs.requestedEngine(job.id))
        assertEquals(SpeechEngine.WHISPER_SMALL, RoomAiStore(db, ids).requestedEngine(replacement.id))
        assertEquals(hash, replacement.inputVersion)
    }
    @Test fun invalidSelectedRequestDoesNotDiscardTerminalJobOrMetadata() = runBlocking<Unit> {
        val id = add("selection").recordingIds.single(); val hash = "a".repeat(64)
        val job = assertIs<Outcome.Ok<Job>>(jobs.enqueueTranscription(id, hash, SpeechEngine.MLKIT_BASIC, 100)).value
        assertTrue(jobs.cancel(job.id))
        db.openHelper.writableDatabase.execSQL("UPDATE recordings SET state = 'MISSING' WHERE id = ?", arrayOf(id))
        assertIs<Outcome.Err>(jobs.enqueueTranscription(id, hash, SpeechEngine.WHISPER_SMALL, 101))
        assertNotNull(jobs.get(job.id)); assertEquals(SpeechEngine.MLKIT_BASIC, jobs.requestedEngine(job.id))
    }

    @Test fun concurrentImportAndUndoPreserveOtherBatch() = runBlocking<Unit> {
        val results = coroutineScope { listOf("one", "two").map { batch -> async(Dispatchers.IO) { add(batch) } }.awaitAll() }
        assertEquals(1, results.sumOf { it.created })
        assertEquals(1, results.sumOf { it.duplicates })
        assertEquals(results[0].recordingIds, results[1].recordingIds)
        val owner = results.single { it.created == 1 }
        val undo = assertIs<Outcome.Ok<UndoReceipt>>(imports.undo(owner.batchId)).value
        assertEquals(1, undo.retainedRecordings)
        assertNotNull(db.dao().recording(owner.recordingIds.single()))
    }
    @Test fun rollbackRemovesOnlyInternalRowsAndIsIdempotent() = runBlocking<Unit> {
        val receipt = add("one")
        val id = receipt.recordingIds.single()
        assertEquals(1, assertIs<Outcome.Ok<UndoReceipt>>(imports.undo("one")).value.removedRecordings)
        assertNull(db.dao().recording(id))
        assertEquals(0, assertIs<Outcome.Ok<UndoReceipt>>(imports.undo("one")).value.removedRecordings)
    }
    @Test fun jobDedupLeaseRecoveryAndCancellationFence() = runBlocking<Unit> {
        val recording = add("one").recordingIds.single()
        val a = assertIs<Outcome.Ok<Job>>(jobs.enqueue(recording, JobKind.TRANSCRIBE, "a".repeat(64), 100)).value
        val b = assertIs<Outcome.Ok<Job>>(jobs.enqueue(recording, JobKind.TRANSCRIBE, "a".repeat(64), 101)).value
        assertEquals(a.id, b.id)
        assertNotNull(jobs.claim(100, 1000, "old"))
        assertNull(jobs.claim(101, 1000, "other"))
        val reclaimed = assertNotNull(jobs.claim(1200, 1000, "new"))
        assertEquals(2, reclaimed.attempts)
        val text = TranscriptResult(SpeechEngine.MLKIT_BASIC, "1", "ko-KR", listOf(TranscriptSegment(0, "내용")))
        assertFalse(jobs.completeTranscript(reclaimed, "old", text, 1201))
        assertTrue(jobs.cancel(a.id))
        assertFalse(jobs.completeTranscript(reclaimed, "new", text, 1201))
        assertEquals(JobState.CANCELLED, jobs.get(a.id)?.state)
    }
    @Test fun outputAndCompletedStateCommitTogether() = runBlocking<Unit> {
        val recording = add("one").recordingIds.single()
        jobs.enqueue(recording, JobKind.TRANSCRIBE, "a".repeat(64), 100)
        val job = assertNotNull(jobs.claim(100, 1000, "owner"))
        val result = TranscriptResult(SpeechEngine.MLKIT_BASIC, "1", "ko-KR", listOf(TranscriptSegment(0, "내용")))
        assertTrue(jobs.completeTranscript(job, "owner", result, 101))
        assertEquals(JobState.COMPLETED, jobs.get(job.id)?.state)
        assertEquals(100, jobs.get(job.id)?.progress)
        assertFalse(jobs.completeTranscript(job, "owner", result, 102))
        assertEquals(1, db.dao().nextTranscriptVersion(recording) - 1)
    }
    @Test fun encryptedDatabaseReopensAndRejectsWrongKey() = runBlocking<Unit> {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val name = "cipher-${UUID.randomUUID()}.db"
        val secret = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
        try {
            val first = DialerDatabase.open(context, secret, name)
            val receipt = try {
                assertIs<Outcome.Ok<ImportReceipt>>(RoomImportStore(first, ids).commit("encrypted", listOf(row()), 100)).value
            } finally { first.close() }
            val header = context.getDatabasePath(name).inputStream().use { it.readNBytes(16) }
            assertFalse(header.contentEquals("SQLite format 3\u0000".toByteArray()))
            val second = DialerDatabase.open(context, secret, name)
            try { assertNotNull(second.dao().recording(receipt.recordingIds.single())) } finally { second.close() }
            val wrong = DialerDatabase.open(context, ByteArray(32) { 1 }, name)
            try { assertFails { wrong.openHelper.writableDatabase } } finally { wrong.close() }
        } finally { secret.fill(0); context.deleteDatabase(name) }
    }
}
