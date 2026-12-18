package kr.smartdialer.app.widget

import android.content.Context
import kr.smartdialer.platform.shizuku.AutomationStatus

internal fun observedDebuggingState(state: AutomationStatus?): Boolean? = when {
    state?.usb == true || state?.wireless == true -> true
    state?.usb == false && state.wireless == false -> false
    else -> null
}

/** Timestamps are recorded by explicit observations or successful toggle actions. */
class DebugWidgetState(context: Context) {
    private val prefs = context.getSharedPreferences("debug_widget", Context.MODE_PRIVATE)
    val checkedAt get() = prefs.getLong("refreshed", 0)
    val updatedAt get() = maxOf(checkedAt, prefs.getLong("applied_at", 0))
    val lastApplied: Boolean? get() = if (prefs.contains("applied_on")) prefs.getBoolean("applied_on", false) else null
    val lastRequest: Boolean? get() = if (prefs.contains("request_on")) prefs.getBoolean("request_on", false) else null
    val failedRequest: Boolean? get() = if (prefs.contains("failed_on")) prefs.getBoolean("failed_on", false) else null
    fun failed(on: Boolean) { prefs.edit().putBoolean("failed_on", on).apply() }
    fun clearFailure() { prefs.edit().remove("failed_on").apply() }
    var detail: String
        get() = prefs.getString("detail", "") ?: ""
        set(value) { prefs.edit().putString("detail", value).apply() }
    fun observed(state: AutomationStatus, atMs: Long = System.currentTimeMillis()) {
        prefs.edit().putLong("refreshed", atMs).putString("usb", encode(state.usb))
            .putString("wireless", encode(state.wireless)).putBoolean("server", state.serverRunning).apply()
        observedDebuggingState(state)?.let { on -> prefs.edit().putBoolean("applied_on", on).apply() }
    }
    fun applied(on: Boolean) {
        prefs.edit().putBoolean("applied_on", on).putBoolean("request_on", on).remove("failed_on")
            .putString("detail", "디버깅 ${if (on) "ON" else "OFF"} 적용 완료")
            .putLong("applied_at", System.currentTimeMillis()).apply()
    }
    fun cached(): AutomationStatus? = if (checkedAt == 0L) null else AutomationStatus(false, false, false,
        prefs.getBoolean("server", false), decode(prefs.getString("usb", null)), decode(prefs.getString("wireless", null)), false, "")
    private fun encode(value: Boolean?) = when(value) { true -> "1"; false -> "0"; null -> "?" }
    private fun decode(value: String?) = when(value) { "1" -> true; "0" -> false; else -> null }
}
