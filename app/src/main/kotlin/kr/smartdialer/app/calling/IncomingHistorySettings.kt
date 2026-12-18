package kr.smartdialer.app.calling

import android.content.SharedPreferences
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kr.smartdialer.platform.history.RecentCallerOptions

internal const val INCOMING_RECENT_CALL = "incoming_recent_call"
internal const val INCOMING_RECENT_MESSAGE = "incoming_recent_message"
internal const val INCOMING_MESSAGE_BODY = "incoming_message_body"

internal fun SharedPreferences.incomingHistoryOptions() = RecentCallerOptions(
    getBoolean(INCOMING_RECENT_CALL, true), getBoolean(INCOMING_RECENT_MESSAGE, true), getBoolean(INCOMING_MESSAGE_BODY, true),
)

@Composable internal fun incomingHistoryOptions(): RecentCallerOptions {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("features", 0) }
    var options by remember(prefs) { mutableStateOf(prefs.incomingHistoryOptions()) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key in setOf(INCOMING_RECENT_CALL, INCOMING_RECENT_MESSAGE, INCOMING_MESSAGE_BODY))
                options = prefs.incomingHistoryOptions()
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return options
}
