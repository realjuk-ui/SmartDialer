package kr.smartdialer.app.ai

import android.content.Context
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.*
import kr.smartdialer.core.ai.AiPolicy
import kr.smartdialer.core.ai.SummaryFormatting
import kr.smartdialer.core.ai.SummaryPrompts
import kr.smartdialer.core.model.*
import kr.smartdialer.core.ports.NanoPort

class ChatGptSummaryPort(context: Context) : NanoPort {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("chatgpt_connection", 0)
    fun model() = prefs.getString("model", "").orEmpty()
    fun configurationId() = prefs.getString("revision", "unconfigured").orEmpty() + ";" + model()
    fun selectModel(value: ChatGptAuth.Model) {
        require(value.id().matches(Regex("[A-Za-z0-9][A-Za-z0-9._:-]{0,199}")))
        prefs.edit().putString("model", value.id()).putLong("context_tokens", value.contextTokens()).apply()
    }
    override suspend fun capability(language: String): Capability = withContext(Dispatchers.IO) {
        when {
            language != "ko-KR" -> Capability(Availability.UNSUPPORTED, "한국어 통화 요약을 지원합니다")
            !runCatching { ChatGptAuth.connected(app) }.getOrDefault(false) -> Capability(Availability.NEEDS_APPROVAL, "ChatGPT 로그인과 사용 권한 승인이 필요합니다")
            model().isBlank() -> Capability(Availability.NEEDS_APPROVAL, "ChatGPT 모델을 선택하세요")
            else -> Capability(Availability.READY, "ChatGPT · ${model()} · 전사문을 전송해 요약합니다")
        }
    }

    override suspend fun summarize(transcript: TranscriptResult): Outcome<SummaryResult> {
        if(!AiPolicy.validTranscript(transcript)) return failure(ErrorCode.INVALID_INPUT, "전사문이 비어 있거나 올바르지 않습니다")
        val cap = capability(transcript.language)
        if(!cap.ready) return failure(ErrorCode.NOT_READY, cap.reason)
        // Freeze account, model and configuration for the whole multi-request operation.
        val config = configurationId()
        val chosen = model()
        return try {
            val account = withContext(Dispatchers.IO) { ChatGptAuth.savedClient(app) } ?: return failure(ErrorCode.NOT_READY, "ChatGPT에 로그인하세요")
            val text = transcript.segments.joinToString("\n") { it.text }
            // UTF-8 byte count is a conservative token upper bound; reserve room for instructions/output.
            val context = prefs.getLong("context_tokens", 0).takeIf { it > 0 } ?: 16000L
            val budget = ((context * 3 / 4 - 6000).coerceIn(2000, 24000)).toInt()
            var pieces = splitUtf8(text, budget)
            var round = 0
            var output: String
            while(true) {
                val summaries = mutableListOf<String>()
                for(piece in pieces) {
                    currentCoroutineContext().ensureActive()
                    if(configurationId() != config) return failure(ErrorCode.STALE_STATE, "ChatGPT 연결 또는 모델이 변경됐습니다. 다시 요약하세요")
                    val token = withContext(Dispatchers.IO) { ChatGptAuth.accessToken(app, account) }
                    val raw = generate(token, ChatGptProtocol.request(chosen, piece).toString())
                    val cleaned = SummaryFormatting.clean(raw)
                    if(!SummaryFormatting.valid(SummaryPrompts.CONVERSATION_FORMAT, cleaned)) return failure(ErrorCode.INTEGRITY_FAILURE, "GPT 통화 요약의 출력 형식을 확인하지 못했습니다. 다시 실행하세요")
                    summaries += cleaned
                }
                output = combine(summaries)
                if(summaries.size == 1) break
                // Reuse the exact same call prompt to integrate every chunk into one call summary.
                val previousBytes = pieces.sumOf { it.toByteArray(Charsets.UTF_8).size }
                if(++round > 6 || output.toByteArray(Charsets.UTF_8).size >= previousBytes)
                    return failure(ErrorCode.ENGINE_FAILURE, "긴 통화 요약을 한도 안에 통합하지 못했습니다. 더 큰 컨텍스트의 모델을 선택하세요")
                pieces = splitUtf8(output, budget)
            }
            if(configurationId() != config) return failure(ErrorCode.STALE_STATE, "ChatGPT 연결이 변경됐습니다. 다시 요약하세요")
            val result = SummaryResult("ChatGPT · $chosen", chosen, emptyList(), emptyList(), emptyList(), output, SummaryPrompts.CONVERSATION_FORMAT)
            if(!AiPolicy.validSummary(result, transcript)) failure(ErrorCode.INTEGRITY_FAILURE, "GPT 요약 출력 검증 실패") else Outcome.Ok(result)
        } catch(e: CancellationException) { throw e }
        catch(e: ChatGptAuth.AuthFailure) { failure(ErrorCode.NOT_READY, e.message.orEmpty()) }
        catch(e: ResponseFailure) { failure(ErrorCode.ENGINE_FAILURE, e.message.orEmpty()) }
        catch(_: java.net.UnknownHostException) { failure(ErrorCode.ENGINE_FAILURE, "OpenAI 서버 주소 조회 실패 · 네트워크를 확인하세요") }
        catch(_: java.net.SocketTimeoutException) { failure(ErrorCode.ENGINE_FAILURE, "GPT 응답 시간 초과 · 다시 실행하세요") }
        catch(_: Exception) { failure(ErrorCode.ENGINE_FAILURE, "GPT 요약 실패 · 연결·계정 권한·모델을 확인하고 다시 실행하세요") }
    }

    private suspend fun generate(token: String, body: String): String = suspendCancellableCoroutine { continuation ->
        val connection = AtomicReference<HttpURLConnection?>()
        val task = http.submit {
            try {
                if(!continuation.isActive) return@submit
                val c = ChatGptHttp.openOfficial(URL("https://api.openai.com/v1/responses"))
                connection.set(c)
                if(!continuation.isActive) { c.disconnect(); return@submit }
                c.requestMethod = "POST"; c.doOutput = true
                c.setRequestProperty("Authorization", "Bearer $token")
                c.setRequestProperty("Content-Type", "application/json")
                c.setRequestProperty("Accept", "text/event-stream")
                val bytes = body.toByteArray(Charsets.UTF_8)
                c.setFixedLengthStreamingMode(bytes.size)
                c.outputStream.use { it.write(bytes) }
                val status = c.responseCode
                if(status !in 200..299) throw ResponseFailure(when(status) {
                    401 -> "ChatGPT 인증이 만료됐습니다. 다시 로그인하세요"
                    403 -> "ChatGPT 계정·워크스페이스의 모델 사용 권한을 확인하세요"
                    429 -> "ChatGPT 사용량 한도에 도달했습니다. 잠시 후 다시 실행하세요"
                    400, 413 -> "GPT 요청을 처리하지 못했습니다. 모델을 다시 선택하고 입력 길이를 확인하세요"
                    else -> "OpenAI 서버 연결 오류 HTTP $status · 다시 실행하세요"
                })
                val result = c.inputStream.use { input ->
                    if(c.contentType.orEmpty().contains("application/json", ignoreCase = true)) ChatGptProtocol.completed(org.json.JSONObject(ChatGptHttp.read(input, 8*1024*1024)))
                    else ChatGptProtocol.stream(input)
                }
                if(continuation.isActive) continuation.resume(result)
            } catch(e: Exception) { if(continuation.isActive) continuation.resumeWithException(e) }
            finally { connection.get()?.disconnect() }
        }
        continuation.invokeOnCancellation { task.cancel(true); connection.get()?.disconnect() }
    }
    private class ResponseFailure(message: String) : IOException(message)
    companion object {
        private val http = Executors.newCachedThreadPool { task -> Thread(task, "chatgpt-summary").apply { isDaemon = true } }
        fun splitUtf8(text: String, budget: Int): List<String> {
            require(budget >= 4)
            val result = mutableListOf<String>(); val buffer = StringBuilder(); var bytes = 0
            text.codePoints().forEach { cp ->
                val n = when { cp < 0x80 -> 1; cp < 0x800 -> 2; cp < 0x10000 -> 3; else -> 4 }
                if(bytes + n > budget) { result += buffer.toString(); buffer.setLength(0); bytes = 0 }
                buffer.appendCodePoint(cp); bytes += n
            }
            if(buffer.isNotEmpty()) result += buffer.toString()
            return result
        }
        fun combine(results: List<String>): String {
            if(results.size == 1) return results.single()
            val heads = SummaryFormatting.headings(SummaryPrompts.CONVERSATION_FORMAT)
            return heads.mapIndexed { i, head -> head + "\n" + results.mapIndexed { index, text ->
                val start = text.indexOf(head) + head.length
                val end = if(i == heads.lastIndex) text.length else text.indexOf(heads[i+1], start)
                "- ${index+1}구간\n" + text.substring(start, end).trim()
            }.joinToString("\n") }.joinToString("\n\n")
        }
    }
}
