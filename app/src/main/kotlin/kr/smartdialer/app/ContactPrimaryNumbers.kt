package kr.smartdialer.app

import android.content.Context
import kr.smartdialer.core.calling.ContactNumberRules

/** Primary numbers are app preferences; changing one does not rewrite synced contacts. */
class ContactPrimaryNumbers(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("contact_primary_numbers", Context.MODE_PRIVATE)
    fun saved(lookupKey: String): String? = preferences.getString(lookupKey, null)
    fun save(lookupKey: String, number: String) {
        preferences.edit().putString(lookupKey, requireNotNull(ContactNumberRules.normalize(number))).apply()
    }
}
