package kr.smartdialer.core

import kotlin.test.*
import kotlinx.coroutines.test.runTest
import kr.smartdialer.core.ai.AiRunner
import kr.smartdialer.core.model.*
import kr.smartdialer.core.ports.*

class SelectedSpeechEngineTest {
    private val audio = AudioAsset("content://qa/audio", "test.m4a", "a".repeat(64), 100, "audio/mp4", 1000)
    private class Store(private val audio: AudioAsset) : AiStore {
        var job = Job("job", "recording", JobKind.TRANSCRIBE, audio.sha256, JobState.WAITING, 0, 0, null, null, null, 1)
        var output: TranscriptResult? = null
        override suspend fun enqueue(recordingId: String, kind: JobKind, inputVersion: String, nowMs: Long, bulk: Boolean) = Outcome.Ok(job)
        override suspend fun claim(nowMs: Long, leaseMs: Long, token: String, allowedKinds: Set<JobKind>, allowBulk: Boolean) = job.copy(state = JobState.RUNNING, leaseToken = token).also { job = it }
        override suspend fun heartbeat(id: String, token: String, nowMs: Long, leaseMs: Long, progress: Int) = true
        override suspend fun finish(id: String, token: String, nowMs: Long, state: JobState, reason: String?): Boolean { job = job.copy(state = state, reason = reason); return true }
        override suspend fun cancel(id: String) = false
        override suspend fun retry(id: String) = false
        override suspend fun get(id: String) = job
        override suspend fun recording(id: String) = Recording(id, null, audio.uri, audio.originalName, audio.sha256, audio.sizeBytes, audio.mimeType, audio.durationMs, importedAtMs = 1)
        override suspend fun transcript(id: String): StoredTranscript? = null
        override suspend fun completeTranscript(job: Job, token: String, result: TranscriptResult, nowMs: Long): Boolean { output = result; this.job = job.copy(state = JobState.COMPLETED); return true }
        override suspend fun completeSummary(job: Job, token: String, result: SummaryResult, nowMs: Long) = false
    }
    private suspend fun execute(selected: SpeechEngine?, missing: SpeechEngine? = null, fail: SpeechEngine? = null): Pair<List<SpeechEngine>, Store> {
        val store = Store(audio); val called = mutableListOf<SpeechEngine>()
        val speech = object : SpeechPort {
            override suspend fun capabilities() = listOf(SpeechEngine.WHISPER_SMALL, SpeechEngine.MLKIT_ADVANCED, SpeechEngine.MLKIT_BASIC).map {
                SpeechCapability(it, Capability(if (it == missing) Availability.NEEDS_DOWNLOAD else Availability.READY, "model status"), setOf("ko-KR"), true)
            }
            override suspend fun transcribe(asset: AudioAsset, language: String, engine: SpeechEngine): Outcome<TranscriptResult> {
                called += engine
                return if (engine == fail) failure(ErrorCode.ENGINE_FAILURE, "fixture failure") else Outcome.Ok(TranscriptResult(engine, "test", language, listOf(TranscriptSegment(0, "선택한 엔진의 결과"))))
            }
        }
        val source = object : AudioSource { override suspend fun inspect(uri: String) = Outcome.Ok(audio) }
        val nano = object : NanoPort {
            override suspend fun capability(language: String) = Capability(Availability.UNSUPPORTED, "not used")
            override suspend fun summarize(transcript: TranscriptResult): Outcome<SummaryResult> = error("not used")
        }
        AiRunner(store, source, speech, nano, { RuntimeState(true, 0, true, true, true, false, false) }, Clock { 1 }, IdGenerator { "owner" }, { selected }).runNext()
        return called to store
    }
    @Test fun manualGoogleSelectionDoesNotUseInstalledWhisper() = runTest {
        val (calls, store) = execute(SpeechEngine.MLKIT_BASIC)
        assertEquals(listOf(SpeechEngine.MLKIT_BASIC), calls)
        assertEquals(SpeechEngine.MLKIT_BASIC, store.output?.engine)
    }
    @Test fun selectedFailureDoesNotSilentlyFallBack() = runTest {
        val (calls, store) = execute(SpeechEngine.WHISPER_SMALL, fail = SpeechEngine.WHISPER_SMALL)
        assertEquals(listOf(SpeechEngine.WHISPER_SMALL), calls)
        assertEquals(JobState.FAILED, store.job.state); assertNull(store.output)
    }
    @Test fun removedSelectedModelDoesNotSwitchEngine() = runTest {
        val (calls, store) = execute(SpeechEngine.WHISPER_SMALL, missing = SpeechEngine.WHISPER_SMALL)
        assertTrue(calls.isEmpty()); assertEquals("NOT_READY", store.job.reason)
    }
    @Test fun oldAutomaticJobsRetainFallback() = runTest {
        val (calls, store) = execute(null, fail = SpeechEngine.WHISPER_SMALL)
        assertEquals(listOf(SpeechEngine.WHISPER_SMALL, SpeechEngine.MLKIT_ADVANCED), calls)
        assertEquals(SpeechEngine.MLKIT_ADVANCED, store.output?.engine)
    }
}
