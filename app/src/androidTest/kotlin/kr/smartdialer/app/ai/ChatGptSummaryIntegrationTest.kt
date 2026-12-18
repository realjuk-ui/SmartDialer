package kr.smartdialer.app.ai

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.*
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kr.smartdialer.core.ai.SummaryPrompts
import kr.smartdialer.core.model.*
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

/** Real Android credential storage and HTTP call path, synthetic HTTPS responses only. */
@RunWith(AndroidJUnit4::class)
class ChatGptSummaryIntegrationTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var secrets: JSONObject
    private val prefs get() = context.getSharedPreferences("chatgpt_connection", 0)
    private val client = "oaiapp_summary_fixture"
    private val summary = "[한 줄 요약]\n- 수리 방문 일정 협의\n[대화 내용]\n- 금요일 방문 전에 문자로 주소를 보내기로 했다."
    private val input = TranscriptResult(SpeechEngine.WHISPER_SMALL, "fixture", "ko-KR", listOf(TranscriptSegment(0, "금요일 방문 전에 문자로 주소를 보내 주세요.")))
    @Before fun setup() {
        secrets = JSONObject(SecretStore.load(context).toString())
        SecretStore.save(context, JSONObject().put("active", client).put("accounts", JSONObject().put(client, JSONObject()
            .put("scope", "chatgpt.tokens.use.direct").put("sub", "fixture-sub")
            .put("access_token", "fixture-token").put("expires_at", Long.MAX_VALUE))))
        prefs.edit().clear().commit()
    }
    @After fun cleanup() { ChatGptHttp.testTransport(null); SecretStore.save(context, secrets); prefs.edit().clear().commit() }
    private fun port() = ChatGptSummaryPort(context).also { it.selectModel(ChatGptAuth.Model("gpt-fixture", "Fixture", 32000, 4096)) }
    private fun response(): String = JSONObject().put("type", "response.completed").put("response", JSONObject("""{"status":"completed","output":[{"type":"message","role":"assistant","content":[{"type":"output_text","text":${JSONObject.quote(summary)}}]}]}""")).toString()
    private fun connection(url: URL, code: Int, payload: String, body: ByteArrayOutputStream) = object : HttpURLConnection(url) {
        override fun disconnect() {}
        override fun usingProxy() = false
        override fun connect() {}
        override fun getResponseCode() = code
        override fun getOutputStream(): OutputStream = body
        override fun getContentType() = "text/event-stream"
        override fun getInputStream(): InputStream = payload.byteInputStream()
    }
    @Test fun authenticatedRequestUsesCallPromptAndReturnsSavableSummary() = runBlocking {
        val body = ByteArrayOutputStream()
        ChatGptHttp.testTransport { url ->
            assertEquals("https://api.openai.com/v1/responses", url.toString())
            connection(url, 200, "data: ${response()}\n\n", body)
        }
        val result = port().summarize(input)
        assertTrue(result is Outcome.Ok)
        val saved = (result as Outcome.Ok).value
        assertEquals(summary, saved.formattedText)
        assertEquals(SummaryPrompts.CONVERSATION_FORMAT, saved.format)
        assertEquals("gpt-fixture", saved.modelVersion)
        val request = JSONObject(body.toString("UTF-8"))
        assertEquals(SummaryPrompts.conversationInstruction, request.getString("instructions"))
        assertFalse(request.has("max_output_tokens")); assertFalse(request.has("temperature"))
        assertTrue(request.getJSONArray("input").getJSONObject(0).getString("content").contains("금요일 방문"))
    }
    @Test fun truncatedStreamAndPermissionErrorsNeverBecomeSummaryResults() = runBlocking {
        val port = port()
        ChatGptHttp.testTransport { url -> connection(url, 200, "data: {\"type\":\"response.output_text.delta\",\"delta\":\"부분 요약\"}\n\n", ByteArrayOutputStream()) }
        assertTrue(port.summarize(input) is Outcome.Err)
        ChatGptHttp.testTransport { url -> connection(url, 403, "", ByteArrayOutputStream()) }
        val failure = port.summarize(input) as Outcome.Err
        assertTrue(failure.problem.reason.contains("권한")); assertFalse(failure.problem.reason.contains("fixture-token"))
    }
    @Test fun changingModelDuringRequestPreventsCommit() = runBlocking {
        val port = port()
        ChatGptHttp.testTransport { url ->
            port.selectModel(ChatGptAuth.Model("gpt-other", "Other"))
            connection(url, 200, "data: ${response()}\n\n", ByteArrayOutputStream())
        }
        assertEquals(ErrorCode.STALE_STATE, (port.summarize(input) as Outcome.Err).problem.code)
    }
    @Test fun longTranscriptSendsAllChunksThenIntegratesWithTheSamePrompt() = runBlocking {
        val requests = mutableListOf<ByteArrayOutputStream>()
        ChatGptHttp.testTransport { url ->
            val body = ByteArrayOutputStream(); requests += body
            connection(url, 200, "data: ${response()}\n\n", body)
        }
        val text = "금요일 방문 전에 문자로 주소를 보내 주세요. 😀\n".repeat(1200)
        val result = port().summarize(input.copy(segments = listOf(TranscriptSegment(0, text))))
        assertTrue(result is Outcome.Ok)
        assertTrue(requests.size > 2)
        val bodies = requests.map { JSONObject(it.toString("UTF-8")) }
        assertEquals(text, bodies.dropLast(1).joinToString("") { it.getJSONArray("input").getJSONObject(0).getString("content").removePrefix("전사문:\n") })
        assertTrue(bodies.last().getJSONArray("input").getJSONObject(0).getString("content").contains("수리 방문 일정 협의"))
        assertTrue(bodies.all { it.getString("instructions") == SummaryPrompts.conversationInstruction })
    }
    @Test fun cancellationDisconnectsOutstandingRequest() = runBlocking {
        val entered = CountDownLatch(1); val closed = CountDownLatch(1)
        val port = port()
        ChatGptHttp.testTransport { url -> object : HttpURLConnection(url) {
            override fun disconnect() { closed.countDown() }
            override fun usingProxy() = false
            override fun connect() {}
            override fun getOutputStream(): OutputStream = ByteArrayOutputStream()
            override fun getResponseCode(): Int { entered.countDown(); closed.await(10, TimeUnit.SECONDS); throw IOException("cancelled") }
        } }
        val job = launch(Dispatchers.Default) { port.summarize(input) }
        assertTrue(withContext(Dispatchers.IO) { entered.await(5, TimeUnit.SECONDS) })
        job.cancelAndJoin()
        assertTrue(closed.await(2, TimeUnit.SECONDS))
    }
}
