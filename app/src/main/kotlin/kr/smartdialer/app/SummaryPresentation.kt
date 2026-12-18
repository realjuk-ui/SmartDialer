package kr.smartdialer.app

import kr.smartdialer.core.ai.SummaryFormatting
import kr.smartdialer.core.model.Evidence
import kr.smartdialer.core.model.FollowUp
import kr.smartdialer.core.model.SummaryPoint
import org.json.JSONArray
import org.json.JSONObject

/** Read model for persisted summaries; storage JSON is never a UI fallback. */
data class SummaryContent(val highlights: List<SummaryPoint>, val details: List<SummaryPoint>, val actions: List<FollowUp>, val formattedText:String?=null) {
    fun plainText(): String = formattedText ?: buildString {
        if (highlights.isNotEmpty()) {
            appendLine("핵심 요약")
            highlights.forEach { appendLine("• ${it.text}") }
        }
        if (details.isNotEmpty()) {
            if (isNotEmpty()) appendLine()
            appendLine("상세 내용")
            details.forEach { appendLine("• ${it.text}") }
        }
        if (isNotEmpty()) appendLine()
        appendLine("후속 조치")
        if (actions.isEmpty()) appendLine("확인된 후속 조치가 없습니다")
        actions.forEach { action ->
            appendLine("• ${action.text}")
            action.assignee?.let { appendLine("  담당: $it") }
            action.dueIso?.let { appendLine("  기한: $it") }
        }
    }.trim()
}

object SummaryPresentation {
    private fun text(value: Any?): String? = (value as? String)?.trim()?.takeIf { it.isNotEmpty() && it != "null" && !Regex("\\{\\s*\"[^\"]+\"\\s*:").containsMatchIn(it) }
    private fun optional(row: JSONObject, key: String) = if (row.isNull(key)) null else text(row.opt(key))
    private fun evidence(rows: JSONArray?): List<Evidence> = buildList {
        if (rows == null) return@buildList
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val index = row.opt("segmentIndex") as? Number ?: continue
            val quote = text(row.opt("quote")) ?: continue
            if (index.toDouble() == index.toInt().toDouble() && index.toInt() >= 0) add(Evidence(index.toInt(), quote))
        }
    }
    private fun points(rows: JSONArray?): List<SummaryPoint> = buildList {
        if (rows == null) return@buildList
        for (i in 0 until rows.length()) when (val value = rows.opt(i)) {
            is String -> text(value)?.let { add(SummaryPoint(it, emptyList())) }
            is JSONObject -> text(value.opt("text"))?.let { add(SummaryPoint(it, evidence(value.optJSONArray("evidence")))) }
        }
    }
    fun action(value: String, assignee: String?, dueIso: String?, evidenceJson: String): FollowUp = FollowUp(
        value, text(assignee), text(dueIso), try { evidence(JSONArray(evidenceJson)) } catch (_: Exception) { emptyList() }
    )
    fun parse(payload: String, storedActions: List<FollowUp> = emptyList()): SummaryContent? = try {
        val raw = payload.trim().let { value ->
            if (value.startsWith("```")) value.substringAfter('\n', "").substringBeforeLast("```").trim() else value
        }
        val root = JSONObject(raw)
        val formatted=text(root.opt("formattedText"))
        if(root.has("formattedText")) {
            val format=text(root.opt("format")).orEmpty()
            if(formatted!=null && SummaryFormatting.valid(format,formatted)) SummaryContent(emptyList(),emptyList(),emptyList(),formatted) else null
        } else {
        val highlights = points(root.optJSONArray("highlights"))
        val details = points(root.optJSONArray("details"))
        val actions = if (root.has("actions")) buildList {
            val rows = root.optJSONArray("actions") ?: return@buildList
            for (i in 0 until rows.length()) {
                val row = rows.optJSONObject(i) ?: continue
                val title = text(row.opt("text")) ?: continue
                add(FollowUp(title, optional(row, "assignee"), optional(row, "dueIso"), evidence(row.optJSONArray("evidence"))))
            }
        } else storedActions.filter { it.text.isNotBlank() }
        if (highlights.isEmpty() && details.isEmpty() && actions.isEmpty()) null else SummaryContent(highlights, details, actions)
        }
    } catch (_: Exception) { null }
}
