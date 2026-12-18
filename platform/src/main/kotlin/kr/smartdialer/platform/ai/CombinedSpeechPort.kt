package kr.smartdialer.platform.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kr.smartdialer.core.model.*
import kr.smartdialer.core.ports.*

class CombinedSpeechPort(private val google: SpeechPort, private val whisper: SpeechPort) : SpeechPort {
    override suspend fun capabilities(): List<SpeechCapability> = listOf(whisper, google).flatMap { port ->
        try { withTimeoutOrNull(15000) { port.capabilities() }.orEmpty() } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
    }
    override suspend fun transcribe(asset: AudioAsset, language: String, engine: SpeechEngine) =
        (if (engine == SpeechEngine.WHISPER_SMALL) whisper else google).transcribe(asset, language, engine)
}
