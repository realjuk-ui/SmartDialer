package kr.smartdialer.platform.contacts

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.ContactsContract
import kotlin.math.max

/** Read only a bounded local Contacts photo; never fetch an external URL or persist the image. */
class ContactPhotoReader(private val context: Context) {
    fun read(number: String): Bitmap? {
        if (number.isBlank() || context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        return try {
            val lookup = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            val photo = context.contentResolver.query(lookup,
                arrayOf(ContactsContract.PhoneLookup.PHOTO_URI, ContactsContract.PhoneLookup.PHOTO_THUMBNAIL_URI), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0)?.takeIf(String::isNotBlank) ?: cursor.getString(1) else null
            } ?: return null
            val uri = Uri.parse(photo)
            if (uri.scheme != "content" || uri.authority != ContactsContract.AUTHORITY) return null
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                val factor = minOf(1f, 1600f / max(info.size.width, info.size.height).coerceAtLeast(1))
                decoder.setTargetSize(max(1, (info.size.width * factor).toInt()), max(1, (info.size.height * factor).toInt()))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } catch (_: Exception) { null }
    }
}
