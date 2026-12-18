package kr.smartdialer.data.store

import androidx.room.withTransaction
import kr.smartdialer.core.calling.ContactNumberRules
import kr.smartdialer.core.model.*
import kr.smartdialer.core.ports.*
import kr.smartdialer.data.db.*

/** App-local favorites in the existing settings table; no changes to the system address book. */
class RoomFavoriteStore(private val db: DialerDatabase) : FavoriteStore {
    private val key = "favorites.v1"
    private suspend fun read(): List<FavoriteNumber> {
        val saved = db.dao().setting(key)
        if (saved == null) {
            val legacy = ContactNumberRules.legacyFavorites(db.dao().listSpeedDials().map { SpeedDial(it.slot, it.contactLookupKey, it.normalizedNumber, it.confirmBeforeCall) })
            write(legacy)
            return legacy
        }
        return FavoriteJson.decode(saved.valueJson)
    }
    private suspend fun write(rows: List<FavoriteNumber>) {
        db.dao().putSetting(SettingEntity(key, FavoriteJson.encode(rows), System.currentTimeMillis()))
    }
    override suspend fun list(): List<FavoriteNumber> = db.withTransaction { read() }
    override suspend fun save(value: FavoriteNumber): Outcome<Unit> = storage {
        db.withTransaction { write(ContactNumberRules.upsert(read(), value)) }
    }
    override suspend fun remove(number: String): Outcome<Unit> = storage {
        db.withTransaction { write(read().filterNot { it.normalizedNumber == number }) }
    }
}
