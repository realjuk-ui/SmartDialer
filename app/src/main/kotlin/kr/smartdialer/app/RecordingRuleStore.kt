package kr.smartdialer.app

import android.content.SharedPreferences
import kr.smartdialer.core.recording.RecordingFileRules as Rules
import org.json.JSONArray
import org.json.JSONObject

object RecordingRuleStore {
    private const val PRESET_REVISION = 2
    private val addedIds = setOf("number-minute", "parenthesized-number", "date-minute-number", "number-separated-date", "contact-date", "contact-minute")
    fun load(prefs: SharedPreferences): List<Rules.Rule> {
        if(prefs.contains("filename_rules")) return runCatching {
            val array = JSONArray(prefs.getString("filename_rules", "[]"))
            require(array.length() <= 50)
            val saved = (0 until array.length()).map { index -> array.getJSONObject(index).let {
                Rules.Rule(it.getString("id"), it.getString("name"), it.getString("pattern"), it.optBoolean("shortYear"), it.optBoolean("enabled", true))
            } }
            if (prefs.getInt("filename_rules_preset_revision", 0) < PRESET_REVISION) {
                val additions = if(saved.isEmpty()) emptyList() else Rules.presets()
                    .filter { it.id in addedIds && saved.none { old -> old.id == it.id } }
                    .map { it.copy(enabled = saved.any { old -> old.enabled }) }.take((50 - saved.size).coerceAtLeast(0))
                (saved + additions).also { save(prefs, it) }
            } else saved
        }.getOrDefault(emptyList())
        val legacy = prefs.getString("pattern", null)
        return if(legacy != null && legacy != Rules.DEFAULT_PATTERN) listOf(Rules.Rule("legacy", "기존 사용자 규칙", legacy)) + Rules.presets()
            else Rules.presets()
    }
    fun save(prefs: SharedPreferences, rules: List<Rules.Rule>) {
        require(rules.size <= 50 && rules.map { it.id }.distinct().size == rules.size)
        rules.forEach(Rules::validate)
        val array = JSONArray()
        rules.forEach { array.put(JSONObject().put("id", it.id).put("name", it.name).put("pattern", it.pattern).put("shortYear", it.shortYear).put("enabled", it.enabled)) }
        check(prefs.edit().putString("filename_rules", array.toString()).putInt("filename_rules_preset_revision", PRESET_REVISION).commit())
    }
}
