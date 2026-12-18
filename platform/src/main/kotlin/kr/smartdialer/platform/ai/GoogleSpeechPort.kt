package kr.smartdialer.platform.ai

import android.content.Context
import android.net.Uri
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.audio.AudioSource as GoogleAudioSource
import com.google.mlkit.genai.speechrecognition.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import kr.smartdialer.core.model.*
import kr.smartdialer.core.ports.*
import java.util.Locale

class GoogleSpeechPort(context: Context) : SpeechPort {
    private val app = context.applicationContext
    private fun client(engine: SpeechEngine) = SpeechRecognition.getClient(speechRecognizerOptions {
        locale = Locale.KOREA
        preferredMode = if (engine == SpeechEngine.MLKIT_ADVANCED) SpeechRecognizerOptions.Mode.MODE_ADVANCED else SpeechRecognizerOptions.Mode.MODE_BASIC
    })
    private fun status(value: Int) = when (value) {
        FeatureStatus.AVAILABLE -> Capability(Availability.READY, "한국어 파일 전사 모델 준비됨")
        FeatureStatus.DOWNLOADABLE -> Capability(Availability.NEEDS_DOWNLOAD, "언어/음성 모델 다운로드 필요")
        FeatureStatus.DOWNLOADING -> Capability(Availability.NEEDS_DOWNLOAD, "모델 다운로드 중")
        else -> Capability(Availability.UNSUPPORTED, "이 기기의 Google 음성 모델이 지원되지 않습니다")
    }
    override suspend fun capabilities(): List<SpeechCapability> = listOf(SpeechEngine.MLKIT_ADVANCED, SpeechEngine.MLKIT_BASIC).map { engine ->
        val capability = try { val recognizer = client(engine); try { status(recognizer.checkStatus()) } finally { recognizer.close() } }
            catch (e: CancellationException) { throw e } catch (_: Exception) { Capability(Availability.UNKNOWN, "Google 음성 상태 조회 오류 · 잠시 후 재테스트하세요") }
        SpeechCapability(engine, capability, setOf("ko-KR"), true)
    } + SpeechCapability(SpeechEngine.GOOGLE_ON_DEVICE, Capability(Availability.UNSUPPORTED, "플랫폼 파일 입력의 실제 지원이 확인되지 않아 마이크 대체를 사용하지 않습니다"), emptySet(), false)
    suspend fun download(engine: SpeechEngine, progress: (String) -> Unit): String {
        require(engine in setOf(SpeechEngine.MLKIT_ADVANCED, SpeechEngine.MLKIT_BASIC))
            val recognizer = client(engine)
            try {
                when (recognizer.checkStatus()) {
                    FeatureStatus.AVAILABLE -> return "이 전사 모델은 이미 준비됐습니다"
                    FeatureStatus.DOWNLOADING -> return "시스템에서 전사 모델을 다운로드 중입니다"
                    FeatureStatus.DOWNLOADABLE -> Unit
                    else -> return "이 기기에서는 해당 전사 모드를 지원하지 않습니다"
                }
                recognizer.download().collect { result ->
                if (result is DownloadStatus.DownloadFailed) error("음성 모델 다운로드 실패")
                progress(when (result) { is DownloadStatus.DownloadProgress -> "${result.totalBytesDownloaded} bytes"; is DownloadStatus.DownloadCompleted -> "다운로드 완료"; is DownloadStatus.DownloadFailed -> "다운로드 실패"; else -> "모델 준비 중" })
            }
                return status(recognizer.checkStatus()).reason
            } finally { recognizer.close() }
    }
    override suspend fun transcribe(asset: AudioAsset, language: String, engine: SpeechEngine): Outcome<TranscriptResult> {
        if (engine == SpeechEngine.GOOGLE_ON_DEVICE || language != "ko-KR") return failure(ErrorCode.UNSUPPORTED, "선택한 파일 전사 엔진 또는 언어 미지원")
        val recognizer = client(engine)
        return try {
            val capability = status(recognizer.checkStatus())
            if (!capability.ready) return failure(ErrorCode.NOT_READY, capability.reason, true)
            val segments = mutableListOf<TranscriptSegment>()
            GoogleAudioSource.fromUri(app, Uri.parse(asset.uri)).use { source ->
                recognizer.startRecognition(speechRecognizerRequest { audioSource = source }).collect { response ->
                    currentCoroutineContext().ensureActive()
                    when (response) {
                        is SpeechRecognizerResponse.FinalTextResponse -> if (response.text.isNotBlank()) segments += TranscriptSegment(segments.size, response.text)
                        is SpeechRecognizerResponse.ErrorResponse -> error("Speech engine failed")
                        else -> Unit
                    }
                }
            }
            if (segments.isEmpty()) failure(ErrorCode.INTEGRITY_FAILURE, "인식된 음성이 없습니다")
            else Outcome.Ok(TranscriptResult(engine, "mlkit-1.0.0-alpha2", language, segments))
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failure(ErrorCode.ENGINE_FAILURE, "Google 파일 전사 실패", true) }
        finally { withContext(NonCancellable) { try { recognizer.stopRecognition() } catch (_: Exception) { }; recognizer.close() } }
    }
}
