package kr.smartdialer.app

import android.content.Context
import androidx.core.content.edit

class ContactDisplaySettings(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("contact_display", Context.MODE_PRIVATE)
    fun selected(): Set<String>? = preferences.getStringSet("accounts", null)?.toSet()
    fun onlyWithPhone(): Boolean = preferences.getBoolean("only_with_phone", false)
    fun save(accounts: Set<String>?, onlyWithPhone: Boolean) {
        preferences.edit {
            if (accounts == null) remove("accounts") else putStringSet("accounts", accounts.toSet())
            putBoolean("only_with_phone", onlyWithPhone)
        }
    }
}
