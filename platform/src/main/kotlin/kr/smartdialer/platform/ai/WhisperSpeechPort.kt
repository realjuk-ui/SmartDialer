package kr.smartdialer.platform.ai

import android.content.Context
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kr.smartdialer.core.model.*
import kr.smartdialer.core.ports.*
import org.json.JSONArray
import java.io.File

class WhisperSpeechPort(context: Context, private val models: WhisperModelManager) : SpeechPort {
    private val app = context.applicationContext
    private val execution = Mutex()
    override suspend fun capabilities(): List<SpeechCapability> {
        val state = models.snapshot()
        val availability = when { state.ready -> Availability.READY; state.phase == "unsupported" -> Availability.UNSUPPORTED; else -> Availability.NEEDS_DOWNLOAD }
        return listOf(SpeechCapability(SpeechEngine.WHISPER_SMALL, Capability(availability, state.message), setOf("ko-KR"), true))
    }
    override suspend fun transcribe(asset: AudioAsset, language: String, engine: SpeechEngine): Outcome<TranscriptResult> {
        if (engine != SpeechEngine.WHISPER_SMALL || language != "ko-KR") return failure(ErrorCode.UNSUPPORTED, "Whisper 한국어 파일 전사만 지원합니다")
        return try { execution.withLock { models.useModel { model ->
            val pcm = withContext(Dispatchers.IO) { File.createTempFile("whisper-", ".pcm", app.cacheDir) }
            try {
                withContext(Dispatchers.IO) { WhisperAudioDecoder(app).decode(asset.uri, pcm) }
                val raw = coroutineScope {
                    val handle = WhisperNative.create()
                    val monitor = launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
                        try { awaitCancellation() } finally { WhisperNative.cancel(handle) }
                    }
                    try { withContext(Dispatchers.IO) { WhisperNative.transcribe(handle, model.absolutePath, pcm.absolutePath, Runtime.getRuntime().availableProcessors().coerceIn(1, 4)) } }
                    finally { withContext(NonCancellable) { monitor.cancelAndJoin(); WhisperNative.destroy(handle) } }
                }
                val array = JSONArray(raw)
                val segments = (0 until array.length()).mapNotNull { index ->
                    val row = array.getJSONObject(index); val text = row.getString("text").trim()
                    if (text.isBlank()) null else TranscriptSegment(index, text, row.getLong("start"), row.getLong("end"))
                }.mapIndexed { index, segment -> segment.copy(index = index) }
                if (segments.isEmpty()) failure(ErrorCode.INTEGRITY_FAILURE, "인식된 음성이 없습니다")
                else Outcome.Ok(TranscriptResult(engine, "whisper.cpp-1.9.6;small-q5_1", language, segments))
            } finally { pcm.delete() }
        } } } catch (e: CancellationException) { throw e }
        catch (_: OutOfMemoryError) { failure(ErrorCode.ENGINE_FAILURE, "Whisper 메모리가 부족합니다. 다른 앱을 닫고 다시 시도하세요", true) }
        catch (_: LinkageError) { failure(ErrorCode.UNSUPPORTED, "Whisper 네이티브 엔진을 불러올 수 없습니다") }
        catch (_: Exception) { failure(ErrorCode.ENGINE_FAILURE, "Whisper 파일 전사 실패 · 모델과 오디오 형식을 확인하세요", true) }
    }
}
