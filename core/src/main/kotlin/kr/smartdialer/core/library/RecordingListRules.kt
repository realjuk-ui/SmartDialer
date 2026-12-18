package kr.smartdialer.core.library

import java.text.Collator
import java.util.Locale
import kr.smartdialer.core.model.*
import kr.smartdialer.core.ports.ContactSearchRow
import kr.smartdialer.core.search.KoreanSearch

enum class RecordingSort(val label: String) {
    NEWEST("시간순 · 최신 먼저"), OLDEST("시간순 · 오래된 먼저"), NAME_ASC("이름순 · 가나다"),
    NAME_DESC("이름순 · 역순"), LONGEST("길이순 · 긴 녹음 먼저"), LARGEST("크기순 · 큰 파일 먼저")
}

object RecordingListRules {
    fun time(recording: Recording, calls: Map<String, CallEntry>): Long =
        recording.callId?.let { calls[it]?.startedAtMs }?.takeIf { it > 0 } ?: recording.importedAtMs

    fun select(recordings: List<Recording>, calls: Map<String, CallEntry>, query: String, sort: RecordingSort): List<Recording> {
        val needle = query.trim()
        val matches = recordings.filter { recording ->
            val call = recording.callId?.let(calls::get)
            needle.isEmpty() || KoreanSearch.rank(ContactSearchRow(recording.id,
                recording.originalName + " " + call?.displayName.orEmpty(), listOfNotNull(call?.normalizedNumber)), needle) != null ||
                KoreanSearch.normalize(recording.originalName).contains(KoreanSearch.normalize(needle))
        }
        val collator = Collator.getInstance(Locale.KOREAN).apply { strength = Collator.SECONDARY }
        val byName = Comparator<Recording> { left, right -> collator.compare(left.originalName, right.originalName) }
        val comparator = when(sort) {
            RecordingSort.NEWEST -> compareByDescending { row: Recording -> time(row, calls) }
            RecordingSort.OLDEST -> compareBy { row: Recording -> time(row, calls) }
            RecordingSort.NAME_ASC -> byName
            RecordingSort.NAME_DESC -> byName.reversed()
            RecordingSort.LONGEST -> compareByDescending<Recording> { it.durationMs ?: -1L }
            RecordingSort.LARGEST -> compareByDescending<Recording> { it.sizeBytes }
        }
        return matches.sortedWith(comparator.thenBy { it.id })
    }
}
