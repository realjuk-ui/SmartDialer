package kr.smartdialer.platform.ims

import android.os.Bundle
import android.os.PersistableBundle

/** Shared allowlist for the shell server and the app-UID broker. */
object ImsOptionSchema {
    const val VOLTE = "carrier_volte_available_bool"
    const val VT = "carrier_vt_available_bool"
    const val IGNORE_VIDEO_DATA_CHANGE = "ignore_data_enabled_changed_for_video_calls"
    const val VIDEO_CONFERENCE = "support_video_conference_call_bool"
    const val VIDEO_PAUSE = "ims.support_video_pause_bool"
    const val VIDEO_DATA_USAGE = "video_call_data_usage_enable_bool"
    val videoExtraKeys = setOf(VIDEO_PAUSE, VIDEO_DATA_USAGE)
    val vilteValues = linkedMapOf(VOLTE to true, VT to true, IGNORE_VIDEO_DATA_CHANGE to true, VIDEO_CONFERENCE to false,
        VIDEO_PAUSE to false, VIDEO_DATA_USAGE to true)
    fun viltePreset() = Bundle().apply { vilteValues.forEach { (key, value) -> putBoolean(key, value) } }
    fun vilteDefaults(savedOverrides: Bundle) = viltePreset().apply { savedOverrides.keySet().forEach(::remove) }
    fun videoExtrasPreset() = Bundle().apply { videoExtraKeys.forEach { putBoolean(it, vilteValues.getValue(it)) } }
    /** Preserve the fresh values of the other ViLTE keys and user agent when adding the two extra keys. */
    fun withPreservedVilteSettings(changes: Bundle, current: Bundle) = Bundle(changes).apply {
        if (videoExtraKeys.any(changes::containsKey)) {
            vilteValues.keys.filter { !containsKey(it) && current.containsKey(it) }
                .forEach { putBoolean(it, current.getBoolean(it)) }
            if (!containsKey(AGENT) && current.containsKey(AGENT)) putString(AGENT, current.getString(AGENT))
        }
    }
    const val HIDE_VOLTE = "hide_enhanced_4g_lte_bool"
    const val EDITABLE_VOLTE = "editable_enhanced_4g_lte_bool"
    val toggleKeys = setOf(HIDE_VOLTE, EDITABLE_VOLTE)
    val booleans = setOf(VOLTE, "vonr_enabled_bool", VT, IGNORE_VIDEO_DATA_CHANGE, VIDEO_CONFERENCE, VIDEO_PAUSE, VIDEO_DATA_USAGE, "carrier_cross_sim_ims_available_bool", "carrier_supports_ss_over_ut_bool") + toggleKeys
    /** Used only for user-requested enable/apply; baseline restoration must use the unmodified bundle. */
    fun withSystemVolteToggle(changes: Bundle, currentVolte: Boolean = false): Bundle = Bundle(changes).apply {
        if (if (containsKey(VOLTE)) getBoolean(VOLTE) else currentVolte) {
            putBoolean(HIDE_VOLTE, false)
            putBoolean(EDITABLE_VOLTE, true)
        }
    }
    const val NR = "carrier_nr_availabilities_int_array"
    const val AGENT = "ims.ims_user_agent_string"
    fun patch(changes: Bundle): PersistableBundle = PersistableBundle().apply {
        require(changes.keySet().all { it in booleans || it == NR || it == AGENT }) { "허용되지 않은 IMS 항목" }
        changes.keySet().forEach { key -> when (key) {
            in booleans -> { require(changes.get(key) is Boolean); putBoolean(key, changes.getBoolean(key)) }
            NR -> { val modes = changes.getIntArray(key) ?: error("NR 형식 오류"); require(modes.size <= 2 && modes.distinct().size == modes.size && modes.all { it == 1 || it == 2 }); putIntArray(key, modes) }
            AGENT -> { val value = changes.getString(key) ?: error("User Agent 형식 오류"); require(value.length <= 256 && value.none { it == '\r' || it == '\n' }); putString(key, value) }
        } }
    }
    fun read(config: PersistableBundle) = Bundle().apply {
        booleans.filter(config::containsKey).forEach { putBoolean(it, config.getBoolean(it)) }
        config.getIntArray(NR)?.let { putIntArray(NR, it) }
        config.getString(AGENT)?.let { putString(AGENT, it) }
    }
    fun matches(actual: Bundle, expected: Bundle) = expected.keySet().all { key ->
        actual.containsKey(key) && when (val value = expected.get(key)) {
            is IntArray -> actual.getIntArray(key)?.contentEquals(value) == true
            else -> actual.get(key) == value
        }
    }
    fun cause(error: Throwable): Throwable {
        var root = error
        while (root is java.lang.reflect.InvocationTargetException && root.targetException != null) root = root.targetException
        return root
    }
    fun error(error: Throwable): String {
        val root = cause(error)
        return when (root) {
            is SecurityException -> "IMS 권한 거부: ${root.message.orEmpty().take(180)}"
            is IllegalArgumentException -> "IMS 입력 오류: ${root.message.orEmpty().take(120)}"
            is NoSuchMethodException -> "이 OS의 IMS API 형식은 지원되지 않습니다"
            else -> "IMS 처리 실패 (${root.javaClass.simpleName}): ${root.message.orEmpty().take(160)}"
        }
    }
}
