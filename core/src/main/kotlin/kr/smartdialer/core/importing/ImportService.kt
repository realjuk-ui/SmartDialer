package kr.smartdialer.core.importing

import kotlin.math.abs
import kr.smartdialer.core.model.*
import kr.smartdialer.core.ports.*
import kr.smartdialer.core.search.KoreanSearch

data class ImportHints(val number: String? = null, val callTimeMs: Long? = null,
    val displayName: String? = null, val evidence: String? = null)
data class ImportRequest(val uri: String, val hints: ImportHints = ImportHints())
data class MatchCandidate(val call: CallEntry, val confidence: Confidence)
data class ImportPreview(val asset: AudioAsset, val hints: ImportHints, val candidates: List<MatchCandidate>)
data class ApprovedImport(val preview: ImportPreview, val selectedCallId: String? = null,
    val expectedCallRevision: Long? = null)
data class ImportReceipt(val batchId: String, val created: Int, val duplicates: Int, val recordingIds: List<String>)
data class UndoReceipt(val removedRecordings: Int, val retainedRecordings: Int)
data class PreviewItem(val request: ImportRequest, val result: Outcome<ImportPreview>)

class ImportService(private val source: AudioSource, private val store: ImportStore,
    private val ids: IdGenerator, private val clock: Clock) {
    suspend fun preview(requests: List<ImportRequest>): List<PreviewItem> = requests.map { request ->
        val inspected = source.inspect(request.uri)
        val result = when (inspected) {
            is Outcome.Err -> inspected
            is Outcome.Ok -> {
                val number = request.hints.number?.let(KoreanSearch::number)?.takeIf { it.isNotBlank() }
                val candidates = if (number == null || request.hints.callTimeMs == null) emptyList() else
                    store.systemCalls(number).filter { call ->
                        val time = call.startedAtMs
                        time != null && abs(time - request.hints.callTimeMs) <= 120_000 &&
                            (call.durationMs == null || inspected.value.durationMs == null ||
                                abs(call.durationMs - inspected.value.durationMs) <= 10_000)
                    }.map { MatchCandidate(it, Confidence.CANDIDATE) }
                Outcome.Ok(ImportPreview(inspected.value, request.hints.copy(number = number), candidates))
            }
        }
        PreviewItem(request, result)
    }

    suspend fun commit(approved: List<ApprovedImport>): Outcome<ImportReceipt> {
        if (approved.isEmpty() || approved.size > 1000) return failure(ErrorCode.INVALID_INPUT, "Select 1..1000 files per batch")
        // Re-read each source: previews can outlive permission grants or file contents.
        for (row in approved) {
            val inspected = source.inspect(row.preview.asset.uri)
            if (inspected is Outcome.Err) return inspected
            val current = (inspected as Outcome.Ok).value
            if (current.sha256 != row.preview.asset.sha256 || current.sizeBytes != row.preview.asset.sizeBytes)
                return failure(ErrorCode.SOURCE_CHANGED, "Source changed since preview")
            if (row.selectedCallId != null && row.preview.candidates.none {
                    it.call.id == row.selectedCallId && it.call.revision == row.expectedCallRevision
                }) return failure(ErrorCode.INVALID_INPUT, "Selected call must be a reviewed candidate")
        }
        return store.commit(ids.next(), approved, clock.nowMs())
    }
    suspend fun undo(batchId: String): Outcome<UndoReceipt> = store.undo(batchId)
}
