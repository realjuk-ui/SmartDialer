package kr.smartdialer.core.api

import kr.smartdialer.core.calling.*
import kr.smartdialer.core.importing.*
import kr.smartdialer.core.model.*
import kr.smartdialer.core.ports.*

/** In-process API. No HTTP listener, cloud dependency or API keys. */
interface DialerApi {
    suspend fun previewImport(requests: List<ImportRequest>): Outcome<List<PreviewItem>>
    suspend fun commitImport(rows: List<ApprovedImport>): Outcome<ImportReceipt>
    suspend fun undoImport(batchId: String): Outcome<UndoReceipt>
    suspend fun enqueueAi(recordingId: String, kind: JobKind, inputVersion: String, bulk: Boolean = false): Outcome<Job>
    suspend fun getJob(id: String): Outcome<Job>
    suspend fun cancelJob(id: String): Outcome<Boolean>
    suspend fun retryJob(id: String): Outcome<Boolean>
    suspend fun placeCall(request: PlaceCallRequest): Outcome<CallSubmission>
}
class LocalDialerApi(private val imports: ImportService, private val jobs: JobStore,
    private val calls: CallService, private val clock: Clock) : DialerApi {
    override suspend fun previewImport(requests: List<ImportRequest>): Outcome<List<PreviewItem>> = protect {
        if (requests.size !in 1..1000) failure(ErrorCode.INVALID_INPUT, "Select 1..1000 files per batch")
        else Outcome.Ok(imports.preview(requests))
    }
    override suspend fun commitImport(rows: List<ApprovedImport>) = protect { imports.commit(rows) }
    override suspend fun undoImport(batchId: String) = protect { imports.undo(batchId) }
    override suspend fun enqueueAi(recordingId: String, kind: JobKind, inputVersion: String, bulk: Boolean) = protect {
        jobs.enqueue(recordingId, kind, inputVersion, clock.nowMs(), bulk)
    }
    override suspend fun getJob(id: String) = protect { jobs.get(id)?.let { Outcome.Ok(it) } ?: failure(ErrorCode.NOT_FOUND, "Job missing") }
    override suspend fun cancelJob(id: String) = protect { Outcome.Ok(jobs.cancel(id)) }
    override suspend fun retryJob(id: String) = protect { Outcome.Ok(jobs.retry(id)) }
    override suspend fun placeCall(request: PlaceCallRequest) = protect { calls.place(request) }
    private suspend fun <T> protect(block: suspend () -> Outcome<T>): Outcome<T> = try { block() }
    catch (e: kotlinx.coroutines.CancellationException) { throw e }
    catch (_: Exception) { failure(ErrorCode.STORAGE_FAILURE, "Operation unavailable; no sensitive details exposed", true) }
}
