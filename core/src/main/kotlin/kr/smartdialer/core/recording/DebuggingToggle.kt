package kr.smartdialer.core.recording

import kr.smartdialer.core.model.*

/** Only the two debugging settings are writable; no server or automation lifecycle actions. */
class DebuggingToggle(private val allowed: () -> Boolean,
    private val write: suspend (String, Boolean) -> Outcome<Unit>) {
    suspend fun set(enabled: Boolean): Outcome<Unit> {
        val keys = if (enabled) listOf("adb_enabled") else listOf("adb_wifi_enabled", "adb_enabled")
        for (key in keys) {
            if (!allowed()) return failure(ErrorCode.BUSY, "통화·녹음 또는 자동화 처리 중에는 디버깅을 변경하지 않습니다", true)
            val result = write(key, enabled)
            if (result is Outcome.Err) return result
        }
        return Outcome.Ok(Unit)
    }
}
