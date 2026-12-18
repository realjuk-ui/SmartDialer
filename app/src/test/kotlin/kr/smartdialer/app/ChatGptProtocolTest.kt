package kr.smartdialer.app

import java.io.IOException
import kotlin.test.*
import org.junit.Test
import org.json.JSONArray
import org.json.JSONObject
import kr.smartdialer.app.ai.ChatGptProtocol
import kr.smartdialer.app.ai.ChatGptSummaryPort
import kr.smartdialer.core.ai.SummaryFormatting
import kr.smartdialer.core.ai.SummaryPrompts

class ChatGptProtocolTest {
    private val summary = "[한 줄 요약]\n- 금요일 수리 방문 협의\n[대화 내용]\n- 방문 전 문자로 주소를 보내기로 했다."
    private fun completed(text: String = summary) = JSONObject().put("status", "completed")
        .put("output", JSONArray().put(JSONObject().put("type", "reasoning"))
            .put(JSONObject().put("type", "message").put("role", "assistant")
                .put("content", JSONArray().put(JSONObject().put("type", "output_text").put("text", text)))))
    private fun event(value: JSONObject) = "data: $value\n\n"
    @Test fun requestPreservesCallPromptAndUsesOnlySupportedAccountFields() {
        val body = ChatGptProtocol.request("gpt-test", "전화 내용 😀")
        assertEquals(setOf("model", "store", "stream", "instructions", "input"), body.keys().asSequence().toSet())
        assertEquals(SummaryPrompts.conversationInstruction, body.getString("instructions"))
        assertFalse(body.getBoolean("store")); assertTrue(body.getBoolean("stream"))
        assertEquals("전사문:\n전화 내용 😀", body.getJSONArray("input").getJSONObject(0).getString("content"))
    }
    @Test fun completedOutputSkipsReasoningAndCollectsAssistantText() { assertEquals(summary, ChatGptProtocol.completed(completed())) }
    @Test fun jsonRejectsIncompleteEmptyAndRefusedResults() {
        assertFailsWith<IOException> { ChatGptProtocol.completed(completed().put("status", "incomplete")) }
        assertFailsWith<IOException> { ChatGptProtocol.completed(completed("")) }
        val refused = completed(); refused.getJSONArray("output").getJSONObject(1).put("content", JSONArray().put(JSONObject().put("type", "refusal")))
        assertFailsWith<IOException> { ChatGptProtocol.completed(refused) }
    }
    @Test fun streamRequiresAuthoritativeCompletedResponse() {
        val partial = event(JSONObject().put("type", "response.output_text.delta").put("delta", "중간 결과"))
        assertFailsWith<IOException> { ChatGptProtocol.stream((partial + "data: [DONE]\n\n").byteInputStream()) }
        val complete = event(JSONObject().put("type", "response.completed").put("response", completed()))
        assertEquals(summary, ChatGptProtocol.stream((": keepalive\n\n" + partial + complete).byteInputStream()))
        assertEquals(summary, ChatGptProtocol.stream(complete.trimEnd().byteInputStream()))
    }
    @Test fun streamRejectsFailedIncompleteAndDuplicateCompletion() {
        for(type in listOf("response.failed", "response.incomplete", "error")) {
            assertFailsWith<IOException> { ChatGptProtocol.stream(event(JSONObject().put("type", type)).byteInputStream()) }
        }
        val done = event(JSONObject().put("type", "response.completed").put("response", completed()))
        assertFailsWith<IOException> { ChatGptProtocol.stream((done + done).byteInputStream()) }
    }
    @Test fun chunkingKeepsEveryUnicodeCharacterWithinByteBudget() {
        val source = "한글😀👩‍💻\n방문 비용 50000원 ".repeat(700)
        val parts = ChatGptSummaryPort.splitUtf8(source, 137)
        assertTrue(parts.size > 1); assertEquals(source, parts.joinToString(""))
        assertTrue(parts.all { it.toByteArray(Charsets.UTF_8).size <= 137 })
        assertTrue(parts.none { it.first().isLowSurrogate() || it.last().isHighSurrogate() })
    }
    @Test fun combiningAllChunksPreservesTheirContentAndCallSummaryFormat() {
        val next = summary.replace("금요일", "다음 주").replace("문자", "메일")
        val result = ChatGptSummaryPort.combine(listOf(summary, next))
        assertTrue(SummaryFormatting.valid(SummaryPrompts.CONVERSATION_FORMAT, result))
        assertTrue(result.contains("금요일 수리 방문 협의")); assertTrue(result.contains("다음 주 수리 방문 협의"))
        assertTrue(result.contains("문자로 주소")); assertTrue(result.contains("메일로 주소"))
        assertEquals(summary, ChatGptSummaryPort.combine(listOf(summary)))
    }
}
