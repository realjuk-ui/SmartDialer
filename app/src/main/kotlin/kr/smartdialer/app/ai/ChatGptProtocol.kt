package kr.smartdialer.app.ai

import java.io.IOException
import java.io.InputStream
import org.json.JSONArray
import org.json.JSONObject
import kr.smartdialer.core.ai.SummaryPrompts

/** Wire format shared by live transport and offline protocol tests. */
object ChatGptProtocol {
    fun request(model: String, transcript: String): JSONObject = JSONObject()
        .put("model", model).put("store", false).put("stream", true)
        .put("instructions", SummaryPrompts.conversationInstruction)
        .put("input", JSONArray().put(JSONObject().put("role", "user").put("content", "전사문:\n$transcript")))

    fun completed(response: JSONObject): String {
        if (response.optString("status") != "completed") throw IOException("GPT 응답이 완료되지 않았습니다. 다시 실행하세요.")
        val result = StringBuilder()
        val output = response.optJSONArray("output") ?: throw IOException("GPT 응답이 비어 있습니다.")
        for (i in 0 until output.length()) {
            val item = output.getJSONObject(i)
            if (item.optString("type") != "message" || item.optString("role") != "assistant") continue
            val content = item.optJSONArray("content") ?: continue
            for (j in 0 until content.length()) {
                val part = content.getJSONObject(j)
                if (part.optString("type") == "refusal") throw IOException("GPT가 요약 요청을 거절했습니다.")
                if (part.optString("type") == "output_text") result.append(part.optString("text"))
            }
        }
        return result.toString().takeIf { it.isNotBlank() } ?: throw IOException("GPT 응답이 비어 있습니다.")
    }

    fun stream(input: InputStream): String {
        var total = 0
        val bounded = object : java.io.FilterInputStream(input) {
            override fun read(): Int = super.read().also { if(it >= 0) count(1) }
            override fun read(b: ByteArray, off: Int, len: Int): Int = `in`.read(b, off, len).also { if(it > 0) count(it) }
            private fun count(n: Int) { total += n; if(total > 8 * 1024 * 1024) throw IOException("GPT 응답 크기 제한 초과") }
        }
        var answer: String? = null
        var terminal = false
        val delta = StringBuilder()
        val data = StringBuilder()
        fun event() {
            if (data.isEmpty()) return
            val raw = data.toString(); data.setLength(0)
            if (raw == "[DONE]") return
            val value = JSONObject(raw)
            if(value.has("error")) throw IOException("GPT 서버가 오류를 반환했습니다.")
            when(value.optString("type")) {
                "error", "response.failed", "response.incomplete", "response.refusal.delta" -> throw IOException("GPT 요약이 완료되지 않았습니다. 다시 실행하세요.")
                "response.output_text.delta" -> { delta.append(value.optString("delta")); if(delta.length > 50000) throw IOException("GPT 요약이 너무 깁니다.") }
                "response.completed" -> {
                    if(terminal) throw IOException("GPT 완료 응답이 중복되었습니다.")
                    answer = completed(value.getJSONObject("response")); terminal = true
                }
            }
        }
        bounded.bufferedReader(Charsets.UTF_8).use { reader ->
            while(true) {
                val line = reader.readLine() ?: break
                if(line.startsWith("data:")) { if(data.isNotEmpty()) data.append('\n'); data.append(line.substring(5).removePrefix(" ")) }
                else if(line.isEmpty()) event()
            }
            event()
        }
        if(!terminal) throw IOException("GPT 응답이 중간에 끊겼습니다. 다시 실행하세요.")
        return answer!!
    }
}
