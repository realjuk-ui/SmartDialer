package kr.smartdialer.core

import kr.smartdialer.core.calling.ContactNumberRules
import kr.smartdialer.core.model.SpeedDial
import kr.smartdialer.core.ports.FavoriteNumber
import kotlin.test.*
import org.junit.Test

class ContactNumberRulesTest {
    @Test fun rememberedPrimaryNumberSurvivesFormattingAndReordering() {
        assertEquals("0212345678", ContactNumberRules.preferred(listOf("010-1234-5678", "02-1234-5678"), "02 1234 5678"))
    }
    @Test fun removedPrimaryNumberFallsBackToAnExistingCallableNumber() {
        assertEquals("01012345678", ContactNumberRules.preferred(listOf("잘못된 번호", "010-1234-5678"), "0212345678"))
        assertNull(ContactNumberRules.preferred(emptyList(), "0212345678"))
        assertNull(ContactNumberRules.preferred(listOf("전화번호 없음"), "0212345678"))
    }
    @Test fun selectedFormattedNumberPreservesCountryPrefix() {
        assertEquals("+821012345678", ContactNumberRules.normalize("+82 (10) 1234-5678"))
        assertEquals("0212345678", ContactNumberRules.normalize("02.1234.5678"))
    }
    @Test fun extensionAndPauseAreNotSilentlyJoinedIntoAnotherNumber() {
        assertNull(ContactNumberRules.normalize("01012345678;123"))
        assertNull(ContactNumberRules.normalize("01012345678,123"))
        assertNull(ContactNumberRules.normalize("전화번호 없음"))
        assertNull(ContactNumberRules.normalize(""))
    }
    @Test fun sameNumberUpdatesContactWithoutDuplicatingOrMovingOtherFavorites() {
        val first = FavoriteNumber("first", "첫 연락처", "01012345678")
        val other = FavoriteNumber(null, "다른 연락처", "0212345678")
        val result = ContactNumberRules.upsert(listOf(first, other), FavoriteNumber("updated", "선택한 이름", "010-1234-5678"))
        assertEquals(2, result.size)
        assertEquals("updated", result.first().contactLookupKey)
        assertEquals(other, result.last())
    }
    @Test fun newFavoriteDoesNotRequireOrConsumeASpeedDialSlot() {
        val selected = FavoriteNumber("key", "선택한 연락처", "01012345678")
        assertEquals(listOf(selected), ContactNumberRules.upsert(emptyList(), selected))
    }
    @Test fun legacyFavoriteCardsSurviveSeparationFromSpeedDialManagement() {
        val result = ContactNumberRules.legacyFavorites(listOf(SpeedDial(8, "key", "01012345678", true), SpeedDial(2, null, "0212345678", true), SpeedDial(9, "key", "01012345678", true)))
        assertEquals(listOf("0212345678", "01012345678"), result.map { it.normalizedNumber })
        assertEquals("key", result.last().contactLookupKey)
    }
}
