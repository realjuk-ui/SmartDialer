package kr.smartdialer.platform.ai

import android.content.Context
import com.google.common.util.concurrent.ListenableFuture
import com.google.mlkit.genai.common.*
import com.google.mlkit.genai.summarization.*
import kotlinx.coroutines.*
import kr.smartdialer.core.ai.*
import kr.smartdialer.core.model.*
import kr.smartdialer.core.ports.NanoPort
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** The adapter owns its prompt. No synthetic speaker identities are added. */
class NanoConversationPort(private val context: Context, private val bullets: () -> Int) : NanoPort {
    private fun client() = Summarization.getClient(SummarizerOptions.builder(context)
        .setInputType(SummarizerOptions.InputType.CONVERSATION)
        .setLanguage(SummarizerOptions.Language.KOREAN)
        .setOutputType(when(bullets()) { 1 -> SummarizerOptions.OutputType.ONE_BULLET; 2 -> SummarizerOptions.OutputType.TWO_BULLETS; else -> SummarizerOptions.OutputType.THREE_BULLETS }).build())
    private suspend fun <T> ListenableFuture<T>.result(): T = suspendCancellableCoroutine { c ->
        c.invokeOnCancellation { cancel(true) }
        addListener({ try { if(c.isActive) c.resume(get()) } catch(e: Exception) { if(c.isActive) c.resumeWithException(e.cause ?: e) } }, java.util.concurrent.Executor { it.run() })
    }
    override suspend fun capability(language: String): Capability {
        if(language != "ko-KR") return Capability(Availability.UNSUPPORTED,"한국어 어댑터만 구성했습니다")
        val engine = client()
        return try { when(engine.checkFeatureStatus().result()) {
            FeatureStatus.AVAILABLE -> Capability(Availability.READY,"Nano 요약 어댑터 준비됨 · 한국어 대화")
            FeatureStatus.DOWNLOADABLE -> Capability(Availability.NEEDS_DOWNLOAD,"Nano 요약 어댑터 다운로드 필요")
            FeatureStatus.DOWNLOADING -> Capability(Availability.NEEDS_DOWNLOAD,"Nano 요약 어댑터 다운로드 중")
            else -> Capability(Availability.UNSUPPORTED,"이 기기의 한국어 대화 요약 어댑터 미지원")
        } } catch(e: CancellationException) { throw e } catch(_: Exception) { Capability(Availability.UNKNOWN,"어댑터 상태 조회 오류 · 재테스트하세요") }
        finally { engine.close() }
    }
    suspend fun download(progress: (String) -> Unit): String {
        val engine = client()
        try {
            engine.downloadFeature(object: DownloadCallback {
                override fun onDownloadStarted(bytesToDownload: Long) { progress("어댑터 다운로드 시작") }
                override fun onDownloadProgress(totalBytesDownloaded: Long) { progress("$totalBytesDownloaded bytes") }
                override fun onDownloadFailed(e: GenAiException) { progress("어댑터 다운로드 실패 · 재시도하세요") }
                override fun onDownloadCompleted() { progress("어댑터 준비 완료") }
            }).result()
            return "어댑터 상태와 실행 테스트를 확인하세요"
        } finally { engine.close() }
    }
    override suspend fun summarize(transcript: TranscriptResult): Outcome<SummaryResult> {
        if(!capability(transcript.language).ready) return failure(ErrorCode.NOT_READY,"어댑터를 준비하고 테스트하세요")
        val engine = client()
        return try {
            // Conservative chunks; if the provider rejects one, split recursively, never truncate.
            suspend fun part(text: String, depth: Int = 0): String {
                currentCoroutineContext().ensureActive()
                return try { engine.runInference(SummarizationRequest.builder(text).build()).result().summary.trim().also {
                    check(SummaryFormatting.valid(SummaryPrompts.ADAPTER_FORMAT,it))
                } } catch(e: GenAiException) {
                    if(e.errorCode != GenAiException.ErrorCode.REQUEST_TOO_LARGE || text.length < 160 || depth >= 8) throw e
                    val pieces = SummaryFormatting.chunks(text, (text.length / 2).coerceAtLeast(3))
                    pieces.map { part(it,depth+1) }.joinToString("\n")
                }
            }
            val input = transcript.segments.joinToString("\n") { it.speaker?.takeIf(String::isNotBlank)?.let { speaker -> "$speaker: ${it.text}" } ?: it.text }
            val results = SummaryFormatting.chunks(input, 900).map { part(it) }
            check(results.isNotEmpty())
            // Preserve every chunk's summary, including the end of a long call.
            val result = if(results.size==1) results.single() else results.mapIndexed { i, text -> "[대화 ${i+1}/${results.size}]\n$text" }.joinToString("\n\n")
            check(SummaryFormatting.valid(SummaryPrompts.ADAPTER_FORMAT,result))
            Outcome.Ok(SummaryResult("Nano 대화 요약 어댑터", "beta1;CONVERSATION;KOREAN;bullets=${bullets()}",emptyList(),emptyList(),emptyList(),result,SummaryPrompts.ADAPTER_FORMAT))
        } catch(e: CancellationException) { throw e }
        catch(e: GenAiException) {
            when (e.errorCode) {
                GenAiException.ErrorCode.BACKGROUND_USE_BLOCKED -> failure(ErrorCode.BUSY, "FOREGROUND_REQUIRED", true)
                GenAiException.ErrorCode.RESPONSE_PROCESSING_ERROR -> failure(
                    ErrorCode.ENGINE_FAILURE,
                    "Google AICore가 생성한 요약을 처리 기준에 따라 거절했습니다 (11). 다른 요약 모델을 선택할 수 있습니다.",
                )
                else -> failure(ErrorCode.ENGINE_FAILURE, "어댑터 요약 실패 (AICore ${e.errorCode}) · 모델 상태와 입력 한도를 확인하세요", true)
            }
        }
        catch(_: Exception) { failure(ErrorCode.ENGINE_FAILURE,"어댑터 요약 실패 · 전면 화면·모델 상태·입력 한도를 확인하고 재시도하세요",true) }
        finally { engine.close() }
    }
}
