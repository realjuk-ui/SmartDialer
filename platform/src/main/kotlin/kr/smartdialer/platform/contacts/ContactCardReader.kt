package kr.smartdialer.platform.contacts

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.ContactsContract
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kr.smartdialer.core.model.*

data class ContactCardNumber(val number: String, val label: String)
data class ContactCardDetails(val name: String, val numbers: List<ContactCardNumber>, val addresses: List<String>, val photo: Bitmap?)

class ContactCardReader(context: Context) {
    private val app = context.applicationContext

    suspend fun read(lookupKey: String): Outcome<ContactCardDetails> = withContext(Dispatchers.IO) {
        if (app.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED)
            return@withContext failure(ErrorCode.PERMISSION_REQUIRED, "연락처 권한이 필요합니다")
        try {
            val resolver = app.contentResolver
            val uri = ContactsContract.Contacts.lookupContact(resolver,
                Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_LOOKUP_URI, lookupKey))
                ?: return@withContext failure(ErrorCode.NOT_READY, "연락처가 삭제되었거나 이동되었습니다")
            var name = "이름 없음"
            var photoUri: String? = null
            resolver.query(uri, arrayOf(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY, ContactsContract.Contacts.PHOTO_THUMBNAIL_URI), null, null, null)?.use {
                if (it.moveToFirst()) { name = it.getString(0).orEmpty().ifBlank { "이름 없음" }; photoUri = it.getString(1) }
            }
            val numbers = mutableListOf<ContactCardNumber>()
            val addresses = mutableListOf<String>()
            resolver.query(ContactsContract.Data.CONTENT_URI,
                arrayOf(ContactsContract.Data.MIMETYPE, ContactsContract.Data.DATA1, ContactsContract.Data.DATA2, ContactsContract.Data.DATA3),
                "${ContactsContract.Data.CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} IN (?, ?)",
                arrayOf(ContentUris.parseId(uri).toString(), ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE, ContactsContract.CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE),
                "${ContactsContract.Data.IS_SUPER_PRIMARY} DESC, ${ContactsContract.Data._ID} ASC")?.use { cursor ->
                while (cursor.moveToNext()) {
                    val value = cursor.getString(1).orEmpty()
                    if (value.isBlank()) continue
                    if (cursor.getString(0) == ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE) {
                        numbers += ContactCardNumber(value, ContactsContract.CommonDataKinds.Phone.getTypeLabel(app.resources, cursor.getInt(2), cursor.getString(3)).toString())
                    } else addresses += value
                }
            }
            val photo = photoUri?.let { saved ->
                try {
                    resolver.openInputStream(Uri.parse(saved))?.use { BitmapFactory.decodeStream(it) }
                } catch (_: Exception) { null }
            }
            Outcome.Ok(ContactCardDetails(name, numbers.distinctBy { it.number }, addresses.distinct(), photo))
        } catch (e: CancellationException) { throw e }
        catch (_: SecurityException) { failure(ErrorCode.PERMISSION_REQUIRED, "연락처 권한이 필요합니다") }
        catch (_: Exception) { failure(ErrorCode.NOT_READY, "연락처 정보를 불러오지 못했습니다", true) }
    }
}
