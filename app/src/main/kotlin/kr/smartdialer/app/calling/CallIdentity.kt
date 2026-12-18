package kr.smartdialer.app.calling

import android.telecom.TelecomManager

internal data class CallIdentity(val number: String?, val fallbackLabel: String)

internal fun callIdentity(
    number: String?,
    presentation: Int,
): CallIdentity = when {
    presentation == TelecomManager.PRESENTATION_RESTRICTED -> CallIdentity(null, "비공개 번호")
    presentation == TelecomManager.PRESENTATION_ALLOWED -> CallIdentity(number?.takeIf(String::isNotBlank), "알 수 없는 번호")
    else -> CallIdentity(null, "알 수 없는 번호")
}
