package kr.smartdialer.data.store

import kr.smartdialer.core.model.*
import kr.smartdialer.core.ports.SpeedDialStore
import kr.smartdialer.core.search.KoreanSearch
import kr.smartdialer.data.db.*

class RoomSpeedDialStore(private val db: DialerDatabase) : SpeedDialStore {
    override suspend fun list(): List<SpeedDial> = db.dao().listSpeedDials().map {
        SpeedDial(it.slot, it.contactLookupKey, it.normalizedNumber, it.confirmBeforeCall)
    }
    override suspend fun save(value: SpeedDial): Outcome<Unit> {
        if (!KoreanSearch.validDialString(value.normalizedNumber)) return failure(ErrorCode.INVALID_INPUT, "번호 형식이 올바르지 않습니다")
        return storage { db.dao().putSpeedDial(SpeedDialEntity(value.slot, value.contactLookupKey, value.normalizedNumber, value.confirmBeforeCall)) }
    }
    override suspend fun remove(slot: Int): Outcome<Unit> {
        if (slot !in 2..99) return failure(ErrorCode.INVALID_INPUT, "단축번호는 2~99입니다")
        return storage { db.dao().deleteSpeedDial(slot); Unit }
    }
}
