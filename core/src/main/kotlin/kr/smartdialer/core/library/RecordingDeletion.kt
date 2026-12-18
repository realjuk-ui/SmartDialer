package kr.smartdialer.core.library

import kr.smartdialer.core.model.*
import kr.smartdialer.core.ports.AudioSource

interface RecordingRemovalStore {
    /** Validate and remove dependencies transactionally; run file removal only after DB checks pass. */
    suspend fun remove(row: Recording, removeFile: suspend () -> Outcome<Unit>): Outcome<Unit>
}

class RecordingDeletion(private val source: AudioSource, private val store: RecordingRemovalStore,
    private val removeFile: suspend (String) -> Outcome<Unit>) {
    suspend fun remove(row: Recording, deleteOriginal: Boolean): Outcome<Unit> {
        var exists = false
        if(deleteOriginal) {
            when(val inspected = source.inspect(row.uri)) {
                is Outcome.Ok -> {
                    if(inspected.value.sha256 != row.sha256 || inspected.value.sizeBytes != row.sizeBytes)
                        return failure(ErrorCode.SOURCE_CHANGED, "원본 파일이 변경되어 삭제하지 않았습니다. 파일을 다시 확인하세요")
                    exists = true
                }
                is Outcome.Err -> if(inspected.problem.code != ErrorCode.NOT_FOUND)
                    return failure(inspected.problem.code, "원본 파일을 확인할 수 없습니다. 접근 권한을 확인하거나 목록에서만 제거하세요")
            }
        }
        return store.remove(row) { if(deleteOriginal && exists) removeFile(row.uri) else Outcome.Ok(Unit) }
    }
}

data class RecordingDeleteReport(val removedIds: Set<String>, val errors: Map<String, String>) {
    fun message() = "${removedIds.size}개 삭제" + if(errors.isEmpty()) " 완료" else " · ${errors.size}개 실패\n" + errors.values.take(4).joinToString("\n")
}
