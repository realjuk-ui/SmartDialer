package kr.smartdialer.core.recording

import kr.smartdialer.core.model.CallEntry
import kr.smartdialer.core.ports.ContactSearchRow
import kr.smartdialer.core.search.KoreanSearch

object RecordingMetadata {
    data class Resolved(val number: String?, val timeMs: Long?, val reason: String, val confirmed: Boolean)

    /** linkedCall must be the call linked to this recording, never a fuzzy call-log candidate. */
    fun resolve(detection: RecordingFileRules.Detection, linkedCall: CallEntry?, contacts: List<ContactSearchRow> = emptyList()): Resolved {
        val saved = linkedCall?.normalizedNumber?.let(RecordingFileRules::normalizeNumber)
        val parsed = detection.parsed.number
        if(saved != null && parsed != null && saved != parsed)
            return Resolved(null, null, "저장된 번호와 파일명 번호 불일치 · 확인 필요", false)
        val label = detection.contactLabel
        val exact = if(label == null) emptyList() else contacts.filter { KoreanSearch.normalize(it.name.trim()) == KoreanSearch.normalize(label.trim()) }
        val fromLabel = exact.singleOrNull()?.numbers?.mapNotNull(RecordingFileRules::normalizeNumber)?.distinct()?.singleOrNull()
        val number = saved ?: parsed ?: fromLabel
        val time = linkedCall?.startedAtMs ?: detection.parsed.timeMs
        val reason = when {
            saved != null -> "저장된 녹음의 통화정보 기준 · 현재 주소록 재조회"
            parsed != null -> detection.reason
            label != null && fromLabel != null -> "현재 주소록 이름·단일 번호 확인 · ${detection.reason}"
            label != null -> "주소록 이름 또는 단일 번호를 확정할 수 없음 · 확인 필요"
            else -> detection.reason
        }
        return Resolved(number, time, reason, number != null && time != null)
    }
}
