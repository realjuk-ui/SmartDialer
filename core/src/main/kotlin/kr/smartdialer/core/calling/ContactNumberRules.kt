package kr.smartdialer.core.calling

import kr.smartdialer.core.model.SpeedDial
import kr.smartdialer.core.ports.FavoriteNumber
import kr.smartdialer.core.search.KoreanSearch

object ContactNumberRules {
    /** A removed or changed preferred number must never remain a call target. */
    fun preferred(numbers: List<String>, savedNumber: String?): String? {
        val valid = numbers.mapNotNull(::normalize).distinct()
        return normalize(savedNumber.orEmpty())?.takeIf { it in valid } ?: valid.firstOrNull()
    }

    /** Remove visual separators only. Never join an extension/pause into a different number. */
    fun normalize(value: String): String? = value.filterNot {
        it.isWhitespace() || it in "-().\u00a0\u2010\u2011"
    }.takeIf(KoreanSearch::validDialString)

    fun upsert(rows: List<FavoriteNumber>, selected: FavoriteNumber): List<FavoriteNumber> {
        val number = requireNotNull(normalize(selected.normalizedNumber)) { "지원하지 않는 전화번호 형식입니다" }
        val value = selected.copy(normalizedNumber = number, displayName = selected.displayName.trim().ifEmpty { number })
        val index = rows.indexOfFirst { normalize(it.normalizedNumber) == number }
        return if (index < 0) rows + value else rows.toMutableList().apply { set(index, value) }
    }
    fun legacyFavorites(rows: List<SpeedDial>): List<FavoriteNumber> = rows.sortedBy { it.slot }.fold(emptyList()) { favorites, entry ->
        upsert(favorites, FavoriteNumber(entry.contactLookupKey, entry.normalizedNumber, entry.normalizedNumber))
    }
}
