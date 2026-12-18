package kr.smartdialer.core.search

import java.text.Normalizer
import java.util.Locale
import kr.smartdialer.core.ports.ContactSearchRow

object KoreanSearch {
    private const val INITIALS = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
    private val keyByInitial = mapOf(
        'ㄱ' to '4', 'ㄲ' to '4', 'ㅋ' to '4', 'ㄴ' to '5', 'ㄹ' to '5',
        'ㄷ' to '6', 'ㄸ' to '6', 'ㅌ' to '6', 'ㅂ' to '7', 'ㅃ' to '7', 'ㅍ' to '7',
        'ㅅ' to '8', 'ㅆ' to '8', 'ㅎ' to '8', 'ㅈ' to '9', 'ㅉ' to '9', 'ㅊ' to '9',
        'ㅇ' to '0', 'ㅁ' to '0'
    )
    fun normalize(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFC)
        .lowercase(Locale.ROOT).map { c -> if (c in '\u1100'..'\u1112') INITIALS[c.code - 0x1100] else c }.joinToString("")
    private fun initial(c: Char): Char = when {
        c in '\uAC00'..'\uD7A3' -> INITIALS[(c.code - 0xAC00) / 588]
        c in '\u1100'..'\u1112' -> INITIALS[c.code - 0x1100]
        else -> c
    }
    fun initials(value: String): String = normalize(value).map(::initial).joinToString("")
    fun t9(value: String, initialKeyOverrides: Map<Char, Char> = emptyMap()): String {
        require(initialKeyOverrides.all { it.key in keyByInitial && it.value in '0'..'9' })
        val mapping = keyByInitial + initialKeyOverrides
        return normalize(value).mapNotNull { c ->
        val base = when (val consonant = initial(c)) {
            'ㄲ' -> 'ㄱ'; 'ㄸ' -> 'ㄷ'; 'ㅃ' -> 'ㅂ'; 'ㅆ' -> 'ㅅ'; 'ㅉ' -> 'ㅈ'; else -> consonant
        }
        mapping[base] ?: when (c) {
            in 'a'..'c' -> '2'; in 'd'..'f' -> '3'; in 'g'..'i' -> '4'
            in 'j'..'l' -> '5'; in 'm'..'o' -> '6'; in 'p'..'s' -> '7'
            in 't'..'v' -> '8'; in 'w'..'z' -> '9'; in '0'..'9' -> c
            else -> null
        }
        }.joinToString("")
    }
    /** Search-only normalization, not an E.164 claim. No country-prefix guessing. */
    fun number(value: String): String = value.filter { it in '0'..'9' || it == '+' }
    fun validDialString(value: String): Boolean = value.length in 1..64 &&
        value.all { it in '0'..'9' || it in "+*#" } && value.count { it == '+' } <= 1 &&
        ('+' !in value || value.startsWith('+')) && value.any { it in '0'..'9' || it == '*' || it == '#' }

    /** Mixed queries compare a Hangul syllable literally and a jamo against its initial. */
    private fun mixedContains(text: String, query: String): Boolean = text.windowed(query.length).any { window ->
        query.indices.all { i -> window[i] == query[i] || (query[i] in INITIALS && initial(window[i]) == query[i]) }
    }
    fun rank(row: ContactSearchRow, rawQuery: String, initialKeyOverrides: Map<Char, Char> = emptyMap()): Int? {
        val query = normalize(rawQuery.trim())
        if (query.isEmpty()) return null
        val fields = listOfNotNull(row.name, row.company, row.department).map(::normalize)
        val numeric = query.all { it in '0'..'9' || it in "+- ()" } && query.any { it.isDigit() }
        val candidates = if (numeric) row.numbers.map(::number) + fields.map { t9(it, initialKeyOverrides) } else fields
        val needle = if (numeric) number(query) else query
        if (candidates.any { it == needle }) return 0
        if (candidates.any { it.startsWith(needle) }) return 1
        if (candidates.any { it.contains(needle) }) return 2
        if (!numeric && fields.any { mixedContains(it, query) }) return 2
        return null
    }
    fun search(rows: List<ContactSearchRow>, query: String, limit: Int = 50,
        initialKeyOverrides: Map<Char, Char> = emptyMap()): List<ContactSearchRow> =
        rows.mapNotNull { row -> rank(row, query, initialKeyOverrides)?.let { row to it } }
            .sortedWith(compareBy<Pair<ContactSearchRow, Int>> { it.second }
                .thenByDescending { it.first.lastUsedAtMs ?: 0 }.thenBy { it.first.lookupKey })
            .take(limit.coerceAtLeast(1)).map { it.first }
}
