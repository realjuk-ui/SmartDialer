package kr.smartdialer.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.ContactsContract
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kr.smartdialer.core.model.Outcome
import kr.smartdialer.core.ports.ContactDirectory
import kr.smartdialer.platform.contacts.AndroidContactsPort
import org.junit.Assert.*
import org.junit.Test

/** Read-only device checks: never creates contacts, changes preferences, opens screens or places calls. */
class ContactDirectoryDeviceReadTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private fun requireDirectory(result: Outcome<ContactDirectory>): ContactDirectory = when (result) {
        is Outcome.Ok -> result.value
        is Outcome.Err -> error(result.problem.reason)
    }
    private fun providerContacts(): Map<Long, String> {
        val contacts = mutableMapOf<Long, String>()
        context.contentResolver.query(ContactsContract.Contacts.CONTENT_URI,
            arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.LOOKUP_KEY), null, null, null)!!.use { cursor ->
            while (cursor.moveToNext()) cursor.getString(1)?.let { contacts[cursor.getLong(0)] = it }
        }
        return contacts
    }

    @Test fun unsearchedDirectoryContainsEverySystemContact() = runBlocking {
        assertEquals(PackageManager.PERMISSION_GRANTED, context.checkSelfPermission(Manifest.permission.READ_CONTACTS))
        val expected = providerContacts().values.toSet()
        val actual = requireDirectory(AndroidContactsPort(context).directory("", null))
        assertEquals(expected.size, actual.contacts.size)
        assertEquals(expected, actual.contacts.map { it.lookupKey }.toSet())
        instrumentation.sendStatus(0, Bundle().apply {
            putString("stream", "System contacts=${expected.size}; directory contacts=${actual.contacts.size}; accounts=${actual.accounts.size}\n")
        })
    }

    @Test fun phoneOnlyFilterMatchesPhoneProviderWithoutChangingContacts() = runBlocking {
        val byId = providerContacts()
        val expected = mutableSetOf<String>()
        context.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.CONTACT_ID, ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)!!.use { cursor ->
            while (cursor.moveToNext()) {
                if (!cursor.getString(1).isNullOrBlank()) byId[cursor.getLong(0)]?.let(expected::add)
            }
        }
        val port = AndroidContactsPort(context)
        val filtered = requireDirectory(port.directory("", null, true))
        assertEquals(expected, filtered.contacts.map { it.lookupKey }.toSet())
        assertEquals(expected.size, filtered.contacts.size)
        assertTrue(filtered.contacts.all { row -> row.numbers.any(String::isNotBlank) })
        val all = requireDirectory(port.directory("", null, false))
        assertEquals(byId.values.toSet(), all.contacts.map { it.lookupKey }.toSet())
        instrumentation.sendStatus(0, Bundle().apply {
            putString("stream", "Phone-only=${filtered.contacts.size}; all=${all.contacts.size}; hidden=${all.contacts.size - filtered.contacts.size}; no writes\n")
        })
    }

    @Test fun selectedAccountsMatchRawContactMembershipAndEmptySelectionHidesAll() = runBlocking {
        val port = AndroidContactsPort(context)
        val all = requireDirectory(port.directory("", null))
        val contactsById = providerContacts()
        all.accounts.forEach { account ->
            val values = listOf(account.name, account.type, account.dataSet)
            val columns = listOf(ContactsContract.RawContacts.ACCOUNT_NAME, ContactsContract.RawContacts.ACCOUNT_TYPE, ContactsContract.RawContacts.DATA_SET)
            val selection = columns.zip(values).joinToString(" AND ") { (column, value) -> if (value == null) "$column IS NULL" else "$column = ?" }
            val expected = mutableSetOf<String>()
            context.contentResolver.query(ContactsContract.RawContacts.CONTENT_URI,
                arrayOf(ContactsContract.RawContacts.CONTACT_ID), "${ContactsContract.RawContacts.DELETED} = 0 AND $selection",
                values.filterNotNull().toTypedArray(), null)!!.use { cursor ->
                while (cursor.moveToNext()) contactsById[cursor.getLong(0)]?.let(expected::add)
            }
            val filtered = requireDirectory(port.directory("", setOf(account.key)))
            assertEquals(expected, filtered.contacts.map { it.lookupKey }.toSet())
            assertEquals(expected.size, account.contactCount)
        }
        assertTrue(requireDirectory(port.directory("", emptySet())).contacts.isEmpty())
        instrumentation.sendStatus(0, Bundle().apply {
            putString("stream", "Verified ${all.accounts.size} account filters and empty selection; no contact or preference writes\n")
        })
    }
}
