package kr.smartdialer.app

import android.content.Intent
import android.os.Bundle
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.google.mlkit.genai.prompt.*
import com.google.mlkit.genai.common.*
import kotlinx.coroutines.*
import kr.smartdialer.core.ai.SummaryPrompts
import kr.smartdialer.core.ai.SummaryFormatting
import org.junit.Test

/** Synthetic text only: never reads stored recordings or transcripts. */
class NanoDeviceDiagnosticTest {
    @Test fun reportStoredSummaryStatusOnly() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val graph = (context.applicationContext as DialerApplication).graph
        val report = withContext(Dispatchers.IO) {
            val recordings = graph.recordings()
            recordings.map { recording ->
                val jobs = graph.jobs(recording.id)
                val summaries = graph.summaries(recording.id)
                "recordingSummaryStatus: transcripts=${graph.transcripts(recording.id).size}; summaries=${summaries.size}; models=${summaries.map { it.model }}; jobs=${jobs.map { "${it.kind}:${it.state}:${it.reason.orEmpty()}" }}"
            }.joinToString("\n")
        }
        instrumentation.sendStatus(0, Bundle().apply { putString("stream", report + "\n") })
    }
    @Test fun syntheticSummaryDiagnosis() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        fun report(text: String) = instrumentation.sendStatus(0, Bundle().apply { putString("stream", text + "\n") })
        val context = instrumentation.targetContext
        val graph = (context.applicationContext as DialerApplication).graph
        val jobStates = withContext(Dispatchers.IO) { graph.recordings().flatMap { graph.jobs(it.id) }.groupingBy { "${it.kind}:${it.state}:${it.reason.orEmpty()}" }.eachCount() }
        report("storedJobStates=$jobStates")
        ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java).putExtra("tab", 4)).use { scenario ->
            scenario.onActivity { activity ->
                activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                activity.setTurnScreenOn(true)
            }
            report("Waiting for unlocked foreground; synthetic text only")
            withTimeout(120000) {
                while (context.getSystemService(android.app.KeyguardManager::class.java).isDeviceLocked ||
                    !context.getSystemService(android.os.PowerManager::class.java).isInteractive) delay(500)
            }
            delay(1500)
            val model = Generation.getClient(generationConfig { })
            try {
                report("status=${model.checkStatus()}; limit=${model.getTokenLimit()}; model=${model.getBaseModelName()}")
                val text = SummaryPrompts.nanoInput("김 대리는 내일 오후 3시까지 견적서를 보내기로 했습니다. 회의는 금요일 오전 10시에 진행합니다.")
                try { report("inputTokens=${model.countTokens(generateContentRequest(TextPart(text)) { }).totalTokens}") }
                catch (e: GenAiException) { report("tokenCountCode=${e.errorCode}; tokenCountDiagnostic=${e.message}; continuing synthetic generation") }
                val output = withTimeout(90000) { model.generateContent(generateContentRequest(TextPart(text)) { temperature = 0.1f; maxOutputTokens = 1100 }) }
                val candidate = output.candidates.firstOrNull()
                report("finish=${candidate?.finishReason}; valid=${candidate?.let { SummaryFormatting.valid(SummaryPrompts.NANO_FORMAT, SummaryFormatting.clean(it.text)) }}; syntheticOutput=${candidate?.text}")
                val source = kr.smartdialer.core.model.TranscriptResult(kr.smartdialer.core.model.SpeechEngine.WHISPER_SMALL, "synthetic", "ko-KR",
                    listOf(kr.smartdialer.core.model.TranscriptSegment(0, "김 대리는 내일 오후 3시까지 견적서를 보내기로 했습니다. 회의는 금요일 오전 10시에 진행합니다.")))
                val summary = graph.nano.summarize(source)
                check(summary is kr.smartdialer.core.model.Outcome.Ok) { "Adapter failed: $summary" }
                check(SummaryFormatting.valid(SummaryPrompts.NANO_FORMAT, summary.value.formattedText.orEmpty()))
                report("Production Nano adapter summary passed; chars=${summary.value.formattedText?.length}")
            } catch (e: GenAiException) { report("genAiCode=${e.errorCode}; diagnostic=${e.message}"); throw e }
            finally { model.close() }
        }
    }
}
