package kr.smartdialer.core

import kotlin.test.*
import kotlinx.coroutines.test.runTest
import kr.smartdialer.core.importing.*
import kr.smartdialer.core.model.*
import kr.smartdialer.core.ports.*

class ImportServiceTest {
    @Test fun changedSourceCannotCommit() = runTest {
        val old = AudioAsset("content://test/audio", "audio.m4a", "a".repeat(64), 100, "audio/mp4", 1000)
        var storeCalled = false
        val store = object : ImportStore {
            override suspend fun systemCalls(number: String?) = emptyList<CallEntry>()
            override suspend fun commit(batchId: String, rows: List<ApprovedImport>, nowMs: Long): Outcome<ImportReceipt> {
                storeCalled = true; error("Must not commit changed bytes")
            }
            override suspend fun undo(batchId: String): Outcome<UndoReceipt> = error("Not called")
        }
        val source = object : AudioSource { override suspend fun inspect(uri: String) = Outcome.Ok(old.copy(sha256 = "b".repeat(64))) }
        val service = ImportService(source, store, IdGenerator { "batch" }, Clock { 1 })
        val result = service.commit(listOf(ApprovedImport(ImportPreview(old, ImportHints(), emptyList()))))
        assertEquals(ErrorCode.SOURCE_CHANGED, assertIs<Outcome.Err>(result).problem.code)
        assertFalse(storeCalled)
    }
    @Test fun modificationTimeNeverBecomesCallTime() = runTest {
        val source = object : AudioSource {
            override suspend fun inspect(uri: String) = Outcome.Ok(AudioAsset(uri, "audio.m4a", "a".repeat(64), 10,
                "audio/mp4", 1000, modifiedAtMs = 12345))
        }
        val store = object : ImportStore {
            override suspend fun systemCalls(number: String?): List<CallEntry> = error("No call time evidence: do not match")
            override suspend fun commit(batchId: String, rows: List<ApprovedImport>, nowMs: Long): Outcome<ImportReceipt> = error("Not called")
            override suspend fun undo(batchId: String): Outcome<UndoReceipt> = error("Not called")
        }
        val service = ImportService(source, store, IdGenerator { "batch" }, Clock { 1 })
        val preview = assertIs<Outcome.Ok<ImportPreview>>(service.preview(listOf(ImportRequest("content://test/audio", ImportHints(number = "01012345678")))).single().result).value
        assertNull(preview.hints.callTimeMs)
        assertTrue(preview.candidates.isEmpty())
    }
}
