package kr.smartdialer.data.db

import androidx.room.*

@Dao
interface DialerDao {
    @Query("SELECT * FROM settings WHERE `key` = :key") suspend fun setting(key: String): SettingEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putSetting(row: SettingEntity)
    @Query("DELETE FROM settings WHERE `key` = :key") suspend fun deleteSetting(key: String)
    @Query("DELETE FROM jobs WHERE id = :id AND kind = 'TRANSCRIBE' AND state IN ('COMPLETED','FAILED','CANCELLED')") suspend fun deleteTerminalTranscriptionJob(id: String): Int
    @Query("DELETE FROM jobs WHERE id = :id AND kind = 'SUMMARIZE' AND state IN ('COMPLETED','FAILED','CANCELLED')") suspend fun deleteTerminalSummaryJob(id:String):Int
    @Upsert suspend fun putCall(row: CallEntity)
    @Query("SELECT * FROM calls WHERE systemCallId IS NULL AND source = 'SYSTEM' AND normalizedNumber = :number AND ABS(startedAtMs - :start) < 15000 LIMIT 1") suspend fun liveCall(number: String, start: Long): CallEntity?
    @Query("SELECT * FROM calls WHERE systemCallId IS NOT NULL") suspend fun callsWithSystemId(): List<CallEntity>
    @Query("SELECT * FROM transcripts WHERE recordingId = :id ORDER BY version DESC") suspend fun transcripts(id: String): List<TranscriptEntity>
    @Query("SELECT * FROM summaries WHERE transcriptId IN (SELECT id FROM transcripts WHERE recordingId = :id) ORDER BY createdAtMs DESC") suspend fun summaries(id: String): List<SummaryEntity>
    @Query("SELECT tasks.* FROM tasks INNER JOIN summaries ON tasks.summaryId = summaries.id INNER JOIN transcripts ON summaries.transcriptId = transcripts.id WHERE transcripts.recordingId = :id ORDER BY tasks.rowid") suspend fun summaryTasks(id: String): List<TaskEntity>
    @Query("SELECT * FROM jobs WHERE recordingId = :id ORDER BY createdAtMs DESC") suspend fun jobs(id: String): List<JobEntity>
    @Query("SELECT * FROM calls ORDER BY startedAtMs DESC") suspend fun listCalls(): List<CallEntity>
    @Query("SELECT * FROM speed_dials ORDER BY slot") suspend fun listSpeedDials(): List<SpeedDialEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putSpeedDial(row: SpeedDialEntity)
    @Query("DELETE FROM speed_dials WHERE slot = :slot") suspend fun deleteSpeedDial(slot: Int): Int
    @Query("SELECT * FROM calls WHERE source = 'SYSTEM' AND normalizedNumber = :number ORDER BY startedAtMs DESC")
    suspend fun systemCalls(number: String): List<CallEntity>
    @Query("SELECT * FROM calls WHERE id = :id") suspend fun call(id: String): CallEntity?
    @Insert suspend fun insertCall(row: CallEntity)
    @Query("SELECT * FROM recordings WHERE sha256 = :hash") suspend fun recordingByHash(hash: String): RecordingEntity?
    @Query("SELECT * FROM recordings WHERE id = :id") suspend fun recording(id: String): RecordingEntity?
    @Query("SELECT * FROM recordings WHERE state != 'TRASHED' ORDER BY importedAtMs DESC") suspend fun recordingsForMigration(): List<RecordingEntity>
    @Query("SELECT * FROM recordings WHERE state != 'TRASHED' ORDER BY importedAtMs DESC")
    fun observeRecordings(): kotlinx.coroutines.flow.Flow<List<RecordingEntity>>
    @Query("UPDATE recordings SET uri = :newUri, originalName = :name, state = 'READY', revision = revision + 1 WHERE id = :id AND uri = :oldUri AND sha256 = :hash")
    suspend fun relocateRecording(id: String, oldUri: String, hash: String, newUri: String, name: String): Int
    @Query("DELETE FROM transcripts WHERE id = :id") suspend fun deleteTranscript(id: String): Int
    @Query("DELETE FROM recordings WHERE id = :id AND revision = :revision AND uri = :uri AND sha256 = :hash")
    suspend fun deleteRecording(id: String, revision: Long, uri: String, hash: String): Int
    @Insert suspend fun insertRecording(row: RecordingEntity)
    @Insert suspend fun insertBatch(row: ImportBatchEntity)
    @Insert suspend fun insertItem(row: ImportItemEntity)
    @Query("SELECT * FROM import_batches WHERE id = :id") suspend fun batch(id: String): ImportBatchEntity?
    @Query("SELECT * FROM import_items WHERE batchId = :id ORDER BY ordinal") suspend fun items(id: String): List<ImportItemEntity>
    @Query("UPDATE import_batches SET state = 'UNDONE' WHERE id = :id") suspend fun markUndone(id: String)
    @Query("SELECT COUNT(*) FROM import_items i JOIN import_batches b ON b.id = i.batchId WHERE i.recordingId = :recordingId AND i.batchId != :batchId AND b.state = 'COMMITTED'")
    suspend fun otherImports(recordingId: String, batchId: String): Int
    @Query("SELECT (SELECT COUNT(*) FROM transcripts WHERE recordingId = :id) + (SELECT COUNT(*) FROM jobs WHERE recordingId = :id)")
    suspend fun dependentCount(id: String): Int
    @Query("DELETE FROM recordings WHERE id = :id AND revision = 0") suspend fun deleteUntouchedRecording(id: String): Int
    @Query("DELETE FROM calls WHERE id = :id AND source = 'RESTORED' AND revision = 0 AND NOT EXISTS (SELECT 1 FROM recordings WHERE callId = :id) AND NOT EXISTS (SELECT 1 FROM call_links WHERE restoredCallId = :id OR systemCallId = :id)")
    suspend fun deleteOrphanRestoredCall(id: String): Int

    @Query("SELECT * FROM jobs WHERE kind = :kind AND state IN ('WAITING','RUNNING','INTERRUPTED')") suspend fun pendingJobs(kind:String):List<JobEntity>
    @Query("UPDATE jobs SET state = 'CANCELLED', reason = :reason, leaseToken = NULL, leaseUntilMs = NULL WHERE id = :id AND state IN ('WAITING','RUNNING','INTERRUPTED')") suspend fun stopAutomatic(id:String,reason:String):Int
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertJob(row: JobEntity): Long
    @Query("SELECT * FROM jobs WHERE recordingId = :recordingId AND kind = :kind AND inputVersion = :inputVersion")
    suspend fun existingJob(recordingId: String, kind: String, inputVersion: String): JobEntity?
    @Query("SELECT * FROM jobs WHERE id = :id") suspend fun job(id: String): JobEntity?
    @Query("UPDATE jobs SET state = 'INTERRUPTED', reason = 'LEASE_EXPIRED', leaseToken = NULL, leaseUntilMs = NULL WHERE state = 'RUNNING' AND leaseUntilMs <= :nowMs")
    suspend fun recoverExpired(nowMs: Long)
    @Query("UPDATE jobs SET state = 'WAITING', reason = NULL WHERE state = 'INTERRUPTED' AND reason IN ('LEASE_EXPIRED','CALL_STATE_UNKNOWN','CALL_IN_PROGRESS','LOW_BATTERY','THERMAL_LIMIT','WAITING_FOR_CHARGER','FOREGROUND_REQUIRED','EXECUTION_CANCELLED')")
    suspend fun resumeDeferred()
    @Query("SELECT * FROM jobs WHERE state = 'WAITING' AND kind IN (:kinds) AND (bulk = 0 OR :allowBulk) ORDER BY createdAtMs, id LIMIT 1")
    suspend fun nextJob(kinds: List<String>, allowBulk: Boolean): JobEntity?
    @Query("UPDATE jobs SET state = 'RUNNING', attempts = attempts + 1, reason = NULL, leaseToken = :token, leaseUntilMs = :untilMs WHERE id = :id AND state = 'WAITING'")
    suspend fun claim(id: String, token: String, untilMs: Long): Int
    @Query("UPDATE jobs SET leaseUntilMs = :untilMs, progress = :progress WHERE id = :id AND state = 'RUNNING' AND leaseToken = :token AND leaseUntilMs > :nowMs")
    suspend fun heartbeat(id: String, token: String, nowMs: Long, untilMs: Long, progress: Int): Int
    @Query("UPDATE jobs SET state = :state, reason = :reason, progress = CASE WHEN :state = 'COMPLETED' THEN 100 ELSE progress END, leaseToken = NULL, leaseUntilMs = NULL WHERE id = :id AND state = 'RUNNING' AND leaseToken = :token AND leaseUntilMs > :nowMs")
    suspend fun finish(id: String, token: String, nowMs: Long, state: String, reason: String?): Int
    @Query("UPDATE jobs SET state = 'CANCELLED', reason = 'USER_CANCELLED', leaseToken = NULL, leaseUntilMs = NULL WHERE id = :id AND state IN ('WAITING','RUNNING','FAILED','INTERRUPTED')")
    suspend fun cancel(id: String): Int
    @Query("UPDATE jobs SET state = 'WAITING', reason = NULL, leaseToken = NULL, leaseUntilMs = NULL WHERE id = :id AND state IN ('FAILED','INTERRUPTED','CANCELLED')")
    suspend fun retry(id: String): Int
    @Query("SELECT * FROM transcripts WHERE id = :id") suspend fun transcript(id: String): TranscriptEntity?
    @Query("SELECT * FROM segments WHERE transcriptId = :id ORDER BY ordinal") suspend fun segments(id: String): List<SegmentEntity>
    @Query("SELECT COALESCE(MAX(version), 0) + 1 FROM transcripts WHERE recordingId = :recordingId") suspend fun nextTranscriptVersion(recordingId: String): Int
    @Insert suspend fun insertTranscript(row: TranscriptEntity)
    @Insert suspend fun insertSegments(rows: List<SegmentEntity>)
    @Insert suspend fun insertSummary(row: SummaryEntity)
    @Insert suspend fun insertTasks(rows: List<TaskEntity>)
}
