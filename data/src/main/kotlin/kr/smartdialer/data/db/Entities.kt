package kr.smartdialer.data.db

import androidx.room.*

@Entity(tableName = "calls", indices = [Index(value = ["systemCallId"], unique = true), Index("normalizedNumber"), Index("startedAtMs")])
data class CallEntity(
    @PrimaryKey val id: String, val systemCallId: Long?, val contactLookupKey: String?, val displayName: String?,
    val normalizedNumber: String?, val startedAtMs: Long?, val durationMs: Long?, val direction: String,
    val simAccountId: String?, val media: String, val source: String, val confidence: String,
    val emergency: Boolean?, val revision: Long = 0
)
@Entity(tableName = "recordings", foreignKeys = [ForeignKey(entity = CallEntity::class,
    parentColumns = ["id"], childColumns = ["callId"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("callId"), Index(value = ["sha256"], unique = true), Index("importedAtMs")])
data class RecordingEntity(
    @PrimaryKey val id: String, val callId: String?, val uri: String, val originalName: String,
    val sha256: String, val sizeBytes: Long, val mimeType: String?, val durationMs: Long?,
    val channels: String, val quality: String, val state: String, val importedAtMs: Long,
    val trashAtMs: Long? = null, val revision: Long = 0
)
@Entity(tableName = "call_links", primaryKeys = ["restoredCallId", "systemCallId"],
    foreignKeys = [ForeignKey(entity = CallEntity::class, parentColumns = ["id"], childColumns = ["restoredCallId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = CallEntity::class, parentColumns = ["id"], childColumns = ["systemCallId"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("systemCallId")])
data class CallLinkEntity(val restoredCallId: String, val systemCallId: String, val confidence: String, val evidence: String?)

@Entity(tableName = "transcripts", foreignKeys = [
    ForeignKey(entity = RecordingEntity::class, parentColumns = ["id"], childColumns = ["recordingId"], onDelete = ForeignKey.CASCADE),
    ForeignKey(entity = TranscriptEntity::class, parentColumns = ["id"], childColumns = ["sourceTranscriptId"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index(value = ["recordingId", "version"], unique = true), Index("sourceTranscriptId")])
data class TranscriptEntity(@PrimaryKey val id: String, val recordingId: String, val version: Int,
    val language: String, val engine: String, val engineVersion: String, val kind: String,
    val sourceTranscriptId: String?, val text: String, val state: String, val createdAtMs: Long)
@Entity(tableName = "segments", primaryKeys = ["transcriptId", "ordinal"], foreignKeys = [
    ForeignKey(entity = TranscriptEntity::class, parentColumns = ["id"], childColumns = ["transcriptId"], onDelete = ForeignKey.CASCADE)])
data class SegmentEntity(val transcriptId: String, val ordinal: Int, val text: String,
    val startMs: Long?, val endMs: Long?, val speaker: String?)
@Entity(tableName = "summaries", foreignKeys = [
    ForeignKey(entity = TranscriptEntity::class, parentColumns = ["id"], childColumns = ["transcriptId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("transcriptId")])
data class SummaryEntity(@PrimaryKey val id: String, val transcriptId: String, val sourceVersion: Int,
    val model: String, val modelVersion: String, val type: String, val resultJson: String,
    val editedJson: String?, val state: String, val createdAtMs: Long)
@Entity(tableName = "tasks", foreignKeys = [
    ForeignKey(entity = SummaryEntity::class, parentColumns = ["id"], childColumns = ["summaryId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("summaryId")])
data class TaskEntity(@PrimaryKey val id: String, val summaryId: String, val text: String,
    val assignee: String?, val dueIso: String?, val evidenceJson: String, val done: Boolean = false)

@Entity(tableName = "import_batches")
data class ImportBatchEntity(@PrimaryKey val id: String, val state: String, val createdAtMs: Long, val errorCode: String? = null)
@Entity(tableName = "import_items", primaryKeys = ["batchId", "ordinal"], foreignKeys = [
    ForeignKey(entity = ImportBatchEntity::class, parentColumns = ["id"], childColumns = ["batchId"], onDelete = ForeignKey.CASCADE),
    ForeignKey(entity = RecordingEntity::class, parentColumns = ["id"], childColumns = ["recordingId"], onDelete = ForeignKey.SET_NULL)],
    indices = [Index("recordingId")])
data class ImportItemEntity(val batchId: String, val ordinal: Int, val sourceUri: String,
    val sha256: String, val recordingId: String?, val createdRecording: Boolean, val createdCallId: String?,
    val evidence: String?, val errorCode: String? = null)
@Entity(tableName = "jobs", foreignKeys = [
    ForeignKey(entity = RecordingEntity::class, parentColumns = ["id"], childColumns = ["recordingId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["recordingId", "kind", "inputVersion"], unique = true), Index(value = ["state", "createdAtMs"])])
data class JobEntity(@PrimaryKey val id: String, val recordingId: String, val kind: String,
    val inputVersion: String, val state: String, val attempts: Int, val progress: Int, val reason: String?,
    val leaseToken: String?, val leaseUntilMs: Long?, val createdAtMs: Long, val bulk: Boolean)
@Entity(tableName = "settings")
data class SettingEntity(@PrimaryKey val key: String, val valueJson: String, val updatedAtMs: Long)
@Entity(tableName = "speed_dials")
data class SpeedDialEntity(@PrimaryKey val slot: Int, val contactLookupKey: String?, val normalizedNumber: String,
    val confirmBeforeCall: Boolean = true)
@Entity(tableName = "block_rules", indices = [Index(value = ["type", "pattern"], unique = true)])
data class BlockRuleEntity(@PrimaryKey val id: String, val type: String, val pattern: String,
    val enabled: Boolean, val createdAtMs: Long)
