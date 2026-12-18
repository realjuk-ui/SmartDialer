package kr.smartdialer.data.store

import kr.smartdialer.data.db.DialerDatabase
import kr.smartdialer.data.db.domain
import kr.smartdialer.data.db.*
import kr.smartdialer.core.model.*
import androidx.room.withTransaction
import kotlinx.coroutines.flow.map

class RoomLibraryStore(private val db: DialerDatabase) : kr.smartdialer.core.library.RecordingRemovalStore {
    override suspend fun remove(row: Recording, removeFile: suspend () -> Outcome<Unit>): Outcome<Unit> = storage {
        db.withTransaction {
            val dao = db.dao()
            val actual = dao.recording(row.id) ?: throw Abort(Problem(ErrorCode.NOT_FOUND, "녹음을 찾을 수 없습니다"))
            if(actual.revision != row.revision || actual.uri != row.uri || actual.sha256 != row.sha256)
                throw Abort(Problem(ErrorCode.STALE_STATE, "녹음 정보가 변경되어 삭제하지 않았습니다"))
            val jobs = dao.jobs(row.id)
            if(jobs.any { it.state == "RUNNING" }) throw Abort(Problem(ErrorCode.BUSY, "전사·요약 처리 중인 녹음입니다"))
            // Edited/corrected versions reference earlier transcripts with RESTRICT; remove leaves first.
            dao.transcripts(row.id).forEach { dao.deleteTranscript(it.id) }
            jobs.forEach { dao.deleteSetting("ai.speech.job." + it.id); dao.deleteSetting("ai.summary.job." + it.id) }
            check(dao.deleteRecording(row.id, row.revision, row.uri, row.sha256) == 1)
            when(val file = removeFile()) {
                is Outcome.Err -> throw Abort(file.problem)
                is Outcome.Ok -> Unit
            }
        }
    }
    suspend fun migrationRecordings() = db.dao().recordingsForMigration().map { it.domain() }
    fun observeRecordings() = db.dao().observeRecordings().map { rows -> rows.map { it.domain() } }
    suspend fun byHash(hash: String) = db.dao().recordingByHash(hash)?.domain()
    suspend fun relocate(row: Recording, uri: String, name: String) = db.dao().relocateRecording(row.id, row.uri, row.sha256, uri, name) == 1
    suspend fun calls() = db.dao().listCalls().map { it.domain() }
    suspend fun call(id: String) = db.dao().call(id)?.domain()
    suspend fun saveCall(row: CallEntry) = db.dao().putCall(CallEntity(row.id, row.systemCallId, row.contactLookupKey, row.displayName, row.normalizedNumber,
        row.startedAtMs, row.durationMs, row.direction.name, row.simAccountId, row.media.name, row.source.name, row.confidence.name, row.emergency, row.revision))
    suspend fun saveRecording(row: Recording) = db.dao().insertRecording(RecordingEntity(row.id, row.callId, row.uri, row.originalName, row.sha256, row.sizeBytes,
        row.mimeType, row.durationMs, row.channels.name, row.quality.name, row.state.name, row.importedAtMs))
    suspend fun recording(id: String) = db.dao().recording(id)?.domain()
    suspend fun transcripts(id: String) = db.dao().transcripts(id)
    suspend fun summaries(id: String) = db.dao().summaries(id)
    suspend fun summaryTasks(id: String) = db.dao().summaryTasks(id)
    suspend fun jobs(id: String) = db.dao().jobs(id).map { it.domain() }
    suspend fun editTranscript(id: String, text: String): String = db.withTransaction {
        require(text.isNotBlank())
        val source = requireNotNull(db.dao().transcript(id))
        val next = java.util.UUID.randomUUID().toString()
        db.dao().insertTranscript(source.copy(id = next, version = db.dao().nextTranscriptVersion(source.recordingId), kind = "EDITED", sourceTranscriptId = source.id, text = text, createdAtMs = System.currentTimeMillis()))
        db.dao().insertSegments(listOf(SegmentEntity(next, 0, text, null, null, null)))
        next
    }
    suspend fun syncSystemCalls(rows: List<CallEntry>) {
        if (rows.isEmpty()) return
        db.withTransaction {
            val dao = db.dao()
            val saved = dao.callsWithSystemId().associateBy { it.systemCallId }
            for (row in rows) {
                val existing = (saved[row.systemCallId] ?: row.normalizedNumber?.let { number ->
                    dao.liveCall(number, row.startedAtMs ?: 0)
                })?.domain()
                if (existing == null) {
                    saveCall(row)
                } else {
                    // Keep the app's ID and metadata when matching the system record to a recording.
                    val merged = row.copy(
                        id = existing.id,
                        contactLookupKey = row.contactLookupKey ?: existing.contactLookupKey,
                        emergency = row.emergency ?: existing.emergency,
                        revision = existing.revision,
                    )
                    if (merged != existing) saveCall(merged.copy(revision = existing.revision + 1))
                }
            }
        }
    }
}
