package kr.smartdialer.app

import android.content.Context
import android.os.Bundle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kr.smartdialer.platform.ims.ImsOptionSchema

/** Stores this app's requested carrier overrides, never an IMS registration assertion. */
object ImsProfiles {
    private fun prefs(context: Context) = context.getSharedPreferences("ims_profiles", 0)
    private fun encode(bundle: Bundle): String = JSONObject().apply {
        bundle.keySet().forEach { key -> when (val value = bundle.get(key)) {
            is Boolean -> put(key, value)
            is String -> put(key, value)
            is IntArray -> put(key, JSONArray(value.toList()))
        } }
    }.toString()
    private fun decode(text: String): Bundle = Bundle().apply {
        val json = JSONObject(text)
        json.keys().forEach { key -> when (val value = json.get(key)) {
            is Boolean -> putBoolean(key, value)
            is String -> putString(key, value)
            is JSONArray -> putIntArray(key, IntArray(value.length()) { value.getInt(it) })
        } }
    }
    fun overrides(context: Context, sub: Int): Bundle =
        prefs(context).getString("overrides_$sub", null)?.let(::decode) ?: Bundle()

    fun remember(context: Context, sub: Int, before: Bundle, actual: Bundle, requested: Bundle = actual) {
        require(!actual.containsKey("error") && !requested.isEmpty) { "IMS 적용 결과 확인 필요" }
        ImsOptionSchema.patch(requested)
        require(ImsOptionSchema.matches(actual, requested)) { "IMS 적용 결과가 요청과 일치하지 않습니다" }
        capture(context, sub, before)
        val store = prefs(context)
        val overrides = overrides(context, sub).apply { putAll(requested) }
        val edit = store.edit()
        if (!store.contains("baseline_$sub")) edit.putString("baseline_$sub", encode(before))
        check(edit.putString("profile_$sub", encode(actual)).putString("overrides_$sub", encode(overrides))
            .putInt("selected_sub", sub).putBoolean("enabled_$sub", true).commit())
    }
    fun capture(context: Context, sub: Int, before: Bundle) {
        val store = prefs(context)
        val saved = store.getString("baseline_$sub", null)
        val baseline = saved?.let(::decode) ?: Bundle(before)
        // Extend older baselines with newly supported keys before their first override.
        before.keySet().filter { !baseline.containsKey(it) }.forEach { key ->
            when (val value = before.get(key)) {
                is Boolean -> baseline.putBoolean(key, value)
                is String -> baseline.putString(key, value)
                is IntArray -> baseline.putIntArray(key, value)
            }
        }
        check(store.edit().putString("baseline_$sub", encode(baseline)).commit())
    }
    suspend fun set(context: Context, graph: AppGraph, enabled: Boolean): String = withContext(Dispatchers.IO) {
        val store = prefs(context)
        val sub = store.getInt("selected_sub", -1)
        if (sub < 0) return@withContext "IMS 상세설정에서 SIM 선택과 최초 설정 적용이 필요합니다"
        if (!graph.runtimeState.snapshot().idle) return@withContext "통화 중이거나 상태 미확인입니다"
        val text = store.getString(if (enabled) "profile_$sub" else "baseline_$sub", null)
            ?: return@withContext "IMS 상세설정에서 현재 설정을 먼저 조회하세요"
        val requested = if (enabled) ImsOptionSchema.withSystemVolteToggle(decode(text)) else decode(text)
        val service = graph.debug.service() ?: return@withContext "권한 서비스 연결이 필요합니다"
        if (enabled) {
            val before = service.imsOptions(sub, Bundle(), false)
            if (before.containsKey("error")) return@withContext before.getString("error").orEmpty()
            capture(context, sub, before)
        }
        val actual = service.imsOptions(sub, requested, true)
        if (actual.containsKey("error")) return@withContext actual.getString("error").orEmpty()
        if (!requested.keySet().all { key -> when (val value = requested.get(key)) {
            is IntArray -> actual.getIntArray(key)?.contentEquals(value) == true
            else -> actual.get(key) == value
        } }) return@withContext "설정 적용을 재확인하지 못했습니다"
        check(store.edit().putBoolean("enabled_$sub", enabled).commit())
        if (enabled) "IMS 사용자 설정 적용 확인됨" else "앱에서 적용하기 전 IMS 설정 복원 확인됨"
    }
    suspend fun active(context: Context, graph: AppGraph): Boolean? = withContext(Dispatchers.IO) {
        val store = prefs(context)
        val sub = store.getInt("selected_sub", -1)
        if (sub < 0) return@withContext null
        val enabled = store.getBoolean("enabled_$sub", false)
        val text = store.getString(if (enabled) "profile_$sub" else "baseline_$sub", null) ?: return@withContext null
        val expected = if (enabled) ImsOptionSchema.withSystemVolteToggle(decode(text)) else decode(text)
        val actual = graph.debug.service()?.imsOptions(sub, Bundle(), false) ?: return@withContext null
        if (actual.containsKey("error")) return@withContext null
        if (expected.keySet().all { key -> when(val value = expected.get(key)) { is IntArray -> actual.getIntArray(key)?.contentEquals(value) == true; else -> actual.get(key) == value } }) enabled else null
    }
}
