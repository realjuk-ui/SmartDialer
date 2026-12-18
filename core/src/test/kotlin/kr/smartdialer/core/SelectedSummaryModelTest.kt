package kr.smartdialer.core

import kotlin.test.*
import kotlinx.coroutines.test.runTest
import kr.smartdialer.core.ai.AiRunner
import kr.smartdialer.core.model.*
import kr.smartdialer.core.ports.*

class SelectedSummaryModelTest {
    private val audio = AudioAsset("content://qa/audio", "test.m4a", "a".repeat(64), 100, "audio/mp4", 1000)
    private class Store(private val audio: AudioAsset) : AiStore {
        var job = Job("job", "recording", JobKind.SUMMARIZE, "transcript", JobState.WAITING, 0, 0, null, null, null, 1)
        var output: SummaryResult? = null
        override suspend fun enqueue(recordingId: String, kind: JobKind, inputVersion: String, nowMs: Long, bulk: Boolean) = Outcome.Ok(job)
        override suspend fun claim(nowMs: Long, leaseMs: Long, token: String, allowedKinds: Set<JobKind>, allowBulk: Boolean) = job.copy(state = JobState.RUNNING, leaseToken = token).also { job = it }
        override suspend fun heartbeat(id: String, token: String, nowMs: Long, leaseMs: Long, progress: Int) = true
        override suspend fun finish(id: String, token: String, nowMs: Long, state: JobState, reason: String?): Boolean { job = job.copy(state = state, reason = reason); return true }
        override suspend fun cancel(id: String) = false
        override suspend fun retry(id: String) = false
        override suspend fun get(id: String) = job
        override suspend fun recording(id: String) = Recording(id, null, audio.uri, audio.originalName, audio.sha256, audio.sizeBytes, audio.mimeType, audio.durationMs, importedAtMs = 1)
        override suspend fun transcript(id: String) = StoredTranscript(id,"recording",1,TranscriptResult(SpeechEngine.WHISPER_SMALL,"test","ko-KR",listOf(TranscriptSegment(0,"다음 주 논의합시다"))))
        override suspend fun completeTranscript(job: Job, token: String, result: TranscriptResult, nowMs: Long) = false
        override suspend fun completeSummary(job: Job, token: String, result: SummaryResult, nowMs: Long):Boolean {output=result;this.job=job.copy(state=JobState.COMPLETED);return true}
    }
    private suspend fun execute(requested:String, ready:Boolean=true, backgroundBlocked:Boolean=false, disabled:Boolean=false, stopDuring:Boolean=false):Pair<List<String>,Store> {
        val store=Store(audio);val calls=mutableListOf<String>()
        val source=object:AudioSource{override suspend fun inspect(uri:String)=Outcome.Ok(audio)}
        val speech=object:SpeechPort{
            override suspend fun capabilities()=emptyList<SpeechCapability>()
            override suspend fun transcribe(asset:AudioAsset,language:String,engine:SpeechEngine):Outcome<TranscriptResult> = error("not used")
        }
        val model=object:SummaryModelPort{
            override suspend fun capability(language:String)=error("Must honor the job's selected model")
            override suspend fun summarize(transcript:TranscriptResult):Outcome<SummaryResult> = error("Must honor the job's selected model")
            override suspend fun capabilityFor(language:String,model:String)=Capability(if(ready)Availability.READY else Availability.NEEDS_DOWNLOAD,"model status")
            override suspend fun summarizeWith(transcript:TranscriptResult,model:String):Outcome<SummaryResult> {
                calls+=model
                if(stopDuring) kotlinx.coroutines.delay(1000)
                if (backgroundBlocked) return failure(ErrorCode.BUSY, "FOREGROUND_REQUIRED", true)
                val text="[한 줄 요약]\n- 일정 협의\n[핵심 내용]\n- 다음 주 논의\n[할 일·일정]\n- 없음\n[주요 교정]\n- 없음"
                return Outcome.Ok(SummaryResult(model,"test",emptyList(),emptyList(),emptyList(),text,kr.smartdialer.core.ai.SummaryPrompts.NANO_FORMAT))
            }
        }
        AiRunner(store,source,speech,model,{RuntimeState(true,0,true,true,true,false,false)},Clock{1},IdGenerator{"owner"},requestedSummaryModel={requested},jobBlocked={if(disabled || (stopDuring && calls.isNotEmpty()))"AUTO_DISABLED" else null}).runNext()
        return calls to store
    }
    @Test fun disabledAutomaticJobNeverInvokesEngine()=runTest {
        val(calls,store)=execute("nano",disabled=true)
        assertTrue(calls.isEmpty());assertNull(store.output)
        assertEquals(JobState.FAILED,store.job.state);assertEquals("AUTO_DISABLED",store.job.reason)
    }
    @Test fun switchingAutomaticOffDuringInferencePreventsCommit()=runTest {
        val(calls,store)=execute("nano",stopDuring=true)
        assertEquals(listOf("nano"),calls);assertNull(store.output)
        assertEquals(JobState.INTERRUPTED,store.job.state);assertEquals("AUTO_DISABLED",store.job.reason)
    }
    @Test fun jobChoiceIsUsedInsteadOfCurrentDefault()=runTest {
        val(calls,store)=execute("qwen")
        assertEquals(listOf("qwen"),calls);assertEquals("qwen",store.output?.model)
    }
    @Test fun missingSelectedModelDoesNotFallBackToAnotherModel()=runTest {
        val(calls,store)=execute("qwen",false)
        assertTrue(calls.isEmpty());assertNull(store.output);assertEquals(JobState.FAILED,store.job.state)
        assertTrue(store.job.reason.orEmpty().contains("model status"))
    }
    @Test fun foregroundRaceDefersSummaryInsteadOfPermanentlyFailingIt()=runTest {
        val (_, store) = execute("nano", backgroundBlocked = true)
        assertEquals(JobState.INTERRUPTED, store.job.state)
        assertEquals("FOREGROUND_REQUIRED", store.job.reason)
        assertNull(store.output)
    }
}
