package kr.smartdialer.platform.history

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog
import kr.smartdialer.core.model.*
import kr.smartdialer.core.search.KoreanSearch

class CallLogReader(context: Context) {
    private val app = context.applicationContext
    fun read(): List<CallEntry> {
        if (app.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_DIALER) != true || app.checkSelfPermission(Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) return emptyList()
        val rows = mutableListOf<CallEntry>()
        app.contentResolver.query(CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls._ID, CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.DATE, CallLog.Calls.DURATION, CallLog.Calls.TYPE, CallLog.Calls.PHONE_ACCOUNT_ID, CallLog.Calls.FEATURES), null, null, "${CallLog.Calls.DATE} DESC")?.use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getLong(0)
                rows += CallEntry("system:$id", id, displayName = when(cursor.getString(1)) { "-1" -> "알 수 없는 번호"; "-2" -> "비공개 번호"; "-3" -> "공중전화"; else -> cursor.getString(2) }, normalizedNumber = cursor.getString(1)?.takeUnless { it in setOf("-1","-2","-3") }?.let(KoreanSearch::number), startedAtMs = cursor.getLong(3), durationMs = cursor.getLong(4) * 1000,
                    direction = when (cursor.getInt(5)) { CallLog.Calls.INCOMING_TYPE -> Direction.INCOMING; CallLog.Calls.OUTGOING_TYPE -> Direction.OUTGOING; CallLog.Calls.MISSED_TYPE -> Direction.MISSED; else -> Direction.UNKNOWN },
                    simAccountId = cursor.getString(6), media = if ((cursor.getInt(7) and CallLog.Calls.FEATURES_VIDEO) != 0) MediaKind.VIDEO else MediaKind.VOICE, source = CallSource.SYSTEM, confidence = Confidence.CONFIRMED)
            }
        }
        return rows
    }
}
