package kr.smartdialer.core.ports

import kr.smartdialer.core.model.Outcome

enum class FavoriteCallAction(val label: String) {
    VOICE("음성통화 바로 연결"), VIDEO("영상통화 바로 연결"), DIAL("번호 확인 후 발신")
}

data class FavoriteNumber(val contactLookupKey: String?, val displayName: String, val normalizedNumber: String,
    val callAction: FavoriteCallAction = FavoriteCallAction.DIAL)

interface FavoriteStore {
    suspend fun list(): List<FavoriteNumber>
    suspend fun save(value: FavoriteNumber): Outcome<Unit>
    suspend fun remove(number: String): Outcome<Unit>
}
