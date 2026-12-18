package kr.smartdialer.data.store

import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kr.smartdialer.core.importing.*
import kr.smartdialer.core.model.*
import kr.smartdialer.core.ports.*
import kr.smartdialer.data.db.*

internal class Abort(val problem: Problem) : RuntimeException()
internal suspend fun <T> storage(block: suspend () -> T): Outcome<T> = try { Outcome.Ok(block()) }
catch (e: CancellationException) { throw e }
catch (e: Abort) { Outcome.Err(e.problem) }
catch (_: Exception) { failure(ErrorCode.STORAGE_FAILURE, "Local transaction failed", true) }

class RoomImportStore(private val db: DialerDatabase, private val ids: IdGenerator) : ImportStore {
    private val dao get() = db.dao()
    override suspend fun systemCalls(number: String?): List<CallEntry> =
        number?.let { dao.systemCalls(it).map(CallEntity::domain) } ?: emptyList()

    override suspend fun commit(batchId: String, rows: List<ApprovedImport>, nowMs: Long): Outcome<ImportReceipt> = storage {
        db.withTransaction {
            dao.insertBatch(ImportBatchEntity(batchId, "COMMITTED", nowMs))
            var created = 0
            val resultIds = rows.mapIndexed { index, approved ->
                val asset = approved.preview.asset
                if (!asset.sha256.matches(Regex("[a-f0-9]{64}")) || asset.sizeBytes <= 0)
                    throw Abort(Problem(ErrorCode.INVALID_INPUT, "Invalid audio fingerprint"))
                val duplicate = dao.recordingByHash(asset.sha256)
                var createdCallId: String? = null
                val recordingId = if (duplicate != null) duplicate.id else {
                    val callId = approved.selectedCallId?.also { target ->
                        val call = dao.call(target)
                        if (call == null || call.source != "SYSTEM" || call.revision != approved.expectedCallRevision)
                            throw Abort(Problem(ErrorCode.CONFLICT, "Selected call changed; review again"))
                    } ?: ids.next().also { restoredId ->
                        createdCallId = restoredId
                        val hints = approved.preview.hints
                        dao.insertCall(CallEntity(restoredId, null, null, hints.displayName, hints.number,
                            hints.callTimeMs, asset.durationMs, "UNKNOWN", null, "UNKNOWN", "RESTORED", "UNKNOWN", null))
                    }
                    ids.next().also { id ->
                        dao.insertRecording(RecordingEntity(id, callId, asset.uri, asset.originalName, asset.sha256,
                            asset.sizeBytes, asset.mimeType, asset.durationMs, "UNKNOWN", "UNKNOWN", "REFERENCED", nowMs))
                        created++
                    }
                }
                dao.insertItem(ImportItemEntity(batchId, index, asset.uri, asset.sha256, recordingId,
                    duplicate == null, createdCallId, approved.preview.hints.evidence))
                recordingId
            }
            ImportReceipt(batchId, created, rows.size - created, resultIds)
        }
    }

    override suspend fun undo(batchId: String): Outcome<UndoReceipt> = storage {
        db.withTransaction {
            val batch = dao.batch(batchId) ?: throw Abort(Problem(ErrorCode.NOT_FOUND, "Import batch missing"))
            if (batch.state == "UNDONE") return@withTransaction UndoReceipt(0, 0)
            var removed = 0
            var retained = 0
            dao.items(batchId).filter { it.createdRecording }.distinctBy { it.recordingId }.forEach { item ->
                val id = item.recordingId ?: return@forEach
                val row = dao.recording(id) ?: return@forEach
                val protected = row.revision != 0L || dao.otherImports(id, batchId) > 0 || dao.dependentCount(id) > 0
                if (protected) retained++ else {
                    removed += dao.deleteUntouchedRecording(id)
                    item.createdCallId?.let { dao.deleteOrphanRestoredCall(it) }
                }
            }
            dao.markUndone(batchId)
            UndoReceipt(removed, retained)
        }
    }
}
