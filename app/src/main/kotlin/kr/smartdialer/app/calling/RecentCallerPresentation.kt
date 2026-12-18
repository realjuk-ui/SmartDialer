package kr.smartdialer.app.calling

import kr.smartdialer.core.model.Direction
import kr.smartdialer.platform.history.RecentCallerHistory
import kr.smartdialer.platform.history.RecentCallerOptions
import java.text.DateFormat
import java.util.Date

internal data class RecentCallerPresentation(val call: String?, val message: String?) {
    val notificationText get() = listOfNotNull(call, message).joinToString("\n")
}

internal fun RecentCallerHistory.present(options: RecentCallerOptions = RecentCallerOptions()): RecentCallerPresentation {
    fun date(time: Long) = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(time))
    val direction = when (callDirection) { Direction.INCOMING -> "수신"; Direction.OUTGOING -> "발신"; Direction.MISSED -> "부재중"; else -> "통화" }
    return RecentCallerPresentation(
        if (options.showCall) "최근 통화 · " + (callAtMs?.let { "${date(it)} · $direction" } ?: callNotice ?: "이전 통화 없음") else null,
        if (options.showMessage) "최근 문자 · " + (messageAtMs?.let {
            "${date(it)} · ${if (messageSent) "보냄" else "받음"}" +
                if (options.showMessageBody) "\n${messageBody.orEmpty().replace(Regex("[\\p{Cc}\\p{Cf}\\s]+"), " ").take(160)}" else ""
        } ?: messageNotice ?: "이전 문자 없음") else null,
    )
}
