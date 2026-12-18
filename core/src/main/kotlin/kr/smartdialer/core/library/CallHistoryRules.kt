package kr.smartdialer.core.library

import kr.smartdialer.core.calling.ContactNumberRules
import kr.smartdialer.core.model.CallEntry

object CallHistoryRules {
    // Match Korean domestic/international forms, but never match by a number suffix or name.
    private fun key(number: String?): String? = number?.let(ContactNumberRules::normalize)?.let {
        if (it.startsWith("+82") && it.drop(3).all(Char::isDigit) && it.length > 3)
            "0" + it.drop(3).removePrefix("0") else it
    }

    fun forNumber(calls: List<CallEntry>, number: String?): List<CallEntry> {
        val target = key(number) ?: return emptyList()
        return calls.filter { key(it.normalizedNumber) == target }
            .sortedByDescending { it.startedAtMs ?: Long.MIN_VALUE }
    }

    fun sameNumber(first: String?, second: String?): Boolean {
        val target = key(first) ?: return false
        return target == key(second)
    }
}
