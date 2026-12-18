package kr.smartdialer.core.model

enum class ErrorCode {
    INVALID_INPUT, NOT_FOUND, CONFLICT, PERMISSION_REQUIRED, ROLE_REQUIRED,
    UNSUPPORTED, NOT_READY, BUSY, STORAGE_FAILURE, SOURCE_CHANGED, STALE_STATE,
    CANCELLED, ENGINE_FAILURE, INTEGRITY_FAILURE
}
data class Problem(val code: ErrorCode, val reason: String, val retryable: Boolean = false)
sealed interface Outcome<out T> {
    data class Ok<T>(val value: T) : Outcome<T>
    data class Err(val problem: Problem) : Outcome<Nothing>
}
fun failure(code: ErrorCode, reason: String, retryable: Boolean = false) = Outcome.Err(Problem(code, reason, retryable))

enum class Availability { READY, NEEDS_APPROVAL, NEEDS_DOWNLOAD, UNSUPPORTED, UNKNOWN }
data class Capability(val availability: Availability, val reason: String) {
    val ready get() = availability == Availability.READY
}
enum class Direction { INCOMING, OUTGOING, MISSED, UNKNOWN }
enum class CallSource { SYSTEM, RESTORED }
enum class Confidence { CONFIRMED, CANDIDATE, UNKNOWN }
enum class MediaKind { VOICE, VIDEO, UNKNOWN }
enum class AudioQuality { UNKNOWN, BOTH_SIDES, SINGLE_SIDE, SILENT, PARTIAL, CORRUPT }
enum class ChannelLayout { UNKNOWN, MIXED, SEPARATE }
enum class RecordingState { REFERENCED, READY, MISSING, PERMISSION_LOST, FAILED, TRASHED }
enum class JobKind { TRANSCRIBE, CORRECT, SUMMARIZE }
enum class JobState { WAITING, RUNNING, COMPLETED, FAILED, INTERRUPTED, CANCELLED }
enum class SpeechEngine { MLKIT_ADVANCED, MLKIT_BASIC, GOOGLE_ON_DEVICE, WHISPER_SMALL }
enum class TextKind { ORIGINAL, CORRECTED, EDITED }

data class CallEntry(
    val id: String, val systemCallId: Long? = null, val contactLookupKey: String? = null,
    val displayName: String? = null, val normalizedNumber: String? = null,
    val startedAtMs: Long? = null, val durationMs: Long? = null,
    val direction: Direction = Direction.UNKNOWN, val simAccountId: String? = null,
    val media: MediaKind = MediaKind.UNKNOWN, val source: CallSource,
    val confidence: Confidence = Confidence.UNKNOWN, val emergency: Boolean? = null,
    val revision: Long = 0
)
data class Recording(
    val id: String, val callId: String?, val uri: String, val originalName: String,
    val sha256: String, val sizeBytes: Long, val mimeType: String?, val durationMs: Long?,
    val channels: ChannelLayout = ChannelLayout.UNKNOWN, val quality: AudioQuality = AudioQuality.UNKNOWN,
    val state: RecordingState = RecordingState.REFERENCED, val importedAtMs: Long,
    val revision: Long = 0
)
data class AudioAsset(
    val uri: String, val originalName: String, val sha256: String, val sizeBytes: Long,
    val mimeType: String?, val durationMs: Long?, val modifiedAtMs: Long? = null
)
data class TranscriptSegment(
    val index: Int, val text: String, val startMs: Long? = null, val endMs: Long? = null,
    val speaker: String? = null
)
data class TranscriptResult(val engine: SpeechEngine, val engineVersion: String, val language: String,
    val segments: List<TranscriptSegment>)
data class Evidence(val segmentIndex: Int, val quote: String)
data class SummaryPoint(val text: String, val evidence: List<Evidence>)
data class FollowUp(val text: String, val assignee: String?, val dueIso: String?, val evidence: List<Evidence>)
data class SummaryResult(val model: String, val modelVersion: String,
    val highlights: List<SummaryPoint>, val details: List<SummaryPoint>, val actions: List<FollowUp>,
    val formattedText: String? = null, val format: String? = null)
data class Job(
    val id: String, val recordingId: String, val kind: JobKind, val inputVersion: String,
    val state: JobState, val attempts: Int, val progress: Int, val reason: String?,
    val leaseToken: String?, val leaseUntilMs: Long?, val createdAtMs: Long, val bulk: Boolean = false
)
data class StoredTranscript(val id: String, val recordingId: String, val version: Int, val result: TranscriptResult)
data class SpeedDial(val slot: Int, val contactLookupKey: String?, val normalizedNumber: String, val confirmBeforeCall: Boolean) {
    init { require(slot in 2..99); require(normalizedNumber.isNotBlank()) }
}
data class RuntimeState(
    // Unknown Telecom state is deliberately blocking for AI and debugging OFF.
    val callsKnown: Boolean, val callCount: Int, val foreground: Boolean,
    val screenOn: Boolean, val charging: Boolean, val lowBattery: Boolean, val thermalSevere: Boolean
) {
    init { require(callCount >= 0) }
    val idle get() = callsKnown && callCount == 0
}

