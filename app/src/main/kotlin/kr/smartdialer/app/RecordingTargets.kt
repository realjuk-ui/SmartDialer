package kr.smartdialer.app

import android.content.Context
import kr.smartdialer.core.library.CallHistoryRules
import kr.smartdialer.core.recording.AutoRecordingPolicy
import kr.smartdialer.core.recording.AutoRecordingScope
import org.json.JSONArray
import org.json.JSONObject

internal data class RecordingTarget(val number: String, val name: String = number)

internal class RecordingTargets(context: Context) {
    private val prefs = context.getSharedPreferences("features", Context.MODE_PRIVATE)
    fun scope(): AutoRecordingScope {
        val saved = prefs.getString("auto_record_scope", null) ?: return AutoRecordingScope.ALL
        return runCatching { AutoRecordingScope.valueOf(saved) }.getOrDefault(AutoRecordingScope.SELECTED)
    }
    fun setScope(value: AutoRecordingScope) { prefs.edit().putString("auto_record_scope", value.name).apply() }
    fun targets(): List<RecordingTarget> = runCatching {
        val rows = JSONArray(prefs.getString("auto_record_targets", "[]"))
        normalize((0 until rows.length()).map { index ->
            val row = rows.getJSONObject(index)
            RecordingTarget(row.optString("number"), row.optString("name"))
        })
    }.getOrDefault(emptyList())
    fun save(rows: List<RecordingTarget>) {
        val json = JSONArray(normalize(rows).map { JSONObject().put("number", it.number).put("name", it.name) })
        prefs.edit().putString("auto_record_targets", json.toString()).apply()
    }
    fun allows(number: String?) = AutoRecordingPolicy.shouldRecord(
        prefs.getBoolean("auto_record", false), scope(), targets().map { it.number }, number)

    companion object {
        fun normalize(rows: List<RecordingTarget>): List<RecordingTarget> = rows.fold(emptyList()) { result, row ->
            val number = AutoRecordingPolicy.normalize(row.number) ?: return@fold result
            val value = RecordingTarget(number, row.name.trim().ifEmpty { number })
            val index = result.indexOfFirst { CallHistoryRules.sameNumber(it.number, number) }
            if (index < 0) result + value else result.toMutableList().apply { set(index, value) }
        }
    }
}
