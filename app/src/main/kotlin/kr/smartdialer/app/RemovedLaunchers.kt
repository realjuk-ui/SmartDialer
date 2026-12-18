package kr.smartdialer.app

import android.content.Context
import android.content.pm.ShortcutManager

/** Disable only the removed app-launch shortcuts; launcher-owned icons may require manual removal. */
object RemovedLaunchers {
    fun clean(context: Context) {
        val prefs = context.getSharedPreferences("removed_launchers", Context.MODE_PRIVATE)
        if (prefs.getBoolean("done_0_9_4", false)) return
        try {
            val manager = context.getSystemService(ShortcutManager::class.java)
            val ids = (manager.pinnedShortcuts + manager.dynamicShortcuts).filter { shortcut ->
                shortcut.intent?.component?.className == "kr.smartdialer.app.ShortcutActivity"
            }.map { it.id }.distinct()
            if (ids.isNotEmpty()) { manager.disableShortcuts(ids, "앱 실행 바로가기 기능이 제거되었습니다"); manager.removeDynamicShortcuts(ids); manager.removeLongLivedShortcuts(ids) }
            context.getSharedPreferences("launch_shortcuts", Context.MODE_PRIVATE).edit().clear().apply()
            context.getSharedPreferences("widget_apps", Context.MODE_PRIVATE).edit().clear().apply()
            prefs.edit().putBoolean("done_0_9_4", true).apply()
        } catch (_: Exception) { /* Retry on the next application start. */ }
    }
}
