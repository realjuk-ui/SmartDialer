package kr.smartdialer.app

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import kr.smartdialer.core.model.*
import org.junit.Assert.*
import org.junit.Test

/** Retries exactly one existing failed Nano summary. Audio and transcript data are preserved. */
class NanoExistingSummaryRecoveryTest {
    @Test fun retryOneFailedNanoSummaryAndPreserveTranscript() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val graph = (context.applicationContext as DialerApplication).graph
        val failed = withContext(Dispatchers.IO) {
            graph.recordings().flatMap { graph.jobs(it.id) }.filter { it.kind == JobKind.SUMMARIZE && it.state == JobState.FAILED }
        }
        val matching = withContext(Dispatchers.IO) { failed.filter { job ->
            (graph.requestedSummaryModel(job.id) ?: "nano") == "nano" && graph.summaries(job.recordingId).any {
                it.model.contains("Qwen", true)
            }
        } }
        check(matching.isNotEmpty()) { "No failed Nano job with a successful Qwen summary of the same transcript; unchanged" }
        val failedJob = matching.maxBy { it.createdAtMs }
        val model = withContext(Dispatchers.IO) { graph.requestedSummaryModel(failedJob.id) }
        check(model == null || model == "nano") { "The existing failed summary is not a Nano job; unchanged" }
        val transcriptsBefore = withContext(Dispatchers.IO) { graph.transcripts(failedJob.recordingId) }
        val recordingBefore = graph.recording(failedJob.recordingId)!!
        val savedSummariesBefore = graph.summaries(failedJob.recordingId)
        val qwenSource = savedSummariesBefore.first { it.model.contains("Qwen", true) }.transcriptId
        val useFailedSource = InstrumentationRegistry.getArguments().getString("nano_source") == "failed"
        val targetSource = if (useFailedSource) failedJob.inputVersion else qwenSource
        val summariesBefore = savedSummariesBefore.map { it.id }.toSet()
        ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java).putExtra("tab", 3)).use { scenario ->
            scenario.onActivity { it.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); it.setTurnScreenOn(true) }
            withTimeout(120000) { while (context.getSystemService(android.app.KeyguardManager::class.java).isDeviceLocked) delay(500) }
            delay(1500)
            val job = if (failedJob.inputVersion == targetSource) {
                check(withContext(Dispatchers.IO) { graph.api.retryJob(failedJob.id) } is Outcome.Ok)
                failedJob
            } else {
                val queued = withContext(Dispatchers.IO) { graph.enqueueSummary(failedJob.recordingId, targetSource, "nano") }
                check(queued is Outcome.Ok) { "Unable to queue Nano for the Qwen transcript" }
                queued.value
            }
            instrumentation.sendStatus(0, Bundle().apply { putString("stream", "Nano test source=${if (useFailedSource) "original-failed" else "exact-qwen"}; failedJobUsedSameTranscriptAsQwen=${failedJob.inputVersion == qwenSource}\n") })
            withTimeout(300000) {
                while (true) {
                    graph.runAi()
                    val state = graph.jobs(job.recordingId).first { it.id == job.id }
                    if (state.state == JobState.COMPLETED) break
                    check(state.state != JobState.FAILED) { "Existing summary retry failed: ${state.reason}" }
                    delay(500)
                }
            }
            assertEquals(transcriptsBefore, graph.transcripts(job.recordingId))
            assertEquals(recordingBefore.uri, graph.recording(job.recordingId)!!.uri)
            assertEquals(recordingBefore.sha256, graph.recording(job.recordingId)!!.sha256)
            val added = graph.summaries(job.recordingId).filter { it.id !in summariesBefore }
            assertTrue(graph.summaries(job.recordingId).containsAll(savedSummariesBefore))
            assertTrue(added.any { it.transcriptId == job.inputVersion && it.model == "Gemini Nano" })
            instrumentation.sendStatus(0, Bundle().apply { putString("stream", "Nano retry COMPLETED; source=${if (useFailedSource) "original-failed" else "exact-qwen"}; newSummaries=${added.size}; modelVersions=${added.map { it.modelVersion }}; existing Qwen/other summaries and transcripts preserved; content omitted\n") })
        }
    }
}
