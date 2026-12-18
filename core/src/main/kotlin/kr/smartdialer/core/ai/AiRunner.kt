package kr.smartdialer.core.ai

import kotlinx.coroutines.*
import kr.smartdialer.core.model.*
import kr.smartdialer.core.model.Job
import kr.smartdialer.core.ports.*

/** One durable job per invocation. Stage 2 schedules this; foreground restrictions still apply. */
class AiRunner(private val store: AiStore, private val source: AudioSource,
    private val speech: SpeechPort, private val nano: NanoPort,
    private val runtime: () -> RuntimeState, private val clock: Clock, private val ids: IdGenerator,
    private val requestedEngine: suspend (String) -> SpeechEngine? = { null },
    private val requestedSummaryModel: suspend (String) -> String? = { null },
    private val jobBlocked: suspend (Job) -> String? = { null }) {
    var lastCompletedJob: Job? = null; private set
    private val leaseMs = 30_000L
    private class Interrupted(val reason: String) : CancellationException(reason)

    suspend fun runNext(): Outcome<Boolean> {
        lastCompletedJob = null
        val initial = runtime()
        AiPolicy.blocked(JobKind.TRANSCRIBE, initial, false)?.let { return failure(ErrorCode.BUSY, it, true) }
        val token = ids.next()
        val kinds = if (initial.foreground && initial.screenOn) JobKind.entries.toSet() else setOf(JobKind.TRANSCRIBE)
        val job = try { store.claim(clock.nowMs(), leaseMs, token, kinds, initial.charging) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { return failure(ErrorCode.STORAGE_FAILURE, "Unable to claim AI job", true) }
            ?: return Outcome.Ok(false)
        return try {
            coroutineScope {
                val owner = currentCoroutineContext().job
                val monitor = launch {
                    var lastHeartbeat = clock.nowMs()
                    var lastCancellationCheck = clock.nowMs()
                    while (isActive) {
                        delay(250)
                        val blocked = jobBlocked(job) ?: AiPolicy.blocked(job.kind, runtime(), job.bulk)
                        if (blocked != null) { owner.cancel(Interrupted(blocked)); break }
                        if (clock.nowMs() - lastCancellationCheck >= 1000) {
                            val current = store.get(job.id)
                            if (current?.state != JobState.RUNNING || current.leaseToken != token) {
                                owner.cancel(Interrupted("LEASE_LOST")); break
                            }
                            lastCancellationCheck = clock.nowMs()
                        }
                        if (clock.nowMs() - lastHeartbeat >= 10_000) {
                            if (!store.heartbeat(job.id, token, clock.nowMs(), leaseMs, job.progress)) {
                                owner.cancel(Interrupted("LEASE_LOST")); break
                            }
                            lastHeartbeat = clock.nowMs()
                        }
                    }
                }
                try {
                    val blocked = AiPolicy.blocked(job.kind, runtime(), job.bulk)
                    if (blocked != null) throw Interrupted(blocked)
                    jobBlocked(job)?.let {
                        store.finish(job.id, token, clock.nowMs(), JobState.FAILED, it)
                        return@coroutineScope failure(ErrorCode.NOT_READY, it, true)
                    }
                    val result = execute(job, token)
                    if(result is Outcome.Ok && result.value) lastCompletedJob = job
                    if (result is Outcome.Err) {
                        val deferred = result.problem.code == ErrorCode.BUSY && result.problem.reason == "FOREGROUND_REQUIRED"
                        store.finish(job.id, token, clock.nowMs(), if (deferred) JobState.INTERRUPTED else JobState.FAILED,
                            if (deferred) "FOREGROUND_REQUIRED"
                            else if (job.kind == JobKind.SUMMARIZE) "${result.problem.code.name} · ${result.problem.reason.take(400)}" else result.problem.code.name)
                    }
                    result
                } finally { monitor.cancel() }
            }
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                store.finish(job.id, token, clock.nowMs(), JobState.INTERRUPTED,
                    (e as? Interrupted)?.reason ?: "EXECUTION_CANCELLED")
            }
            if (e is Interrupted) failure(ErrorCode.BUSY, e.reason, true) else throw e
        } catch (_: Exception) {
            store.finish(job.id, token, clock.nowMs(), JobState.FAILED, "ENGINE_FAILURE")
            failure(ErrorCode.ENGINE_FAILURE, "AI execution failed; sensitive engine messages omitted", true)
        }
    }

    private suspend fun execute(job: Job, token: String): Outcome<Boolean> {
        val recording = store.recording(job.recordingId) ?: return failure(ErrorCode.NOT_FOUND, "Recording missing")
        if (recording.state !in setOf(RecordingState.READY, RecordingState.REFERENCED))
            return failure(ErrorCode.NOT_READY, "Recording unavailable")
        when (job.kind) {
            JobKind.TRANSCRIBE -> {
                if (job.inputVersion != recording.sha256) return failure(ErrorCode.STALE_STATE, "Audio version changed")
                val inspected = source.inspect(recording.uri)
                if (inspected is Outcome.Err) return inspected
                val asset = (inspected as Outcome.Ok).value
                if (asset.sha256 != recording.sha256) return failure(ErrorCode.SOURCE_CHANGED, "Audio bytes changed")
                val selected = requestedEngine(job.id)
                val capabilities = speech.capabilities()
                val engines = if (selected == null) AiPolicy.speechOrder(capabilities, "ko-KR") else {
                    val capability = capabilities.firstOrNull { it.engine == selected && it.fileInput && "ko-KR" in it.languages }
                        ?: return failure(ErrorCode.UNSUPPORTED, "선택한 전사 모듈은 한국어 파일 입력을 지원하지 않습니다")
                    if (!capability.capability.ready) return failure(ErrorCode.NOT_READY, capability.capability.reason, true)
                    listOf(selected)
                }
                if (engines.isEmpty()) return failure(ErrorCode.UNSUPPORTED, "No Korean on-device file transcription engine")
                var last: Outcome.Err? = null
                for (engine in engines) {
                    (jobBlocked(job) ?: AiPolicy.blocked(job.kind, runtime(), job.bulk))?.let { throw Interrupted(it) }
                    val result = speech.transcribe(asset, "ko-KR", engine)
                    if (result is Outcome.Ok) {
                        if (result.value.engine != engine || result.value.language != "ko-KR" || !AiPolicy.validTranscript(result.value))
                            return failure(ErrorCode.INTEGRITY_FAILURE, "Invalid transcript output")
                        currentCoroutineContext().ensureActive()
                        (jobBlocked(job) ?: AiPolicy.blocked(job.kind, runtime(), job.bulk))?.let { throw Interrupted(it) }
                        return if (store.completeTranscript(job, token, result.value, clock.nowMs())) Outcome.Ok(true)
                        else failure(ErrorCode.CONFLICT, "Job lease or source version changed")
                    }
                    last = result as Outcome.Err
                    if (last.problem.code !in setOf(ErrorCode.UNSUPPORTED, ErrorCode.NOT_READY, ErrorCode.ENGINE_FAILURE)) return last
                }
                return last ?: failure(ErrorCode.UNSUPPORTED, "No engine")
            }
            JobKind.SUMMARIZE -> {
                // inputVersion is an immutable transcript ID, not a mutable 'latest' pointer.
                val transcript = store.transcript(job.inputVersion) ?: return failure(ErrorCode.NOT_FOUND, "Transcript version missing")
                if (transcript.recordingId != job.recordingId) return failure(ErrorCode.INVALID_INPUT, "Transcript belongs to another recording")
                val selectedModel = requestedSummaryModel(job.id)
                val routed = nano as? SummaryModelPort
                val capability = if(selectedModel != null && routed != null) routed.capabilityFor(transcript.result.language,selectedModel) else nano.capability(transcript.result.language)
                if (!capability.ready) return failure(ErrorCode.UNSUPPORTED, capability.reason)
                val result = if(selectedModel != null && routed != null) routed.summarizeWith(transcript.result,selectedModel) else nano.summarize(transcript.result)
                if (result is Outcome.Err) return result
                val summary = (result as Outcome.Ok).value
                if (!AiPolicy.validSummary(summary, transcript.result)) return failure(ErrorCode.INTEGRITY_FAILURE, "Summary evidence invalid")
                currentCoroutineContext().ensureActive()
                (jobBlocked(job) ?: AiPolicy.blocked(job.kind, runtime(), job.bulk))?.let { throw Interrupted(it) }
                return if (store.completeSummary(job, token, summary, clock.nowMs())) Outcome.Ok(true)
                else failure(ErrorCode.CONFLICT, "Job lease changed")
            }
            JobKind.CORRECT -> {
                val source = store.transcript(job.inputVersion) ?: return failure(ErrorCode.NOT_FOUND, "원본 전사 없음")
                if (source.recordingId != job.recordingId) return failure(ErrorCode.INVALID_INPUT, "다른 녹음의 전사입니다")
                val corrector = nano as? CorrectionPort ?: return failure(ErrorCode.UNSUPPORTED, "보정 엔진 없음")
                val persistence = store as? CorrectionStore ?: return failure(ErrorCode.UNSUPPORTED, "보정 저장소 없음")
                val result = corrector.correct(source.result)
                if (result is Outcome.Err) return result
                currentCoroutineContext().ensureActive()
                (jobBlocked(job) ?: AiPolicy.blocked(job.kind, runtime(), job.bulk))?.let { throw Interrupted(it) }
                val text = (result as Outcome.Ok).value
                if (!AiPolicy.validTranscript(text)) return failure(ErrorCode.INTEGRITY_FAILURE, "보정 출력 검증 실패")
                return if (persistence.completeCorrection(job, token, text, clock.nowMs())) Outcome.Ok(true) else failure(ErrorCode.CONFLICT, "작업 임대 변경")
            }
        }
    }
}
