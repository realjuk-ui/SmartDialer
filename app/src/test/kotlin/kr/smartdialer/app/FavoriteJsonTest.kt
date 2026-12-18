package kr.smartdialer.app

import kr.smartdialer.core.ports.FavoriteCallAction
import kr.smartdialer.core.ports.FavoriteNumber
import kr.smartdialer.data.store.FavoriteJson
import kotlin.test.*
import org.junit.Test

class FavoriteJsonTest {
    @Test fun existingFavoritesKeepConfirmationInsteadOfStartingCallsAfterUpgrade() {
        val legacy = """[{"contactLookupKey":null,"displayName":"기존 연락처","number":"01012345678"}]"""
        val saved = FavoriteJson.decode(legacy).single()
        assertEquals(FavoriteCallAction.DIAL, saved.callAction)
        assertNull(saved.contactLookupKey)
        assertEquals("01012345678", saved.normalizedNumber)
    }

    @Test fun allCallActionsSurviveSavingAndReloading() {
        val favorites = FavoriteCallAction.entries.mapIndexed { index, action ->
            FavoriteNumber("key$index", "연락처 $index", "0101234567$index", action)
        }
        assertEquals(favorites, FavoriteJson.decode(FavoriteJson.encode(favorites)))
    }

    @Test fun unknownCallActionFallsBackToNumberConfirmation() {
        val saved = FavoriteJson.decode("""[{"displayName":"연락처","number":"01012345678","callAction":"UNKNOWN"}]""").single()
        assertEquals(FavoriteCallAction.DIAL, saved.callAction)
    }
}
