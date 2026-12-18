package kr.smartdialer.platform.calling

import android.telecom.TelecomManager

/** In-memory, call-scoped fallback for a temporarily absent allowed Telecom handle. */
class CallNumberCache {
    private val allowedNumbers = mutableMapOf<String, String>()

    fun update(callId: String, number: String?, presentation: Int): String? {
        if (presentation != TelecomManager.PRESENTATION_ALLOWED) {
            allowedNumbers.remove(callId)
            return null
        }
        val current = number?.trim()?.takeIf(String::isNotEmpty)
        if (current != null) allowedNumbers[callId] = current
        return current ?: allowedNumbers[callId]
    }

    fun remove(callId: String) { allowedNumbers.remove(callId) }
}
