package kr.smartdialer.platform.history

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CallLog
import android.provider.Telephony
import kr.smartdialer.core.calling.ContactNumberRules
import kr.smartdialer.core.library.CallHistoryRules
import kr.smartdialer.core.model.Direction

data class RecentCallerHistory(
    val callAtMs: Long? = null, val callDirection: Direction = Direction.UNKNOWN,
    val callNotice: String? = null, val messageAtMs: Long? = null,
    val messageBody: String? = null, val messageSent: Boolean = false,
    val messageNotice: String? = null,
)

data class RecentCallerOptions(val showCall: Boolean = true, val showMessage: Boolean = true, val showMessageBody: Boolean = true)

/** Read-only lookups for the presented caller. Never changes read/unread state or stores message bodies. */
class RecentCallerReader(context: Context) {
    private val app = context.applicationContext
    private val resolver = app.contentResolver
    fun read(rawNumber: String, beforeMs: Long, options: RecentCallerOptions = RecentCallerOptions()): RecentCallerHistory {
        val number = ContactNumberRules.normalize(rawNumber) ?: return RecentCallerHistory()
        val call = if (options.showCall) readCall(number, beforeMs) else RecentCallerHistory()
        return if (options.showMessage) readMessage(number, beforeMs, call, options.showMessageBody) else call
    }

    private fun allowed(permission: String) = app.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun lookupNumbers(number: String): Set<String> = buildSet {
        add(number)
        if (number.startsWith("+82")) add("0" + number.drop(3).removePrefix("0"))
        else if (number.matches(Regex("0[1-9][0-9]{7,9}"))) add("+82" + number.drop(1))
    }

    private fun readCall(number: String, beforeMs: Long): RecentCallerHistory {
        if (!allowed(Manifest.permission.READ_CALL_LOG)) return RecentCallerHistory(callNotice = "통화기록 권한 필요")
        return try {
            var latest: RecentCallerHistory? = null
            for (lookup in lookupNumbers(number)) {
            val uri = Uri.withAppendedPath(CallLog.Calls.CONTENT_FILTER_URI, Uri.encode(lookup))
            resolver.query(uri, arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.DATE, CallLog.Calls.TYPE),
                null, null, "${CallLog.Calls.DATE} DESC")?.use { rows ->
                while (rows.moveToNext()) if (rows.getLong(1) < beforeMs && CallHistoryRules.sameNumber(number, rows.getString(0))) {
                    if (rows.getLong(1) > (latest?.callAtMs ?: Long.MIN_VALUE)) latest = RecentCallerHistory(callAtMs = rows.getLong(1), callDirection = when (rows.getInt(2)) {
                        CallLog.Calls.INCOMING_TYPE -> Direction.INCOMING
                        CallLog.Calls.OUTGOING_TYPE -> Direction.OUTGOING
                        CallLog.Calls.MISSED_TYPE -> Direction.MISSED
                        else -> Direction.UNKNOWN
                    })
                    break
                }
            } ?: return RecentCallerHistory(callNotice = "통화기록 조회 불가")
            }
            latest ?: RecentCallerHistory(callNotice = "이전 통화 없음")
        } catch (_: Exception) { RecentCallerHistory(callNotice = "통화기록 조회 불가") }
    }

    private data class Message(val id: Long, val mms: Boolean, val time: Long, val sent: Boolean)

    private fun readMessage(number: String, beforeMs: Long, call: RecentCallerHistory, includeBody: Boolean): RecentCallerHistory {
        if (!allowed(Manifest.permission.READ_SMS)) return call.copy(messageNotice = "문자 읽기 권한 필요 · 설정에서 허용")
        return try {
            // AOSP's byphone provider returns SMS and MMS metadata, with each transport's date units.
            var latest: Message? = null
            for (lookup in lookupNumbers(number)) {
            val uri = Uri.withAppendedPath(Uri.parse("content://mms-sms/messages/byphone"), Uri.encode(lookup))
            resolver.query(uri, arrayOf("_id", "transport_type", "date", "type", "msg_box", "address"),
                null, null, null)?.use { rows ->
                while (rows.moveToNext()) {
                    val mms = rows.getString(1) == "mms"
                    val type = rows.getInt(if (mms) 4 else 3)
                    if (type != 1 && type != 2) continue // Exclude drafts, queued and failed sends.
                    val time = rows.getLong(2) * if (mms) 1000L else 1L
                    if (time >= beforeMs || time <= (latest?.time ?: Long.MIN_VALUE)) continue
                    val id = rows.getLong(0)
                    // The provider permits loose suffix matches; require the exact domestic/international identity.
                    if (mms) {
                        if (!mmsHasNumber(id, number, type == 2)) continue
                    } else if (!CallHistoryRules.sameNumber(number, rows.getString(5))) continue
                    latest = Message(id, mms, time, type == 2)
                }
            } ?: return call.copy(messageNotice = "문자 조회 불가")
            }
            val message = latest ?: return call.copy(messageNotice = "이전 문자 없음")
            if (!includeBody) return call.copy(messageAtMs = message.time, messageSent = message.sent)
            val body = if (message.mms) mmsBody(message.id) else {
                resolver.query(ContentUris.withAppendedId(Telephony.Sms.CONTENT_URI, message.id),
                    arrayOf(Telephony.Sms.BODY), null, null, null)?.use { rows ->
                    if (rows.moveToFirst()) rows.getString(0)?.take(500) else null
                }
            }
            call.copy(messageAtMs = message.time, messageSent = message.sent,
                messageBody = body?.takeIf { it.isNotBlank() } ?: if (message.mms) "멀티미디어 메시지" else "내용 없음")
        } catch (_: Exception) { call.copy(messageNotice = "문자 조회 불가 · 권한과 기본 문자 앱 확인") }
    }

    private fun mmsHasNumber(id: Long, number: String, sent: Boolean): Boolean {
        resolver.query(Uri.parse("content://mms/$id/addr"), arrayOf("address", "type"), null, null, null)?.use { rows ->
            while (rows.moveToNext()) {
                if (rows.getInt(1) == (if (sent) 151 else 137) && CallHistoryRules.sameNumber(number, rows.getString(0))) return true
            }
        }
        return false
    }

    private fun mmsBody(id: Long): String? {
        val parts = mutableListOf<String>()
        resolver.query(Uri.parse("content://mms/$id/part"), arrayOf("ct", "text"), null, null, "seq ASC")?.use { rows ->
            while (rows.moveToNext()) if (rows.getString(0) == "text/plain") {
                rows.getString(1)?.takeIf { it.isNotBlank() }?.let { parts += it.take(500) }
                if (parts.sumOf { it.length } >= 500) break
            }
        }
        return parts.joinToString(" ").take(500).takeIf { it.isNotBlank() }
    }
}
