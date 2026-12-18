package kr.smartdialer.core

import kr.smartdialer.core.ai.*
import kr.smartdialer.core.model.*
import kr.smartdialer.core.ports.SpeechCapability
import kotlin.math.*
import kotlin.test.*
import org.junit.Test

class AudioResamplerTest {
    private fun tone(rate: Int, frequency: Int): List<Float> {
        val result = mutableListOf<Float>(); val converter = AudioResampler(rate, result::add)
        repeat(rate) { converter.accept((sin(2 * PI * frequency * it / rate) * 0.5).toFloat()) }; converter.finish()
        return result
    }
    @Test fun sampleCountsPreserveDurationAcrossRates() {
        for (rate in listOf(8000, 16000, 44100, 48000)) assertTrue(abs(tone(rate, 1000).size - 16000) <= 1)
    }
    @Test fun lowPassSuppressesAliasedHighFrequency() {
        fun rms(rows: List<Float>) = sqrt(rows.drop(100).dropLast(100).map { it.toDouble() * it }.average())
        val voice = rms(tone(48000, 1000)); val rejected = rms(tone(48000, 12000))
        assertTrue(voice > 0.3); assertTrue(rejected < voice / 30)
    }
    @Test fun nativeSampleRateIsUnchangedAndFinishIsIdempotent() {
        val result = mutableListOf<Float>(); val converter = AudioResampler(16000, result::add)
        listOf(0.2f, -0.4f, 0.8f).forEach(converter::accept); converter.finish(); converter.finish()
        assertEquals(listOf(0.2f, -0.4f, 0.8f), result)
    }
    @Test fun installedWhisperIsPreferredAndUnavailableModelsAreSkipped() {
        val ready = Capability(Availability.READY, "ready")
        val missing = Capability(Availability.NEEDS_DOWNLOAD, "download")
        fun cap(engine: SpeechEngine, value: Capability) = SpeechCapability(engine, value, setOf("ko-KR"), true)
        assertEquals(listOf(SpeechEngine.WHISPER_SMALL, SpeechEngine.MLKIT_ADVANCED), AiPolicy.speechOrder(listOf(cap(SpeechEngine.MLKIT_ADVANCED, ready), cap(SpeechEngine.WHISPER_SMALL, ready)), "ko-KR"))
        assertEquals(listOf(SpeechEngine.MLKIT_ADVANCED), AiPolicy.speechOrder(listOf(cap(SpeechEngine.MLKIT_ADVANCED, ready), cap(SpeechEngine.WHISPER_SMALL, missing)), "ko-KR"))
    }
}
