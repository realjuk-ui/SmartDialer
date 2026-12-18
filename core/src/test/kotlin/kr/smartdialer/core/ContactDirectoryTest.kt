package kr.smartdialer.core

import kr.smartdialer.core.ports.ContactAccount
import kr.smartdialer.core.ports.ContactSearchRow
import kr.smartdialer.core.search.KoreanSearch
import kotlin.test.*
import org.junit.Test

class ContactDirectoryTest {
    @Test fun telegramSourceIsRecognizableWithoutChangingAccountIdentity() {
        val account = ContactAccount("telegram account", "org.telegram.messenger", null, 12)
        assertEquals("Telegram", account.provider)
        assertNotEquals(account.key, account.copy(type = "com.google").key)
    }
    @Test fun fullSearchIncludesMatchesBeyondOldHundredAndTwoHundredLimits() {
        val rows = (1..1200).map { ContactSearchRow("key$it", "연락처 $it", listOf("010${it.toString().padStart(8, '0')}")) }
        val found = KoreanSearch.search(rows, "연락처", Int.MAX_VALUE)
        assertEquals(1200, found.size)
        assertEquals(rows.map { it.lookupKey }.toSet(), found.map { it.lookupKey }.toSet())
        assertEquals(50, KoreanSearch.search(rows, "연락처", 50).size)
    }

    @Test fun accountKeysKeepStorageProviderAndDataSetSeparate() {
        val accounts = listOf(
            ContactAccount(null, null, null, 1), ContactAccount("", null, null, 1),
            ContactAccount("a:b", "c", null, 1), ContactAccount("a", "b:c", null, 1),
            ContactAccount("same", "com.google", null, 1), ContactAccount("same", "other", null, 1),
            ContactAccount("same", "com.google", "work", 1))
        assertEquals(accounts.size, accounts.map { it.key }.toSet().size)
        assertEquals(accounts.last().key, accounts.last().copy(contactCount = 999).key)
    }
}
