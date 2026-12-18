package kr.smartdialer.core.recording

import kr.smartdialer.core.calling.ContactNumberRules
import kr.smartdialer.core.library.CallHistoryRules

enum class AutoRecordingScope { ALL, SELECTED }

object AutoRecordingPolicy {
    fun normalize(number: String): String? = ContactNumberRules.normalize(number)?.takeIf {
        it.any(Char::isDigit) && it.all { char -> char.isDigit() || char == '+' }
    }

    fun shouldRecord(enabled: Boolean, scope: AutoRecordingScope, selected: List<String>, number: String?): Boolean {
        if (!enabled) return false
        val valid = number?.let(::normalize) ?: return false
        return scope == AutoRecordingScope.ALL || selected.any { candidate ->
            normalize(candidate)?.let { CallHistoryRules.sameNumber(it, valid) } == true
        }
    }
}
