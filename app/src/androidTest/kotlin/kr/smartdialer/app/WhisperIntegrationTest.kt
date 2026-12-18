package kr.smartdialer.app

import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import kotlinx.coroutines.*
import kr.smartdialer.core.model.*
import org.junit.*
import org.junit.Assert.*
import java.io.File

/** Explicit emulator-only test: downloads the pinned real model; never reads user recordings. */
class WhisperIntegrationTest {
    @Test fun downloadVerifyTranscribeAndCancelOnDisposableEmulator() = runBlocking<Unit> {
        val inst = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(inst)
        Assume.assumeTrue(device.executeShellCommand("getprop ro.kernel.qemu").trim() == "1")
        val fixture = InstrumentationRegistry.getArguments().getString("fixture")
        Assume.assumeTrue(!fixture.isNullOrBlank())
        val context = inst.targetContext
        val graph = (context.applicationContext as DialerApplication).graph
        fun text(value: String) = checkNotNull(device.wait(Until.findObject(By.text(value)), 15000)) { "Missing control: $value" }
        try {
            graph.whisperModels.remove()
            ActivityScenario.launch<FeaturesActivity>(Intent(context, FeaturesActivity::class.java).putExtra("section", "transcription")).use {
                text("Whisper small 다운로드").click(); text("다운로드").click()
                withTimeout(300000) {
                    while (!graph.whisperModels.snapshot().ready) {
                        val state = graph.whisperModels.snapshot()
                        assertTrue("Download stopped: ${state.phase}", state.downloading || state.phase == "checking")
                        delay(2000)
                    }
                }
                text("Whisper 모델 삭제")
                val file = File(requireNotNull(fixture))
                val audio = AudioAsset(android.net.Uri.fromFile(file).toString(), "synthetic-korean.wav", "qa", file.length(), "audio/wav", null)
                val result = withTimeout(240000) { graph.whisperSpeech.transcribe(audio, "ko-KR", SpeechEngine.WHISPER_SMALL) }
                assertTrue("Whisper inference failed", result is Outcome.Ok)
                val transcript = (result as Outcome.Ok).value
                val content = transcript.segments.joinToString(" ") { it.text }
                assertTrue("Korean meeting word missing", content.contains("회의"))
                assertTrue(transcript.segments.all { row -> val start = row.startMs; val end = row.endMs; start != null && end != null && end >= start })
                val started = android.os.SystemClock.elapsedRealtime()
                try {
                    withTimeout(500) { graph.whisperSpeech.transcribe(audio, "ko-KR", SpeechEngine.WHISPER_SMALL) }
                    fail("Inference cancellation was not propagated")
                } catch (_: TimeoutCancellationException) { }
                assertTrue("Native cancellation did not finish promptly", android.os.SystemClock.elapsedRealtime() - started < 30000)
            }
        } finally { graph.whisperModels.remove() }
        assertFalse(graph.whisperModels.snapshot().ready)
    }
}
