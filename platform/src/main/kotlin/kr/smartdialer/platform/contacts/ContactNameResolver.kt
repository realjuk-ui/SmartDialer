package kr.smartdialer.platform.contacts

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import kr.smartdialer.core.search.KoreanSearch

/** A request-scoped cache; discard it on resume so contact edits appear immediately. */
class ContactNameResolver(private val context: Context) {
    private val names = mutableMapOf<String, String?>()
    fun name(number: String?): String? {
        val key = number?.let(KoreanSearch::number)?.let { if(it.startsWith("+82")) "0" + it.removePrefix("+82").removePrefix("0") else it }?.takeIf { it.any(Char::isDigit) } ?: return null
        if(names.containsKey(key)) return names[key]
        val result = run {
            if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) null
            else runCatching {
                val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(key))
                context.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0)?.takeIf(String::isNotBlank) else null
                }
            }.getOrNull()
        }
        names[key]=result
        return result
    }
    fun label(number: String?, presentation: Int = android.telecom.TelecomManager.PRESENTATION_ALLOWED): String =
        when (presentation) {
            android.telecom.TelecomManager.PRESENTATION_RESTRICTED -> "비공개 번호"
            android.telecom.TelecomManager.PRESENTATION_UNKNOWN -> "알 수 없는 번호"
            else -> name(number) ?: number?.takeIf(String::isNotBlank) ?: "알 수 없는 번호"
        }
}
