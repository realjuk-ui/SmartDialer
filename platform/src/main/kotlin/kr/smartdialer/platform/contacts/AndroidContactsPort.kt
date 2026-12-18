package kr.smartdialer.platform.contacts

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kr.smartdialer.core.model.*
import kr.smartdialer.core.ports.*
import kr.smartdialer.core.search.KoreanSearch

class AndroidContactsPort(context: Context) : ContactsPort {
    private val app = context.applicationContext
    override suspend fun search(query: String, limit: Int): Outcome<List<ContactSearchRow>> =
        when (val result = directory(query, null)) {
            is Outcome.Err -> result
            is Outcome.Ok -> Outcome.Ok(result.value.contacts.take(limit.coerceIn(1, 200)))
        }

    /** null includes all present and future accounts; an empty set deliberately hides all accounts. */
    suspend fun directory(query: String, selectedAccounts: Set<String>?, onlyWithPhone: Boolean = false): Outcome<ContactDirectory> = withContext(Dispatchers.IO) {
        if (app.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED)
            return@withContext failure(ErrorCode.PERMISSION_REQUIRED, "연락처 권한이 필요합니다")
        try {
            val accountContacts = linkedMapOf<ContactAccount, MutableSet<Long>>()
            app.contentResolver.query(ContactsContract.RawContacts.CONTENT_URI,
                arrayOf(ContactsContract.RawContacts.CONTACT_ID, ContactsContract.RawContacts.ACCOUNT_NAME,
                    ContactsContract.RawContacts.ACCOUNT_TYPE, ContactsContract.RawContacts.DATA_SET),
                "${ContactsContract.RawContacts.DELETED} = 0", null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    if (cursor.isNull(0)) continue
                    val account = ContactAccount(cursor.getString(1), cursor.getString(2), cursor.getString(3), 0)
                    accountContacts.getOrPut(account) { mutableSetOf() }.add(cursor.getLong(0))
                }
            }
            val visibleIds = if (selectedAccounts == null) null else accountContacts.entries
                .filter { it.key.key in selectedAccounts }.flatMapTo(mutableSetOf()) { it.value }
            val rows = linkedMapOf<String, Pair<String, MutableList<String>>>()
            val existingIds = mutableSetOf<Long>()
            app.contentResolver.query(ContactsContract.Contacts.CONTENT_URI,
                arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.LOOKUP_KEY, ContactsContract.Contacts.DISPLAY_NAME_PRIMARY),
                null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    existingIds.add(id)
                    if (visibleIds != null && id !in visibleIds) continue
                    val key = cursor.getString(1) ?: continue
                    rows[key] = cursor.getString(2).orEmpty().ifBlank { "이름 없음" } to mutableListOf()
                }
            }
            val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
            val columns = arrayOf(ContactsContract.CommonDataKinds.Phone.LOOKUP_KEY, ContactsContract.CommonDataKinds.Phone.NUMBER)
            app.contentResolver.query(uri, columns, null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val key = cursor.getString(0) ?: continue
                    val number = cursor.getString(1) ?: continue
                    rows[key]?.second?.add(number)
                }
            }
            val contacts = rows.map { (key, row) -> ContactSearchRow(key, row.first, row.second.distinct()) }
                .filter { !onlyWithPhone || it.numbers.any(String::isNotBlank) }
            val accounts = accountContacts.map { (account, ids) -> account.copy(contactCount = ids.count { it in existingIds }) }
                .sortedWith(compareBy<ContactAccount> { it.label }.thenBy { it.provider })
            Outcome.Ok(ContactDirectory(if (query.isBlank()) contacts.sortedBy { it.name }
                else KoreanSearch.search(contacts, query, Int.MAX_VALUE), accounts))
        } catch (e: CancellationException) { throw e }
        catch (_: SecurityException) { failure(ErrorCode.PERMISSION_REQUIRED, "연락처 권한이 필요합니다") }
        catch (_: Exception) { failure(ErrorCode.NOT_READY, "연락처를 불러오지 못했습니다", true) }
    }
}
