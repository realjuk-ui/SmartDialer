package kr.smartdialer.platform.contacts

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import kotlinx.coroutines.*
import kr.smartdialer.core.calling.ContactNumberRules
import kr.smartdialer.core.model.*
import kr.smartdialer.core.ports.FavoriteNumber

class ContactNumberReader(context: Context) {
    private val app = context.applicationContext
    suspend fun picked(uri: Uri): Outcome<FavoriteNumber> = withContext(Dispatchers.IO) {
        try {
            require(uri.scheme == "content")
            val fields = arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER, ContactsContract.CommonDataKinds.Phone.LOOKUP_KEY)
            app.contentResolver.query(uri, fields, null, null, null)?.use { cursor ->
                if (cursor.count != 1 || !cursor.moveToFirst()) return@withContext failure(ErrorCode.NOT_READY, "연락처 앱에서 전화번호 하나를 선택해 주세요")
                val number = ContactNumberRules.normalize(cursor.getString(cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)).orEmpty())
                    ?: return@withContext failure(ErrorCode.INVALID_INPUT, "이 번호의 내선·일시정지 등 형식은 지원되지 않습니다")
                val name = cursor.getString(cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)).orEmpty().ifBlank { number }
                val lookupColumn = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.LOOKUP_KEY)
                return@withContext Outcome.Ok(FavoriteNumber(if (lookupColumn < 0) null else cursor.getString(lookupColumn), name, number))
            }
            failure(ErrorCode.NOT_READY, "선택한 전화번호를 읽을 수 없습니다")
        } catch (e: CancellationException) { throw e }
        catch (_: SecurityException) { failure(ErrorCode.PERMISSION_REQUIRED, "연락처 선택 권한이 만료됐습니다. 다시 선택해 주세요") }
        catch (_: Exception) { failure(ErrorCode.NOT_READY, "연락처 앱에서 전화번호를 다시 선택해 주세요") }
    }
    suspend fun currentName(number: String, lookupKey: String?): String? = withContext(Dispatchers.IO) {
        if (app.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return@withContext null
        try {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            app.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.LOOKUP_KEY, ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use { cursor ->
                val matches = mutableListOf<Pair<String?, String>>()
                while (cursor.moveToNext()) matches += cursor.getString(0) to cursor.getString(1).orEmpty()
                (matches.firstOrNull { lookupKey != null && it.first == lookupKey } ?: matches.singleOrNull())?.second?.takeIf { it.isNotBlank() }
            }
        } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    }
    suspend fun photo(number: String, lookupKey: String?): android.graphics.Bitmap? = withContext(Dispatchers.IO) {
        if (app.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return@withContext null
        try {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            val fields = arrayOf(ContactsContract.PhoneLookup.LOOKUP_KEY, ContactsContract.PhoneLookup.PHOTO_URI)
            val photos = mutableListOf<Pair<String?, String?>>()
            app.contentResolver.query(uri, fields, null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) photos += cursor.getString(0) to cursor.getString(1)
            }
            val photo = (photos.firstOrNull { lookupKey != null && it.first == lookupKey } ?: photos.singleOrNull())?.second
                ?: return@withContext null
            val photoUri = Uri.parse(photo)
            val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            app.contentResolver.openInputStream(photoUri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, options) }
            options.inSampleSize = 1
            while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 768) options.inSampleSize *= 2
            options.inJustDecodeBounds = false
            app.contentResolver.openInputStream(photoUri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, options) }
        } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    }

}
