package kr.smartdialer.core.ports

import kr.smartdialer.core.model.*
import kr.smartdialer.core.importing.*

fun interface IdGenerator { fun next(): String }
fun interface Clock { fun nowMs(): Long }

interface AudioSource {
    /** Read-only content URI inspection. Must hash bytes, never infer call time from mtime. */
    suspend fun inspect(uri: String): Outcome<AudioAsset>
}
interface ImportStore {
    suspend fun systemCalls(number: String?): List<CallEntry>
    /** Atomic transaction; rechecks hash dedup and target revision. No system CallLog writes. */
    suspend fun commit(batchId: String, rows: List<ApprovedImport>, nowMs: Long): Outcome<ImportReceipt>
    /** Removes only untouched rows created by this batch, never source files. */
    suspend fun undo(batchId: String): Outcome<UndoReceipt>
}
interface JobStore {
    suspend fun enqueue(recordingId: String, kind: JobKind, inputVersion: String, nowMs: Long, bulk: Boolean = false): Outcome<Job>
    /** Atomic compare-and-set lease; expired RUNNING jobs return to INTERRUPTED. */
    suspend fun claim(nowMs: Long, leaseMs: Long, token: String,
        allowedKinds: Set<JobKind> = JobKind.entries.toSet(), allowBulk: Boolean = true): Job?
    suspend fun heartbeat(id: String, token: String, nowMs: Long, leaseMs: Long, progress: Int): Boolean
    suspend fun finish(id: String, token: String, nowMs: Long, state: JobState, reason: String?): Boolean
    suspend fun cancel(id: String): Boolean
    suspend fun retry(id: String): Boolean
    suspend fun get(id: String): Job?
}
interface AiStore : JobStore {
    suspend fun recording(id: String): Recording?
    suspend fun transcript(id: String): StoredTranscript?
    /** Persist output and complete its lease in ONE transaction. No overwriting original text. */
    suspend fun completeTranscript(job: Job, token: String, result: TranscriptResult, nowMs: Long): Boolean
    suspend fun completeSummary(job: Job, token: String, result: SummaryResult, nowMs: Long): Boolean
}
data class SpeechCapability(val engine: SpeechEngine, val capability: Capability,
    val languages: Set<String>, val fileInput: Boolean)
interface SpeechPort {
    suspend fun capabilities(): List<SpeechCapability>
    /** On-device engines only; no audio upload or microphone-replay fallback. */
    suspend fun transcribe(asset: AudioAsset, language: String, engine: SpeechEngine): Outcome<TranscriptResult>
}
interface NanoPort {
    suspend fun capability(language: String): Capability
    /** Adapter must cover ALL input using token-aware chunk/map/reduce, preserving evidence. */
    suspend fun summarize(transcript: TranscriptResult): Outcome<SummaryResult>
}
enum class DebugSwitch { USB, WIRELESS }
data class DebugState(val usb: Boolean?, val wireless: Boolean?, val serviceAlive: Boolean?, val observedAtMs: Long)
interface DebugPort {
    suspend fun capability(): Capability
    suspend fun set(switch: DebugSwitch, enabled: Boolean): Outcome<Unit>
    suspend fun read(): Outcome<DebugState>
}
interface RecordingPort {
    suspend fun capability(): Capability
    suspend fun start(callId: String): Outcome<Unit>
    /** Must flush, close and verify the saved audio; never reports success before validation. */
    suspend fun stopAndVerify(): Outcome<Recording>
}
data class PlaceCallRequest(val number: String, val video: Boolean = false, val accountId: String? = null)
interface TelecomPort {
    suspend fun capability(video: Boolean, accountId: String?): Capability
    suspend fun isEmergency(number: String): Outcome<Boolean>
    /** Submission is not proof of connection. Telecom callbacks own actual call state. */
    suspend fun place(request: PlaceCallRequest): Outcome<Unit>
}
interface ContactsPort {
    suspend fun search(query: String, limit: Int = 50): Outcome<List<ContactSearchRow>>
}
data class ContactSearchRow(val lookupKey: String, val name: String, val numbers: List<String>,
    val company: String? = null, val department: String? = null, val lastUsedAtMs: Long? = null)

// Stage 2 boundaries. No fake success or sample data implementations.
interface PlaybackPort { suspend fun open(recordingId: String): Outcome<Unit>; suspend fun pause(): Outcome<Unit> }
interface SpeedDialStore {
    suspend fun list(): List<SpeedDial>
    suspend fun save(value: SpeedDial): Outcome<Unit>
    suspend fun remove(slot: Int): Outcome<Unit>
}

interface SummaryModelPort : NanoPort {
    suspend fun capabilityFor(language:String,model:String): Capability
    suspend fun summarizeWith(transcript:TranscriptResult,model:String): Outcome<SummaryResult>
}

